# Ant Container

Ứng dụng thử nghiệm chạy nhiều vùng dữ liệu của Ant Legion, dựa trên engine BlackBox. Giao diện chính là nút nổi; mỗi vùng có tài khoản, phiên đăng nhập, mã nhận dạng và dữ liệu riêng.

## Sử dụng

- Mở app, cấp quyền hiển thị trên ứng dụng khác theo hướng dẫn nếu cần.
- Chọn game đã cài một lần, dùng dấu `+` để thêm vùng và chuẩn bị dịch vụ Google.
- Vùng chưa có phiên riêng sẽ vào game bằng tài khoản khách. Chọn Google/email bên trong game khi muốn. Vùng đã đăng nhập giữ phiên của chính vùng đó.
- `Tắt` dừng vùng và chuyển về danh sách chưa mở; không xóa tài khoản hay dữ liệu.
- Việc cấp quyền đa cửa sổ thực hiện thủ công. App không tự chạy lệnh root.

Đã kiểm tra chủ yếu với VMOS Cloud Android 13 và Ant Legion 7.1.199; không khẳng định tương thích mọi máy hoặc mọi bản cập nhật SDK game.

## Kiến trúc Hệ thống

```mermaid
flowchart TD
    subgraph HostSystem["Android Host OS (API 26-37 / VMOS Cloud)"]
        OS_ART["ART Runtime & Kernel (libc, binder)"]
        OS_GMS["Google Play Services & System Daemons"]
    end

    subgraph AntContainerApp["App Module (:container)"]
        UI_Layer["Floating Bubble UI & FloatingMenuView"]
        Win_Mgr["Multi-Window & RegionWindowPlacement"]
        Coord_Mgr["RegionSessionCoordinator & Launch/Stop Queue"]
        Auto_Click["AntAutoClickService (Accessibility)"]
        Diag_Mgr["LaunchDiagnostics & DiagnosticLogFiles"]
    end

    subgraph BlackBoxEngine["Virtualisation Engine (:Bcore)"]
        subgraph Hook_Layer["Hook & Native Core"]
            JNI_Core["NativeCore (PLT libc hooks, getuid spoof)"]
            HiddenApi["HiddenApi Bypass (Soft policy targetSdk=28)"]
            ArtMethodFix["ArtMethod Offset Tables (API 34-37)"]
        end
        subgraph V_Services["Virtual Framework Services"]
            BPM["BPackageManager & GmsSignaturePassthrough"]
            BAM["BActivityManager & Process Manager"]
            BAccount["BAccountManager (Region Account Isolation)"]
            V_Storage["IO Redirection & Sandboxed App Storage"]
        end
    end

    subgraph SupportingModules["Supporting Modules"]
        BR["black-reflection (Type-safe Reflection Shims)"]
        BC["compiler (Annotation Processor)"]
    end

    subgraph GuestSandbox["Guest Sandbox (Per-Region Game Instance)"]
        Game_Inst["Game Process (Ant Legion / Guest App)"]
        Game_Storage["Isolated Data (SharedPrefs, SQLite, Token, Android ID)"]
        Shared_Storage["Shared Read-Only Assets (APK, OBB, AssetBundles)"]
    end

    UI_Layer --> Coord_Mgr
    Coord_Mgr --> BAM
    Coord_Mgr --> BAccount
    Win_Mgr --> UI_Layer
    Auto_Click -.-> Game_Inst

    BAM --> JNI_Core
    BPM --> V_Storage
    BR --> BlackBoxEngine
    BC --> BR

    JNI_Core <--> OS_ART
    BPM <--> OS_GMS

    BAM --> Game_Inst
    V_Storage --> Game_Storage
    V_Storage -.-> Shared_Storage
```

### Các module thành phần:
- `:container` — Module ứng dụng chính chịu trách nhiệm quản lý cửa sổ nổi (Floating Bubble), điều phối phiên vùng (Region Session Coordination), quản lý hàng đợi tiến trình (Launch/Stop Queue) và dịch vụ hỗ trợ AutoClick.
- `:Bcore` — Lõi ảo hóa BlackBox đã được patch để tương thích với Android 14–17 (API 34–37), bao gồm giả lập Binder, Package/Activity Manager ảo, và chuyển hướng file I/O.
- `:black-reflection` — Lớp shim phản chiếu kiểu an toàn (type-safe reflection) để truy cập các API ẩn của hệ điều hành Android.
- `:compiler` — Annotation processor sinh mã tự động cho black-reflection trong thời gian biên dịch.

## Dữ liệu dùng chung

Chia sẻ APK/thư viện ở cấp gói, gói tài nguyên ABAsset/OBB và các tập tài nguyên âm thanh/video/IL2CPP đã được kiểm tra. Giữ riêng SharedPreferences, cơ sở dữ liệu, cookie, token, tài khoản Google, dữ liệu SDK và mã nhận dạng từng vùng.

Các thư mục Google có thể ghi như module Chimera, font và dữ liệu xác thực vẫn phải tách riêng. Không dùng hardlink hay trỏ chung toàn bộ dữ liệu Google để tiết kiệm dung lượng.

## Build

Yêu cầu JDK 17, Android SDK 36, Build Tools 36.1.0 và NDK 27.0.12077973. Chỉ module `container` tạo ứng dụng; các module phụ thuộc là `Bcore`, `black-reflection`, `compiler`.

```powershell
.\gradlew.bat -I tools/build-debug.init.gradle :container:assembleDebug
```

APK: `container/build/outputs/apk/debug/container-debug.apk`.

Đây là bản cài trực tiếp phục vụ tương thích VMOS, `targetSdk=28`, `minSdk=26`, ABI arm64-v8a. Chưa chuyển sang cấu hình phát hành Google Play.

## Kiểm tra và lịch sử

Xem [DEVELOPMENT.md](DEVELOPMENT.md) để chạy kiểm tra và [CHANGELOG.md](CHANGELOG.md) để tra cứu chi tiết lịch sử kỹ thuật, các tối ưu hóa và rà soát chức năng qua từng phiên bản từ v0.95 đến v0.120. Tài liệu BlackBox gốc và hướng dẫn cũ được giữ ở [docs/upstream](docs/upstream); các lệnh build module demo `:app` trong đó không áp dụng cho app hiện tại. Mã ngừng dùng được lưu ngoài cây biên dịch trong `build/retired-source-0.112` và bản sao ZIP tương ứng.

Engine và các thư viện bên thứ ba giữ thông tin bản quyền/giấy phép gốc; xem [LICENSE](LICENSE) và [README gốc](docs/upstream/README.md).
