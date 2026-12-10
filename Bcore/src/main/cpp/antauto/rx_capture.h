#pragma once
// RX capture o tang socket cho Ant Container (native) — port C++ cua
// lua_agent.js (_feedSocket / _extractPackets, ant8085_controller), la ban
// mau Frida da chay duoc tren VMOS.
//
//   Khung goi 8085 (da kiem chung, khong doan lai):
//     magic 91 20 13 14; pktLen = BE32(buf,4) + 8; khung hop le 29..2MB;
//     dest = BE32(buf,16), cmd = BE32(buf,20); JSON bat dau tu byte '{'
//     dau tien tu offset 24 tro di (header RX dai hon TX, JSON bat dau
//     ~offset 47 — KHONG dung payLen o 25-28 cho RX).
//   TCP la stream: 1 lan recv co the chua nua goi, 1 goi, hoac nhieu goi;
//   ghep theo fd, giu toi da 3 byte cuoi khi magic bi cat doi, bo du lieu
//   rac toi magic ke tiep, cap buffer 4MB (cat ve 1MB cuoi khi vuot).
//
// Khac biet co chu y so voi ban Frida (deu co chu thich tai cho):
//   1. JSON parse: Frida dung JSON.parse tung ung vien '{'. O day khong co
//      JSON parser san trong native nen dung quet can bang ngoac (ton trong
//      chuoi "..." + escape \\) + yeu cau phan du sau '}' dong chi co
//      whitespace/NUL — tuong duong ngu nghia JSON.parse doi voi frame
//      chuan (JSON la field cuoi frame, khong co du lieu rac sau no).
//   2. Cap copy: Frida cat moi lan doc o 256KB (gioi han readByteArray).
//      O day con tro tho co san nen feed HET so byte cua lan doc (read chi
//      quet 64KB dau de tim magic, giong Frida); buffer moi fd van cap 4MB.
//   3. Quet phan du khi n > cap: Frida dung Memory.scan; o day quet thang
//      tren con tro tho, khong copy.
//   4. Khong hook close(): fd tai su dung co the khien fd cu van mang co
//      is8085 — giong he Frida; _extractPackets tu resync ve magic ke tiep
//      nen chi ton buffer, khong hong du lieu goi sau.
//   5. Thread-safety: moi trang thai deu sau 1 mutex (g_rxMu); cac bo dem
//      thong ke la atomic de doc tu status khong can khoa. feed() khong bao
//      gio nem exception ra ngoai (duoc goi tu hot path socket).
//
// File nay PURE C++ std (khong phu thuoc Android / ShadowHook / JNI) de
// test duoc tren host bang g++ thuong; phan hook (replacement + install)
// nam o antauto.cpp.
#include <atomic>
#include <chrono>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <unordered_map>
#include <utility>
#include <vector>

namespace antauto {
namespace rx {

inline long long nowMs() {
    return static_cast<long long>(
        std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now().time_since_epoch())
            .count());
}

class RxCapture {
public:
    // Loai cuoc goi doc — de dem rieng tung ham trong sockStats.
    enum class CallKind { kRecv, kRecvfrom, kRead, kRecvmsg };

    // --- Hang so khung goi (xem header comment) ---
    static constexpr size_t kMinFrame = 29;
    static constexpr size_t kMaxFrame = 2u * 1024u * 1024u;  // 2MB
    static constexpr size_t kMaxBuf = 4u * 1024u * 1024u;    // cap buffer / fd
    static constexpr size_t kKeepTail = 1u * 1024u * 1024u;  // cat ve 1MB cuoi
    static constexpr size_t kMaxStoredJson = 256u * 1024u;   // cap 256KB / goi
    static constexpr size_t kReadScanLen = 65536;  // read: chi quet 64KB dau

    void countCall(CallKind kind) noexcept {
        switch (kind) {
            case CallKind::kRecv:
                stats_.recv.fetch_add(1, std::memory_order_relaxed);
                break;
            case CallKind::kRecvfrom:
                stats_.recvfrom.fetch_add(1, std::memory_order_relaxed);
                break;
            case CallKind::kRead:
                stats_.read.fetch_add(1, std::memory_order_relaxed);
                break;
            case CallKind::kRecvmsg:
                stats_.recvmsg.fetch_add(1, std::memory_order_relaxed);
                break;
        }
    }

