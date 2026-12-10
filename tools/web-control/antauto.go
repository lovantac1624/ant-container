package main

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"log"
	"net/http"
	"strconv"
	"strings"
	"time"
)

// AntAuto (kênh "antauto") — điều khiển từ xa nút Auto (102,1) qua relay,
// song song kênh automate. Khác automate ở 2 điểm cố ý:
//   - Host báo state antauto độc lập và KHÔNG bị gate bởi inputEnabled /
//     viewer: standing session chạy headless, lệnh duy nhất đợt này là
//     chỉ-đọc (102,1).
//   - Lệnh chỉ có 1 kind "daily1021", không có field lua, không có
//     validForMs: relay gửi là host nhận (miễn chưa busy).
//
// Hợp đồng app↔relay (xem relay_app_spec.md §3, §6):
//   - Host POST /antauto/host mỗi vòng 850ms {state, ack, lastResult};
//     relay trả {command: {id, kind, timeoutMs} | null}.
//   - Relay giữ 1 lệnh pending/room, gửi lại cùng id mỗi poll cho tới khi
//     ack >= id; chỉ gửi lệnh mới sau khi thấy lastResult.id == id lệnh cũ.
//   - Lệnh xong được xác định bằng lastResult.id == N, KHÔNG phải ack >= N
//     (ack được set từ lúc host accept, trước khi chạy xong).
//
// Kind "lua" / "exec_rx" (GuestSocketTransport, §6.2 thiết kế):
//   - Viewer POST {kind:"lua", lua, timeoutMs} hoặc {kind:"exec_rx", lua,
//     rxDest, rxCmd, rxTimeoutMs, timeoutMs}; relay chở snippet Lua tùy ý
//     tới app (đã được user chốt mở kind này — ai giữ room code + claim
//     được slot sẽ chạy được Lua tùy ý trong game; giảm thiểu: auth không
//     đổi, log mọi lệnh, claim/drain giữ nguyên).
//   - Result generic: lastResult thêm data (chuỗi kết quả Lua), rx (JSON
//     gói RX hoặc null), ms; field summary giữ nguyên cho daily1021.
//   - Chunking (xem "Chunk protocol" ở dưới): result có JSON > 56KB thì
//     relay giữ payload đã chunk; client GET ?chunk=i lấy từng mảnh, ack
//     chunk cuối (?chunk=N-1&ack=1) thì relay xóa payload. Không cắt ngắn
//     dữ liệu: mảnh ghép lại phải bằng đúng JSON result đầy đủ.
const antAutoTimeout = 5 * time.Second

// antAutoCommandExpires là thời gian 1 lệnh pending được giữ chờ host poll
// (10s, thay cho 5s cũ dùng chung antAutoTimeout). Lý do tăng: host poll
// mỗi 850ms nên 5s chỉ chịu được ~5 vòng poll trễ; host kẹt > 5s giữa 2
// lệnh (GC, mạng chập chờn, app nền) thì lệnh viewer gửi mất lặng mà
// viewer chỉ phát hiện qua pending=false không có result rồi gửi lại id
// mới. 10s chịu được ~11 vòng trễ mà vẫn ngắn so với drain 30s và TTL
// session 15 phút; lệnh hết hạn vẫn bị xóa như cũ nên không có rủi ro
// giao lệnh cũ muộn (relay chỉ giao lệnh pending hiện tại).
const antAutoCommandExpires = 10 * time.Second

// Clamp cho command.timeoutMs, khớp GuestAutoProtocol
// (ANT_AUTO_TIMEOUT_MIN_MS / ANT_AUTO_TIMEOUT_MAX_MS): ngoài khoảng thì
// clamp, không báo lỗi.
const (
	antAutoTimeoutMinMs = 5000
	antAutoTimeoutMaxMs = 30000
	antAutoTimeoutDefMs = 30000
)

// antAutoMaxLuaBytes là độ dài tối đa của snippet lua trong 1 lệnh (60KB):
// body POST viewer bị decodeJSON giới hạn 64KB, chừa ~4KB cho các field
// còn lại. Snippet dài hơn -> 400, client phải chia nhỏ (không tự cắt).
const antAutoMaxLuaBytes = 60 * 1024

