package main

import (
	"bytes"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"log"
	"net/http"
	"net/http/httptest"
	"os"
	"strconv"
	"strings"
	"testing"
	"time"
)

// Kênh antauto: host báo state độc lập + ack + lastResult, relay giữ 1 lệnh
// pending, gửi lại cùng id cho tới khi ack >= id, chỉ gửi lệnh mới sau khi
// lastResult.id == id lệnh cũ. Không gate inputEnabled/viewer.
func TestAntAutoDaily1021RoundTrip(t *testing.T) {
	r := relay{publisherKey: "test-publisher-secret-xxxxxxxx", sessions: make(map[string]*session)}
	h := r.handler()
	q := httptest.NewRequest("POST", "/api/sessions", nil)
	q.Header.Set("Authorization", "Bearer "+r.publisherKey)
	q.Header.Set("X-Ant-Ant-Auto", "1")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, q)
	var room struct {
		ID, HostToken, ViewerToken string
		AntAuto                    bool
	}
	if err := json.Unmarshal(w.Body.Bytes(), &room); err != nil || w.Code != http.StatusCreated || !room.AntAuto {
		t.Fatalf("could not create AntAuto room: HTTP %d, %v", w.Code, err)
	}
	base := "/api/sessions/" + room.ID
	viewerPath, hostPath := base+"/antauto", base+"/antauto/host"
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	// Host báo cáo được ngay cả khi chưa có viewer nào claim (headless):
	// kênh này không gate inputEnabled.
	report := func(state string, ack int, lastResult any) *antAutoCommand {
		t.Helper()
		body := map[string]any{"state": state, "ack": ack}
		if lastResult != nil {
			body["lastResult"] = lastResult
		}
		w := request(t, h, "POST", hostPath, room.HostToken, body, http.StatusOK)
		var reply struct{ Command *antAutoCommand }
		if err := json.Unmarshal(w.Body.Bytes(), &reply); err != nil {
			t.Fatal(err)
		}
		return reply.Command
	}
	if cmd := report("idle", 0, nil); cmd != nil {
		t.Fatalf("host report before any viewer should carry no command: %+v", cmd)
	}
	// Room thứ hai chưa từng có report: state là unavailable, gửi lệnh
	// bị từ chối. Room đầu đã report "idle" ở trên nên không còn ở
	// trạng thái này nữa.
	q2 := httptest.NewRequest("POST", "/api/sessions", nil)
	q2.Header.Set("Authorization", "Bearer "+r.publisherKey)
	q2.Header.Set("X-Ant-Ant-Auto", "1")
	w2 := httptest.NewRecorder()
	h.ServeHTTP(w2, q2)
	var room2 struct {
		ID, HostToken, ViewerToken string
		AntAuto                    bool
	}
	if err := json.Unmarshal(w2.Body.Bytes(), &room2); err != nil || w2.Code != http.StatusCreated || !room2.AntAuto {
		t.Fatalf("could not create second AntAuto room: HTTP %d, %v", w2.Code, err)
	}
	base2 := "/api/sessions/" + room2.ID
	viewerPath2 := base2 + "/antauto"
	request(t, h, "POST", base2+"/claim", room2.ViewerToken, map[string]string{"controller": controller}, http.StatusOK)
	w2 = request(t, h, "GET", viewerPath2, controller, nil, http.StatusOK)
	var got2 struct {
		State   string
		Pending bool
	}
	if err := json.Unmarshal(w2.Body.Bytes(), &got2); err != nil {
		t.Fatal(err)
	}
	if got2.State != "unavailable" || got2.Pending {
		t.Fatalf("wanted unavailable/false, got %q/%t", got2.State, got2.Pending)
	}
	request(t, h, "POST", viewerPath2, controller,
		map[string]any{"kind": "daily1021"}, http.StatusConflict)
	request(t, h, "POST", base+"/claim", room.ViewerToken, map[string]string{"controller": controller}, http.StatusOK)
	view := func() (state string, pending bool, lastResult *antAutoResult, id int) {
		t.Helper()
		w := request(t, h, "GET", viewerPath, controller, nil, http.StatusOK)
		var got struct {
			State      string
			Pending    bool
			LastResult *antAutoResult
			ID         int
		}
		if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil {
			t.Fatal(err)
		}
		return got.State, got.Pending, got.LastResult, got.ID
	}
	// Room đầu đã report "idle" tươi nên viewer thấy đúng state đó.
	report("idle", 0, nil)
	if state, pending, last, _ := view(); state != "idle" || pending || last != nil {
		t.Fatalf("wanted idle/false/nil, got %q/%t/%+v", state, pending, last)
	}
	// Kind lạ -> 400, không tạo lệnh; timeoutMs ngoài khoảng -> clamp.
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "shop"}, http.StatusBadRequest)
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "daily1021", "timeoutMs": 1000}, http.StatusOK)
	if _, pending, _, id := view(); !pending || id != 1 {
		t.Fatalf("wanted pending id 1, got pending=%t id=%d", pending, id)
	}
	// Lệnh đang pending thì gửi thêm bị 409.
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "daily1021"}, http.StatusConflict)
	// Host nhận đúng lệnh, timeoutMs đã clamp về 5000.
	cmd := report("idle", 0, nil)
	if cmd == nil || cmd.ID != 1 || cmd.Kind != "daily1021" || cmd.TimeoutMs != antAutoTimeoutMinMs {
		t.Fatalf("host did not receive clamped command: %+v", cmd)
	}
	// Chưa ack: gửi lại cùng id.
	if dup := report("idle", 0, nil); dup == nil || dup.ID != 1 {
		t.Fatalf("unacknowledged command changed: %+v", dup)
	}
	// Host ack (đang chạy): lệnh pending bị xóa, nhưng viewer chưa được gửi
	// lệnh mới — phải chờ lastResult.
	if report("running", 1, nil) != nil {
		t.Fatal("acked command was delivered again")
	}
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "daily1021"}, http.StatusConflict)
	if state, pending, _, _ := view(); state != "running" || pending {
		t.Fatalf("wanted running/false, got %q/%t", state, pending)
	}
	// Host báo xong: lastResult về tới viewer, ack vẫn 1.
	done := &antAutoResult{ID: 1, OK: true,
		Summary: &antAutoSummary{Score: intPtr(0), TotalScore: intPtr(2925), CastleLv: intPtr(27), Tasks: 34},
		Send:    43, Readback: 1527, Total: 1590, RxFound: true, RxWaitMs: 306}
	if report("idle", 1, done) != nil {
		t.Fatal("unexpected command after completion")
	}
	if state, pending, last, _ := view(); state != "idle" || pending || last == nil || last.ID != 1 || !last.OK ||
		last.Summary == nil || last.Summary.TotalScore == nil || *last.Summary.TotalScore != 2925 ||
		last.RxWaitMs != 306 {
		t.Fatalf("lastResult not served to viewer: state=%q pending=%t last=%+v", state, pending, last)
	}
	// Lệnh 2: timeoutMs mặc định 30000, id tăng đơn điệu.
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "daily1021"}, http.StatusOK)
	cmd = report("idle", 1, done)
	if cmd == nil || cmd.ID != 2 || cmd.TimeoutMs != antAutoTimeoutDefMs {
		t.Fatalf("second command wrong: %+v", cmd)
	}
	// Lệnh 2 lỗi gate (not_hooked): result lỗi vẫn về, summary null.
	failed := &antAutoResult{ID: 2, OK: false, Total: 120, RxWaitMs: -1, Error: "not_hooked"}
	report("running", 2, nil)
	if report("idle", 2, failed) != nil {
		t.Fatal("unexpected command after failed run")
	}
	if _, _, last, _ := view(); last == nil || last.ID != 2 || last.OK || last.Error != "not_hooked" ||
		last.Summary != nil || last.RxWaitMs != -1 {
		t.Fatalf("error result mangled: %+v", last)
	}

	// Sai role/token -> 404; state lạ -> 400; ack âm -> 400.
	request(t, h, "GET", viewerPath, room.ViewerToken, nil, http.StatusNotFound)
	request(t, h, "POST", viewerPath, room.HostToken,
		map[string]any{"kind": "daily1021"}, http.StatusNotFound)
	request(t, h, "POST", hostPath, controller,
		map[string]any{"state": "idle", "ack": 0}, http.StatusNotFound)
	request(t, h, "POST", hostPath, room.HostToken,
		map[string]any{"state": "bogus", "ack": 0}, http.StatusBadRequest)
	request(t, h, "POST", hostPath, room.HostToken,
		map[string]any{"state": "idle", "ack": -1}, http.StatusBadRequest)
	request(t, h, "POST", hostPath, room.HostToken,
		map[string]any{"state": "idle", "ack": 0, "lastResult": map[string]any{"id": 0, "ok": true}},
		http.StatusBadRequest)

	// Lệnh hết hạn mà host chưa ack thì không bao giờ được giao.
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "daily1021"}, http.StatusOK)
	r.mu.Lock()
	r.sessions[room.ID].antAuto.command.expires = time.Now().Add(-time.Second)
	r.mu.Unlock()
	if report("idle", 2, failed) != nil {
		t.Fatal("delivered expired command")
	}
	if _, pending, _, _ := view(); pending {
		t.Fatal("expired command still pending")
	}

	// Report cũ -> unavailable.
	r.mu.Lock()
	r.sessions[room.ID].antAuto.reportedAt = time.Now().Add(-antAutoTimeout - time.Second)
	r.mu.Unlock()
	if state, _, _, _ := view(); state != "unavailable" {
		t.Fatalf("wanted unavailable, got %q", state)
	}

	request(t, h, "DELETE", base, room.HostToken, nil, http.StatusNoContent)
	request(t, h, "GET", viewerPath, controller, nil, http.StatusNotFound)
}