    // Dua du lieu vua doc duoc vao bo ghep theo fd. fullScan=true
    // (recv/recvfrom/recvmsg: chi socket): quet toan bo buf; false (read:
    // lan ca file): chi quet 64KB dau. Khong bao gio nem.
    void feed(int fd, const uint8_t* data, size_t len, bool fullScan) noexcept {
        if (fd < 0 || data == nullptr || len == 0) return;
        try {
            std::lock_guard<std::mutex> lk(mu_);
            feedLocked(fd, data, len, fullScan);
        } catch (...) {
            // Hot path socket: khong bao gio de exception thoat ra ngoai.
        }
    }

    // Op "rx" — tra JSON {"ok":true,"found":<bool>,"count":<int>,
    // "msAgo":<long>,"hasJson":<bool>} (hop dong voi GuestAutoProtocol).
    std::string queryJson(int dest, int cmd) {
        long long count = 0;
        long long msAgo = -1;
        bool found = false;
        bool hasJson = false;
        lookup(dest, cmd, &count, &msAgo, &hasJson, &found);
        std::string j = "{\"ok\":true,\"found\":";
        j += found ? "true" : "false";
        j += ",\"count\":" + std::to_string(count);
        j += ",\"msAgo\":" + std::to_string(msAgo);
        j += ",\"hasJson\":";
        j += hasJson ? "true" : "false";
        j += "}";
        return j;
    }

    // Op "rxpacket" (them cho kind `exec_rx`, 2026-12-09): tra JSON goi
    // (dest,cmd) da luu gan nhat, chuoi rong neu chua thay goi nao. Chi
    // doc, khong xoa — tinh "moi" cua goi do phia app xac dinh bang
    // baseline counter (countFor truoc send), khong can delete o day.
    // Chuoi tra ve cap 256KB (kMaxStoredJson, xem storePacket).
    std::string packetJson(int dest, int cmd) {
        std::lock_guard<std::mutex> lk(mu_);
        const std::string key =
            std::to_string(dest) + ":" + std::to_string(cmd);
        auto it = pkts_.find(key);
        if (it == pkts_.end()) return std::string();
        return it->second;
    }

    long long countFor(int dest, int cmd) {
        long long count = 0;
        long long msAgo = -1;
        bool found = false;
        bool hasJson = false;
        lookup(dest, cmd, &count, &msAgo, &hasJson, &found);
        return count;
    }

    // ms tu goi cuoi toi nay (-1 neu chua thay).
    long long msAgoFor(int dest, int cmd) {
        long long count = 0;
        long long msAgo = -1;
        bool found = false;
        bool hasJson = false;
        lookup(dest, cmd, &count, &msAgo, &hasJson, &found);
        return msAgo;
    }

    // {"recv":N,"recvfrom":N,"read":N,"recvmsg":N,"magicHits":N,"pkts":N,
    //  "exInvalid":N,"exShort":N} — doc truc tiep tu atomic, khong can khoa.
    std::string statsJson() const {
        std::string j = "{\"recv\":";
        j += std::to_string(stats_.recv.load(std::memory_order_relaxed));
        j += ",\"recvfrom\":";
        j += std::to_string(stats_.recvfrom.load(std::memory_order_relaxed));
        j += ",\"read\":";
        j += std::to_string(stats_.read.load(std::memory_order_relaxed));
        j += ",\"recvmsg\":";
        j += std::to_string(stats_.recvmsg.load(std::memory_order_relaxed));
        j += ",\"magicHits\":";
        j += std::to_string(stats_.magicHits.load(std::memory_order_relaxed));
        j += ",\"pkts\":";
        j += std::to_string(stats_.pkts.load(std::memory_order_relaxed));
        j += ",\"exInvalid\":";
        j += std::to_string(stats_.exInvalid.load(std::memory_order_relaxed));
        j += ",\"exShort\":";
        j += std::to_string(stats_.exShort.load(std::memory_order_relaxed));
        j += "}";
        return j;
    }

private:
    struct SockStats {
        std::atomic<long long> recv{0};
        std::atomic<long long> recvfrom{0};
        std::atomic<long long> read{0};
        std::atomic<long long> recvmsg{0};
        std::atomic<long long> magicHits{0};
        std::atomic<long long> pkts{0};
        std::atomic<long long> exInvalid{0};
        std::atomic<long long> exShort{0};
    };

