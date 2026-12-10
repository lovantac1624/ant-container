// Ant Auto guest-side Lua executor (MVP, Option D) — bien dich cung
// libblackbox.so (xem antauto.h). Port logic hang doi + hook tu lua_agent.js
// (ant8085_controller) sang C++.
//
//   Resolve export (tu 2026-12-09, sua namespace isolation): PHUONG PHAP
//   CHINH la maps+ELF — quet /proc/self/maps lay duong dan day du + base
//   cua libslua.so, doc file .so tren disk, parse ELF (.dynsym, fallback
//   .symtab / PT_DYNAMIC) lay st_value cua 6 export, cong load base
//   (start cua mapping thap nhat) = dia chi ham that. Ly do: live 09/12
//   cho thay dlopen("libslua.so", RTLD_NOLOAD) tra null cho ca 6 ten du
//   maps thay lib da load (298 .so) — lib game load o linker namespace
//   khac namespace cua libblackbox.so. dlopen/dlsym CHI la fallback.
//   Fallback them: xdl (xDL di kem ShadowHook, tu quet phdr/maps, khong
//   phu thuoc namespace) — dung khi parse ELF that bai.
//   KHONG dlopen full-path de load (chi RTLD_NOLOAD + verify dia chi nam
//   trong maps) — tranh load ban copy thu hai cua lib.
//   hook (thu theo thu tu, DUNG o target dau tien thanh cong — chi cai
//   DUY NHAT 1 hook cho lua_pcall; hook 2 cho se goi replacement 2 lan):
//     (a) PLT cua libil2cpp.so ("plt-il2cpp") — phia Unity IL2CPP goi
//         lua_pcall qua PLT; day moi la duong goi that su chay.
//     (b) PLT cua libunity.so  ("plt-unity")
//     (c) PLT cua libslua.so   ("plt-libslua") — CAVEAT (code_dive §3.3):
//         Lua goi noi bo bang nhanh truc tiep nen PLT cua chinh libslua
//         co the khong bao gio kich; chi dung khi (a)/(b) that bai.
//     (d) dia chi ham ("addr") — patch prologue (giong Frida), dia chi
//         lay tu maps+ELF (truoc day lay tu dlsym).
//   ShadowHook chi init 1 lan: Bcore JNI_OnLoad -> ShadowHookSupport::
//   ensureInitialized() (call_once). O day KHONG goi shadowhook_init
//   truc tiep nua (goi lan 2 tra loi + gay nhieu); dung helper
//   ShadowHookSupport::hookSymbol() cho 3 target PLT. Luu y QUAN TRONG:
//   shadowhook_hook_sym_name() ben trong dung shadowhook_dlopen +
//   shadowhook_dlsym (xDL: tu quet dl_iterate_phdr/maps, KHONG qua
//   dlopen cua caller) nen KHONG ket namespace nhu dlopen — vi vay cac
//   target PLT KHONG con gate bang dlopen(RTLD_NOLOAD) nua ma gate bang
//   su hien dien trong maps. Chi co dia chi hook ("addr") la hoan toan
//   doc lap voi moi co che tim lib.
//   retry: retryLoop KHONG BAO GIO return khi hook that bai — lap lai
//   moi 3s (cho cac lib game load xong, e.g. game dang o man hinh login),
//   chi dung khi g_hooked==true. 500ms chi dung trong luc doi libslua
//   xuat hien TRONG MAPS (khong doi dlopen nua). Loi cu (2026-12-09):
//   resolveExports that -> retryLoop return vinh vien -> hooked=0 mai
//   du game load xong.
//   queue: execLua() day vao hang doi, cho toi da timeoutMs; hang doi chi xa
//         trong onLeave cua lua_pcall va chi khi tid == mainTid; co busy;
//         save/restore stack top quanh moi exec.
//   RX: hook recv/recvfrom/recvmsg/read cua libc (rx_capture.h + khoi
//         "RX capture o tang socket" trong file nay), ghep stream theo fd,
//         tach goi 8085, cat JSON vao kho RX; op "rx" (rxQuery/nativeRx) +
//         statusJson() (rxCount102_1/rxLastMsAgo102_1/sockStats) — xem
//         antauto.h. Hook socket cai cung luc voi hook lua_pcall nhung doc
//         lap (retryLoop thu ca 2; that bai 1 ben khong chan ben kia).
#include "antauto.h"

#include <android/dlext.h>  // android_dlopen_ext (probeNamespace); <dlfcn.h> khong khai bao ham nay
#include <android/log.h>
#include <dlfcn.h>
#include <elf.h>
#include <fcntl.h>
#include <pthread.h>
#include <sys/socket.h>
#include <sys/syscall.h>
#include <sys/uio.h>
#include <unistd.h>

#include <atomic>
#include <chrono>
#include <cinttypes>
#include <condition_variable>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <mutex>
#include <queue>
#include <set>
#include <string>
#include <thread>
#include <vector>
#include <xdl.h>

#include <shadowhook.h>

#include "Utils/ShadowHookSupport.h"
#include "rx_capture.h"

#define ANTAUTO_TAG "AntAuto"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, ANTAUTO_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, ANTAUTO_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, ANTAUTO_TAG, __VA_ARGS__)