// antAutoChunkSize là kích thước tối đa 1 mảnh chunk (56KB): mảnh + vỏ
// JSON phải nằm dưới cap 64KB cả hai chiều (decodeJSON phía relay khi host
// POST mảnh, MAX_RESPONSE_BYTES phía app/client khi GET mảnh).
const antAutoChunkSize = 56 * 1024

// antAutoMaxChunks giới hạn tổng kích thước 1 result đã chunk ở
// 16 * 56KB ≈ 896KB (đủ cho read_rx_packet tối đa 256KB + biên); result
// lớn hơn thì host/app phải tóm tắt, relay từ chối mảnh vượt giới hạn.
const antAutoMaxChunks = 16

// Clamp cho exec_rx rxTimeoutMs (thời gian app chờ gói RX sau khi chạy
// lua): mặc định 8000ms như query_rx, khoảng 1000–30000ms.
const (
	antAutoRxTimeoutMinMs = 1000
	antAutoRxTimeoutMaxMs = 30000
	antAutoRxTimeoutDefMs = 8000
)

// antAutoSummary là summary có cấu trúc của 1 lần chạy (102,1), parse từ
// readback phía app. score/totalScore/castleLv là nil khi dòng tương ứng
// vắng trong readback; tasks đếm dòng TASK\t (0 nếu không có).
type antAutoSummary struct {
	Score      *int `json:"score"`
	TotalScore *int `json:"totalScore"`
	CastleLv   *int `json:"castleLv"`
	Tasks      int  `json:"tasks"`
}

// antAutoResult là kết quả 1 lệnh, host giữ trong lastResult cho tới khi
// lệnh tiếp theo thay thế. Khi ok=false thì summary là nil và error là mã
// lỗi máy (busy / not_hooked / game_idle / guest_unreachable /
// snippets_missing / send_failed / readback_failed / timeout /
// unknown_kind); không có stack trace hay message dài.
//
// Field data/rx/ms chỉ dùng cho kind lua/exec_rx (daily1021 không set):
// data là chuỗi kết quả Lua nguyên vẹn, rx là JSON gói RX đã bắt (null khi
// không có), ms là tổng thời gian chạy lệnh phía app. Chunks/Chunked do
// relay tự tính từ kích thước JSON của result (finalizeAntAutoChunks);
// host không set 2 field này (nếu gửi kèm thì relay tính lại).
type antAutoResult struct {
	ID       int             `json:"id"`
	OK       bool            `json:"ok"`
	Summary  *antAutoSummary `json:"summary"`
	Send     int64           `json:"send"`
	Readback int64           `json:"readback"`
	Total    int64           `json:"total"`
	RxFound  bool            `json:"rxFound"`
	RxCount  int             `json:"rxCount,omitempty"`
	RxMsAgo  int64           `json:"rxMsAgo,omitempty"`
	RxWaitMs int64           `json:"rxWaitMs"`
	Error    string          `json:"error,omitempty"`
	Data     string          `json:"data,omitempty"`
	Rx       json.RawMessage `json:"rx,omitempty"`
	Ms       int64           `json:"ms,omitempty"`
	Chunks   int             `json:"chunks,omitempty"`
	Chunked  bool            `json:"chunked,omitempty"`
}

// All fields are protected by relay.mu.
type antAutoSession struct {
	state      string
	reportedAt time.Time
	nextID     int
	command    *antAutoCommand
	// lastResult là kết quả lệnh gần nhất đã xong (kể cả lỗi). Relay chỉ
	// giữ bản mới nhất; viewer đọc qua GET /antauto.
	lastResult *antAutoResult
	// chunkPayload là JSON đầy đủ của lastResult khi nó đã chunk
	// (Chunks > 0); client lấy từng mảnh qua GET ?chunk=i. Rỗng khi
	// result không chunk, hoặc sau khi client ack chunk cuối (xem
	// antAutoChunk). Header lastResult được giữ lại để gate lệnh sau
	// (lastResult.id == nextID) vẫn chạy.
	chunkPayload string
	// chunkID/chunkTotal/chunks gom các mảnh resultChunk host gửi cho lệnh
	// chunkID; đủ mảnh thì ghép thành lastResult (assembleAntAutoChunks).
	chunkID    int
	chunkTotal int
	chunks     map[int]string
}