func intPtr(v int) *int { return &v }

// newAntAutoRoom tạo 1 room antauto, claim controller, host báo idle —
// điểm bắt đầu chung cho các test kind lua/exec_rx/chunk/log.
func newAntAutoRoom(t *testing.T, r *relay, h http.Handler) (roomID, hostToken, controller, viewerPath, hostPath string) {
	t.Helper()
	q := httptest.NewRequest("POST", "/api/sessions", nil)
	q.Header.Set("Authorization", "Bearer "+r.publisherKey)
	q.Header.Set("X-Ant-Ant-Auto", "1")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, q)
	var room struct{ ID, HostToken, ViewerToken string }
	if err := json.Unmarshal(w.Body.Bytes(), &room); err != nil || w.Code != http.StatusCreated {
		t.Fatalf("could not create AntAuto room: HTTP %d, %v", w.Code, err)
	}
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	base := "/api/sessions/" + room.ID
	request(t, h, "POST", base+"/claim", room.ViewerToken, map[string]string{"controller": controller}, http.StatusOK)
	request(t, h, "POST", base+"/antauto/host", room.HostToken,
		map[string]any{"state": "idle", "ack": 0}, http.StatusOK)
	return room.ID, room.HostToken, controller, base + "/antauto", base + "/antauto/host"
}