namespace antauto {
namespace {

// --- Lua C API (Lua 5.1.5, libslua.so) ---------------------------------------
struct lua_State;
typedef int (*lua_gettop_fn)(lua_State*);
typedef void (*lua_settop_fn)(lua_State*, int);
typedef int (*lua_type_fn)(lua_State*, int);
typedef int (*luaL_loadstring_fn)(lua_State*, const char*);
typedef int (*lua_pcall_fn)(lua_State*, int, int, int);
typedef const char* (*lua_tolstring_fn)(lua_State*, int, size_t*);

// LUA_TNIL = 0, LUA_TSTRING = 4 (lua.h).
constexpr int kLuaTypeNil = 0;
constexpr int kLuaTypeString = 4;

lua_gettop_fn g_lua_gettop = nullptr;
lua_settop_fn g_lua_settop = nullptr;
lua_type_fn g_lua_type = nullptr;
luaL_loadstring_fn g_lua_loadstring = nullptr;
lua_pcall_fn g_lua_pcall_orig = nullptr;  // original, set by ShadowHook
lua_tolstring_fn g_lua_tolstring = nullptr;

std::atomic<void*> g_libslua{nullptr};
std::atomic<lua_State*> g_mainL{nullptr};
std::atomic<int> g_mainTid{0};
std::atomic<int> g_pcallCount{0};
std::atomic<bool> g_hooked{false};
std::atomic<int> g_nextId{1};

std::string g_hookMode = "none";  // "plt-il2cpp" | "plt-unity" | "plt-libslua" | "addr" | "none"
std::mutex g_modeMu;

std::atomic<bool> g_initStarted{false};

// --- Hook diagnostics (exposed via statusJson) ------------------------------
// Thu tu hook: chi target dau tien thanh cong duoc giu (xem header comment).
struct HookTarget {
    const char* mode;  // gia tri g_hookMode khi target nay thanh cong
    const char* lib;   // nullptr => fallback hook thang dia chi ham dlsym
};
constexpr HookTarget kHookTargets[] = {
    {"plt-il2cpp", "libil2cpp.so"},
    {"plt-unity", "libunity.so"},
    {"plt-libslua", "libslua.so"},
    {"addr", nullptr},
};
constexpr int kNumTargets =
    static_cast<int>(sizeof(kHookTargets) / sizeof(kHookTargets[0]));

constexpr int kNumExports = 6;
const char* kExportNames[kNumExports] = {
    "lua_gettop", "lua_settop", "lua_type",
    "luaL_loadstring", "lua_tolstring", "lua_pcall",
};

std::atomic<void*> g_lua_pcall_addr{nullptr};  // dia chi lua_pcall (maps-elf / xdl / dlsym), cho fallback addr
std::atomic<int> g_hookAttempts{0};
std::atomic<int> g_exportsFound{0};
std::atomic<int> g_lastHookErrno{0};
std::atomic<int> g_shadowhookInitRc{-1};  // -1 = chua thu init, 0 = ok, khac 0 = errno
std::atomic<bool> g_libIl2cppFound{false};
std::atomic<bool> g_libUnityFound{false};

// --- Diagnostics resolve maps+ELF (them 2026-12-09) ------------------------
// g_libsluaBase = ELF load base (start cua mapping thap nhat cua lib —
// chinh la dia chi ung voi p_vaddr==0, KHONG phai start segment r-xp;
// st_value trong ELF tinh tu load base nay). g_libsluaRxBase = start
// segment r-xp dau tien, chi de chan doan / kiem tra dia chi nam trong
// vung code. resolveMethod / namespaceProbe / elfError duoc bao ve boi
// g_diagMu (khai bao ngay duoi).
std::atomic<uintptr_t> g_libsluaBase{0};
std::atomic<uintptr_t> g_libsluaRxBase{0};
std::atomic<uintptr_t> g_libil2cppBase{0};
std::atomic<uintptr_t> g_libunityBase{0};
std::atomic<bool> g_libsluaInMaps{false};  // libslua.so thay trong /proc/self/maps
std::atomic<int> g_elfSymbolsFound{0};     // so export resolve duoc o lan thu gan nhat (0-6)
std::atomic<long long> g_lastAttemptMs{0};  // steady_clock ms, 0 = chua thu lan nao
std::atomic<long long> g_lastRetryCheckMs{0};  // steady_clock ms, 0 = retry thread chua chay vong nao
std::atomic<bool> g_retryStarted{false};  // retry thread da bat dau chay

std::mutex g_diagMu;
std::string g_lastHookErrmsg;               // errmsg cua lan hook that bai gan nhat
std::vector<std::string> g_exportsMissing;  // ten export chua resolve duoc
std::string g_resolveMethod = "none";       // "maps-elf" | "xdl" | "dlsym" | "dlopen-path" | "none"
std::string g_namespaceProbe = "not-tried";  // ket qua thu android_dlopen_ext (khi co thu)
std::string g_elfError;                     // loi resolve gan nhat (co ten file + base)
// Trang thai moi target: "not-tried" | "not-loaded" | "fail" | "ok".
std::string g_targetStatus[kNumTargets] = {"not-tried", "not-tried", "not-tried",
                                           "not-tried"};

struct Pending {
    int id = 0;
    std::string code;
    std::string resultJson;
    bool done = false;
    bool cancelled = false;
    std::condition_variable cv;
};

std::mutex g_queueMu;
std::queue<std::shared_ptr<Pending>> g_queue;
std::atomic<bool> g_busy{false};

int currentTid() {
    return static_cast<int>(syscall(__NR_gettid));
}

long long nowMs() {
    return static_cast<long long>(
        std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now().time_since_epoch())
            .count());
}

void setTargetStatus(int idx, const char* status) {
    std::lock_guard<std::mutex> lk(g_diagMu);
    g_targetStatus[idx] = status;
}

// Ghi lai errno + errmsg cua lan hook that bai gan nhat (de statusJson doc).
void recordHookError(int err) {
    const char* msg = shadowhook_to_errmsg(err);
    g_lastHookErrno.store(err);
    std::lock_guard<std::mutex> lk(g_diagMu);
    g_lastHookErrmsg = msg != nullptr ? msg : "";
}

// --- Chan doan /proc/self/maps + dlopen probe (them 2026-12-09) -------------
// Tinh huong live: user da vao thanh nhung status van libslua=false,
// hookAttempts=0, shadowhookInitRc=-1 — tryInstallHook() chua chay lan nao,
// retryLoop van ket o dlopen("libslua.so", RTLD_NOLOAD) tra null. Can so lieu
// de phan biet: (a) 7.1.198 load Lua duoi ten khac (liblua.so/libtolua.so/...),
// (b) lib load o linker namespace khac nen RTLD_NOLOAD khong thay,
// (c) Unity chua load lib Lua nao du da vao thanh,
// (d) retry thread chet/nghen (g_lastRetryCheckMs khong tang),
// (e) agent chay o process khong phai process Unity chinh.
// Chi DOC maps + dlopen RTLD_NOLOAD (khong tu load lib, khong dlclose —
// RTLD_NOLOAD khong tang refcount). Doc maps that bai thi tra rong + ghi
// loi, khong crash. Cache 2s de statusJson() goi lien tiep khong quet lai.
constexpr const char* kDlopenProbeNames[] = {
    "libslua.so", "liblua.so", "libtolua.so",
    "libslua5.1.so", "libil2cpp.so", "libunity.so",
};
constexpr int kNumProbeNames =
    static_cast<int>(sizeof(kDlopenProbeNames) / sizeof(kDlopenProbeNames[0]));

struct LibMapInfo {
    bool present = false;
    std::string path;    // duong dan day du trong maps
    uintptr_t base = 0;  // ELF load base = start cua mapping THAP NHAT
                         // (segment dau tien, thuong r--p, ung p_vaddr==0).
                         // LUU Y: KHONG phai start segment r-xp — st_value
                         // trong ELF tinh tu load base nay; cong nham
                         // rxBase se lech moi dia chi 1 doan .text.
    uintptr_t end = 0;   // end cua mapping CAO NHAT
    uintptr_t rxBase = 0;  // start segment r-xp DAU TIEN (0 neu khong co)
    uintptr_t rxEnd = 0;   // end segment r-xp dau tien
    // Tat ca cac doan r-xp (thuong chi 1 doan; giu vector de kiem tra dia
    // chi ham nam trong vung code that, ke ca lib co nhieu doan rx).
    std::vector<std::pair<uintptr_t, uintptr_t>> rxRanges;
};

struct MapsDiag {
    bool ok = false;  // doc duoc /proc/self/maps
    std::string error;  // loi neu !ok
    std::vector<std::string> luaLibs;  // duong dan day du cac .so ten chua lua/slua
    bool il2cpp = false;
    bool unity = false;
    int soCount = 0;  // tong so .so khac nhau da load
    std::vector<std::string> sample;  // toi da 5 dong maps lien quan (cat ngan)
    bool probe[kNumProbeNames] = {};  // dlopen(RTLD_NOLOAD) tung ten ung vien
    LibMapInfo slua;    // libslua.so (base + rx + path)
    LibMapInfo il2cppInfo;  // libil2cpp.so
    LibMapInfo unityInfo;   // libunity.so
    long long scannedMs = 0;
};

std::mutex g_mapsMu;
MapsDiag g_mapsCache;
long long g_mapsCacheMs = 0;
constexpr long long kMapsCacheTtlMs = 2000;

std::string toLowerCopy(const std::string& s) {
    std::string out = s;
    for (char& c : out) {
        if (c >= 'A' && c <= 'Z') c = static_cast<char>(c - 'A' + 'a');
    }
    return out;
}

bool endsWithPath(const std::string& path, const char* suffix) {
    const size_t n = std::strlen(suffix);
    return path.size() >= n &&
           path.compare(path.size() - n, n, suffix) == 0;
}

MapsDiag scanMapsDiag() {
    MapsDiag d;
    d.scannedMs = nowMs();
    FILE* f = std::fopen("/proc/self/maps", "r");
    if (f == nullptr) {
        d.error = "cannot open /proc/self/maps";
        return d;
    }
    std::set<std::string> seenSo;
    char buf[1024];
    while (std::fgets(buf, sizeof(buf), f) != nullptr) {
        std::string line(buf);
        if (!line.empty() && line.back() == '\n') line.pop_back();
        // Dong maps: "start-end perms offset dev inode pathname".
        // Parse dia chi bang strtoull (khong dung stoull: build -fno-exceptions).
        char* e1 = nullptr;
        const uintptr_t start =
            static_cast<uintptr_t>(std::strtoull(line.c_str(), &e1, 16));
        if (e1 == nullptr || *e1 != '-') continue;
        char* e2 = nullptr;
        const uintptr_t end =
            static_cast<uintptr_t>(std::strtoull(e1 + 1, &e2, 16));
        if (e2 == nullptr || *e2 != ' ') continue;
        const std::string perms(e2 + 1, 4);  // vd "r-xp", co the ngan hon
        const bool isExec = perms.size() >= 3 && perms[2] == 'x';
        // Duong dan bat dau tu '/' dau tien (cac field truoc khong chua '/').
        const size_t slash = line.find('/');
        if (slash == std::string::npos) continue;  // mapping an danh, khong co file
        std::string path = line.substr(slash);
        const size_t del = path.find(" (deleted)");
        if (del != std::string::npos) path = path.substr(0, del);
        if (path.size() < 3 || path.compare(path.size() - 3, 3, ".so") != 0) continue;
        // Cap nhat base/rx cho 3 lib quan tam TRUOC khi dedup theo path
        // (1 lib co nhieu mapping — moi dong la 1 segment).
        LibMapInfo* info = nullptr;
        if (endsWithPath(path, "/libslua.so")) {
            info = &d.slua;
        } else if (endsWithPath(path, "/libil2cpp.so")) {
            info = &d.il2cppInfo;
        } else if (endsWithPath(path, "/libunity.so")) {
            info = &d.unityInfo;
        }
        if (info != nullptr) {
            if (!info->present) {
                info->present = true;
                info->path = path;
                info->base = start;
                info->end = end;
            } else {
                if (start < info->base) info->base = start;
                if (end > info->end) info->end = end;
            }
            if (isExec) {
                info->rxRanges.emplace_back(start, end);
                if (info->rxBase == 0) {
                    info->rxBase = start;
                    info->rxEnd = end;
                }
            }
        }
        if (!seenSo.insert(path).second) continue;  // trung: nhieu mapping cung lib
        ++d.soCount;
        const std::string low = toLowerCopy(path);
        const bool isLua = low.find("lua") != std::string::npos ||
                           low.find("slua") != std::string::npos;
        const bool isIl2cpp = low.find("il2cpp") != std::string::npos;
        const bool isUnity = low.find("unity") != std::string::npos;
        if (isLua) d.luaLibs.push_back(path);
        if (isIl2cpp) d.il2cpp = true;
        if (isUnity) d.unity = true;
        if ((isLua || isIl2cpp || isUnity) && d.sample.size() < 5) {
            d.sample.push_back(line.size() > 160 ? line.substr(0, 160) : line);
        }
    }
    std::fclose(f);
    d.ok = true;
    // dlopen probe: CHI RTLD_NOLOAD — khong tu load lib, khong dlclose.
    for (int i = 0; i < kNumProbeNames; ++i) {
        d.probe[i] = dlopen(kDlopenProbeNames[i], RTLD_NOLOAD) != nullptr;
    }
    return d;
}

MapsDiag getMapsDiag() {
    const long long now = nowMs();
    std::lock_guard<std::mutex> lk(g_mapsMu);
    if (g_mapsCacheMs != 0 && now - g_mapsCacheMs < kMapsCacheTtlMs) return g_mapsCache;
    g_mapsCache = scanMapsDiag();
    g_mapsCacheMs = now;
    return g_mapsCache;
}

std::string jsonEscape(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out += static_cast<char>(c);
                }
        }
    }
    return out;
}

std::string resultJson(int id, bool ok, const std::string& result,
                       const std::string& stage, const std::string& error,
                       long ms) {
    std::string j = "{\"id\":" + std::to_string(id) + ",\"ok\":";
    j += ok ? "true" : "false";
    if (!result.empty() || ok) j += ",\"result\":\"" + jsonEscape(result) + "\"";
    if (!stage.empty()) j += ",\"stage\":\"" + jsonEscape(stage) + "\"";
    if (!error.empty()) j += ",\"error\":\"" + jsonEscape(error) + "\"";
    j += ",\"ms\":" + std::to_string(ms);
    j += "}";
    return j;
}

struct ExecOutcome {
    bool ok = false;
    std::string stage;   // "load" | "pcall" | "exception"
    std::string result;  // chuoi tra ve (neu kieu string), "" neu nil
    std::string error;
};