    struct FdState {
        bool is8085 = false;
        std::vector<uint8_t> buf;
        uint8_t tail[3] = {0, 0, 0};
        size_t tailLen = 0;  // so byte co nghia trong tail (0..3)
    };

    static constexpr uint8_t kMagic0 = 0x91;
    static constexpr uint8_t kMagic1 = 0x20;
    static constexpr uint8_t kMagic2 = 0x13;
    static constexpr uint8_t kMagic3 = 0x14;
    static constexpr size_t kNpos = static_cast<size_t>(-1);

    static uint32_t be32(const uint8_t* p, size_t off) {
        return (static_cast<uint32_t>(p[off]) << 24) |
               (static_cast<uint32_t>(p[off + 1]) << 16) |
               (static_cast<uint32_t>(p[off + 2]) << 8) |
               static_cast<uint32_t>(p[off + 3]);
    }

    // Tim magic trong [p+from, p+len); tra con tro toi vi tri tim thay hoac
    // nullptr. Quet tuyen tinh don gian — 4 byte pattern, re hon memmem
    // cho buffer nho va khong phu thuoc GNU extension.
    static const uint8_t* findMagic(const uint8_t* p, size_t len,
                                    size_t from) {
        if (p == nullptr || len < 4 || from + 4 > len) return nullptr;
        for (size_t i = from; i + 4 <= len; ++i) {
            if (p[i] == kMagic0 && p[i + 1] == kMagic1 &&
                p[i + 2] == kMagic2 && p[i + 3] == kMagic3) {
                return p + i;
            }
        }
        return nullptr;
    }

    // Thu trich JSON tu 1 frame day du (frameLen = pktLen). Duyet tung byte
    // '{' tu offset 24; voi moi ung vien, quet can bang ngoac co ton trong
    // chuoi "..." + escape \\; neu ngoac dong o p va phan du sau p chi co
    // whitespace/NUL thi nhan (JSON la field cuoi frame). Tra false neu
    // khong ung vien nao dat — caller se bo 4 byte va resync (nhu Frida).
    static bool tryExtractJson(const uint8_t* f, size_t frameLen,
                               std::string* out) {
        for (size_t js = 24; js < frameLen; ++js) {
            if (f[js] != '{') continue;
            int depth = 0;
            bool inStr = false;
            bool esc = false;
            size_t p = js;
            bool closed = false;
            for (; p < frameLen; ++p) {
                const uint8_t c = f[p];
                if (inStr) {
                    if (esc) {
                        esc = false;
                    } else if (c == '\\') {
                        esc = true;
                    } else if (c == '"') {
                        inStr = false;
                    }
                    continue;
                }
                if (c == '"') {
                    inStr = true;
                } else if (c == '{') {
                    ++depth;
                } else if (c == '}') {
                    --depth;
                    if (depth == 0) {
                        closed = true;
                        break;
                    }
                }
            }
            if (!closed) continue;  // ngoac khong dong trong frame — thu '{' sau
            bool tailOk = true;
            for (size_t q = p + 1; q < frameLen; ++q) {
                const uint8_t c = f[q];
                if (c != ' ' && c != '\t' && c != '\r' && c != '\n' &&
                    c != '\0') {
                    tailOk = false;
                    break;
                }
            }
            if (!tailOk) continue;
            out->assign(reinterpret_cast<const char*>(f + js), p + 1 - js);
            return true;
        }
        return false;
    }