// prevLastResult trả về lastResult của lệnh trước (nil cho lệnh đầu).
func prevLastResult(id int) any {
	if id <= 0 {
		return nil
	}
	return map[string]any{"id": id, "ok": true}
}

// hostCmd là 1 report host, trả về command relay giao (nil nếu không có).
func antAutoHostCmd(t *testing.T, h http.Handler, hostPath, hostToken, state string, ack int, lastResult any) *antAutoCommand {
	t.Helper()
	body := map[string]any{"state": state, "ack": ack}
	if lastResult != nil {
		body["lastResult"] = lastResult
	}
	w := request(t, h, "POST", hostPath, hostToken, body, http.StatusOK)
	var reply struct{ Command *antAutoCommand }
	if err := json.Unmarshal(w.Body.Bytes(), &reply); err != nil {
		t.Fatal(err)
	}
	return reply.Command
}

// Kind lua round-trip: viewer gửi snippet -> host nhận đúng lua -> viewer
// nhận lại data + ms. Kind exec_rx tương tự, thêm rx target + rx JSON.
func TestAntAutoLuaRoundTrip(t *testing.T) {
	r := relay{publisherKey: "test-publisher-secret-xxxxxxxx", sessions: make(map[string]*session)}
	h := r.handler()
	roomID, hostToken, controller, viewerPath, hostPath := newAntAutoRoom(t, &r, h)
	view := func() *antAutoResult {
		t.Helper()
		w := request(t, h, "GET", viewerPath, controller, nil, http.StatusOK)
		var got struct {
			State      string
			Pending    bool
			LastResult *antAutoResult
			ID         int
		}
		if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil {
			t.Fatal(err)
		}
		return got.LastResult
	}

	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "lua", "lua": "return 1+1", "timeoutMs": 10000}, http.StatusOK)
	// expires ≈ 10s (antAutoCommandExpires), không còn 5s cũ.
	r.mu.Lock()
	ttl := time.Until(r.sessions[roomID].antAuto.command.expires)
	r.mu.Unlock()
	if ttl < 9*time.Second || ttl > antAutoCommandExpires {
		t.Fatalf("wanted command TTL ~10s, got %v", ttl)
	}
	cmd := antAutoHostCmd(t, h, hostPath, hostToken, "idle", 0, nil)
	if cmd == nil || cmd.Kind != "lua" || cmd.Lua != "return 1+1" || cmd.TimeoutMs != 10000 {
		t.Fatalf("host did not receive lua command: %+v", cmd)
	}
	antAutoHostCmd(t, h, hostPath, hostToken, "running", 1, nil)
	antAutoHostCmd(t, h, hostPath, hostToken, "idle", 1,
		&antAutoResult{ID: 1, OK: true, Data: "2", Ms: 42, Total: 42})
	last := view()
	if last == nil || last.ID != 1 || !last.OK || last.Data != "2" || last.Ms != 42 || last.Summary != nil {
		t.Fatalf("lua result mangled: %+v", last)
	}

	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "exec_rx", "lua": "send(102,1)", "rxDest": 102, "rxCmd": 1, "rxTimeoutMs": 5000},
		http.StatusOK)
	cmd = antAutoHostCmd(t, h, hostPath, hostToken, "idle", 1,
		&antAutoResult{ID: 1, OK: true, Data: "2", Ms: 42})
	if cmd == nil || cmd.Kind != "exec_rx" || cmd.Lua != "send(102,1)" ||
		cmd.RxDest != 102 || cmd.RxCmd != 1 || cmd.RxTimeoutMs != 5000 {
		t.Fatalf("host did not receive exec_rx command: %+v", cmd)
	}
	antAutoHostCmd(t, h, hostPath, hostToken, "running", 2, nil)
	antAutoHostCmd(t, h, hostPath, hostToken, "idle", 2,
		&antAutoResult{ID: 2, OK: true, Data: "sent",
			Rx: json.RawMessage(`{"dest":102,"cmd":1,"n":3}`), Ms: 300, Total: 300})
	last = view()
	if last == nil || last.ID != 2 || last.Data != "sent" || last.Ms != 300 ||
		string(last.Rx) != `{"dest":102,"cmd":1,"n":3}` {
		t.Fatalf("exec_rx result mangled: %+v", last)
	}
}