// Chay 1 doan Lua NGAY TREN thread hien tai (BAT BUOC la Lua main thread).
// Giong lua_agent.js execHere(): save/restore stack top, loadstring + pcall
// (goi HAM GOC g_lua_pcall_orig de khong de quy vao hook), 1 ket qua.
ExecOutcome execHere(lua_State* L, const std::string& code) {
    ExecOutcome out;
    if (L == nullptr || g_lua_gettop == nullptr || g_lua_settop == nullptr ||
        g_lua_loadstring == nullptr || g_lua_pcall_orig == nullptr ||
        g_lua_tolstring == nullptr) {
        out.stage = "nohook";
        out.error = "lua exports not resolved";
        return out;
    }
    const int top = g_lua_gettop(L);
    auto readTopString = [&]() -> std::string {
        const char* s = g_lua_tolstring(L, -1, nullptr);
        return s != nullptr ? std::string(s) : std::string();
    };
    int rc = g_lua_loadstring(L, code.c_str());
    if (rc != 0) {
        out.stage = "load";
        out.error = readTopString();
        if (out.error.empty()) out.error = "load rc=" + std::to_string(rc);
        g_lua_settop(L, top);
        return out;
    }
    rc = g_lua_pcall_orig(L, 0, 1, 0);  // 0 args, 1 result, no errfunc
    if (rc != 0) {
        out.stage = "pcall";
        out.error = readTopString();
        if (out.error.empty()) out.error = "pcall rc=" + std::to_string(rc);
        g_lua_settop(L, top);
        return out;
    }
    const int t = g_lua_type(L, -1);
    if (t == kLuaTypeString) {
        out.result = readTopString();
    } else if (t == kLuaTypeNil) {
        out.result = "";
    } else {
        out.result = "<type " + std::to_string(t) + ">";
    }
    g_lua_settop(L, top);
    out.ok = true;
    return out;
}

// Xa hang doi trong onLeave cua lua_pcall (chi goi khi tid == mainTid).
void drainQueue(lua_State* L) {
    bool expected = false;
    if (!g_busy.compare_exchange_strong(expected, true)) return;  // de quy: bo
    while (true) {
        std::shared_ptr<Pending> item;
        {
            std::lock_guard<std::mutex> lk(g_queueMu);
            if (g_queue.empty()) break;
            item = g_queue.front();
            g_queue.pop();
        }
        {
            std::lock_guard<std::mutex> lk(g_queueMu);
            if (item->cancelled) {
                item->done = true;
                item->cv.notify_all();
                continue;
            }
        }
        const auto t0 = std::chrono::steady_clock::now();
        ExecOutcome oc;
        try {
            oc = execHere(L, item->code);
        } catch (...) {
            oc.ok = false;
            oc.stage = "exception";
            oc.error = "native exception in execHere";
        }
        const long ms = static_cast<long>(
            std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - t0).count());
        {
            std::lock_guard<std::mutex> lk(g_queueMu);
            item->resultJson = resultJson(item->id, oc.ok, oc.result, oc.stage, oc.error, ms);
            item->done = true;
            item->cv.notify_all();
        }
    }
    g_busy = false;
}

// Replacement cho lua_pcall: bat L + tid o onEnter, xa queue o onLeave.
int hooked_lua_pcall(lua_State* L, int nargs, int nresults, int errfunc) {
    const int tid = currentTid();
    // g_lua_pcall_orig duoc ShadowHook dien truoc khi hook kich.
    const int rc = g_lua_pcall_orig(L, nargs, nresults, errfunc);
    g_pcallCount.fetch_add(1);
    if (g_mainL.load() == nullptr && L != nullptr) {
        g_mainL.store(L);
        g_mainTid.store(tid);
        LOGI("captured Lua main thread: L=%p tid=%d", static_cast<void*>(L), tid);
    }
    if (g_busy.load()) return rc;
    {
        std::lock_guard<std::mutex> lk(g_queueMu);
        if (g_queue.empty()) return rc;
    }
    if (g_mainTid.load() == 0 || tid != g_mainTid.load()) return rc;
    if (L == nullptr) return rc;
    drainQueue(L);
    return rc;
}

// --- Resolve export bang maps + ELF (them 2026-12-09) ----------------------
// Van de goc: dlopen("libslua.so", RTLD_NOLOAD) tra null du maps thay lib
// da load — lib game nam o linker namespace khac namespace cua
// libblackbox.so. Giai phap: khong hoi linker nua; tu doc file .so tren
// disk theo duong dan day du trong maps, parse ELF lay st_value, cong
// load base (start mapping thap nhat) = dia chi ham that trong process.
// Chi doc file (open/read/pread), khong load them ban copy nao cua lib,
// khong ghi bo nho game; parse fail -> tra loi ro rang, khong crash.
//
// Thu tu tier (dung o tier dau tien du 6/6; cac tier sau chi dien slot
// con thieu — 1 lan resolve co the tron 2 tier, method = tier hoan tat):
//   1. "maps-elf": parser ELF rieng duoi day (.dynsym, fallback .symtab,
//      roi PT_DYNAMIC + DT_HASH / uoc luong so symbol). Lib strip van
//      giu .dynsym (export) nen thuong du o tier nay.
//   2. "xdl": xdl_dsym() (xDL di kem ShadowHook, da link san; tu quet
//      dl_iterate_phdr/maps nen khong ket namespace). Phong khi parser
//      rieng gap file la (mat section header, .symtab nam o .gnu_debugdata).
//   3. "dlsym": dlsym he thong tren handle dlopen(RTLD_NOLOAD) — chi
//      chay khi dlopen thay lib (namespace cua caller).
//   4. "dlopen-path": dlopen(DUONG DAN DAY DU tu maps, RTLD_NOLOAD) +
//      dlsym. RTLD_NOLOAD KHONG load lib moi nen khong tao ban copy thu
//      hai; dia chi dlsym tra ve van phai nam trong rx ranges cua maps
//      (chung minh cung base) moi duoc nhan.
// Dia chi o MOI tier deu phai nam trong 1 doan r-xp cua lib trong maps
// moi duoc nhan (6 export deu la ham code). android_dlopen_ext chi dung
// lam probe chan doan (xem probeNamespace): khong co API public nao lay
// duoc linker namespace cua game de mo lib trong namespace do —
// android_create_namespace() chi tao namespace MOI (trong), khong lay
// namespace san co; goi ext=nullptr thi tuong duong dlopen cung namespace.

std::string hexAddr(uintptr_t v) {
    char buf[32];
    std::snprintf(buf, sizeof(buf), "0x%" PRIxPTR, v);
    return std::string(buf);
}

int countResolvedAddrs(const uintptr_t* addrs) {
    int n = 0;
    for (int i = 0; i < kNumExports; ++i) {
        if (addrs[i] != 0) ++n;
    }
    return n;
}

// Dia chi ham co nam trong 1 doan r-xp cua lib trong maps khong?
bool addrInRxRanges(uintptr_t addr, const LibMapInfo& info) {
    for (const auto& r : info.rxRanges) {
        if (addr >= r.first && addr < r.second) return true;
    }
    return false;
}

struct ElfResolve {
    bool ok = false;  // du 6 symbol, tat ca nam trong rx ranges cua lib
    int found = 0;
    uintptr_t addrs[kNumExports] = {};
    std::string error;  // mo ta loi, luon kem ten file + base
};

bool preadFully(int fd, void* buf, size_t len, off_t off) {
    char* p = static_cast<char*>(buf);
    while (len > 0) {
        const ssize_t n = ::pread(fd, p, len, off);
        if (n <= 0) return false;
        p += n;
        off += n;
        len -= static_cast<size_t>(n);
    }
    return true;
}

// Lay ten symbol tu strtab da load vao bo nho; tra nullptr neu offset la.
const char* strtabName(const std::vector<char>& strtab, uint32_t off) {
    if (off >= strtab.size()) return nullptr;
    const char* s = strtab.data() + off;
    if (std::memchr(s, '\0', strtab.size() - off) == nullptr) return nullptr;
    return s;
}

// Quet cac symbol nam tai fileOff (count symbol, moi symbol
// sizeof(Elf64_Sym)): dien cac slot trong out chua co. Tra so symbol
// moi tim duoc.
int scanSymsAt(int fd, uint64_t fileOff, uint64_t count,
               const std::vector<char>& strtab, uintptr_t loadBase,
               ElfResolve& out) {
    int newly = 0;
    constexpr uint64_t kChunk = 256;
    std::vector<Elf64_Sym> buf(static_cast<size_t>(kChunk));
    for (uint64_t base = 0; base < count; base += kChunk) {
        const uint64_t n = count - base < kChunk ? count - base : kChunk;
        if (!preadFully(fd, buf.data(),
                        static_cast<size_t>(n * sizeof(Elf64_Sym)),
                        static_cast<off_t>(fileOff +
                                           base * sizeof(Elf64_Sym)))) {
            return newly;
        }
        for (uint64_t i = 0; i < n; ++i) {
            const Elf64_Sym& s = buf[static_cast<size_t>(i)];
            // Chi lay symbol co dinh nghia (bo undefined/import) va co dia chi.
            if (s.st_shndx == SHN_UNDEF || s.st_value == 0) continue;
            const char* name = strtabName(strtab, s.st_name);
            if (name == nullptr) continue;
            for (int k = 0; k < kNumExports; ++k) {
                if (out.addrs[k] == 0 &&
                    std::strcmp(name, kExportNames[k]) == 0) {
                    out.addrs[k] =
                        loadBase + static_cast<uintptr_t>(s.st_value);
                    ++newly;
                }
            }
        }
        if (countResolvedAddrs(out.addrs) == kNumExports) return newly;
    }
    return newly;
}

// Quet 1 bang symbol theo section header (dynsym hoac symtab).
// Tra false neu section khong doc duoc (de tier khac thu).
bool scanSymtabSection(int fd, const Elf64_Shdr& symShdr,
                       const Elf64_Shdr& strShdr, uintptr_t loadBase,
                       ElfResolve& out) {
    if (symShdr.sh_entsize != sizeof(Elf64_Sym) || symShdr.sh_size == 0) {
        return false;
    }
    const uint64_t count = symShdr.sh_size / symShdr.sh_entsize;
    if (count == 0 || count > 200000) return false;  // file la — bo qua
    if (strShdr.sh_size == 0 || strShdr.sh_size > (8u << 20)) return false;
    std::vector<char> strtab(static_cast<size_t>(strShdr.sh_size));
    if (!preadFully(fd, strtab.data(), strtab.size(),
                    static_cast<off_t>(strShdr.sh_offset))) {
        return false;
    }
    scanSymsAt(fd, symShdr.sh_offset, count, strtab, loadBase, out);
    return true;
}