    static void appendCapped(std::vector<uint8_t>& buf, const uint8_t* data,
                             size_t len) {
        buf.insert(buf.end(), data, data + len);
        if (buf.size() > kMaxBuf) {
            buf.erase(buf.begin(),
                      buf.begin() +
                          static_cast<std::ptrdiff_t>(buf.size() - kKeepTail));
        }
    }

    // Tach goi khoi buf cua fd da biet la 8085. Tra so goi tach duoc.
    // Goi khi dang giu mu_. Y nhu _extractPackets cua lua_agent.js.
    int extractPackets(FdState& st) {
        int got = 0;
        for (;;) {
            if (st.buf.size() < kMinFrame) break;
            if (findMagic(st.buf.data(), st.buf.size(), 0) !=
                st.buf.data()) {
                // Leech dau stream (vd attach giua chung): bo den magic ke
                // tiep, giu lai toi da 3 byte cuoi (magic co the bi cat doi).
                const uint8_t* m =
                    findMagic(st.buf.data(), st.buf.size(), 1);
                if (m == nullptr) {
                    const size_t keep =
                        st.buf.size() > 3 ? 3 : st.buf.size();
                    std::vector<uint8_t> tail(st.buf.end() -
                                                  static_cast<std::ptrdiff_t>(keep),
                                              st.buf.end());
                    st.buf.swap(tail);
                    break;
                }
                st.buf.erase(st.buf.begin(),
                             st.buf.begin() +
                                 static_cast<std::ptrdiff_t>(m - st.buf.data()));
            }
            const uint32_t pktLen = be32(st.buf.data(), 4) + 8;
            if (pktLen < kMinFrame || pktLen > kMaxFrame) {
                stats_.exInvalid.fetch_add(1, std::memory_order_relaxed);
                st.buf.erase(st.buf.begin(), st.buf.begin() + 4);
                continue;
            }
            if (st.buf.size() < pktLen) {
                stats_.exShort.fetch_add(1, std::memory_order_relaxed);
                break;  // doi them du lieu
            }
            const uint32_t dest = be32(st.buf.data(), 16);
            const uint32_t cmd = be32(st.buf.data(), 20);
            std::string json;
            if (!tryExtractJson(st.buf.data(), pktLen, &json)) {
                stats_.exInvalid.fetch_add(1, std::memory_order_relaxed);
                st.buf.erase(st.buf.begin(), st.buf.begin() + 4);
                continue;
            }
            storePacket(dest, cmd, json);
            stats_.pkts.fetch_add(1, std::memory_order_relaxed);
            ++got;
            st.buf.erase(st.buf.begin(),
                         st.buf.begin() + static_cast<std::ptrdiff_t>(pktLen));
        }
        return got;
    }

    void storePacket(uint32_t dest, uint32_t cmd, const std::string& json) {
        const std::string key =
            std::to_string(dest) + ":" + std::to_string(cmd);
        std::string kept = json;
        if (kept.size() > kMaxStoredJson) kept.resize(kMaxStoredJson);
        pkts_[key] = std::move(kept);
        lastMs_[key] = nowMs();
        ++counts_[key];
    }