// Validate kind lua/exec_rx: lua rỗng/quá 60KB -> 400, đúng 60KB -> 200;
// exec_rx thiếu rx target -> 400; rxTimeoutMs clamp 100->1000, 0->8000,
// 60000->30000; kind lạ -> 400.
func TestAntAutoLuaValidation(t *testing.T) {
	r := relay{publisherKey: "test-publisher-secret-xxxxxxxx", sessions: make(map[string]*session)}
	h := r.handler()

	_, _, controller, viewerPath, _ := newAntAutoRoom(t, &r, h)
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "lua", "lua": ""}, http.StatusBadRequest)
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "lua", "lua": strings.Repeat("x", antAutoMaxLuaBytes+1)}, http.StatusBadRequest)
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "lua", "lua": strings.Repeat("x", antAutoMaxLuaBytes)}, http.StatusOK)

	_, hostToken, controller2, viewerPath2, hostPath2 := newAntAutoRoom(t, &r, h)
	request(t, h, "POST", viewerPath2, controller2,
		map[string]any{"kind": "exec_rx", "lua": "x", "rxDest": 0, "rxCmd": 1}, http.StatusBadRequest)
	request(t, h, "POST", viewerPath2, controller2,
		map[string]any{"kind": "exec_rx", "lua": "x", "rxDest": 102, "rxCmd": 0}, http.StatusBadRequest)
	for i, tc := range []struct{ in, want int }{{100, 1000}, {0, 8000}, {60000, 30000}} {
		id := i + 1
		request(t, h, "POST", viewerPath2, controller2,
			map[string]any{"kind": "exec_rx", "lua": "x", "rxDest": 102, "rxCmd": 1, "rxTimeoutMs": tc.in},
			http.StatusOK)
		cmd := antAutoHostCmd(t, h, hostPath2, hostToken, "idle", id-1, prevLastResult(id-1))
		if cmd == nil || cmd.RxTimeoutMs != tc.want {
			t.Fatalf("rxTimeoutMs %d: wanted clamp %d, got %+v", tc.in, tc.want, cmd)
		}
		antAutoHostCmd(t, h, hostPath2, hostToken, "running", id, nil)
		antAutoHostCmd(t, h, hostPath2, hostToken, "idle", id,
			map[string]any{"id": id, "ok": true})
	}
	request(t, h, "POST", viewerPath2, controller2,
		map[string]any{"kind": "shop", "lua": "x"}, http.StatusBadRequest)
}