// Duong section header: .dynsym truoc, .symtab sau (chi dien slot thieu).
// Tra true neu tim duoc it nhat 1 symbol.
bool resolveFromSections(int fd, const Elf64_Ehdr& eh, uintptr_t loadBase,
                         ElfResolve& out) {
    if (eh.e_shoff == 0 || eh.e_shentsize < static_cast<int>(sizeof(Elf64_Shdr))) {
        return false;
    }
    Elf64_Shdr sh0{};
    if (!preadFully(fd, &sh0, sizeof(sh0), static_cast<off_t>(eh.e_shoff))) {
        return false;
    }
    uint64_t shnum = eh.e_shnum;
    if (shnum == 0) shnum = sh0.sh_size;  // extended numbering
    if (shnum == 0 || shnum > 512) return false;
    std::vector<Elf64_Shdr> shdrs(static_cast<size_t>(shnum));
    if (!preadFully(fd, shdrs.data(),
                    shdrs.size() * sizeof(Elf64_Shdr),
                    static_cast<off_t>(eh.e_shoff))) {
        return false;
    }
    const int before = countResolvedAddrs(out.addrs);
    for (int pass = 0; pass < 2; ++pass) {
        const uint32_t want = (pass == 0) ? SHT_DYNSYM : SHT_SYMTAB;
        for (const auto& sh : shdrs) {
            if (sh.sh_type != want) continue;
            if (sh.sh_link >= shdrs.size()) continue;
            scanSymtabSection(fd, sh, shdrs[sh.sh_link], loadBase, out);
            if (countResolvedAddrs(out.addrs) == kNumExports) return true;
        }
    }
    return countResolvedAddrs(out.addrs) > before;
}

// Duong PT_DYNAMIC (khi mat section header, vd file bi sstrip):
// DT_SYMTAB + DT_STRTAB + DT_HASH (nchain) hoac uoc luong so symbol
// bang khoang cach file giua symtab va strtab.
bool resolveFromDynamic(int fd, const Elf64_Ehdr& eh, uintptr_t loadBase,
                        ElfResolve& out) {
    if (eh.e_phoff == 0 ||
        eh.e_phentsize < static_cast<int>(sizeof(Elf64_Phdr)) ||
        eh.e_phnum == 0 || eh.e_phnum > 64) {
        return false;
    }
    std::vector<Elf64_Phdr> phdrs(eh.e_phnum);
    if (!preadFully(fd, phdrs.data(), phdrs.size() * sizeof(Elf64_Phdr),
                    static_cast<off_t>(eh.e_phoff))) {
        return false;
    }
    auto vaddrToOff = [&](uint64_t vaddr, uint64_t* offOut) -> bool {
        for (const auto& p : phdrs) {
            if (p.p_type != PT_LOAD) continue;
            if (vaddr >= p.p_vaddr && vaddr < p.p_vaddr + p.p_filesz) {
                *offOut = p.p_offset + (vaddr - p.p_vaddr);
                return true;
            }
        }
        return false;
    };
    uint64_t dynOff = 0, dynSize = 0;
    for (const auto& p : phdrs) {
        if (p.p_type == PT_DYNAMIC) {
            dynOff = p.p_offset;
            dynSize = p.p_filesz;
            break;
        }
    }
    if (dynOff == 0 || dynSize == 0 || dynSize > (1u << 20)) return false;
    const size_t nDyn = static_cast<size_t>(dynSize / sizeof(Elf64_Dyn));
    std::vector<Elf64_Dyn> dyns(nDyn);
    if (!preadFully(fd, dyns.data(), dynSize, static_cast<off_t>(dynOff))) {
        return false;
    }
    uint64_t symtabVa = 0, strtabVa = 0, hashVa = 0, strsz = 0;
    for (const auto& d : dyns) {
        switch (d.d_tag) {
            case DT_SYMTAB: symtabVa = d.d_un.d_ptr; break;
            case DT_STRTAB: strtabVa = d.d_un.d_ptr; break;
            case DT_STRSZ: strsz = d.d_un.d_val; break;
            case DT_HASH: hashVa = d.d_un.d_ptr; break;
            default: break;
        }
    }
    if (symtabVa == 0 || strtabVa == 0) return false;
    uint64_t symOff = 0, strOff = 0;
    if (!vaddrToOff(symtabVa, &symOff) || !vaddrToOff(strtabVa, &strOff)) {
        return false;
    }
    uint64_t count = 0;
    if (hashVa != 0) {
        uint64_t hashOff = 0;
        if (vaddrToOff(hashVa, &hashOff)) {
            // DT_HASH: nbucket (4 byte) roi nchain (4 byte).
            uint32_t nchain = 0;
            if (preadFully(fd, &nchain, sizeof(nchain),
                           static_cast<off_t>(hashOff + 4))) {
                count = nchain;
            }
        }
    }
    if (count == 0 && strOff > symOff) {
        count = (strOff - symOff) / sizeof(Elf64_Sym);
    }
    if (count == 0 || count > 200000) return false;
    if (strsz == 0 || strsz > (8u << 20)) return false;
    std::vector<char> strtab(static_cast<size_t>(strsz));
    if (!preadFully(fd, strtab.data(), strtab.size(),
                    static_cast<off_t>(strOff))) {
        return false;
    }
    const int before = countResolvedAddrs(out.addrs);
    scanSymsAt(fd, symOff, count, strtab, loadBase, out);
    return countResolvedAddrs(out.addrs) > before;
}

// Parse ELF tai `path` (chi doc file), tinh dia chi = loadBase + st_value,
// kiem tra moi dia chi nam trong doan r-xp cua lib trong maps.
ElfResolve resolveExportsFromElf(const std::string& path,
                                 const LibMapInfo& info) {
    ElfResolve out;
    const std::string where =
        path + " (base=" + hexAddr(info.base) + ")";
    const int fd = ::open(path.c_str(), O_RDONLY);
    if (fd < 0) {
        out.error = "cannot open " + where;
        return out;
    }
    Elf64_Ehdr eh{};
    if (!preadFully(fd, &eh, sizeof(eh), 0)) {
        out.error = "cannot read ELF header: " + where;
        ::close(fd);
        return out;
    }
    if (std::memcmp(eh.e_ident, ELFMAG, SELFMAG) != 0) {
        out.error = "not an ELF file: " + where;
        ::close(fd);
        return out;
    }
    if (eh.e_ident[EI_CLASS] != ELFCLASS64) {
        out.error = "not ELF64 (32-bit .so unsupported): " + where;
        ::close(fd);
        return out;
    }
    if (eh.e_ident[EI_DATA] != ELFDATA2LSB) {
        out.error = "not little-endian ELF: " + where;
        ::close(fd);
        return out;
    }
    bool anyTable = false;
    if (eh.e_shoff != 0) {
        anyTable = resolveFromSections(fd, eh, info.base, out);
    }
    if (countResolvedAddrs(out.addrs) < kNumExports) {
        if (resolveFromDynamic(fd, eh, info.base, out)) anyTable = true;
    }
    ::close(fd);
    // Kiem tra dia chi tinh ra nam trong vung code that cua lib.
    int valid = 0;
    std::string bad;
    for (int i = 0; i < kNumExports; ++i) {
        if (out.addrs[i] == 0) continue;
        if (addrInRxRanges(out.addrs[i], info)) {
            ++valid;
        } else {
            if (!bad.empty()) bad += ",";
            bad += kExportNames[i];
            out.addrs[i] = 0;  // loai: dia chi khong thuoc lib -> khong hook
        }
    }
    out.found = valid;
    if (valid != kNumExports) {
        std::string missing;
        for (int i = 0; i < kNumExports; ++i) {
            if (out.addrs[i] == 0) {
                if (!missing.empty()) missing += ",";
                missing += kExportNames[i];
            }
        }
        out.error = "ELF resolve " + std::to_string(valid) + "/6 from " +
                    where + "; missing: " + missing +
                    (bad.empty() ? ""
                                 : "; out-of-range (dropped): " + bad) +
                    (anyTable ? "" : "; no usable symtab found");
        out.ok = false;
    } else {
        out.ok = true;
    }
    return out;
}

// Tier 2: xdl (di kem ShadowHook, da link san). xdl_open tu tim lib da
// load qua dl_iterate_phdr/maps, khong qua dlopen cua caller; xdl_dsym
// tim trong .dynsym roi .symtab. Chi dien slot con thieu. Tra so moi.
int resolveViaXdl(const std::string& path, const LibMapInfo& info,
                  uintptr_t* addrs) {
    void* h = xdl_open(path.c_str(), XDL_DEFAULT);
    if (h == nullptr) return 0;
    int newly = 0;
    for (int i = 0; i < kNumExports; ++i) {
        if (addrs[i] != 0) continue;
        void* sym = xdl_dsym(h, kExportNames[i], nullptr);
        if (sym != nullptr &&
            addrInRxRanges(reinterpret_cast<uintptr_t>(sym), info)) {
            addrs[i] = reinterpret_cast<uintptr_t>(sym);
            ++newly;
        }
    }
    xdl_close(h);
    return newly;
}

// Tier 3/4: dlsym he thong tren 1 handle co san. Chi dien slot con thieu;
// dia chi phai nam trong rx ranges cua maps (chung minh cung base, khong
// phai ban copy khac). Tra so moi.
int resolveViaDlsym(void* handle, const LibMapInfo& info,
                    uintptr_t* addrs) {
    if (handle == nullptr) return 0;
    int newly = 0;
    for (int i = 0; i < kNumExports; ++i) {
        if (addrs[i] != 0) continue;
        void* sym = dlsym(handle, kExportNames[i]);
        if (sym != nullptr &&
            addrInRxRanges(reinterpret_cast<uintptr_t>(sym), info)) {
            addrs[i] = reinterpret_cast<uintptr_t>(sym);
            ++newly;
        }
    }
    return newly;
}