    // Dua du lieu vao bo ghep (da giu mu_). Y nhu _feedSocket.
    void feedLocked(int fd, const uint8_t* data, size_t len, bool fullScan) {
        FdState& st = fd_[fd];  // tao moi neu fd chua thay
        if (st.is8085) {
            appendCapped(st.buf, data, len);
            extractPackets(st);
            return;
        }
        const size_t scanLen = fullScan ? len : std::min(len, kReadScanLen);
        size_t foundAt = kNpos;
        bool foundInTail = false;
        size_t tailSkip = 0;  // so byte dau cua tail bo qua (magic bat dau trong tail)
        const uint8_t* m = findMagic(data, scanLen, 0);
        if (m != nullptr) {
            foundAt = static_cast<size_t>(m - data);
        } else if (st.tailLen > 0) {
            // Magic co the bi cat doi qua 2 lan doc: quet (tail + 3 byte
            // dau cua data) — chi 3 byte dau moi noi duoc magic cat doi.
            uint8_t joint[6];
            size_t jn = st.tailLen;
            std::memcpy(joint, st.tail, st.tailLen);
            const size_t take = std::min<size_t>(3, scanLen);
            std::memcpy(joint + jn, data, take);
            jn += take;
            const uint8_t* mj = findMagic(joint, jn, 0);
            if (mj != nullptr) {
                const size_t pos = static_cast<size_t>(mj - joint);
                if (pos < st.tailLen) {
                    foundInTail = true;
                    tailSkip = pos;
                    foundAt = 0;  // magic bat dau o tail[pos]
                } else {
                    foundAt = pos - st.tailLen;  // magic hoan toan trong data
                }
            }
        }
        if (foundAt == kNpos && fullScan && len > scanLen) {
            // Frida: Memory.scan phan con lai khi n > cap — o day quet
            // thang tren con tro tho, khong can copy.
            const uint8_t* m2 = findMagic(data + scanLen, len - scanLen, 0);
            if (m2 != nullptr) {
                foundAt = scanLen + static_cast<size_t>(m2 - (data + scanLen));
            }
        }
        if (foundAt == kNpos) {
            // Chua thay magic: giu 3 byte cuoi cua lan doc nay de noi magic
            // cat doi o lan sau (tot hon Frida 1 chut: Frida giu 3 byte
            // cuoi cua vung quet 64KB, o day giu 3 byte cuoi that cua data).
            uint8_t nb[3];
            size_t nn = 0;
            if (len >= 3) {
                std::memcpy(nb, data + len - 3, 3);
                nn = 3;
            } else {
                uint8_t joint[6];
                size_t jn = st.tailLen;
                std::memcpy(joint, st.tail, st.tailLen);
                std::memcpy(joint + jn, data, len);
                jn += len;
                nn = jn > 3 ? 3 : jn;
                std::memcpy(nb, joint + (jn - nn), nn);
            }
            std::memcpy(st.tail, nb, nn);
            st.tailLen = nn;
            return;
        }
        // Promote fd -> 8085; lay toan bo phan tu magic tro di.
        st.is8085 = true;
        st.buf.clear();
        if (foundInTail) {
            st.buf.insert(st.buf.end(), st.tail + tailSkip,
                          st.tail + st.tailLen);
        }
        // read (!fullScan): chi lay toi scanLen (64KB) nhu Frida — phan
        // con lai (neu co) se ve o lan doc sau; socket 8085 doc qua
        // recvfrom (fullScan) nen khong gap truong hop nay.
        const size_t copyLen = fullScan ? len : scanLen;
        const size_t from = foundInTail ? 0 : foundAt;
        if (copyLen > from) {
            st.buf.insert(st.buf.end(), data + from, data + copyLen);
        }
        st.tailLen = 0;
        stats_.magicHits.fetch_add(1, std::memory_order_relaxed);
        extractPackets(st);
    }

    void lookup(int dest, int cmd, long long* count, long long* msAgo,
                bool* hasJson, bool* found) {
        std::lock_guard<std::mutex> lk(mu_);
        const std::string key =
            std::to_string(dest) + ":" + std::to_string(cmd);
        *count = 0;
        *msAgo = -1;
        *hasJson = false;
        *found = false;
        auto it = counts_.find(key);
        if (it != counts_.end()) {
            *count = it->second;
            *found = it->second > 0;
        }
        auto lit = lastMs_.find(key);
        if (lit != lastMs_.end()) {
            const long long ago = nowMs() - lit->second;
            *msAgo = ago < 0 ? 0 : ago;
        }
        auto pit = pkts_.find(key);
        *hasJson = pit != pkts_.end() && !pit->second.empty();
    }

    std::mutex mu_;
    std::unordered_map<int, FdState> fd_;
    std::unordered_map<std::string, std::string> pkts_;  // "dest:cmd" -> JSON
    std::unordered_map<std::string, long long> lastMs_;  // "dest:cmd" -> ms (monotonic)
    std::unordered_map<std::string, long long> counts_;  // "dest:cmd" -> so goi
    SockStats stats_;
};

}  // namespace rx
}  // namespace antauto