// Chunking: result 100KB qua resultChunk (gửi mảnh 1 trước mảnh 0) ->
// ghép lại đúng; GET ?chunk=i lấy từng mảnh, ack mảnh cuối thì xóa (410
// sau đó); mảnh sai -> 400. Đường inline: host POST lastResult data 57KB
// cũng được relay chunk khi phục vụ viewer.
func TestAntAutoChunking(t *testing.T) {
	r := relay{publisherKey: "test-publisher-secret-xxxxxxxx", sessions: make(map[string]*session)}
	h := r.handler()
	_, hostToken, controller, viewerPath, hostPath := newAntAutoRoom(t, &r, h)
	view := func() *antAutoResult {
		t.Helper()
		w := request(t, h, "GET", viewerPath, controller, nil, http.StatusOK)
		var got struct{ LastResult *antAutoResult }
		if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil {
			t.Fatal(err)
		}
		return got.LastResult
	}
	getChunk := func(i int, ack bool, want int) (string, bool) {
		t.Helper()
		path := viewerPath + "?chunk=" + strconv.Itoa(i)
		if ack {
			path += "&ack=1"
		}
		w := request(t, h, "GET", path, controller, nil, want)
		if want != http.StatusOK {
			return "", false
		}
		var got struct {
			ID     int
			Chunk  int
			Chunks int
			Data   string
			Acked  bool
		}
		if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil {
			t.Fatal(err)
		}
		if got.Chunk != i {
			t.Fatalf("chunk index mismatch: got %d want %d", got.Chunk, i)
		}
		return got.Data, got.Acked
	}
	postChunk := func(id, index, total int, data string, want int) {
		t.Helper()
		request(t, h, "POST", hostPath, hostToken, map[string]any{
			"state": "idle", "ack": 1,
			"resultChunk": map[string]any{"id": id, "index": index, "total": total, "data": data},
		}, want)
	}

	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "lua", "lua": "return big"}, http.StatusOK)
	antAutoHostCmd(t, h, hostPath, hostToken, "running", 1, nil)
	big := strings.Repeat("R", 100*1024)
	payload, err := json.Marshal(&antAutoResult{ID: 1, OK: true, Data: big, Ms: 123})
	if err != nil {
		t.Fatal(err)
	}
	total := (len(payload) + antAutoChunkSize - 1) / antAutoChunkSize
	if total != 2 {
		t.Fatalf("100KB payload should split into 2 chunks, got %d (%d bytes)", total, len(payload))
	}
	// Mảnh 1 trước: chưa đủ mảnh nên viewer chưa thấy result.
	postChunk(1, 1, total, string(payload[antAutoChunkSize:]), http.StatusOK)
	if last := view(); last != nil {
		t.Fatalf("incomplete chunks must not publish a result: %+v", last)
	}
	postChunk(1, 0, total, string(payload[:antAutoChunkSize]), http.StatusOK)
	last := view()
	if last == nil || last.ID != 1 || !last.OK || last.Chunks != 2 || !last.Chunked ||
		last.Data != "" || last.Ms != 123 {
		t.Fatalf("chunked result header wrong: %+v", last)
	}
	if _, _ = getChunk(2, false, http.StatusBadRequest); true {
	}
	getChunk(-1, false, http.StatusBadRequest)
	c0, _ := getChunk(0, false, http.StatusOK)
	c1, _ := getChunk(1, false, http.StatusOK)
	// Payload relay giữ là bản marshal lại đã gồm chunks/chunked nên không
	// khớp từng byte với payload host gửi; chỉ cần ghép lại decode đúng
	// (kiểm tra ngay dưới) và mảnh đầu đủ 56KB.
	if len(c0) != antAutoChunkSize {
		t.Fatalf("first chunk should be %d bytes, got %d", antAutoChunkSize, len(c0))
	}
	var reassembled antAutoResult
	if err := json.Unmarshal([]byte(c0+c1), &reassembled); err != nil {
		t.Fatal(err)
	}
	if reassembled.Data != big || reassembled.Ms != 123 {
		t.Fatal("reassembled chunked result differs from the original")
	}
	// Gửi lại mảnh 0 sau khi ghép xong: idempotent, result không đổi.
	postChunk(1, 0, total, string(payload[:antAutoChunkSize]), http.StatusOK)
	if last := view(); last == nil || last.ID != 1 || last.Chunks != 2 {
		t.Fatalf("duplicate chunk changed the result: %+v", last)
	}
	// Ack mảnh cuối -> xóa payload; mọi ?chunk= sau đó 410.
	if data, acked := getChunk(1, true, http.StatusOK); !acked || data != c1 {
		t.Fatalf("last-chunk ack wrong: acked=%t", acked)
	}
	getChunk(0, false, http.StatusGone)

	// Mảnh sai trên room khác: total=1, index vượt, mảnh > 56KB, id lạ,
	// và lastResult + resultChunk trong cùng 1 report -> 400.
	_, hostToken2, controller2, viewerPath2, hostPath2 := newAntAutoRoom(t, &r, h)
	request(t, h, "POST", viewerPath2, controller2,
		map[string]any{"kind": "lua", "lua": "return big"}, http.StatusOK)
	antAutoHostCmd(t, h, hostPath2, hostToken2, "running", 1, nil)
	postChunk2 := func(body map[string]any, want int) {
		t.Helper()
		request(t, h, "POST", hostPath2, hostToken2, body, want)
	}
	chunkBody := func(id, index, total int, data string) map[string]any {
		return map[string]any{"state": "idle", "ack": 1,
			"resultChunk": map[string]any{"id": id, "index": index, "total": total, "data": data}}
	}
	postChunk2(chunkBody(1, 0, 1, "x"), http.StatusBadRequest)
	postChunk2(chunkBody(1, 2, 2, "x"), http.StatusBadRequest)
	postChunk2(chunkBody(1, 0, 2, strings.Repeat("z", antAutoChunkSize+1)), http.StatusBadRequest)
	postChunk2(chunkBody(99, 0, 2, "x"), http.StatusBadRequest)
	postChunk2(map[string]any{"state": "idle", "ack": 1,
		"lastResult":  map[string]any{"id": 1, "ok": true},
		"resultChunk": map[string]any{"id": 1, "index": 0, "total": 2, "data": "x"},
	}, http.StatusBadRequest)

	// Đường inline: host POST lastResult data 57KB thẳng (<= 60KB) thì
	// relay cũng chunk khi phục vụ viewer; ghép lại phải đúng.
	antAutoHostCmd(t, h, hostPath2, hostToken2, "idle", 1,
		&antAutoResult{ID: 1, OK: true, Data: strings.Repeat("S", 57*1024), Ms: 7})
	w := request(t, h, "GET", viewerPath2, controller2, nil, http.StatusOK)
	var got2 struct{ LastResult *antAutoResult }
	if err := json.Unmarshal(w.Body.Bytes(), &got2); err != nil {
		t.Fatal(err)
	}
	if got2.LastResult == nil || got2.LastResult.Chunks != 2 || !got2.LastResult.Chunked ||
		got2.LastResult.Data != "" {
		t.Fatalf("inline 57KB result not served chunked: %+v", got2.LastResult)
	}
	p0 := request(t, h, "GET", viewerPath2+"?chunk=0", controller2, nil, http.StatusOK)
	p1 := request(t, h, "GET", viewerPath2+"?chunk=1", controller2, nil, http.StatusOK)
	var g0, g1 struct{ Data string }
	if err := json.Unmarshal(p0.Body.Bytes(), &g0); err != nil {
		t.Fatal(err)
	}
	if err := json.Unmarshal(p1.Body.Bytes(), &g1); err != nil {
		t.Fatal(err)
	}
	var inline antAutoResult
	if err := json.Unmarshal([]byte(g0.Data+g1.Data), &inline); err != nil {
		t.Fatal(err)
	}
	if inline.Data != strings.Repeat("S", 57*1024) || inline.Ms != 7 {
		t.Fatal("reassembled inline chunked result differs from the original")
	}
}