// Probe chan doan namespace: thu android_dlopen_ext duong dan day du,
// RTLD_NOLOAD, ext=nullptr. Chi ghi nhan ket qua — khong dung de hook.
// (ext=nullptr thi tuong duong dlopen cung namespace; khong co API public
// nao lay duoc linker namespace cua game.)
std::string probeNamespace(const std::string& path, const LibMapInfo& info) {
    void* h = android_dlopen_ext(path.c_str(), RTLD_NOLOAD, nullptr);
    if (h == nullptr) {
        return "android_dlopen_ext(full-path,RTLD_NOLOAD)=null";
    }
    void* sym = dlsym(h, "lua_pcall");
    if (sym != nullptr &&
        addrInRxRanges(reinterpret_cast<uintptr_t>(sym), info)) {
        return "android_dlopen_ext(full-path,RTLD_NOLOAD)=ok,pcall-in-maps";
    }
    return "android_dlopen_ext(full-path,RTLD_NOLOAD)=ok,pcall-outside-maps";
}

struct ExportResolve {
    std::string method = "none";  // "maps-elf" | "xdl" | "dlsym" | "dlopen-path" | "none"
    int found = 0;
    uintptr_t addrs[kNumExports] = {};
    std::string error;
};

void setResolveDiag(const ExportResolve& r, const LibMapInfo& slua) {
    g_elfSymbolsFound.store(r.found);
    g_libsluaBase.store(slua.base);
    g_libsluaRxBase.store(slua.rxBase);
    std::lock_guard<std::mutex> lk(g_diagMu);
    g_resolveMethod = r.method;
    g_elfError = r.error;
}

// Resolve 6 export, uu tien maps-elf, fallback xdl -> dlsym -> dlopen-path.
// Idempotent, goi lai an toan. `dlopenHandle` co the null (dlopen khong
// thay lib — truong hop namespace isolation — khong chan cac tier khac).
ExportResolve resolveExportsNew(const MapsDiag& md, void* dlopenHandle) {
    ExportResolve out;
    if (!md.slua.present) {
        out.error = "libslua.so not present in /proc/self/maps";
        setResolveDiag(out, md.slua);
        return out;
    }
    // Tier 1: maps + ELF (phuong phap chinh).
    ElfResolve elf = resolveExportsFromElf(md.slua.path, md.slua);
    for (int i = 0; i < kNumExports; ++i) out.addrs[i] = elf.addrs[i];
    out.found = elf.found;
    if (elf.ok) {
        out.method = "maps-elf";
        out.error.clear();
        setResolveDiag(out, md.slua);
        return out;
    }
    out.error = elf.error;
    LOGW("maps-elf resolve failed: %s", elf.error.c_str());
    // Tier 2: xdl (namespace-independent).
    {
        const int n = resolveViaXdl(md.slua.path, md.slua, out.addrs);
        out.found = countResolvedAddrs(out.addrs);
        if (out.found == kNumExports) {
            out.method = "xdl";
            out.error.clear();
            setResolveDiag(out, md.slua);
            return out;
        }
        if (n > 0) out.error += "; xdl filled " + std::to_string(n);
    }
    // Tier 3: dlsym he thong (chi khi dlopen thay lib).
    if (dlopenHandle != nullptr) {
        const int n = resolveViaDlsym(dlopenHandle, md.slua, out.addrs);
        out.found = countResolvedAddrs(out.addrs);
        if (out.found == kNumExports) {
            out.method = "dlsym";
            out.error.clear();
            setResolveDiag(out, md.slua);
            return out;
        }
        if (n > 0) out.error += "; dlsym filled " + std::to_string(n);
    }
    // Tier 4: dlopen full-path RTLD_NOLOAD (khong load ban copy moi) +
    // dlsym, van verify dia chi trong maps.
    {
        void* h2 = dlopen(md.slua.path.c_str(), RTLD_NOLOAD);
        if (h2 != nullptr) {
            const int n = resolveViaDlsym(h2, md.slua, out.addrs);
            out.found = countResolvedAddrs(out.addrs);
            if (out.found == kNumExports) {
                out.method = "dlopen-path";
                out.error.clear();
                setResolveDiag(out, md.slua);
                return out;
            }
            if (n > 0) out.error += "; dlopen-path filled " + std::to_string(n);
        } else {
            out.error += "; dlopen(full-path,RTLD_NOLOAD)=null";
        }
    }
    // Probe namespace (chi chan doan, chay khi cac tier tren chua du 6).
    {
        const std::string probe = probeNamespace(md.slua.path, md.slua);
        std::lock_guard<std::mutex> lk(g_diagMu);
        g_namespaceProbe = probe;
    }
    setResolveDiag(out, md.slua);
    return out;
}

// Ghi dia chi da resolve vao cac con tro toan cuc + diagnostics.
void applyResolvedExports(const ExportResolve& r) {
    g_lua_gettop = reinterpret_cast<lua_gettop_fn>(r.addrs[0]);
    g_lua_settop = reinterpret_cast<lua_settop_fn>(r.addrs[1]);
    g_lua_type = reinterpret_cast<lua_type_fn>(r.addrs[2]);
    g_lua_loadstring = reinterpret_cast<luaL_loadstring_fn>(r.addrs[3]);
    g_lua_tolstring = reinterpret_cast<lua_tolstring_fn>(r.addrs[4]);
    g_lua_pcall_addr.store(reinterpret_cast<void*>(r.addrs[5]));
    g_exportsFound.store(r.found);
    std::vector<std::string> missing;
    for (int i = 0; i < kNumExports; ++i) {
        if (r.addrs[i] == 0) missing.emplace_back(kExportNames[i]);
    }
    std::lock_guard<std::mutex> lk(g_diagMu);
    g_exportsMissing = missing;
}

// --- RX capture o tang socket (them 2026-12-09) ----------------------------
// Port C++ cua lua_agent.js (hook recv/recvfrom/recvmsg/read cua libc):
// ghep TCP stream theo fd, tach goi 8085, cat JSON vao kho RX (xem
// rx_capture.h). Chi doc buf sau khi ham goc tra >0 byte; khong bao gio goi
// ham Lua / socket tu day; feed boc try/catch, mutex chi quanh map RX.
// Hook thu theo thu tu giong lua_pcall: PLT libil2cpp.so -> PLT libunity.so
// -> libc.so (ham goc trong libc), DUNG o lib dau tien thanh cong cho MOI
// ham (chi 1 hook/ham — hook 2 cho se goi replacement 2 lan / de quy).
//   recvmsg: lua_agent.js hook du phong (comment: C# Socket.Receive di
//   recvfrom); chua co bang chung live game dung recvmsg — bo dem
//   sockStats.recvmsg trong status se cho biet ham nao that su chay.
//   Doc lap voi hook lua_pcall: tryInstallSocketHooks() chay trong retryLoop
//   ke ca khi libslua chua xuat hien, va trong tryInstallHook() sau khi
//   ShadowHook init ok. That bai khong chan hook lua_pcall.

rx::RxCapture g_rx;

typedef ssize_t (*recv_fn)(int, void*, size_t, int);
typedef ssize_t (*recvfrom_fn)(int, void*, size_t, int, struct sockaddr*,
                               socklen_t*);
typedef ssize_t (*recvmsg_fn)(int, struct msghdr*, int);
typedef ssize_t (*read_fn)(int, void*, size_t);

recv_fn g_recv_orig = nullptr;
recvfrom_fn g_recvfrom_orig = nullptr;
recvmsg_fn g_recvmsg_orig = nullptr;
read_fn g_read_orig = nullptr;

// Moi replacement: goi ham goc truoc, neu tra >0 byte thi feed vao bo ghep.
// Khong log trong hot path; g_recv_orig==nullptr chi la phong thu (hook chi
// kich sau khi orig da dien — install se unhook neu orig null).
ssize_t hooked_recv(int fd, void* buf, size_t len, int flags) {
    if (g_recv_orig == nullptr) return -1;
    const ssize_t n = g_recv_orig(fd, buf, len, flags);
    if (n > 0 && buf != nullptr) {
        g_rx.countCall(rx::RxCapture::CallKind::kRecv);
        g_rx.feed(fd, static_cast<const uint8_t*>(buf),
                  static_cast<size_t>(n), true);
    }
    return n;
}

ssize_t hooked_recvfrom(int fd, void* buf, size_t len, int flags,
                        struct sockaddr* src, socklen_t* addrlen) {
    if (g_recvfrom_orig == nullptr) return -1;
    const ssize_t n = g_recvfrom_orig(fd, buf, len, flags, src, addrlen);
    if (n > 0 && buf != nullptr) {
        g_rx.countCall(rx::RxCapture::CallKind::kRecvfrom);
        g_rx.feed(fd, static_cast<const uint8_t*>(buf),
                  static_cast<size_t>(n), true);
    }
    return n;
}

ssize_t hooked_recvmsg(int fd, struct msghdr* msg, int flags) {
    if (g_recvmsg_orig == nullptr) return -1;
    const ssize_t n = g_recvmsg_orig(fd, msg, flags);
    if (n > 0 && msg != nullptr) {
        g_rx.countCall(rx::RxCapture::CallKind::kRecvmsg);
        // msghdr co the gom nhieu iovec: feed tung doan theo thu tu; bo
        // ghep theo fd tu noi cac doan (1 goi co the nam vat 2 iovec).
        size_t remaining = static_cast<size_t>(n);
        for (size_t i = 0; i < msg->msg_iovlen && remaining > 0; ++i) {
            const struct iovec& iov = msg->msg_iov[i];
            const size_t take =
                remaining < iov.iov_len ? remaining : iov.iov_len;
            if (take > 0 && iov.iov_base != nullptr) {
                g_rx.feed(fd, static_cast<const uint8_t*>(iov.iov_base),
                          take, true);
            }
            remaining -= take;
        }
    }
    return n;
}

ssize_t hooked_read(int fd, void* buf, size_t count) {
    if (g_read_orig == nullptr) return -1;
    const ssize_t n = g_read_orig(fd, buf, count);
    if (n > 0 && buf != nullptr) {
        g_rx.countCall(rx::RxCapture::CallKind::kRead);
        // read lan ca file: fullScan=false — chi quet 64KB dau nhu Frida.
        g_rx.feed(fd, static_cast<const uint8_t*>(buf),
                  static_cast<size_t>(n), false);
    }
    return n;
}

