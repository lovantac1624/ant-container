#pragma once
// Ant Auto guest-side Lua executor (MVP, Option D) — bien dich cung
// libblackbox.so (Bcore/src/main/cpp/CMakeLists.txt), khong phai lib rieng:
// AGP khong dua prefab shadowhook/xdl xuong CMake cua module app.
//
// Chay TRONG process game: resolve 6 export Lua roi hook lua_pcall de bat
// lua_State* + main thread id, chay hang doi Lua trong onLeave chi khi dung
// thread (mau lua_agent.js). JNI bridge cho GuestAutoAgent.kt.
//
// Resolve export (tu 2026-12-09): PHUONG PHAP CHINH la maps+ELF — quet
// /proc/self/maps lay duong dan day du + load base cua libslua.so, doc file
// .so tren disk, parse ELF (.dynsym, fallback .symtab / PT_DYNAMIC) lay
// st_value, cong load base (start mapping thap nhat, KHONG phai start
// segment r-xp) = dia chi ham that. Fallback: xdl (namespace-independent),
// roi dlsym tren handle dlopen(RTLD_NOLOAD), roi dlopen full-path
// RTLD_NOLOAD (khong load ban copy moi, verify dia chi trong maps).
// Ly do: dlopen(RTLD_NOLOAD) tra null du lib da load — lib game o linker
// namespace khac namespace cua libblackbox.so (live 09/12).
//
// Hook thu theo thu tu, dung o target dau tien thanh cong (chi 1 hook):
//   (a) PLT libil2cpp.so ("plt-il2cpp") — phia Unity IL2CPP goi lua_pcall
//       qua PLT, day la duong goi that su chay;
//   (b) PLT libunity.so ("plt-unity");
//   (c) PLT libslua.so ("plt-libslua") — Lua goi noi bo bang nhanh truc
//       tiep nen PLT cua chinh libslua co the khong bao gio kich;
//   (d) dia chi ham ("addr") — patch prologue (giong Frida), dia chi lay
//       tu maps+ELF. Cac target PLT gate bang su hien dien trong maps
//       (khong gate bang dlopen nua): shadowhook_hook_sym_name ben trong
//       dung shadowhook_dlopen/dlsym (xDL, tu quet phdr/maps) nen khong
//       ket namespace nhu dlopen.
// retryLoop KHONG BAO GIO return khi hook that bai: lap lai moi 3s cho
// toi khi hook cai duoc (500ms chi trong luc doi libslua xuat hien
// trong maps).
// ShadowHook init 1 lan o Bcore JNI_OnLoad (ShadowHookSupport::
// ensureInitialized); khong goi shadowhook_init truc tiep.
//
// statusJson() tra cac field cu (hooked/hookMode/libslua/exports/pcalls/
// mainTid/queued/busy) + diagnostics moi: libsluaAddr, libil2cppFound,
// libunityFound, exportsFound, exportsMissing, hookAttempts,
// lastHookErrno, lastHookErrmsg, hookAttemptsByTarget, shadowhookInitRc,
// lastAttemptMsAgo + chan doan maps/dlopen (2026-12-09): loadedLuaLibs,
// loadedIl2cpp, loadedUnity, loadedSoCount, mapsSample, dlopenProbe,
// retryAlive, lastRetryCheckMsAgo, mapsOk, mapsError + resolve maps+ELF
// (2026-12-09): luaPcallAddr, libsluaBase, libsluaRxBase, libil2cppBase,
// libunityBase (hex "0x...", "0x0" khi chua co), resolveMethod
// ("maps-elf" | "xdl" | "dlsym" | "dlopen-path" | "none"), elfSymbolsFound
// (0-6), namespaceProbe ("not-tried" neu chua thu android_dlopen_ext),
// elfError (chi co khi resolve loi).
// loadedIl2cpp/loadedUnity doc tu /proc/self/maps (song bat ke hook thu
// chua); libil2cppFound/libunityFound la maps HOAC dlopen trong
// tryInstallHook. "libslua" = dlopen thay HOAC maps thay (truoc day chi
// dlopen — bao sai false khi namespace bi cach ly).
//
// Hook socket RX (them 2026-12-09, xem rx_capture.h + antauto.cpp):
// hook recv/recvfrom/recvmsg/read cua libc qua ShadowHookSupport::
// hookSymbol, thu theo thu tu PLT libil2cpp.so -> PLT libunity.so ->
// libc.so (ham goc), dung o lib dau tien thanh cong cho moi ham; ghep TCP
// stream theo fd, tach goi 8085 (magic 91 20 13 14), cat JSON vao kho RX.
// Cai cung luc voi hook lua_pcall (trong retryLoop / tryInstallHook) nhung
// doc lap: lua that bai van thu hook socket, va nguoc lai.
// retryLoop thoat chi khi CA hook lua_pcall VA hook socket deu cai duoc;
// neu socket hooks khong bao gio cai duoc, thread van lap moi 3s (re, chi
// log khi trang thai doi) va hook lua van chay binh thuong.
//
// Luu y: khong goi bat ky ham Lua nao tu thread socket — moi exec deu
// duoc day qua hang doi va chay tren Lua main thread.
#include <jni.h>
#include <string>

namespace antauto {

// Khoi dong thread retry: doi libslua.so xuat hien, resolve export, cai hook.
// Tra true neu thread da chay (khong phai hook da cai — xem statusJson).
bool nativeInit();

// Exec 1 doan Lua, cho ket qua toi da timeoutMs. Tra chuoi JSON:
// {"id":N,"ok":true,"result":"...","ms":M} hoac {"id":N,"ok":false,
// "stage":"load|pcall|timeout|nohook","error":"...","ms":M}
std::string execLua(const std::string& code, int timeoutMs);

// Trang thai hien tai dang JSON (hook/pcalls/mainTid/queued/...) + RX:
// rxCount102_1 (int, so goi (102,1) da thay), rxLastMsAgo102_1 (long, ms tu
// goi (102,1) cuoi toi nay, -1 neu chua thay), sockStats (object:
// recv/recvfrom/read/recvmsg/magicHits/pkts/exInvalid/exShort),
// sockHook (object them: trang thai hook tung ham socket + lastErrno/
// lastErrmsg — Kotlin bo qua field la).
std::string statusJson();

// Ho i counter goi RX da thay cho 1 (dest,cmd) — chi doc, khong chay Lua,
// khong gui lenh game. Tra JSON:
// {"ok":true,"found":<bool>,"count":<int>,"msAgo":<long>,"hasJson":<bool>}
// (found = da tung thay goi dest:cmd; count = so goi da nhan; msAgo = ms tu
// goi cuoi toi nay, -1 neu chua thay; hasJson = co JSON goi luu hay khong).
// Op LocalSocket "rx" cua GuestAutoAgent dung ham nay qua JNI nativeRx
// cho MOI (dest,cmd) (tu 2026-12-09; truoc do Kotlin chi hoi (102,1)).
// Lay JSON goi RX (dest,cmd) da luu gan nhat (op "rxpacket", kind
// `exec_rx`): chuoi JSON goi, rong neu chua thay; chi doc, khong xoa.
std::string rxQuery(int dest, int cmd);
std::string rxPacketQuery(int dest, int cmd);

// Dang ky 5 ham native cho GuestAutoAgent (goi tu JNI_OnLoad cua
// libblackbox.so — BoxCore.cpp). Dang ky tuong minh thay vi lookup theo
// ten, vi Bcore bien dich voi -fvisibility=hidden + --gc-sections.
bool registerNatives(JNIEnv* env);

}  // namespace antauto