// Log lệnh: 1 dòng có hash SHA-256 + độ dài + 500 ký tự đầu của snippet,
// không có phần còn lại của snippet, không có token/room code.
func TestAntAutoCommandLog(t *testing.T) {
	r := relay{publisherKey: "test-publisher-secret-xxxxxxxx", sessions: make(map[string]*session)}
	h := r.handler()
	roomID, hostToken, controller, viewerPath, _ := newAntAutoRoom(t, &r, h)

	var buf bytes.Buffer
	log.SetOutput(&buf)
	defer log.SetOutput(os.Stderr)

	snippet := strings.Repeat("x", 500) + "TAILMARKER" + strings.Repeat("y", 100)
	sum := sha256.Sum256([]byte(snippet))
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "lua", "lua": snippet}, http.StatusOK)
	logged := buf.String()
	if !strings.Contains(logged, "kind=lua") ||
		!strings.Contains(logged, "room="+roomID) ||
		!strings.Contains(logged, "lua_len=610") ||
		!strings.Contains(logged, "lua_sha256="+hex.EncodeToString(sum[:])) ||
		!strings.Contains(logged, strings.Repeat("x", 500)) {
		t.Fatalf("lua command log missing hash/head: %q", logged)
	}
	if strings.Contains(logged, "TAILMARKER") {
		t.Fatalf("log leaked snippet past 500 chars: %q", logged)
	}
	if strings.Contains(logged, controller) || strings.Contains(logged, hostToken) {
		t.Fatalf("log leaked a token: %q", logged)
	}

	// daily1021: log kind, không có lua hash/head.
	buf.Reset()
	_, _, controller2, viewerPath2, _ := newAntAutoRoom(t, &r, h)
	request(t, h, "POST", viewerPath2, controller2,
		map[string]any{"kind": "daily1021"}, http.StatusOK)
	logged = buf.String()
	if !strings.Contains(logged, "kind=daily1021") {
		t.Fatalf("daily1021 command not logged: %q", logged)
	}
	if strings.Contains(logged, "lua_sha256") || strings.Contains(logged, "lua_head") {
		t.Fatalf("daily1021 log must not carry lua fields: %q", logged)
	}
}

