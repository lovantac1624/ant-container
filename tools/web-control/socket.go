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

// socketEvent journals a stream-socket lifecycle event so a viewer
// failure can be reconstructed after the fact: the phone log shows
// the host publishing, the usage journal shows claims, and these
// events show what the relay did with each socket in between.
func (r *relay) socketEvent(event string, id string, s *session, fields map[string]any) {
	if fields == nil {
		fields = map[string]any{}
	}
	if len(id) > 8 {
		id = id[:8]
	}
	fields["session"] = id
	if s != nil && s.code != "" && r.regions != nil {
		for _, rc := range r.regions.list() {
			if rc.Code == s.code {
				fields["region"] = rc.Region
				break
			}
		}
	}
	r.recordUsage(event, fields)
}

func (r *relay) openSocket(w http.ResponseWriter, q *http.Request, publisher bool) {
	id := q.PathValue("id")
	role := "viewer"
	if publisher {
		role = "publisher"
	}
	r.mu.Lock()
	s := r.find(id)
	reject := ""
	switch {
	case s == nil:
		reject = "no_session"
	case s.https == nil || !s.https.stream:
		reject = "not_stream"
	case s.controller == "":
		reject = "no_controller"
	case publisher && !tokenMatches(s.host, q):
		reject = "bad_host_token"
	case !publisher && !hasControllerProtocol(q, s.controller):
		reject = "bad_controller"
	}
	if reject != "" {
		r.socketEvent("socket_reject", id, s, map[string]any{"role": role, "reason": reject})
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
		r.socketEvent("socket_reject", id, s, map[string]any{"role": role, "reason": "already_open"})
		r.mu.Unlock()
		http.Error(w, "socket already open", http.StatusConflict)
		return
	}
	*connected = true
	controller := s.controller
	r.socketEvent("socket_open", id, s, map[string]any{"role": role})
	r.mu.Unlock()

	conn, err := websocket.Accept(w, q, &websocket.AcceptOptions{Subprotocols: []string{streamProtocol}})
	if err != nil {
		r.mu.Lock()
		r.socketEvent("socket_reject", id, s, map[string]any{"role": role, "reason": "accept_failed"})
		*connected = false
		r.mu.Unlock()
		return
	}
	defer conn.CloseNow()
	openedAt := time.Now()
	defer func() {
		r.mu.Lock()
		r.socketEvent("socket_close", id, s, map[string]any{
			"role": role, "openMs": time.Since(openedAt).Milliseconds(),
		})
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
	firstFrame := true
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
				if !publisher {
					r.mu.Lock()
					r.socketEvent("socket_write_fail", id, s, map[string]any{"role": role})
					r.mu.Unlock()
				}
				return
			}
			if !publisher && firstFrame {
				firstFrame = false
				r.mu.Lock()
				r.socketEvent("viewer_first_frame", id, s, map[string]any{
					"openMs": time.Since(openedAt).Milliseconds(),
				})
				r.mu.Unlock()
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
	role := "viewer"
	if publisher {
		role = "publisher"
	}
	for {
		kind, payload, err := conn.Read(ctx)
		if err != nil {
			errText := err.Error()
			if len(errText) > 160 {
				errText = errText[:160]
			}
			r.mu.Lock()
			r.socketEvent("socket_read_end", id, s, map[string]any{
				"role": role, "reason": "read_error",
				"closeStatus": int(websocket.CloseStatus(err)),
				"error":       errText,
			})
			r.mu.Unlock()
			return
		}
		if kind != websocket.MessageBinary {
			r.mu.Lock()
			r.socketEvent("socket_read_end", id, s, map[string]any{
				"role": role, "reason": "non_binary", "kind": int(kind),
			})
			r.mu.Unlock()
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
		if !accepted {
			fields := map[string]any{"role": role, "reason": "rejected", "bytes": len(payload)}
			if len(payload) > 0 {
				fields["type"] = int(payload[0])
			}
			if !publisher {
				fields["sequence"] = s.https.sequence
			}
			r.socketEvent("socket_read_end", id, s, fields)
			r.mu.Unlock()
			return
		}
		r.mu.Unlock()
	}
}