type antAutoCommand struct {
	ID        int    `json:"id"`
	Kind      string `json:"kind"`
	TimeoutMs int    `json:"timeoutMs"`
	// Lua là snippet Lua hoàn chỉnh (kind lua/exec_rx). RxDest/RxCmd là
	// gói RX cần chờ sau khi chạy lua (chỉ exec_rx); RxTimeoutMs là thời
	// gian chờ RX tối đa (ms, đã clamp).
	Lua         string `json:"lua,omitempty"`
	RxDest      int    `json:"rxDest,omitempty"`
	RxCmd       int    `json:"rxCmd,omitempty"`
	RxTimeoutMs int    `json:"rxTimeoutMs,omitempty"`
	expires     time.Time
}

// antAutoResultChunk là 1 mảnh của JSON result đầy đủ (marshal của
// antAutoResult, cùng schema với lastResult): host cắt chuỗi JSON đó thành
// mảnh <= antAutoChunkSize rồi gửi từng mảnh qua host report; relay ghép
// đủ mảnh, decode lại và đặt làm lastResult. Nhờ chunk ở mức JSON result
// mà cả data lớn lẫn rx lớn đều chở được bằng cùng 1 luồng mảnh.
type antAutoResultChunk struct {
	ID    int    `json:"id"`
	Index int    `json:"index"`
	Total int    `json:"total"`
	Data  string `json:"data"`
}

// antAutoRequested là body viewer POST /antauto. Chỉ các field này được
// chấp nhận (decodeJSON DisallowUnknownFields).
type antAutoRequested struct {
	Kind        string `json:"kind"`
	TimeoutMs   int    `json:"timeoutMs"`
	Lua         string `json:"lua"`
	RxDest      int    `json:"rxDest"`
	RxCmd       int    `json:"rxCmd"`
	RxTimeoutMs int    `json:"rxTimeoutMs"`
}

func (x *antAutoSession) expireCommand(now time.Time) {
	if x.command != nil && !now.Before(x.command.expires) {
		x.command = nil
	}
}

func validAntAutoState(state string) bool {
	switch state {
	case "idle", "running", "unavailable":
		return true
	}
	return false
}

// clampAntAutoTimeoutMs: timeoutMs <= 0 (vắng) -> mặc định 30000; ngoài
// [5000, 30000] -> clamp về biên. Không báo lỗi.
func clampAntAutoTimeoutMs(timeoutMs int) int {
	if timeoutMs <= 0 {
		return antAutoTimeoutDefMs
	}
	if timeoutMs < antAutoTimeoutMinMs {
		return antAutoTimeoutMinMs
	}
	if timeoutMs > antAutoTimeoutMaxMs {
		return antAutoTimeoutMaxMs
	}
	return timeoutMs
}

// clampAntAutoRxTimeoutMs: rxTimeoutMs <= 0 (vắng) -> mặc định 8000; ngoài
// [1000, 30000] -> clamp về biên. Không báo lỗi.
func clampAntAutoRxTimeoutMs(timeoutMs int) int {
	if timeoutMs <= 0 {
		return antAutoRxTimeoutDefMs
	}
	if timeoutMs < antAutoRxTimeoutMinMs {
		return antAutoRxTimeoutMinMs
	}
	if timeoutMs > antAutoRxTimeoutMaxMs {
		return antAutoRxTimeoutMaxMs
	}
	return timeoutMs
}

// validateAntAutoRequested kiểm tra kind + field của viewer POST; trả về
// thông báo lỗi tĩnh (không echo snippet) khi sai, "" khi hợp lệ.
// daily1021 bỏ qua mọi field lua/rx nếu client lỡ gửi kèm; lua bỏ qua
// field rx. Kind lạ -> 400 như cũ.
func validateAntAutoRequested(req *antAutoRequested) string {
	switch req.Kind {
	case "daily1021":
		req.Lua, req.RxDest, req.RxCmd, req.RxTimeoutMs = "", 0, 0, 0
	case "lua":
		if req.Lua == "" || len(req.Lua) > antAutoMaxLuaBytes {
			return "invalid antauto lua"
		}
		req.RxDest, req.RxCmd, req.RxTimeoutMs = 0, 0, 0
	case "exec_rx":
		if req.Lua == "" || len(req.Lua) > antAutoMaxLuaBytes {
			return "invalid antauto lua"
		}
		if req.RxDest <= 0 || req.RxCmd <= 0 {
			return "invalid antauto rx target"
		}
		req.RxTimeoutMs = clampAntAutoRxTimeoutMs(req.RxTimeoutMs)
	default:
		return "unknown antauto kind"
	}
	return ""
}

