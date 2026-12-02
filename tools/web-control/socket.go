package main

import (
	"context"
	"crypto/subtle"
	"net/http"
	"strings"
	"time"

	"github.com/coder/websocket"
)

const streamProtocol = "ant-web-v1"

func (r *relay) publisherSocket(w http.ResponseWriter, q *http.Request) {
	r.openSocket(w, q, true)
}

func (r *relay) viewerSocket(w http.ResponseWriter, q *http.Request) {
	r.openSocket(w, q, false)
}

func hasControllerProtocol(q *http.Request, controller string) bool {
	if controller == "" {
		return false
	}
	for _, field := range q.Header.Values("Sec-WebSocket-Protocol") {
		for _, protocol := range strings.Split(field, ",") {
			key, ok := strings.CutPrefix(strings.TrimSpace(protocol), "ant-auth.")
			if ok && subtle.ConstantTimeCompare([]byte(key), []byte(controller)) == 1 {
				return true
			}
		}
	}
	return false
}

func (r *relay) openSocket(w http.ResponseWriter, q *http.Request, publisher bool) {
	id := q.PathValue("id")
	r.mu.Lock()
	s := r.find(id)
	if s == nil || s.https == nil || !s.https.stream || s.controller == "" ||
		(publisher && !tokenMatches(s.host, q)) || (!publisher && !hasControllerProtocol(q, s.controller)) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	h := s.https
	connected := &h.viewSocket
	if publisher {
		connected = &h.hostSocket
	}
	if *connected {
		r.mu.Unlock()
		http.Error(w, "socket already open", http.StatusConflict)
		return
	}
	*connected = true
	controller := s.controller
	r.mu.Unlock()

	conn, err := websocket.Accept(w, q, &websocket.AcceptOptions{Subprotocols: []string{streamProtocol}})
	if err != nil {
		r.mu.Lock()
		*connected = false
		r.mu.Unlock()
		return
	}
	defer conn.CloseNow()
	defer func() {
		r.mu.Lock()
		*connected = false
		if r.sessions[id] == s {
			switch {
			case s.code == "":
				// One-shot session: a dead socket ends it, as before.
				r.remove(id, s)
			case !publisher && s.controller == controller:
				// Standing room: a viewer socket dropping must not kill
				// the host's session. It used to remove the whole session
				// mid-claim, so the host's first frame post and the
				// viewer's fallback poll both 404ed and the visit died
				// within a second (seen live 2026-12-02). Free the slot
				// like a graceful viewer disconnect instead; the host
				// keeps the room and the page re-claims on reconnect.
				r.settleMeterLocked(s)
				s.controller = ""
				s.keyID = ""
				s.keySince = time.Time{}
				s.drainingSince = time.Now()
			}
			// Standing room, publisher socket: leave the session. The
			// host rotates by creating a fresh one, which takes over
			// the room code; removing it here would also cut a viewer
			// who is still attached.
		}
		r.mu.Unlock()
	}()

	limit := int64(maxInput)
	if publisher {
		limit = maxJPEG
	}
	conn.SetReadLimit(limit)
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	go r.readSocket(ctx, cancel, conn, id, s, publisher)
	ping := time.NewTicker(12 * time.Second)
	defer ping.Stop()

	var sequence uint64
	for {
		r.mu.Lock()
		if r.find(id) != s {
			r.mu.Unlock()
			return
		}
		if time.Now().After(s.expires) {
			r.mu.Unlock()
			return
		}
		var payload []byte
		ready := h.frameReady
		if publisher {
			payload, h.input = h.input, nil
			ready = h.inputReady
		} else if h.sequence > sequence {
			payload, sequence = h.frame, h.sequence
		}
		r.mu.Unlock()
		if len(payload) != 0 {
			writeCtx, stop := context.WithTimeout(ctx, 3*time.Second)
			err := conn.Write(writeCtx, websocket.MessageBinary, payload)
			stop()
			if err != nil {
				return
			}
			continue
		}
		select {
		case <-ctx.Done():
			return
		case <-s.ended:
			return
		case <-ready:
		case <-ping.C:
			pingCtx, stop := context.WithTimeout(ctx, 5*time.Second)
			err := conn.Ping(pingCtx)
			stop()
			if err != nil {
				return
			}
		}
	}
}

func (r *relay) readSocket(ctx context.Context, cancel context.CancelFunc, conn *websocket.Conn, id string, s *session, publisher bool) {
	defer cancel()
	for {
		kind, payload, err := conn.Read(ctx)
		if err != nil || kind != websocket.MessageBinary {
			return
		}
		r.mu.Lock()
		if r.find(id) != s {
			r.mu.Unlock()
			return
		}
		var accepted bool
		if publisher {
			accepted = validJPEG(payload) && r.storeFrame(id, s, payload)
		} else {
			accepted = s.https.sequence != 0 && validInput(payload) && r.storeInput(id, s, payload)
		}
		r.mu.Unlock()
		if !accepted {
			return
		}
	}
}