struct SockHookTarget {
    const char* mode;  // gia tri status khi target nay thanh cong
    const char* lib;
};
constexpr SockHookTarget kSockHookTargets[] = {
    {"plt-il2cpp", "libil2cpp.so"},
    {"plt-unity", "libunity.so"},
    {"libc", "libc.so"},
};
constexpr int kNumSockHookTargets =
    static_cast<int>(sizeof(kSockHookTargets) / sizeof(kSockHookTargets[0]));

struct SockFnHook {
    const char* name;
    void* replacement;
    void** origSlot;  // dia chi bien con tro ham goc
    std::string status;  // "not-tried" | "plt-il2cpp" | "plt-unity" | "libc" | "fail"
    bool hooked = false;
};

SockFnHook g_sockFns[] = {
    {"recv", reinterpret_cast<void*>(&hooked_recv),
     reinterpret_cast<void**>(&g_recv_orig), "not-tried", false},
    {"recvfrom", reinterpret_cast<void*>(&hooked_recvfrom),
     reinterpret_cast<void**>(&g_recvfrom_orig), "not-tried", false},
    {"recvmsg", reinterpret_cast<void*>(&hooked_recvmsg),
     reinterpret_cast<void**>(&g_recvmsg_orig), "not-tried", false},
    {"read", reinterpret_cast<void*>(&hooked_read),
     reinterpret_cast<void**>(&g_read_orig), "not-tried", false},
};
constexpr int kNumSockFns =
    static_cast<int>(sizeof(g_sockFns) / sizeof(g_sockFns[0]));

std::atomic<bool> g_sockHooked{false};
std::atomic<long long> g_lastSockAttemptMs{0};
std::atomic<int> g_sockLastErrno{0};
std::string g_sockLastErrmsg;  // bao ve boi g_diagMu (khai bao o duoi)

// 1 lan thu cai hook socket cho ca 4 ham (moi ham doc lap: ham nao cai duoc
// thi giu, ham chua duoc thi vong sau thu lai). force=true: bo qua throttle
// 3s (dung khi goi cung luc voi hook lua_pcall trong tryInstallHook);
// force=false: toi da 1 lan thu / 3s (dung trong retryLoop). Tra true neu
// du 4/4. Loi socket ghi rieng vao g_sockLastErrno/errmsg — KHONG dung
// recordHookError (de khong ghi de errno chan doan cua hook lua_pcall).
bool tryInstallSocketHooks(bool force) {
    if (g_sockHooked.load()) return true;
    const long long now = nowMs();
    if (!force) {
        const long long last = g_lastSockAttemptMs.load();
        if (last != 0 && now - last < 3000) return false;  // throttle 3s
    }
    g_lastSockAttemptMs.store(now);
    if (!ShadowHookSupport::ensureInitialized()) {
        const int err = shadowhook_get_errno();
        g_shadowhookInitRc.store(err);
        {
            std::lock_guard<std::mutex> lk(g_diagMu);
            g_sockLastErrno.store(err);
            const char* msg = shadowhook_to_errmsg(err);
            g_sockLastErrmsg = msg != nullptr ? msg : "";
        }
        LOGE("socket hooks: ShadowHook not initialized (errno=%d %s)", err,
             shadowhook_to_errmsg(err));
        return false;
    }
    const MapsDiag md = getMapsDiag();
    int done = 0;
    for (int f = 0; f < kNumSockFns; ++f) {
        SockFnHook& fn = g_sockFns[f];
        if (fn.hooked) {
            ++done;
            continue;
        }
        const std::string prevStatus = fn.status;
        bool attempted = false;
        for (int t = 0; t < kNumSockHookTargets; ++t) {
            const SockHookTarget& tgt = kSockHookTargets[t];
            // Gate bang MAPS (nhu hook lua_pcall): shadowhook_hook_sym_name
            // ben trong dung xDL nen tim duoc lib o namespace khac; chi co
            // libc.so la luon load nen khong can gate.
            bool libPresent = false;
            if (std::strcmp(tgt.lib, "libil2cpp.so") == 0) {
                libPresent = md.il2cpp;
            } else if (std::strcmp(tgt.lib, "libunity.so") == 0) {
                libPresent = md.unity;
            } else {
                libPresent = true;  // libc.so
            }
            if (!libPresent) continue;
            attempted = true;
            void* stub = nullptr;
            const bool ok = ShadowHookSupport::hookSymbol(
                tgt.lib, fn.name, fn.replacement, fn.origSlot, &stub);
            void* orig = *fn.origSlot;
            if (ok && stub != nullptr && orig != nullptr) {
                fn.hooked = true;
                fn.status = tgt.mode;
                ++done;
                LOGI("socket hook: %s via %s (%s, stub=%p orig=%p)", fn.name,
                     tgt.mode, tgt.lib, stub, orig);
                break;
            }
            // Truong hop lac: stub co nhung orig null -> go bo hook de
            // khong treo PLT/prologue vao replacement khong co ham goc.
            if (stub != nullptr) {
                shadowhook_unhook(stub);
                *fn.origSlot = nullptr;
            }
            const int err = shadowhook_get_errno();
            {
                std::lock_guard<std::mutex> lk(g_diagMu);
                g_sockLastErrno.store(err);
                const char* msg = shadowhook_to_errmsg(err);
                g_sockLastErrmsg = msg != nullptr ? msg : "";
            }
            // Chi log 1 lan khi ham chuyen sang "fail" (tranh spam logcat
            // moi 3s khi retry mai khong duoc); loi chi tiet van luu o
            // g_sockLastErrno/errmsg de status doc.
            if (prevStatus != "fail") {
                const char* msg = shadowhook_to_errmsg(err);
                LOGW("socket hook: %s via %s FAILED (errno=%d %s)", fn.name,
                     tgt.mode, err, msg != nullptr ? msg : "?");
            }
        }
        // attempted==false (lib chua load): giu "not-tried", vong sau thu lai.
        if (!fn.hooked && attempted) fn.status = "fail";
    }
    if (done == kNumSockFns) {
        g_sockHooked.store(true);
        LOGI("socket hooks ready: recv/recvfrom/recvmsg/read hooked");
        return true;
    }
    return false;
}

// 1 lan thu cai hook: resolve export (maps-elf truoc, fallback xdl /
// dlsym / dlopen-path) + thu cac target theo thu tu plt-il2cpp ->
// plt-unity -> plt-libslua -> addr, dung o target dau tien thanh cong.
// Tra true neu hook da cai (hoac da cai tu truoc). `handle` co the null
// (dlopen khong thay lib do namespace isolation) — khong chan resolve.
bool tryInstallHook(void* handle) {
    if (g_hooked.load()) return true;  // chong hook 2 lan
    const int attempt = g_hookAttempts.fetch_add(1) + 1;
    g_lastAttemptMs.store(nowMs());
    const MapsDiag md = getMapsDiag();
    g_libsluaInMaps.store(md.slua.present);
    // "Found" = thay trong maps HOAC dlopen thay (truoc day chi dlopen).
    g_libIl2cppFound.store(md.il2cpp ||
                           dlopen("libil2cpp.so", RTLD_NOLOAD) != nullptr);
    g_libUnityFound.store(md.unity ||
                          dlopen("libunity.so", RTLD_NOLOAD) != nullptr);
    if (md.slua.present) {
        g_libsluaBase.store(md.slua.base);
        g_libsluaRxBase.store(md.slua.rxBase);
    }
    g_libil2cppBase.store(md.il2cppInfo.base);
    g_libunityBase.store(md.unityInfo.base);
    LOGI("hook attempt %d: libslua maps=%s base=%s rx=%s il2cpp=%s unity=%s dlopenHandle=%p",
         attempt, md.slua.present ? "yes" : "no",
         hexAddr(md.slua.base).c_str(), hexAddr(md.slua.rxBase).c_str(),
         md.il2cpp ? "yes" : "no", md.unity ? "yes" : "no", handle);

    const ExportResolve r = resolveExportsNew(md, handle);
    LOGI("hook attempt %d: resolve method=%s found=%d/6 lua_pcall=%s base=%s",
         attempt, r.method.c_str(), r.found, hexAddr(r.addrs[5]).c_str(),
         hexAddr(md.slua.base).c_str());
    if (r.found != kNumExports) {
        LOGE("hook attempt %d: exports incomplete (%s), will retry", attempt,
             r.error.c_str());
        return false;
    }
    applyResolvedExports(r);
    LOGI("hook attempt %d: exports 6/6 via %s", attempt, r.method.c_str());

    // ShadowHook: Bcore da init 1 lan o JNI_OnLoad qua
    // ShadowHookSupport::ensureInitialized() (call_once). Chi kiem tra lai,
    // khong goi shadowhook_init truc tiep (goi lan 2 tra loi).
    if (!ShadowHookSupport::ensureInitialized()) {
        const int err = shadowhook_get_errno();
        g_shadowhookInitRc.store(err);
        recordHookError(err);
        LOGE("hook attempt %d: ShadowHook not initialized (errno=%d %s)",
             attempt, err, shadowhook_to_errmsg(err));
        return false;
    }
    g_shadowhookInitRc.store(0);

    // Socket RX hooks: cai cung luc voi hook lua_pcall (sau khi resolve
    // exports + ShadowHook init ok). Doc lap: lua that bai o vong sau van
    // thu lai qua retryLoop; socket that bai khong chan lua.
    tryInstallSocketHooks(true);

    for (int i = 0; i < kNumTargets; ++i) {
        const HookTarget& t = kHookTargets[i];
        // Gate bang MAPS (khong phai dlopen): shadowhook_hook_sym_name
        // ben trong dung shadowhook_dlopen/shadowhook_dlsym (xDL tu quet
        // dl_iterate_phdr/maps) nen tim duoc lib o namespace khac; gate
        // cu bang dlopen(RTLD_NOLOAD) bo qua oan cac target PLT khi
        // namespace bi cach ly (dung tinh huong live 09/12).
        bool libPresent = false;
        if (t.lib == nullptr) {
            libPresent = true;  // target "addr": khong can lib nao
        } else if (std::strcmp(t.lib, "libil2cpp.so") == 0) {
            libPresent = md.il2cpp;
        } else if (std::strcmp(t.lib, "libunity.so") == 0) {
            libPresent = md.unity;
        } else if (std::strcmp(t.lib, "libslua.so") == 0) {
            libPresent = md.slua.present;
        }
        if (!libPresent) {
            // Lib chua load — chua thu target nay, de vong sau.
            setTargetStatus(i, "not-loaded");
            LOGI("hook attempt %d: target %s skipped (lib not in maps yet)",
                 attempt, t.mode);
            continue;
        }
        void* stub = nullptr;
        bool ok = false;
        if (t.lib != nullptr) {
            ok = ShadowHookSupport::hookSymbol(
                t.lib, "lua_pcall",
                reinterpret_cast<void*>(&hooked_lua_pcall),
                reinterpret_cast<void**>(&g_lua_pcall_orig), &stub);
        } else {
            stub = shadowhook_hook_func_addr(
                g_lua_pcall_addr.load(),
                reinterpret_cast<void*>(&hooked_lua_pcall),
                reinterpret_cast<void**>(&g_lua_pcall_orig));
            ok = (stub != nullptr);
        }
        if (ok && stub != nullptr && g_lua_pcall_orig != nullptr) {
            setTargetStatus(i, "ok");
            {
                std::lock_guard<std::mutex> lk(g_modeMu);
                g_hookMode = t.mode;
            }
            g_hooked = true;
            LOGI("hook attempt %d: hooked lua_pcall via %s (stub=%p orig=%p resolve=%s pcall=%s)",
                 attempt, t.mode, stub,
                 reinterpret_cast<void*>(g_lua_pcall_orig),
                 r.method.c_str(), hexAddr(r.addrs[5]).c_str());
            return true;
        }
        // Truong hop lac: stub co nhung orig null -> go bo hook de khong
        // treo PLT/prologue vao replacement khong co ham goc.
        if (stub != nullptr) {
            LOGE("hook attempt %d: target %s gave stub but null orig; unhooking",
                 attempt, t.mode);
            shadowhook_unhook(stub);
            g_lua_pcall_orig = nullptr;
        }
        const int err = shadowhook_get_errno();
        recordHookError(err);
        setTargetStatus(i, "fail");
        const char* msg = shadowhook_to_errmsg(err);
        LOGW("hook attempt %d: target %s FAILED (errno=%d %s)", attempt,
             t.mode, err, msg != nullptr ? msg : "?");
    }
    std::string lastMsg;
    {
        std::lock_guard<std::mutex> lk(g_diagMu);
        lastMsg = g_lastHookErrmsg;
    }
    LOGE("hook attempt %d: all targets failed (last errno=%d %s); will retry",
         attempt, g_lastHookErrno.load(), lastMsg.c_str());
    return false;
}