// antAutoChunkCount trả về số mảnh cần để chở n byte JSON (0 khi vừa trong
// 1 response thường, không cần chunk).
func antAutoChunkCount(n int) int {
	if n <= antAutoChunkSize {
		return 0
	}
	return (n + antAutoChunkSize - 1) / antAutoChunkSize
}

// finalizeAntAutoChunks tính lại Chunks/Chunked cho r từ kích thước JSON
// của chính r (lặp tới khi ổn định, vì set field làm thay đổi kích thước
// marshal) và trả về payload JSON đó để phục vụ GET ?chunk=i.
func finalizeAntAutoChunks(r *antAutoResult) string {
	if r == nil {
		return ""
	}
	for i := 0; i < 3; i++ {
		b, err := json.Marshal(r)
		if err != nil {
			return ""
		}
		n := antAutoChunkCount(len(b))
		if n == r.Chunks && (n > 0) == r.Chunked {
			return string(b)
		}
		r.Chunks, r.Chunked = n, n > 0
	}
	b, err := json.Marshal(r)
	if err != nil {
		return ""
	}
	return string(b)
}

// storeAntAutoResult đặt lastResult mới (đã chuẩn hóa chunk) và dọn state
// chunk đang gom dở của lệnh cũ. Chỉ giữ chunkPayload khi result đã chunk.
func (x *antAutoSession) storeAntAutoResult(r *antAutoResult) {
	x.lastResult = r
	x.chunkPayload = ""
	if r != nil {
		if p := finalizeAntAutoChunks(r); r.Chunks > 0 {
			x.chunkPayload = p
		}
	}
	x.chunkID, x.chunkTotal, x.chunks = 0, 0, nil
}

// assembleAntAutoChunks ghép các mảnh đã đủ thành lastResult. Chỉ gọi khi
// đang giữ relay.mu và len(x.chunks) == x.chunkTotal. Mảnh ghép lại phải
// decode được thành antAutoResult đúng id lệnh; nếu không thì lưu kết quả
// lỗi chunk_assemble_failed để viewer thấy lỗi thay vì chờ treo.
func (x *antAutoSession) assembleAntAutoChunks() {
	payload := make([]byte, 0, x.chunkTotal*antAutoChunkSize)
	for i := 0; i < x.chunkTotal; i++ {
		payload = append(payload, x.chunks[i]...)
	}
	res := &antAutoResult{ID: x.chunkID, OK: false, Error: "chunk_assemble_failed"}
	var decoded antAutoResult
	if err := json.Unmarshal(payload, &decoded); err == nil && decoded.ID == x.chunkID && decoded.ID > 0 {
		res = &decoded
	}
	x.storeAntAutoResult(res)
}

// antAutoChunk trả về mảnh idx của result đã chunk. Phải gọi khi đang giữ
// relay.mu. Trả về (idx, data, total, acked, status, errMsg): status != 200
// thì errMsg là thông báo lỗi tĩnh. ack=true ở mảnh cuối thì xóa payload
// sau khi lấy (client phải lấy đủ mọi mảnh trước khi ack).
func (x *antAutoSession) antAutoChunk(raw string, ack bool) (int, string, int, bool, int, string) {
	idx, err := strconv.Atoi(raw)
	if err != nil || idx < 0 {
		return 0, "", 0, false, http.StatusBadRequest, "invalid chunk index"
	}
	last := x.lastResult
	if last == nil || last.Chunks == 0 {
		return 0, "", 0, false, http.StatusNotFound, "result not chunked"
	}
	if x.chunkPayload == "" {
		return 0, "", 0, false, http.StatusGone, "chunks already acked"
	}
	if idx >= last.Chunks {
		return 0, "", 0, false, http.StatusBadRequest, "chunk index out of range"
	}
	start := idx * antAutoChunkSize
	end := start + antAutoChunkSize
	if end > len(x.chunkPayload) {
		end = len(x.chunkPayload)
	}
	data := x.chunkPayload[start:end]
	acked := false
	if ack && idx == last.Chunks-1 {
		// Chunk cuối đã ack: xóa payload, giữ lại header lastResult để
		// gate lệnh sau (lastResult.id == nextID) vẫn chạy.
		x.chunkPayload = ""
		acked = true
	}
	return idx, data, last.Chunks, acked, http.StatusOK, ""
}