// Room không gửi header X-Ant-Ant-Auto thì không có kênh antauto: cả 3
// endpoint đều 404, kênh automate/xepGach không bị ảnh hưởng.
func TestAntAutoAbsentWithoutHeader(t *testing.T) {
	r := relay{publisherKey: "test-publisher-secret-xxxxxxxx", sessions: make(map[string]*session)}
	h := r.handler()
	created := request(t, h, "POST", "/api/sessions", r.publisherKey, nil, http.StatusCreated)
	var room struct {
		ID, HostToken, ViewerToken string
		AntAuto                    bool
		AutoMate                   bool
	}
	if err := json.Unmarshal(created.Body.Bytes(), &room); err != nil || room.AntAuto {
		t.Fatalf("room without header must not have antAuto: %s", created.Body)
	}
	base := "/api/sessions/" + room.ID
	request(t, h, "GET", base+"/antauto", room.HostToken, nil, http.StatusNotFound)
	request(t, h, "POST", base+"/antauto", room.HostToken,
		map[string]any{"kind": "daily1021"}, http.StatusNotFound)
	request(t, h, "POST", base+"/antauto/host", room.HostToken,
		map[string]any{"state": "idle", "ack": 0}, http.StatusNotFound)
}

// Relay restart quên nextID (về 0) trong khi app giữ ack/lastResult cũ
// (GuestAutoRelay sống qua nhiều attempt/room): lệnh mới bị ack cũ xóa
// ngay, gate POST kẹt 409 "previous result not ready". Host report đầu
// tiên sau restart phải fast-forward nextID về lastResult.id của host
// để kênh chạy tiếp mà không cần restart app. Hồi quy cho sự cố live
// 2026-12-09: restart relay 13:57 sau các lệnh id 8-19, lệnh id=1 chết,
// mọi POST sau đó 409 (nextID=1, lastResult=19).
func TestAntAutoRestartResync(t *testing.T) {
	r := relay{publisherKey: "test-publisher-secret-xxxxxxxx", sessions: make(map[string]*session)}
	h := r.handler()
	roomID, hostToken, controller, viewerPath, hostPath := newAntAutoRoom(t, &r, h)
	view := func() (pending bool, lastID int, cmdID int) {
		t.Helper()
		w := request(t, h, "GET", viewerPath, controller, nil, http.StatusOK)
		var got struct {
			Pending    bool
			LastResult *antAutoResult
			ID         int
		}
		if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil {
			t.Fatal(err)
		}
		lastID = 0
		if got.LastResult != nil {
			lastID = got.LastResult.ID
		}
		return got.Pending, lastID, got.ID
	}
	// Chạy 1 lệnh tới cùng (id=1) như trước restart.
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "daily1021"}, http.StatusOK)
	if cmd := antAutoHostCmd(t, h, hostPath, hostToken, "running", 0, nil); cmd == nil || cmd.ID != 1 {
		t.Fatalf("host should receive command id=1, got %+v", cmd)
	}
	if cmd := antAutoHostCmd(t, h, hostPath, hostToken, "idle", 1, prevLastResult(1)); cmd != nil {
		t.Fatalf("no command expected after result, got %+v", cmd)
	}
	if pending, lastID, _ := view(); pending || lastID != 1 {
		t.Fatalf("wanted idle/lastResult 1, got pending=%t last=%d", pending, lastID)
	}
	// Giả lập restart relay: session giữ nguyên nhưng antAutoSession mới
	// (nextID=0, lastResult=nil, không pending) — đúng trạng thái sau khi
	// relay restart và host tạo lại standing session.
	r.sessions[roomID].antAuto = &antAutoSession{}
	// Host báo lại trạng thái cũ (ack=1, lastResult id=1) trước khi có
	// lệnh mới: fast-forward nextID 0 -> 1, không giao lệnh nào.
	if cmd := antAutoHostCmd(t, h, hostPath, hostToken, "idle", 1, prevLastResult(1)); cmd != nil {
		t.Fatalf("no command expected on resync report, got %+v", cmd)
	}
	// Lệnh mới phải được chấp nhận với id=2 (không 409) và ack cũ=1 không
	// được xóa nó (1 < 2): host nhận đúng lệnh.
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "daily1021"}, http.StatusOK)
	if pending, _, cmdID := view(); !pending || cmdID != 2 {
		t.Fatalf("wanted pending id 2, got pending=%t id=%d", pending, cmdID)
	}
	if cmd := antAutoHostCmd(t, h, hostPath, hostToken, "running", 1, nil); cmd == nil || cmd.ID != 2 {
		t.Fatalf("stale ack=1 must not clear command id=2, got %+v", cmd)
	}
	if cmd := antAutoHostCmd(t, h, hostPath, hostToken, "idle", 2, prevLastResult(2)); cmd != nil {
		t.Fatalf("no command expected after result, got %+v", cmd)
	}
	if pending, lastID, _ := view(); pending || lastID != 2 {
		t.Fatalf("wanted idle/lastResult 2, got pending=%t last=%d", pending, lastID)
	}
	// Restart giữa lúc lệnh đang chạy: gửi id=3 rồi restart trước khi
	// host kịp nhận; lệnh mất theo relay, transport thấy pending mất sẽ
	// gửi lại. Host báo lại trạng thái cũ (ack=2, lastResult id=2) →
	// fast-forward nextID 0 -> 2, lệnh gửi lại được id=3 (host chưa
	// từng thấy id=3 cũ nên không double-run).
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "daily1021"}, http.StatusOK)
	if pending, _, cmdID := view(); !pending || cmdID != 3 {
		t.Fatalf("wanted pending id 3 before restart, got pending=%t id=%d", pending, cmdID)
	}
	r.sessions[roomID].antAuto = &antAutoSession{}
	if cmd := antAutoHostCmd(t, h, hostPath, hostToken, "idle", 2, prevLastResult(2)); cmd != nil {
		t.Fatalf("no command expected on resync report, got %+v", cmd)
	}
	if pending, lastID, _ := view(); pending || lastID != 2 {
		t.Fatalf("wanted idle/lastResult 2 after mid-flight restart, got pending=%t last=%d", pending, lastID)
	}
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"kind": "daily1021"}, http.StatusOK)
	if pending, _, cmdID := view(); !pending || cmdID != 3 {
		t.Fatalf("wanted pending id 3 after resend, got pending=%t id=%d", pending, cmdID)
	}
	if cmd := antAutoHostCmd(t, h, hostPath, hostToken, "running", 2, nil); cmd == nil || cmd.ID != 3 {
		t.Fatalf("host should receive resent command id=3, got %+v", cmd)
	}
}