// Thread retry: doi game load libslua.so (giong setInterval 500ms cua
// lua_agent.js). Co che chinh: quet /proc/self/maps — KHONG doi
// dlopen(RTLD_NOLOAD) nua vi linker namespace co the cach ly (live
// 09/12: dlopen tra null mai du lib da load). dlopen o day CHI de lay
// handle cho tier fallback dlsym; handle null khong chan gi ca.
// QUAN TRONG: KHONG return khi hook that bai — lap lai mai cho toi khi
// hook cai duoc (lib game co the load muon, e.g. game dang o login screen).
// 500ms chi dung trong luc doi libslua xuat hien trong maps; khi lib da
// co trong maps nhung resolve/hook that bai thi cho 3s moi vong day du
// (2-5s theo spec).
void retryLoop() {
    constexpr int kWaitLibMs = 500;
    constexpr int kRetryHookMs = 3000;
    int absentCount = 0;
    bool readyLogged = false;
    g_retryStarted.store(true);
    // Thoat chi khi CA hook lua_pcall VA hook socket deu cai duoc.
    // Socket hooks doc lap voi libslua nen thu moi vong (tu throttle 3s ben
    // trong tryInstallSocketHooks). Neu socket hooks khong bao gio cai duoc
    // (vd ShadowHook tu choi 1 ham), thread van lap moi 3s — re, chi log khi
    // trang thai doi — va hook lua_pcall van chay binh thuong.
    while (!g_hooked.load() || !g_sockHooked.load()) {
        // Dap moi vong (ca vong doi lib) de status phan biet duoc retry
        // thread con song hay da chet/nghen (xem retryAlive/lastRetryCheckMsAgo).
        g_lastRetryCheckMs.store(nowMs());
        tryInstallSocketHooks(false);
        const MapsDiag md = getMapsDiag();
        if (!md.slua.present) {
            // Log lan dau + moi ~10s (20 vong x 500ms), tranh spam logcat.
            if (absentCount % 20 == 0) {
                LOGI("waiting for libslua.so in maps (loaded .so: %d)",
                     md.soCount);
            }
            ++absentCount;
            std::this_thread::sleep_for(std::chrono::milliseconds(kWaitLibMs));
            continue;
        }
        // Lib da thay trong maps: dlopen chi de lay handle fallback, co the
        // null (namespace isolation) — tryInstallHook tu resolve bang maps-elf.
        void* handle = dlopen("libslua.so", RTLD_NOLOAD);
        g_libslua.store(handle);
        if (tryInstallHook(handle)) {
            if (!readyLogged) {
                std::string mode;
                {
                    std::lock_guard<std::mutex> lk(g_modeMu);
                    mode = g_hookMode;
                }
                LOGI("AntAuto ready: hookMode=%s", mode.c_str());
                readyLogged = true;
            }
        }
        if (!g_hooked.load() || !g_sockHooked.load()) {
            std::this_thread::sleep_for(std::chrono::milliseconds(kRetryHookMs));
        }
    }
}

}  // namespace

bool nativeInit() {
    bool expected = false;
    if (!g_initStarted.compare_exchange_strong(expected, true)) return true;
    try {
        std::thread(retryLoop).detach();
    } catch (...) {
        LOGE("failed to start retry thread");
        g_initStarted = false;
        return false;
    }
    return true;
}

std::string execLua(const std::string& code, int timeoutMs) {
    const int id = g_nextId.fetch_add(1);
    const auto t0 = std::chrono::steady_clock::now();
    auto item = std::make_shared<Pending>();
    item->id = id;
    item->code = code;
    {
        std::lock_guard<std::mutex> lk(g_queueMu);
        g_queue.push(item);
    }
    {
        std::unique_lock<std::mutex> lk(g_queueMu);
        const bool done = item->cv.wait_for(
            lk, std::chrono::milliseconds(timeoutMs),
            [&]() { return item->done; });
        const long ms = static_cast<long>(
            std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - t0).count());
        if (done) return item->resultJson;
        item->cancelled = true;
        std::string stage = "timeout";
        std::string error = "no lua_pcall on main thread within " +
            std::to_string(timeoutMs) + "ms (hooked=" +
            (g_hooked.load() ? "1" : "0") + " pcalls=" +
            std::to_string(g_pcallCount.load()) +
            " mainTid=" + std::to_string(g_mainTid.load()) + ")";
        if (!g_hooked.load()) {
            stage = "nohook";
            error = "lua_pcall hook not installed; " + error;
        }
        return resultJson(id, false, "", stage, error, ms);
    }
}

std::string rxQuery(int dest, int cmd) {
    return g_rx.queryJson(dest, cmd);
}

// Lay JSON goi RX (dest,cmd) da luu gan nhat (op LocalSocket "rxpacket"
// cua GuestAutoAgent, them cho kind `exec_rx`): chuoi JSON goi, rong neu
// chua thay. Chi doc kho RX, khong xoa (tinh "moi" do app xac dinh bang
// baseline counter). Da tong quat theo moi (dest,cmd) nhu rxQuery —
// rx_capture.h luu theo key "dest:cmd" tu dau, khong rieng (102,1).
std::string rxPacketQuery(int dest, int cmd) {
    return g_rx.packetJson(dest, cmd);
}