// antAutoLuaHead là 500 ký tự đầu của snippet (theo rune, xuống dòng gộp
// thành khoảng trắng để log luôn 1 dòng).
func antAutoLuaHead(lua string, n int) string {
	r := []rune(lua)
	if len(r) > n {
		r = r[:n]
	}
	return strings.NewReplacer("\r", " ", "\n", " ").Replace(string(r))
}

// logAntAutoCommand ghi 1 dòng log cho mỗi lệnh antauto được nhận: thời
// gian (tiền tố của log chuẩn, ra journal qua stderr), room, host, kind,
// hash + độ dài Lua, 500 ký tự đầu. KHÔNG log room code/token/secret —
// room ở đây là session id trên URL, host là nhãn máy, không phải
// credential. daily1021 không có lua nên chỉ log kind.
func logAntAutoCommand(roomID, hostID string, cmd *antAutoCommand) {
	line := "antauto command room=" + roomID + " host=" + hostID + " kind=" + cmd.Kind
	if cmd.Kind == "lua" || cmd.Kind == "exec_rx" {
		sum := sha256.Sum256([]byte(cmd.Lua))
		line += " lua_len=" + strconv.Itoa(len(cmd.Lua)) +
			" lua_sha256=" + hex.EncodeToString(sum[:]) +
			" lua_head=" + antAutoLuaHead(cmd.Lua, 500)
	}
	if cmd.Kind == "exec_rx" {
		line += " rx_dest=" + strconv.Itoa(cmd.RxDest) +
			" rx_cmd=" + strconv.Itoa(cmd.RxCmd) +
			" rx_timeout_ms=" + strconv.Itoa(cmd.RxTimeoutMs)
	}
	log.Print(line)
}

// writeJSONNoEscape như writeJSON nhưng không escape HTML (<, >, &) — dùng
// cho GET ?chunk=i để mảnh 56KB không phình quá cap 64KB vì escape.
func writeJSONNoEscape(w http.ResponseWriter, status int, value any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	enc := json.NewEncoder(w)
	enc.SetEscapeHTML(false)
	_ = enc.Encode(value)
}

