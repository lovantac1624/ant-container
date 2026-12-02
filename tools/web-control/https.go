package main

import (
	"encoding/binary"
	"io"
	"math"
	"net/http"
	"strconv"
	"time"
)

const (
	maxJPEG     = 256 << 10
	inputSize   = 9
	maxInput    = 64 * inputSize
	viewerGrace = 15 * time.Second
)

// Mutable fields are protected by relay.mu. Frames are immutable once published.
type httpsSession struct {
	frame      []byte
	sequence   uint64
	frameReady chan struct{}
	lastViewer time.Time
	input      []byte
	inputReady chan struct{}
	stream     bool
	hostSocket bool
	viewSocket bool
}

func (r *relay) httpsReady(w http.ResponseWriter, q *http.Request) {
	r.mu.Lock()
	s := r.find(q.PathValue("id"))
	if s == nil || s.https == nil || !tokenMatches(s.host, q) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	claimed := s.controller != ""
	r.mu.Unlock()
	if !claimed {
		w.WriteHeader(http.StatusNoContent)
		return
	}
	writeJSON(w, http.StatusOK, map[string]bool{"ready": true})
}

func (r *relay) publishFrame(w http.ResponseWriter, q *http.Request) {
	id := q.PathValue("id")
	r.mu.Lock()
	s := r.find(id)
	if s == nil || s.https == nil || !tokenMatches(s.host, q) || s.controller == "" {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	r.mu.Unlock()
	defer q.Body.Close()
	frame, err := io.ReadAll(http.MaxBytesReader(w, q.Body, maxJPEG))
	if err != nil || !validJPEG(frame) {
		http.Error(w, "invalid JPEG", http.StatusBadRequest)
		return
	}
	r.mu.Lock()
	if !r.storeFrame(id, s, frame) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	input := s.https.input
	s.https.input = nil
	r.mu.Unlock()
	if len(input) == 0 {
		w.WriteHeader(http.StatusNoContent)
		return
	}
	w.Header().Set("Content-Type", "application/octet-stream")
	_, _ = w.Write(input)
}

func validJPEG(frame []byte) bool {
	return len(frame) >= 4 && frame[0] == 0xff && frame[1] == 0xd8 &&
		frame[len(frame)-2] == 0xff && frame[len(frame)-1] == 0xd9
}

// storeFrame is called with relay.mu held by both publisher transports.
func (r *relay) storeFrame(id string, s *session, frame []byte) bool {
	if r.find(id) != s {
		return false
	}
	h := s.https
	if !h.viewSocket && time.Since(h.lastViewer) > viewerGrace {
		r.remove(id, s)
		return false
	}
	h.frame = frame
	h.sequence++
	close(h.frameReady)
	h.frameReady = make(chan struct{})
	return true
}

func (r *relay) receiveFrame(w http.ResponseWriter, q *http.Request) {
	id := q.PathValue("id")
	after, err := strconv.ParseUint(q.URL.Query().Get("after"), 10, 64)
	if err != nil {
		http.Error(w, "invalid frame sequence", http.StatusBadRequest)
		return
	}
	timer := time.NewTimer(5 * time.Second)
	defer timer.Stop()
	for {
		r.mu.Lock()
		s := r.find(id)
		if s == nil || s.https == nil || !tokenMatches(s.controller, q) {
			r.mu.Unlock()
			http.NotFound(w, q)
			return
		}
		h := s.https
		h.lastViewer = time.Now()
		if h.sequence > after {
			frame, sequence := h.frame, h.sequence
			r.mu.Unlock()
			w.Header().Set("Content-Type", "image/jpeg")
			w.Header().Set("X-Ant-Frame", strconv.FormatUint(sequence, 10))
			_, _ = w.Write(frame)
			return
		}
		ready := h.frameReady
		r.mu.Unlock()
		select {
		case <-q.Context().Done():
			return
		case <-s.ended:
			http.NotFound(w, q)
			return
		case <-timer.C:
			w.WriteHeader(http.StatusNoContent)
			return
		case <-ready:
		}
	}
}

// validInput walks a viewer input stream: fixed 9-byte packets
// (touch, back, quality hint, special keys) plus variable-length
// text packets — action 6 carries a 9-byte header (flags, delete
// count, text length) followed by the UTF-8 text itself. The caps
// mirror what the app accepts, so a stream that passes here parses
// exactly the same way on the phone.
func validInput(packet []byte) bool {
	if len(packet) == 0 {
		return false
	}
	for len(packet) > 0 {
		if len(packet) < inputSize {
			return false
		}
		switch packet[0] {
		case 6: // Text delta for the focused field.
			deleteBefore := binary.BigEndian.Uint16(packet[2:4])
			length := int(binary.BigEndian.Uint16(packet[4:6]))
			if deleteBefore > 4096 || length > 512 || len(packet) < inputSize+length {
				return false
			}
			packet = packet[inputSize+length:]
		case 7: // A single Android key code (Enter, arrows, ...).
			if code := int32(binary.BigEndian.Uint32(packet[1:5])); code < 0 || code > 300 {
				return false
			}
			packet = packet[inputSize:]
		default:
			x := math.Float32frombits(binary.BigEndian.Uint32(packet[1:5]))
			y := math.Float32frombits(binary.BigEndian.Uint32(packet[5:9]))
			if packet[0] > 5 || !(0 <= x && x <= 1 && 0 <= y && y <= 1) {
				return false
			}
			packet = packet[inputSize:]
		}
	}
	return true
}

func (r *relay) publishInput(w http.ResponseWriter, q *http.Request) {
	defer q.Body.Close()
	input, err := io.ReadAll(http.MaxBytesReader(w, q.Body, maxInput))
	if err != nil || !validInput(input) {
		http.Error(w, "invalid input packet", http.StatusBadRequest)
		return
	}
	r.mu.Lock()
	id := q.PathValue("id")
	s := r.find(id)
	if s == nil || s.https == nil || !tokenMatches(s.controller, q) || s.https.sequence == 0 {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	if !r.storeInput(id, s, input) {
		r.mu.Unlock()
		http.Error(w, "too many pending inputs", http.StatusTooManyRequests)
		return
	}
	r.mu.Unlock()
	w.WriteHeader(http.StatusNoContent)
}

// storeInput is called with relay.mu held by both viewer transports.
func (r *relay) storeInput(id string, s *session, input []byte) bool {
	h := s.https
	if len(h.input)+len(input) > maxInput {
		return false
	}
	h.input = append(h.input, input...)
	h.lastViewer = time.Now()
	close(h.inputReady)
	h.inputReady = make(chan struct{})
	return true
}

func (r *relay) disconnectViewer(w http.ResponseWriter, q *http.Request) {
	id := q.PathValue("id")
	r.mu.Lock()
	s := r.find(id)
	if s == nil || !tokenMatches(s.controller, q) || (s.code == "" && s.https == nil) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	if s.code != "" {
		// Standing room: the viewer leaving frees the controller slot, but the
		// host keeps the room alive for the next visit. The session drains
		// briefly so an instant re-entry waits for the host's fresh session
		// instead of pairing with this one's dying peer.
		s.controller = ""
		s.keyID = ""
		s.drainingSince = time.Now()
	} else {
		r.remove(id, s)
	}
	r.socketEvent("viewer_disconnect", id, s, nil)
	r.mu.Unlock()
	w.WriteHeader(http.StatusNoContent)
}