std::string statusJson() {
    std::string mode;
    {
        std::lock_guard<std::mutex> lk(g_modeMu);
        mode = g_hookMode;
    }
    size_t queued = 0;
    {
        std::lock_guard<std::mutex> lk(g_queueMu);
        queued = g_queue.size();
    }
    std::vector<std::string> missing;
    std::string lastErrmsg;
    std::string targets[kNumTargets];
    std::string resolveMethod;
    std::string namespaceProbe;
    std::string elfError;
    {
        std::lock_guard<std::mutex> lk(g_diagMu);
        missing = g_exportsMissing;
        lastErrmsg = g_lastHookErrmsg;
        for (int i = 0; i < kNumTargets; ++i) targets[i] = g_targetStatus[i];
        resolveMethod = g_resolveMethod;
        namespaceProbe = g_namespaceProbe;
        elfError = g_elfError;
    }
    void* libHandle = g_libslua.load();
    char addrBuf[32];
    std::snprintf(addrBuf, sizeof(addrBuf), "%p", libHandle);
    const long long lastAttempt = g_lastAttemptMs.load();
    const long long ago = lastAttempt == 0 ? -1 : (nowMs() - lastAttempt);
    // Quet maps 1 lan cho ca status (cache 2s): dung cho "libslua" (maps
    // thay lib la du, khong doi tryInstallHook chay truoc) va cac field
    // chan doan phia duoi.
    const MapsDiag md = getMapsDiag();

    std::string j = "{\"ok\":true";
    j += ",\"hooked\":" + std::string(g_hooked.load() ? "true" : "false");
    j += ",\"hookMode\":\"" + mode + "\"";
    // "libslua": true neu dlopen thay lib HOAC maps thay lib (tu 2026-12-09:
    // namespace isolation lam dlopen tra null du lib da load, nen chi doc
    // dlopen se bao sai false). Doc truc tiep tu maps vua quet — khong
    // phu thuoc tryInstallHook da chay lan nao chua.
    j += ",\"libslua\":" +
         std::string((libHandle != nullptr || md.slua.present)
                         ? "true"
                         : "false");
    // "exports" giu nguyen ngu nghia cu (6 = ca g_lua_pcall_orig da co, tuc
    // la hook da cai); "exportsFound" moi la so export dlsym duoc (0-6).
    j += ",\"exports\":" + std::to_string(
        (g_lua_gettop != nullptr) + (g_lua_settop != nullptr) + (g_lua_type != nullptr) +
        (g_lua_loadstring != nullptr) + (g_lua_tolstring != nullptr) +
        (g_lua_pcall_orig != nullptr ? 1 : 0));
    j += ",\"pcalls\":" + std::to_string(g_pcallCount.load());
    j += ",\"mainTid\":" + std::to_string(g_mainTid.load());
    j += ",\"queued\":" + std::to_string(queued);
    j += ",\"busy\":" + std::string(g_busy.load() ? "true" : "false");
    // Diagnostics moi (them vao, khong doi field cu).
    j += ",\"libsluaAddr\":";
    j += libHandle != nullptr ? "\"" + std::string(addrBuf) + "\"" : "null";
    j += ",\"libil2cppFound\":" +
         std::string(g_libIl2cppFound.load() ? "true" : "false");
    j += ",\"libunityFound\":" +
         std::string(g_libUnityFound.load() ? "true" : "false");
    j += ",\"exportsFound\":" + std::to_string(g_exportsFound.load());
    j += ",\"exportsMissing\":[";
    for (size_t i = 0; i < missing.size(); ++i) {
        if (i != 0) j += ",";
        j += "\"" + jsonEscape(missing[i]) + "\"";
    }
    j += "]";
    j += ",\"hookAttempts\":" + std::to_string(g_hookAttempts.load());
    j += ",\"lastHookErrno\":" + std::to_string(g_lastHookErrno.load());
    j += ",\"lastHookErrmsg\":\"" + jsonEscape(lastErrmsg) + "\"";
    j += ",\"hookAttemptsByTarget\":{";
    for (int i = 0; i < kNumTargets; ++i) {
        if (i != 0) j += ",";
        j += "\"" + std::string(kHookTargets[i].mode) + "\":\"" +
             jsonEscape(targets[i]) + "\"";
    }
    j += "}";
    j += ",\"shadowhookInitRc\":" + std::to_string(g_shadowhookInitRc.load());
    j += ",\"lastAttemptMsAgo\":" + std::to_string(ago);
    // loadedIl2cpp/loadedUnity o day doc tu maps, song bat ke hook thu chua.
    const long long lastRetry = g_lastRetryCheckMs.load();
    const long long retryAgo = lastRetry == 0 ? -1 : (nowMs() - lastRetry);
    // retryAlive: thread retry van lap (hook chua cai + thread vua check
    // trong 10s gan nhat). Khi hook da cai, thread da return nen false —
    // do la trang thai dung, khong phai loi.
    const bool retryAlive = !g_hooked.load() && g_retryStarted.load() &&
                            lastRetry != 0 && retryAgo >= 0 && retryAgo < 10000;
    j += ",\"loadedLuaLibs\":[";
    for (size_t i = 0; i < md.luaLibs.size(); ++i) {
        if (i != 0) j += ",";
        j += "\"" + jsonEscape(md.luaLibs[i]) + "\"";
    }
    j += "]";
    j += ",\"loadedIl2cpp\":" + std::string(md.il2cpp ? "true" : "false");
    j += ",\"loadedUnity\":" + std::string(md.unity ? "true" : "false");
    j += ",\"loadedSoCount\":" + std::to_string(md.soCount);
    j += ",\"mapsSample\":[";
    for (size_t i = 0; i < md.sample.size(); ++i) {
        if (i != 0) j += ",";
        j += "\"" + jsonEscape(md.sample[i]) + "\"";
    }
    j += "]";
    j += ",\"dlopenProbe\":{";
    for (int i = 0; i < kNumProbeNames; ++i) {
        if (i != 0) j += ",";
        j += "\"" + std::string(kDlopenProbeNames[i]) + "\":" +
             std::string(md.probe[i] ? "true" : "false");
    }
    j += "}";
    j += ",\"retryAlive\":" + std::string(retryAlive ? "true" : "false");
    j += ",\"lastRetryCheckMsAgo\":" + std::to_string(retryAgo);
    j += ",\"mapsOk\":" + std::string(md.ok ? "true" : "false");
    if (!md.ok) {
        j += ",\"mapsError\":\"" + jsonEscape(md.error) + "\"";
    }
    // Diagnostics resolve maps+ELF (them 2026-12-09). Tat ca deu optional
    // doi voi Kotlin cu: field moi chi them, khong doi field cu.
    // luaPcallAddr/libsluaBase/libsluaRxBase: hex "0x..." ("0x0" khi chua co).
    j += ",\"luaPcallAddr\":\"" +
         hexAddr(reinterpret_cast<uintptr_t>(g_lua_pcall_addr.load())) + "\"";
    j += ",\"libsluaBase\":\"" + hexAddr(g_libsluaBase.load()) + "\"";
    j += ",\"libsluaRxBase\":\"" + hexAddr(g_libsluaRxBase.load()) + "\"";
    j += ",\"libil2cppBase\":\"" + hexAddr(g_libil2cppBase.load()) + "\"";
    j += ",\"libunityBase\":\"" + hexAddr(g_libunityBase.load()) + "\"";
    j += ",\"resolveMethod\":\"" + jsonEscape(resolveMethod) + "\"";
    j += ",\"elfSymbolsFound\":" + std::to_string(g_elfSymbolsFound.load());
    j += ",\"namespaceProbe\":\"" + jsonEscape(namespaceProbe) + "\"";
    if (!elfError.empty()) {
        j += ",\"elfError\":\"" + jsonEscape(elfError) + "\"";
    }
    // RX capture (them 2026-12-09) — hop dong voi
    // GuestAutoProtocol.parseNativeStatus + GuestAutoAgent.rxStatusJson:
    // rxCount102_1 / rxLastMsAgo102_1 (-1 neu chua thay) / sockStats.
    // sockHook them: trang thai hook tung ham socket (chan doan them,
    // Kotlin bo qua field la).
    j += ",\"rxCount102_1\":" + std::to_string(g_rx.countFor(102, 1));
    j += ",\"rxLastMsAgo102_1\":" + std::to_string(g_rx.msAgoFor(102, 1));
    j += ",\"sockStats\":" + g_rx.statsJson();
    {
        std::string sockErrmsg;
        {
            std::lock_guard<std::mutex> lk(g_diagMu);
            sockErrmsg = g_sockLastErrmsg;
        }
        j += ",\"sockHook\":{";
        for (int i = 0; i < kNumSockFns; ++i) {
            if (i != 0) j += ",";
            j += "\"" + std::string(g_sockFns[i].name) + "\":\"" +
                 jsonEscape(g_sockFns[i].status) + "\"";
        }
        j += ",\"lastErrno\":" + std::to_string(g_sockLastErrno.load());
        j += ",\"lastErrmsg\":\"" + jsonEscape(sockErrmsg) + "\"";
        j += "}";
    }
    j += "}";
    return j;
}

}  // namespace antauto

// --- JNI bridge (GuestAutoAgent.kt, Kotlin object) ---------------------------
// Dang ky tuong minh qua RegisterNatives (goi tu JNI_OnLoad cua
// libblackbox.so) thay vi lazy lookup theo ten Java_*: Bcore bien dich voi
// -fvisibility=hidden + -Wl,--gc-sections nen symbol lookup co the bi strip.
namespace {

jboolean nativeInitImpl(JNIEnv* /*env*/, jobject /*thiz*/) {
    return antauto::nativeInit() ? JNI_TRUE : JNI_FALSE;
}

jstring nativeExecLuaImpl(JNIEnv* env, jobject /*thiz*/,
                          jstring code, jint timeoutMs) {
    if (code == nullptr) return env->NewStringUTF("{\"ok\":false,\"stage\":\"bad_request\",\"error\":\"null code\"}");
    const char* utf = env->GetStringUTFChars(code, nullptr);
    if (utf == nullptr) return env->NewStringUTF("{\"ok\":false,\"stage\":\"jni\",\"error\":\"GetStringUTFChars failed\"}");
    std::string codeStr(utf);
    env->ReleaseStringUTFChars(code, utf);
    std::string out = antauto::execLua(codeStr, static_cast<int>(timeoutMs));
    return env->NewStringUTF(out.c_str());
}

jstring nativeStatusImpl(JNIEnv* env, jobject /*thiz*/) {
    return env->NewStringUTF(antauto::statusJson().c_str());
}

jstring nativeRxImpl(JNIEnv* env, jobject /*thiz*/, jint dest, jint cmd) {
    std::string out =
        antauto::rxQuery(static_cast<int>(dest), static_cast<int>(cmd));
    return env->NewStringUTF(out.c_str());
}

jstring nativeRxPacketImpl(JNIEnv* env, jobject /*thiz*/, jint dest,
                           jint cmd) {
    std::string out = antauto::rxPacketQuery(static_cast<int>(dest),
                                             static_cast<int>(cmd));
    return env->NewStringUTF(out.c_str());
}

}  // namespace

namespace antauto {

bool registerNatives(JNIEnv* env) {
    static const JNINativeMethod kMethods[] = {
        {"nativeInit", "()Z", reinterpret_cast<void*>(&nativeInitImpl)},
        {"nativeExecLua", "(Ljava/lang/String;I)Ljava/lang/String;",
         reinterpret_cast<void*>(&nativeExecLuaImpl)},
        {"nativeStatus", "()Ljava/lang/String;",
         reinterpret_cast<void*>(&nativeStatusImpl)},
        {"nativeRx", "(II)Ljava/lang/String;",
         reinterpret_cast<void*>(&nativeRxImpl)},
        {"nativeRxPacket", "(II)Ljava/lang/String;",
         reinterpret_cast<void*>(&nativeRxPacketImpl)},
    };
    jclass clazz = env->FindClass("vn/antcontainer/GuestAutoAgent");
    if (clazz == nullptr) {
        LOGE("RegisterNatives: GuestAutoAgent class not found");
        return false;
    }
    const bool ok = env->RegisterNatives(
        clazz, kMethods, static_cast<int>(sizeof(kMethods) / sizeof(kMethods[0]))) == JNI_OK;
    env->DeleteLocalRef(clazz);
    if (ok) LOGI("GuestAutoAgent natives registered");
    return ok;
}

}  // namespace antauto