// viewerAntAuto phục vụ viewer (controller đã claim slot): GET xem state +
// lastResult, POST gửi 1 lệnh daily1021/lua/exec_rx, GET ?chunk=i lấy 1
// mảnh của result đã chunk. Không kiểm tra inputEnabled — kênh này chạy
// headless. Lệnh mới chỉ được nhận khi không còn lệnh pending, host không
// ở state "running", và kết quả lệnh trước đã về (lastResult.id ==
// nextID); ngược lại 409 để caller chờ, không xếp chồng.
//
// Chunk protocol (client ↔ relay), tóm tắt:
//   - Result có JSON > 56KB thì relay giữ payload đã chunk; GET thường trả
//     lastResult với data/rx rỗng + chunks=N + chunked=true (không trả
//     nguyên payload lớn trong 1 response).
//   - Client GET ?chunk=0..N-1 theo thứ tự bất kỳ (mảnh nào cũng lấy lại
//     được nhiều lần); ghép các mảnh data lại theo đúng thứ tự sẽ được
//     JSON result đầy đủ, decode như lastResult thường.
//   - GET ?chunk=N-1&ack=1 trả mảnh cuối và xóa payload (410 Gone cho mọi
//     ?chunk= sau đó). Client phải lấy đủ mọi mảnh trước khi ack.
//   - Lệnh mới (POST) xóa payload chunk của kết quả cũ, nên client phải
//     lấy đủ chunk trước khi gửi lệnh tiếp theo. Payload cũng bị thay thế
//     khi có lastResult mới; không có TTL riêng (session TTL 15 phút vẫn
//     áp dụng cho cả room).
func (r *relay) viewerAntAuto(w http.ResponseWriter, q *http.Request) {
	var requested antAutoRequested
	if q.Method == http.MethodPost {
		if !decodeJSON(w, q, &requested) {
			return
		}
		if msg := validateAntAutoRequested(&requested); msg != "" {
			http.Error(w, msg, http.StatusBadRequest)
			return
		}
	}

	r.mu.Lock()
	s := r.find(q.PathValue("id"))
	if s == nil || s.antAuto == nil || !tokenMatches(s.controller, q) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	x := s.antAuto
	now := time.Now()
	x.expireCommand(now)
	state := x.state
	if now.Sub(x.reportedAt) >= antAutoTimeout {
		state = "unavailable"
	}
	if q.Method == http.MethodGet && q.URL.Query().Has("chunk") {
		idx, data, total, acked, status, errMsg := x.antAutoChunk(
			q.URL.Query().Get("chunk"), q.URL.Query().Get("ack") == "1")
		lastID := 0
		if x.lastResult != nil {
			lastID = x.lastResult.ID
		}
		r.mu.Unlock()
		if status != http.StatusOK {
			http.Error(w, errMsg, status)
			return
		}
		writeJSONNoEscape(w, http.StatusOK, map[string]any{
			"id": lastID, "chunk": idx, "chunks": total, "data": data, "acked": acked})
		return
	}
	var logged *antAutoCommand
	var roomID, hostID string
	if requested.Kind != "" {
		if state == "unavailable" || x.command != nil || state == "running" {
			r.mu.Unlock()
			http.Error(w, "antauto command unavailable", http.StatusConflict)
			return
		}
		if x.nextID > 0 && (x.lastResult == nil || x.lastResult.ID != x.nextID) {
			// Lệnh trước đã gửi nhưng kết quả chưa về (host đã ack mà
			// chưa chạy xong, hoặc report còn trên đường): chờ đã, gửi
			// lệnh mới lúc này chỉ tạo ra busy phía host.
			r.mu.Unlock()
			http.Error(w, "antauto previous result not ready", http.StatusConflict)
			return
		}
		x.nextID++
		x.command = &antAutoCommand{ID: x.nextID, Kind: requested.Kind,
			TimeoutMs: clampAntAutoTimeoutMs(requested.TimeoutMs),
			Lua:       requested.Lua, RxDest: requested.RxDest, RxCmd: requested.RxCmd,
			RxTimeoutMs: requested.RxTimeoutMs, expires: now.Add(antAutoCommandExpires)}
		// Lệnh mới hủy state chunk của lệnh cũ (mảnh gom dở + payload):
		// client phải lấy đủ chunk trước khi gửi lệnh tiếp theo.
		x.chunkID, x.chunkTotal, x.chunks, x.chunkPayload = 0, 0, nil, ""
		c := *x.command
		logged, roomID, hostID = &c, q.PathValue("id"), s.hostID
	}
	// Result đã chunk thì GET thường chỉ trả header (data/rx rỗng):
	// payload lớn lấy qua ?chunk=i.
	lastView := x.lastResult
	if lastView != nil && lastView.Chunks > 0 {
		cp := *lastView
		cp.Data = ""
		cp.Rx = nil
		lastView = &cp
	}
	reply := map[string]any{"state": state, "pending": x.command != nil, "lastResult": lastView}
	if x.command != nil {
		reply["id"] = x.command.ID
	}
	r.mu.Unlock()
	if logged != nil {
		logAntAutoCommand(roomID, hostID, logged)
	}
	writeJSON(w, http.StatusOK, reply)
}

// hostAntAuto nhận report 850ms của host ({state, ack, lastResult} hoặc
// {state, ack, resultChunk}) và trả lệnh pending (nếu có). Chỉ kiểm tra
// hostToken — KHÔNG kiểm tra inputEnabled/viewer: kênh này chạy headless
// trên standing session.
//
// resultChunk (xem antAutoResultChunk): host cắt JSON result đầy đủ thành
// mảnh <= 56KB, gửi từng mảnh (thứ tự bất kỳ, gửi lại 1 mảnh cũng được);
// đủ mảnh thì relay ghép + decode thành lastResult. 1 report chỉ mang
// lastResult HOẶC resultChunk, không mang cả hai. Mảnh cho lệnh đã có
// lastResult (host gửi lại sau khi relay ghép xong) được bỏ qua —
// idempotent. Mảnh cho id khác lệnh đang chờ (nextID) -> 400.
func (r *relay) hostAntAuto(w http.ResponseWriter, q *http.Request) {
	var report struct {
		State       string              `json:"state"`
		Ack         int                 `json:"ack"`
		LastResult  *antAutoResult      `json:"lastResult"`
		ResultChunk *antAutoResultChunk `json:"resultChunk"`
	}
	if !decodeJSON(w, q, &report) {
		return
	}
	if !validAntAutoState(report.State) || report.Ack < 0 ||
		(report.LastResult != nil && report.LastResult.ID <= 0) ||
		(report.LastResult != nil && report.ResultChunk != nil) ||
		(report.LastResult != nil && len(report.LastResult.Data) > antAutoMaxLuaBytes) {
		http.Error(w, "invalid antauto state", http.StatusBadRequest)
		return
	}
	if c := report.ResultChunk; c != nil {
		if c.ID <= 0 || c.Total < 2 || c.Total > antAutoMaxChunks ||
			c.Index < 0 || c.Index >= c.Total ||
			len(c.Data) == 0 || len(c.Data) > antAutoChunkSize {
			http.Error(w, "invalid antauto result chunk", http.StatusBadRequest)
			return
		}
	}
	r.mu.Lock()
	s := r.find(q.PathValue("id"))
	if s == nil || s.antAuto == nil || !tokenMatches(s.host, q) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	x := s.antAuto
	now := time.Now()
	x.expireCommand(now)
	x.state, x.reportedAt = report.State, now
	if report.LastResult != nil {
		// Host chỉ set lastResult khi có lệnh xong; null nghĩa là chưa có
		// gì mới — giữ nguyên bản relay đã có, không ghi đè bằng nil.
		x.storeAntAutoResult(report.LastResult)
		// Đồng bộ nextID sau restart relay (bug tiền §7, gặp live
		// 2026-12-09): GuestAutoRelay trên app sống qua nhiều attempt /
		// room (ack và lastResult không mất khi relay restart), còn
		// relay quên hết (nextID về 0). Host báo lastResult.id=N (vd
		// 19, từ các lệnh trước restart) nhưng relay mới tới id=1:
		// lệnh mới bị ack cũ xóa ngay (ack>=id) rồi gate POST kẹt vĩnh
		// viễn ở "previous result not ready" (nextID=1, lastResult=19).
		// Chỉ fast-forward khi không có lệnh đang chạy — lệnh đang chạy
		// giữ nguyên id, không nhảy qua nó. Lệnh nào đã gửi trong cửa
		// sổ trước report đầu tiên của host thì chết 1 lần (transport
		// phát hiện pending mất rồi gửi lại id mới, trên nextID mới) —
		// chấp nhận được, không double-run vì lệnh đó chưa tới host.
		if x.command == nil && report.LastResult.ID > x.nextID {
			x.nextID = report.LastResult.ID
		}
	} else if c := report.ResultChunk; c != nil {
		if x.lastResult != nil && x.lastResult.ID == c.ID {
			// Đã ghép đủ trước đó (host gửi lại): bỏ qua, idempotent.
		} else if c.ID != x.nextID {
			r.mu.Unlock()
			http.Error(w, "invalid antauto result chunk", http.StatusBadRequest)
			return
		} else {
			if x.chunks == nil || x.chunkID != c.ID || x.chunkTotal != c.Total {
				// Mảnh đầu của 1 bộ mới (hoặc total đổi giữa chừng):
				// bắt đầu gom lại từ đầu.
				x.chunkID, x.chunkTotal = c.ID, c.Total
				x.chunks = make(map[int]string)
			}
			x.chunks[c.Index] = c.Data
			if len(x.chunks) == c.Total {
				x.assembleAntAutoChunks()
			}
		}
	}
	if x.command != nil && report.Ack >= x.command.ID {
		x.command = nil
	}
	var command any
	if pending := x.command; pending != nil {
		m := map[string]any{"id": pending.ID, "kind": pending.Kind,
			"timeoutMs": pending.TimeoutMs}
		if pending.Lua != "" {
			m["lua"] = pending.Lua
		}
		if pending.Kind == "exec_rx" {
			m["rxDest"] = pending.RxDest
			m["rxCmd"] = pending.RxCmd
			m["rxTimeoutMs"] = pending.RxTimeoutMs
		}
		command = m
	}
	r.mu.Unlock()
	writeJSON(w, http.StatusOK, map[string]any{"command": command})
}
