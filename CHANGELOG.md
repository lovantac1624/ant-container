# Lịch sử Thay đổi & Hồ sơ Kỹ thuật (Changelog & Technical History) — Ant Container

Tài liệu này tổng hợp toàn bộ lịch sử phát triển, báo cáo kiểm tra, rà soát mã nguồn (code review), tối ưu hóa hiệu năng/bộ nhớ và các nghiên cứu kỹ thuật chuyên sâu của dự án **Ant Container** từ phiên bản v0.95 đến phiên bản v0.120.

---

## Mục lục

1. [v0.120 — Process Guard & Tiêu Chuẩn Kỹ Thuật (Hiện tại)](#v0120--process-guard--tiêu-chuẩn-kỹ-thuật-2026-11-12)
2. [v0.119 — Giao Diện Bảng Nổi & Đồng Bộ Tiêu Đề Cửa Sổ](#v0119--giao-diện-và-tên-cửa-sổ-2026-11-08)
3. [v0.118 — Đánh Giá Toàn Diện Chức Năng & Hiệu Năng Runtime](#v0118--đánh-giá-chức-năng-và-hiệu-năng-2026-11-08)
4. [v0.117 — Khắc Phục Lỗi Crash Google Play Services Trên Thiết Bị Thật](#v0117--sửa-lỗi-crash-google-trên-máy-thật-2026-11-08)
5. [v0.116 — Ghi Nhớ Tọa Độ & Kích Thước Cửa Sổ Riêng Từng Vùng](#v0116--ghi-nhớ-vị-trí-cửa-sổ-từng-vùng-2026-11-08)
6. [v0.115 — Hỗ Trợ Đa Cửa Sổ Đồng Thời (Multi-Window 4+ Tasks)](#v0115--chạy-nhiều-cửa-sổ-đồng-thời-2026-11-08)
7. [v0.114 & v0.113 — Tối Ưu Cử Chỉ Vuốt & Cơ Chế Đóng Bảng Nổi](#v0114--v0113--tối-ưu-cử-chỉ-và-cơ-chế-đóng-bảng-nổi-2026-11-08)
8. [v0.112 — Dọn Dẹp Mã Nguồn, Loại Bỏ Dead Hooks & Tối Ưu Dung Lượng (Giảm 66% APK)](#v0112--dọn-mã-và-đánh-giá-dữ-liệu-dùng-chung-2026-11-08)
9. [v0.111 — Sửa Nút Tắt & Đồng Bộ Danh Sách Vùng Đang Chạy](#v0111--sửa-nút-tắt-và-danh-sách-đang-chạy-2026-11-07)
10. [v0.110 — Rà Soát Khởi Tạo Danh Tính Vùng Đồng Thời & Bảo Toàn Phiên Đăng Nhập](#v0110--rà-soát-luồng-đăng-nhập-và-khóa-danh-tính-2026-11-07)
11. [v0.109 — Tối Ưu Khởi Động Tài Khoản Khách Lần Đầu](#v0109--khởi-động-tài-khoản-khách-lần-đầu-2026-11-07)
12. [v0.108 — Cô Lập Danh Tính Nhận Dạng RiverSDK & Android ID Từng Vùng](#v0108--cô-lập-danh-tính-sdk-và-android-id-2026-11-07)
13. [v0.107 — Phân Tích & Ngăn Chặn Lỗi Ghi Đè Tài Khoản Game Khởi Động](#v0107--phân-tích-và-sửa-lỗi-ghi-đè-tài-khoản-khi-mở-game-2026-11-07)
14. [v0.106 — Sửa Lỗi Tự Sao Chép Tài Khoản Trong BAccountManagerService](#v0106--sửa-lỗi-sao-chép-tài-khoản-vùng-2026-11-07)
15. [v0.105 — Tối Ưu Hóa Vòng Đời Tiến Trình & Hàng Đợi Khởi Chạy](#v0105--tối-ưu-vòng-đời-và-dọn-tiến-trình-google-2026-11-07)
16. [v0.104 — Tối Ưu Hóa Bộ Nhớ Lưu Trữ & Chia Sẻ Tài Nguyên IL2CPP](#v0104--tối-ưu-lưu-trữ-và-chia-sẻ-il2cpp-2026-11-07)
17. [v0.95 — Rà Soát An Toàn Toàn Diện Module Container](#v095--rà-soát-toàn-diện-module-container-2026-11-07)
18. [Chuyên Đề Kỹ Thuật: Khảo Sát & Đánh Giá Tái Sử Dụng Từ VipMod / PremiBox 3.1.691](#chuyên-đề-kỹ-thuật-đánh-giá-tái-sử-dụng-từ-vipmodpremibox)

---

## [v0.120] — Process Guard & Tiêu Chuẩn Kỹ Thuật (2026-11-12)

Phiên bản nâng cấp hạ tầng toàn diện hướng tới độ tin cậy chuẩn công nghiệp (Peak Engineering Standard):

### Tính năng & Cải tiến Hạ tầng
- **Kiến trúc tài liệu chuẩn hóa ADR (Architecture Decision Records):**
  - `ADR-0001`: Duy trì chính sách mềm `targetSdkVersion = 28` cho virtual engine.
  - `ADR-0002`: Chuẩn hóa duy nhất ABI `arm64-v8a` cho module container.
  - `ADR-0003`: Cơ chế 2 tầng userspace UID spoofing & GMS signature passthrough.
  - `ADR-0004`: Thiết kế nghiên cứu cầu nối nhân Kernel Companion & ptrace injection cho Milestone 2.
- **Chính sách bảo mật & Kiểm toán độc lập:** Thiết lập `SECURITY.md` làm rõ ranh giới sandbox, cơ chế phân quyền, tính an toàn của `AccessibilityService`, các BroadcastReceivers `android:exported="false"`, và quy trình tiết lộ lỗ hổng có trách nhiệm.
- **CI/CD Tự động hóa hoàn chỉnh:**
  - Quy trình GitHub Actions `.github/workflows/build-container.yml` chạy lint, test và build APK tự động.
  - Quy trình release tự động gắn thẻ, ký APK và phát hành artifacts.
  - Branch protection rules và bộ template Issue / Pull Request chuẩn hóa.
- **Quy tắc dọn tiến trình mồ côi & phòng chống crash-loop:**
  - Hoàn thiện test suite tự động kiểm tra thu hồi slot tiến trình mồ côi (`run_orphan_reclaim_test.py`).
  - Bảo vệ PID khi hệ điều hành Android tái sử dụng PID cho tiến trình khác.

---

## [v0.119] — Giao Diện và Tên Cửa Sổ (2026-11-08)

### Thay đổi Giao diện & Trải nghiệm Người dùng
- **Bảng nổi (Floating Panel):**
  - Thống nhất bảng màu xanh đen hiện đại, tăng độ tương phản và thẩm mỹ.
  - Tên vùng hiển thị đủ chiều ngang, có nhãn trạng thái riêng biệt.
  - Nhóm nút thao tác: **Mở** / **Cửa sổ** / **Tắt** phân biệt rõ ràng bằng màu sắc và biểu tượng.
  - Các vùng chưa mở giữ nút tạo shortcut màn hình chính và nút xóa; icon gọn gàng, có mô tả trợ năng/tooltip. Vùng đang chạy ẩn 2 nút này để tránh thao tác nhầm.
  - **Header:** Hiển thị trực quan số lượng `ĐANG CHẠY (x)` / `CHƯA MỞ (y)` / `TỔNG SỐ VÙNG`.
  - **Footer:** Ba nút tiện ích `Thu tất cả`, `Tắt tất cả`, `Thoát` bố trí chung một hàng cân đối.
  - Chiều cao danh sách tự động tính toán dựa trên kích thước màn hình thực tế và tự co giãn để không bị che khuất khi bàn phím ảo mở ra.

### Đồng bộ Tên Cửa sổ Riêng Biệt
- Thanh tiêu đề cửa sổ game lấy chính xác tên tùy chỉnh từ host, không đọc nhầm `regions_v1` trong dữ liệu riêng của game.
- Host truyền tên qua BroadcastReceiver nội bộ bảo mật (`exported="false"`); tiến trình game chỉ tiếp nhận tên khớp với đúng region ID hiện tại của nó.
- Khi một vùng được đăng ký hoặc người dùng đổi tên trong bảng nổi, host tự động phát broadcast cập nhật ngay lập tức lên các thanh tiêu đề cửa sổ đang hoạt động mà không cần khởi động lại game.
- Vùng chưa được đặt tên riêng sẽ tự động dùng tên mặc định theo danh sách của container.

### Xác minh & Kiểm thử (VMOS Cloud Android 13)
- Build sạch offline, lint 0 errors, chữ ký APK verified.
- Cài đặt trực tiếp bản 119 trên VMOS. Tên vùng chứa ký tự Unicode (tiếng Việt có dấu) của vùng 8 hiển thị chính xác hoàn toàn.
- Đổi tên trực tiếp trong bảng nổi từ `NamAnt1` sang `UI-Test-1`, tiêu đề cửa sổ cập nhật tức thì. Khôi phục lại tên cũ cũng cập nhật ngay lập tức.
- Nút `×` và phím `Back` đóng bảng nổi chuẩn xác.
- Artifacts: `AntContainer-0.119-clean-ui-arm64.apk`.

---

## [v0.118] — Đánh Giá Chức Năng và Hiệu Năng (2026-11-08)

Rà soát toàn diện luồng điều khiển trong container và các thành phần engine liên quan: vòng đời tiến trình, bảng nổi, đa cửa sổ, tài nguyên dùng chung, đăng nhập tài khoản và cô lập dữ liệu.

### 3 Lỗi Tiềm Ẩn Được Phát Hiện & Khắc Phục
1. **Khóa dọn record tiến trình nhầm PID khi hệ điều hành tái sử dụng PID:**
   - *Nguyên nhân:* Khi một tiến trình game chết bất ngờ, Android có thể cấp phát lại chính số PID đó cho một tiến trình khác (hoặc một vùng khác mở ngay sau đó). Hàm `BProcessManagerService.killProcessLocked` cũ chỉ tìm và xóa theo PID, dẫn đến nguy cơ xóa nhầm record quản lý của tiến trình mới đang sống.
   - *Khắc phục:* Sửa cơ chế dọn dẹp để so khớp đồng thời cặp khóa `(userId, packageName)` cùng với PID. Bổ sung test hồi quy độc lập trong `tools/tests/run_process_cleanup_test.py`.
2. **Gỡ listener trạng thái cửa sổ muộn gây rò rỉ bộ nhớ (Memory Leak):**
   - *Nguyên nhân:* `RegionWindowState` đăng ký observer theo dõi thay đổi kích thước cửa sổ task game. Khi Activity của game bị destroy, observer không được giải phóng ngay mà chờ tới khi GC thu hồi weak reference.
   - *Khắc phục:* Bổ sung phương thức hủy đăng ký tường minh trong sự kiện `onActivityDestroyed` của host.
3. **Hàng đợi mở vùng không giải phóng khi Activity chính bị hủy:**
   - *Nguyên nhân:* Nếu người dùng thoát hoàn toàn ứng dụng container trong khi đang có một thao tác mở vùng nằm trong hàng đợi chờ controller bận, Runnable chờ vẫn tiếp tục giữ tham chiếu tới context cũ.
   - *Khắc phục:* Bổ sung hàm `destroy()` cho `RegionSessionCoordinator` để hủy bỏ toàn bộ Runnable đang chờ và giải phóng cờ bận.

### Phân Tích Thực Nghiệm Về Bộ Nhớ RAM & Khả Năng Chịu Tải

| Thành phần tiến trình | Mức tiêu thụ RAM đo thực tế (PSS) | Đặc điểm & Khả năng tối ưu |
|---|---|---|
| **Tiến trình Game (Ant Legion)** | ~400 – 600 MiB PSS / vùng | Chứa toàn bộ Unity Engine, Mono/IL2CPP runtime, OpenGL/Vulkan texture context, heap C# và luồng logic game. **Không thể chia sẻ bộ nhớ heap này giữa các vùng** vì mỗi tài khoản game cần bộ nhớ độc lập. |
| **Tiến trình Google Play Services** | ~140 – 180 MiB PSS / vùng | Chạy các dịch vụ xác thực tài khoản Google, GMS broker và Chimera client. Đã tối ưu dọn dẹp sạch tiến trình này ngay khi đóng vùng (`Tắt`). |
| **Tiến trình Container Host UI** | ~40 – 70 MiB PSS | Quản lý bảng nổi, cửa sổ nổi và điều phối các phiên. Rất nhẹ. |

#### Khuyến nghị Vận hành Thực tế:
- **Ngưỡng tải an toàn:** Trên môi trường máy ảo đám mây (VMOS Cloud) cấu hình thông thường (4GB RAM khả dụng cho Android), số lượng cửa sổ game hoạt động đồng thời mượt mà tối ưu là **2 đến 3 cửa sổ**. Mở từ 4 cửa sổ trở lên tổng dung lượng PSS thực tế vượt ngưỡng 2.5–3.0 GB, dễ dẫn đến hiện tượng kernel LMK (Low Memory Killer) tự động tiêu diệt bớt tiến trình game chạy ngầm.
- **Dữ liệu chia sẻ vs Dữ liệu cô lập:** Chia sẻ file APK, asset bundle (ABAsset) và thư viện native giúp tiết kiệm rất lớn dung lượng ổ cứng (Storage) và chia sẻ Page Cache của Linux kernel; tuy nhiên **không thể** dùng chung bộ nhớ SQLite, SharedPreferences, Auth Token hoặc Google Account giữa các vùng vì sẽ vi phạm nguyên tắc cô lập tài khoản.
- Không dùng chung database/token/tài khoản Google để đổi lấy RAM: sẽ phá vỡ yêu cầu độc lập tài khoản của người dùng.

### Xác minh & Kiểm thử
- Build sạch offline, lint 0 errors, 43 warnings có kiểm soát.
- 14 chương trình kiểm tra host check đạt: 7 container logic, 3 account/identity isolation, 1 process cleanup (`run_process_cleanup_test.py`), 2 split/storage, 1 Google routing scope.
- Chạy đồng thời 4 vùng freeform trên VMOS Cloud Samsung SM-G990W. Giết tiến trình PID vùng 8 bằng lệnh `run-as`, mở lại thành công với PID mới 60363 thay thế 58177, các vùng 9/10/11 vẫn hoạt động liên tục không bị gián đoạn.
- Hash 4 bộ định danh tài khoản độc lập không thay đổi.
- Artifacts: `AntContainer-0.118-review-runtime-arm64.apk`.

---

## [v0.117] — Sửa Lỗi Crash Google Trên Máy Thật (2026-11-08)

### Bối cảnh Lỗi Thiết Bị Thật
- Báo cáo lỗi từ người dùng trên thiết bị thật: **Xiaomi 22111317PG, Android 14 (POCO HyperOS, moonstone)**, Unity 2022.3.62f1.
- Biểu hiện: Game crash ngay lập tức khi vừa khởi động.
- Dấu vết ngoại lệ (Stack Trace):
  ```
  java.lang.SecurityException: Unknown calling package name 'com.global.antgame'
      at android.os.Parcel.createExceptionOrNull(Parcel.java:3057)
      at com.google.android.gms.common.internal.BaseGmsClient.getService(BaseGmsClient.java:...)
  ```

### Phân tích Mã Nguồn & Nguyên nhân Gốc
1. Cơ chế tạo vùng tự động khi cố gắng nhập dịch vụ Google nếu gặp lỗi thì bỏ qua nhưng vẫn giữ nguyên vùng chưa có GMS hoàn chỉnh.
2. Hàm preflight kiểm tra GMS lúc khởi động trước đây chỉ áp dụng cho biến thể package `com.global.antgameru`. Biến thể game `com.global.antgame` (bản quốc tế) bị bỏ qua khâu kiểm tra này.
3. Khi service hook không tìm thấy dịch vụ Google ảo của vùng tương ứng hoặc proxy bị vắng mặt, mã nguồn cũ fallback sang bind trực tiếp vào Google Play Services của host OS. Do package của game chạy dưới UID của container chứ không có UID thật trong hệ thống, GMS của host ném ngoại lệ `SecurityException` vì không xác thực được package gọi.

### Giải pháp Khắc phục
- Mở rộng phạm vi preflight: Bao gồm cả hai package name đã biết (`com.global.antgameru` và `com.global.antgame`). Tự động retry việc tạo GMS cho vùng trước khi cho phép game chạy.
- Nếu thiếu package Google bắt buộc, hệ thống dừng quy trình mở và hiển thị chẩn đoán rõ ràng thay vì cố tình chạy rồi crash.
- Đối với các kết nối tới `com.google.android.gms`: Bắt buộc phải có dịch vụ Google ảo đã phân giải theo vùng và route qua `ProxyService` của host. Nếu không thỏa mãn, trả về `bind failure (0)` an toàn thay vì cho phép bind trực tiếp vào hệ thống host.

---

## [v0.116] — Ghi Nhớ Vị Trí Cửa Sổ Từng Vùng (2026-11-08)

### Tính năng
- **Nút mở dạng cửa sổ (Square Window Launch Button):** Bổ sung nút bấm hình vuông nhỏ nằm ngay cạnh nút `Mở` trong từng hàng của danh sách vùng chưa mở. Bấm nút này sẽ mở trực tiếp vùng vào chế độ cửa sổ nổi tự do (freeform) với kích thước và tọa độ đã lưu trước đó.
- **Hệ thống lưu trữ tọa độ độc lập (Per-Region Window Geometry Persistence):**
  - Host sở hữu bản ghi vị trí trong SharedPreferences của container: `window_bounds_<regionId>`.
  - Tiến trình game chỉ gửi thông báo tới receiver nội bộ khi phát hiện hình học cửa sổ có thay đổi thực tế.
  - Receiver nội bộ đọc bounds hệ thống thật từ `ActivityManager.RecentTaskInfo`, xác minh task thuộc về `ProxyActivity` của vùng và đang ở chế độ freeform, loại bỏ các tọa độ chuyển tiếp (transient fullscreen) và chỉ ghi đè khi có thay đổi thực sự.
- **Cơ chế theo dõi yếu (Weak Activity Observer):**
  - Lấy mẫu hình học cửa sổ mỗi 750 ms, chỉ báo cáo khi tọa độ thay đổi, bắt trọn các thao tác kéo/di chuyển/co giãn bằng cử chỉ native của hệ điều hành.
  - Thao tác chuyển sang Fullscreen không xóa bỏ hình chữ nhật cửa sổ đã lưu. Khi mở lại dạng cửa sổ, vị trí cũ được khôi phục chính xác.
  - Tự động căn chỉnh hình chữ nhật vừa vặn với kích thước màn hình hiện tại nếu màn hình bị xoay hoặc đổi độ phân giải.

### Xác minh & Kiểm thử (localhost:60825)
- Thử nghiệm trên vùng 1: Bấm nút mở cửa sổ, vùng khởi chạy thẳng vào freeform.
- Dùng ADB thay đổi kích thước task sang `[90,300][810,1300]` (kích thước 720x1000). Observer tự động phát hiện và ghi nhớ.
- Tắt vùng qua bảng nổi, sau đó mở lại qua nút cửa sổ: Cửa sổ mở lại chính xác tại tọa độ `[90,300][810,1300]`.
- Thử nghiệm độc lập trên vùng 8 với tọa độ `[280,350][980,1250]`, dữ liệu của vùng 1 hoàn toàn không bị ảnh hưởng.
- Artifacts: `AntContainer-0.116-window-memory-arm64.apk`.

---

## [v0.115] — Chạy Nhiều Cửa Sổ Đồng Thời (2026-11-08)

### Khắc phục Vấn đề Đa Cửa Sổ
- *Hiện tượng:* Trước đây trên VMOS chỉ hiển thị được tối đa 2 vùng dạng cửa sổ; khi mở thêm vùng thứ 3, task của vùng mới bị đẩy ra sau Home screen hoặc một trong các cửa sổ cũ biến mất.
- *Nguyên nhân:* Không phải do giới hạn mã nguồn app, mà do cơ chế điều hướng task của Android: khi chuyển đổi một vùng sang freeform, hệ thống vô tình làm mất focus và đẩy các peer freeform tasks khác xuống dưới.
- *Khắc phục:*
  - Trước khi cấp focus cho task vùng mục tiêu, khôi phục tuần tự các task freeform khác đang hoạt động (`registered`, `non-minimized`, `non-stopping`).
  - Bổ sung task predicate lọc chính xác các peer tasks hợp lệ; bỏ qua các peer đang ở chế độ fullscreen.
  - Cung cấp tường minh mode và bounds hiện có của từng peer để VMOS không bị reset về kích thước toàn màn hình.

### Kết quả Xác minh
- Mở đồng thời 4 vùng freeform: **Vùng 8, 9, 10, 11**.
- Kiểm tra qua lệnh `dumpsys activity`: Cả 4 tasks đều ở trạng thái đồng thời hiển thị (simultaneously visible) trong chế độ freeform.
- Kiểm tra ảnh chụp màn hình `115-four-loaded.png`: Bốn cửa sổ game riêng biệt và bốn thanh tiêu đề hiển thị đồng thời trên màn hình VMOS.
- Dữ liệu tài khoản riêng của cả 4 vùng giữ nguyên vẹn.
- Artifacts: `AntContainer-0.115-multi-window-arm64.apk`.

---

## [v0.114] & [v0.113] — Tối Ưu Cử Chỉ và Cơ Chế Đóng Bảng Nổi (2026-11-08)

### Các Cơ Chế Đóng Bảng Nổi Linh Hoạt (v0.113)
- Hỗ trợ đầy đủ 4 phương thức đóng bảng nổi:
  1. Chạm vào nút dấu `×` ở góc trên bảng nổi.
  2. Bấm phím vật lý / cử chỉ `Back` của Android.
  3. Bấm phím `Escape` (hỗ trợ môi trường giả lập, VMOS, điều khiển chuột/bàn phím ngoài).
  4. Chạm vào vùng trống bên ngoài bảng nổi (outside touch trên hình nền launcher hoặc cửa sổ khác).

### Xử Lý Cử Chỉ Bong Bóng Nổi (v0.114)
- **Phân biệt thao tác Chạm (Tap) và Kéo (Drag):**
  - Tránh việc người dùng kéo nút bong bóng để đổi vị trí bị nhận nhầm thành thao tác chạm mở bảng nổi.
  - Sau khi kéo xong, bong bóng tự động hít vào mép màn hình gần nhất (edge docking/snapping).
- **Loại bỏ tình trạng Race Condition:**
  - Xử lý triệt để góc khuất khi người dùng nhấp đúp quá nhanh vào bong bóng khiến bảng nổi bị kẹt trạng thái trung gian.
  - Cho phép đóng bảng ngay lập tức khi vừa nhấn nút Tắt một vùng.

### Xác minh & Kiểm thử (localhost:60825)
- Xác nhận thành công 5 chu kỳ đóng/mở liên tiếp bằng nút bong bóng, phím Back, Escape và chạm ngoài.
- Dừng vùng 2 và nhấn Back đóng bảng ngay lập tức, tiến trình game và Google kết thúc gọn gàng, danh sách cập nhật chính xác `Đang chạy (0)`.
- Artifacts: `AntContainer-0.114-menu-gesture-arm64.apk`.

---

## [v0.112] — Dọn Mã và Đánh Giá Dữ Liệu Dùng Chung (2026-11-08)

Đợt dọn dẹp mã nguồn lớn nhất của dự án nhằm thu gọn kích thước ứng dụng và tối ưu hóa tài nguyên trên VMOS Cloud Android 13.

### Kết Quả Cắt Giảm Dung Lượng Đột Phá

| Hạng mục | Trước dọn dẹp | Sau dọn dẹp | Mức giảm |
|---|---:|---:|---:|
| **Kích thước APK debug** | 4.346.943 bytes (~4.35 MB) | 1.480.491 bytes (~1.48 MB) | **Giảm ~66%** |
| **Kích thước DEX chưa nén trong APK** | 7.000.464 bytes (~7.00 MB) | 2.947.984 bytes (~2.95 MB) | **Giảm ~58%** |
| **Cache ABAsset riêng cũ của Vùng 2** | 73.619 KiB | 1.925 KiB | Giảm ~97% |
| **Dung lượng cache thu hồi trên VMOS** | — | **70,01 MiB** | Thu hồi ngay |

### Các Thành Phần Đã Được Loại Bỏ Khỏi Cây Biên Dịch
1. **24 Lớp Hook rác không có điểm gắn kết (Dead Hooks):**
   - Các lớp hook kế thừa mà hàm `getWho()` luôn trả về `null`, không có cơ chế khởi tạo thực tế hoặc không thể inject vào hệ thống.
   - Khi chạy `ClassInvocationStub.injectHook()`, các hook này chỉ tốn CPU duyệt danh sách rồi bỏ qua. Đã loại bỏ hoàn toàn.
2. **26 tập tin Java thừa thãi:** Tổng cộng 4.061 dòng mã nguồn không còn tham chiếu được chuyển ra ngoài cây mã hoạt động (lưu trữ tại `build/retired-source-0.112`).
3. **Loại bỏ các thư viện phụ thuộc cồng kềnh:**
   - Loại bỏ Google Material Components, AppCompat, ConstraintLayout khỏi module container.
   - Chuyển giao diện sang sử dụng thuần View/Widget cốt lõi của Android, giảm hàng nghìn method DEX không cần thiết.
4. **Cô lập mã nguồn demo:** Đưa toàn bộ mã module demo `:app` và các thử nghiệm liên quan tới WhatsApp/root ra ngoài bản build chính.

### Cơ Chế Dọn Tài Nguyên Game Cũ Có Điều Kiện (`ObsoleteGameBundles`)
Tự động dọn dẹp các asset bundle cũ (ví dụ phiên bản 6.0.150 khi game đã nâng cấp lên 6.0.191) với các điều kiện an toàn nghiêm ngặt:
1. Chỉ thực hiện khi không có tiến trình game nào đang chạy.
2. Phiên bản tài nguyên riêng cũ hơn phiên bản trong kho dùng chung.
3. Tập tin thay thế trong kho dùng chung phải tồn tại, toàn vẹn và có mã băm MD5 trùng khớp 100% với catalog hiện hành của game.
4. Nếu có bất kỳ dấu hiệu file lạ, file tải dở hoặc sai lệch checksum, hệ thống giữ nguyên tập tin riêng để bảo đảm an toàn dữ liệu.

### Bảng Đánh Giá Kiến Trúc: Dữ Liệu Nào Được Dùng Chung & Dữ Liệu Nào Phải Cách Ly

| Nhóm dữ liệu | Chính sách chia sẻ | Đánh giá an toàn & Hiệu quả |
|---|---|---|
| **APK gốc & thư mục `lib/` (Native .so)** | **Dùng chung** theo gói | Tiết kiệm ~0.65 GiB cho mỗi vùng mới tạo. Cực kỳ an toàn vì là tài nguyên chỉ đọc (Read-Only). |
| **Gói tài nguyên game ABAsset** | **Dùng chung** (kho chung ~1.71 GiB) | Tiết kiệm dung lượng lớn nhất. Từng vùng chỉ lưu các patch nhỏ cập nhật riêng. |
| **Âm thanh / Video (`CustomDatas`)** | **Dùng chung** nội dung giống nhau (~144.6 MiB) | Nội dung trùng hash được gom về tập chung; nội dung khác biệt giữ riêng. |
| **Tài nguyên IL2CPP cốt lõi** | **Dùng chung** (`global-metadata.dat`, `unity.ver`) | Giảm từ 209 MiB copy riêng lẻ xuống còn 7.8 MiB cho kho chung. |
| **SharedPreferences & CSDL SQLite** | **BẮT BUỘC CÁCH LY** | Chứa `userId`, `roleId`, auth token, cấu hình game của từng nhân vật. Tuyệt đối không dùng chung. |
| **Tài khoản Google & Token GMS** | **BẮT BUỘC CÁCH LY** | Mỗi vùng sở hữu phiên đăng nhập và tài khoản Google Play riêng biệt. |
| **Thư mục Chimera / Module Google** | **BẮT BUỘC CÁCH LY** (~927 MiB) | Do filesystem VMOS không hỗ trợ Copy-on-Write (ioctl `FICLONE` trả về errno 95), các module có khả năng ghi này bắt buộc phải để riêng từng vùng để tránh lỗi xung đột phiên bản. |

---

## [v0.111] — Sửa Nút Tắt và Danh Sách Đang Chạy (2026-11-07)

### Vấn đề Được Giải Quyết
- Người dùng phản ánh: Bấm nút `Tắt` một vùng trong bảng nổi, tiến trình game đã dừng nhưng hàng của vùng đó vẫn hiển thị trong mục `ĐANG CHẠY`, gây nhầm lẫn.

### Cải tiến Triển khai
1. Giữ nguyên bảng nổi hiển thị sau khi bấm Tắt một hàng đơn lẻ; lập tức cập nhật trạng thái UI và số lượng đếm `ĐANG CHẠY` / `CHƯA MỞ`.
2. **Theo dõi vòng đời theo số Revision của Host Task:**
   - Host gán và tăng số revision cho mỗi lần mở/đóng task.
   - Các sự kiện lifecycle báo trễ từ task cũ (như onResume, onStop, onWindowFocus) sẽ bị từ chối dựa vào số revision đã hết hạn, ngăn chặn việc một vùng đã tắt bị "hồi sinh" hiển thị trên UI.
3. **Đối chiếu tiến trình nền (Background Process Query):**
   - Khi mở bảng nổi, hệ thống khởi chạy một worker thread ngầm truy vấn trạng thái tiến trình thực tế từ kernel/ActivityManager.
   - Vùng nào không còn tiến trình game thực sự sẽ được tự động đồng bộ gỡ khỏi danh sách chạy.
   - Bổ sung thời gian ân hạn 10 giây cho các vùng vừa phát lệnh mở để tránh xóa nhầm khi tiến trình đang khởi tạo.

### Xác minh Thiết bị Thực tế
- Mở vùng 2, mở bảng nổi, nhấn nút `Tắt` của vùng 2.
- Bảng nổi giữ nguyên hiển thị: Số lượng `ĐANG CHẠY (1)` chuyển ngay thành `ĐANG CHẠY (0)`, `CHƯA MỞ (26)` tăng thành `CHƯA MỞ (27)`.
- Kiểm tra tiến trình hệ thống qua shell: Toàn bộ tiến trình game và game push process đã kết thúc hoàn toàn.
- Artifacts: `AntContainer-0.111-running-list-arm64.apk`.

---

## [v0.110] — Rà Soát Luồng Đăng Nhập và Khóa Danh Tính (2026-11-07)

Rà soát chuyên sâu các bản vá tài khoản từ v0.106 đến v0.109:

### 2 Lỗi Nghiêm Trọng Được Khắc Phục
1. **Phiên đăng nhập cục bộ bị ghi đè thành tài khoản khách:**
   - RiverSDK đặt cờ `PREF_AUTOLOGIN_V2=false` cho các phương thức đăng nhập bằng tài khoản nội bộ (`NORMAL_TYPE`) và mã chuyển đổi (`MIGRATE_CODE`).
   - Chính sách v0.109 trước đó chỉ dựa vào cờ này để quyết định có giữ phiên hay không, dẫn tới việc các tài khoản đăng nhập cục bộ bị nhận định nhầm là chưa có phiên và chuyển thành guest.
   - *Khắc phục:* Bổ sung kiểm tra giữ lại phiên đăng nhập khi tính năng tự đăng nhập thông thường bật và danh tính vùng đã được xác minh.
2. **Xung đột ghi danh tính vùng khi khởi tạo đồng thời:**
   - Khi tiến trình chính (`main`) và tiến trình thông báo (`push`) của game khởi động cùng một lúc trên một vùng mới, cả hai đều có thể đọc thấy preference rỗng và sinh ra hai mã định danh ngẫu nhiên khác nhau rồi ghi đè lên nhau.
   - *Khắc phục:* Triển khai cơ chế **File Lock cấp hệ điều hành (OS File Lock)** cho từng vùng. Tiến trình đầu tiên giữ lock tối đa 2 giây trong suốt quá trình đọc và ghi đồng bộ preference. Các tiến trình khác chờ giải phóng lock và đọc lại danh tính đã được cam kết.
   - Đã kiểm tra chịu tải với 8 tiến trình JVM đồng thời trong test suite `run_region_game_identity_test.py`.

---

## [v0.109] — Khởi Động Tài Khoản Khách Lần Đầu (2026-11-07)

### Cải tiến
- Với vùng mới tạo chưa từng đăng nhập: Tự động thiết lập cấu hình khởi động vào thẳng chế độ Khách (Guest Mode) thay vì liên tục hiện cửa sổ popup bắt buộc đăng nhập email/tài khoản mỗi lần mở game.
- Khi người dùng chủ động liên kết tài khoản Google hoặc nhập Email trong game thành công, trạng thái sẽ tự động chuyển sang phiên đăng nhập chính thức và được lưu vĩnh viễn cho riêng vùng đó.

---

## [v0.108] — Cô Lập Danh Tính SDK và Android ID (2026-11-07)

### Phân tích Cơ chế RiverSDK của Ant Legion
- Phân tích bytecode của `RiverSDK` (Ant Legion 7.1.199):
  Hàm `d6/a.b(Activity)` gọi `SDKInformation.g()` lấy chuỗi `autoLoginId`. Chuỗi này được SDK tạo ra bằng cách lấy mã băm của `Settings.Secure.android_id` từ thiết bị thật (`DevicesUtil.getAndroidID`).
- Khi gửi yêu cầu `serverCacheLogin` lên máy chủ, máy chủ game sử dụng chính `autoLoginId` dựa trên Android ID này để trả về tài khoản đã lưu trên server.
- **Hậu quả:** Nếu tất cả các vùng ảo đều dùng chung một Android ID của máy thật, server game sẽ tự động trả về cùng một tài khoản duy nhất cho tất cả các vùng!

### Giải pháp Cô lập Triệt để
- Triển khai `GameLoginIsolation`:
  1. Hook tầng `SettingsProvider`: Chặn các truy vấn `Settings.Secure.getString(..., "android_id")` trong tiến trình game.
  2. Mỗi vùng ảo được cấp một mã `android_id` ảo 64-bit ngẫu nhiên và cố định (lưu trong file cấu hình định danh riêng của vùng).
  3. Đảm bảo mỗi vùng có một danh tính phần cứng hoàn toàn độc lập khi giao tiếp với SDK game và máy chủ đăng nhập.

---

## [v0.107] — Phân Tích và Sửa Lỗi Ghi Đè Tài Khoản Khi Mở Game (2026-11-07)

### Hiện tượng
- Người dùng phản ánh: Mở vùng 4 lên thì tự động bị chuyển sang nhân vật của vùng 2 và 3, dù trước đó chưa hề bấm chọn tài khoản Google nào.
- Kiểm tra thực tế xác nhận: Giá trị `PREF_USERID` và `PREF_ROLE_ID` của vùng 4 bị ghi đè giống hệt vùng 2 và 3 ngay trong quá trình khởi động game.

### Nguyên nhân & Xử lý Tức thời
- Xác định nguyên nhân do luồng `serverCacheLogin` của RiverSDK tự động kích hoạt khi có cờ `PREF_AUTOLOGIN_V2=true`.
- Tạm thời can thiệp vô hiệu hóa `PREF_AUTOLOGIN_V2` trước khi `Application.onCreate` của game thực thi để ngăn chặn việc lấy cache sai tài khoản, mở đường cho giải pháp cô lập Android ID toàn diện tại v0.108.

---

## [v0.106] — Sửa Lỗi Sao Chép Tài Khoản Vùng (2026-11-07)

### Khiếm khuyết Cốt lõi Trong Engine Gốc (BlackBox Core)
- Trong lớp `BAccountManagerService`:
  Hàm `getUserAccounts(userId)` có đoạn mã tự động kiểm tra: nếu vùng `userId` hiện tại chưa có tài khoản nào, nó sẽ tự động **sao chép toàn bộ danh sách tài khoản từ vùng 0 (hoặc vùng đầu tiên có tài khoản)** sang vùng này!
  Dữ liệu bị sao chép bao gồm cả tên tài khoản, mật khẩu, authToken và user data.
  Đồng thời, hàm `addAccountInternal` khi thêm tài khoản vào một vùng bất kỳ cũng tự động copy ngược tài khoản đó về vùng 0.

### Khắc phục Triệt để
- Xóa bỏ hoàn toàn cả 2 luồng tự động copy tài khoản nói trên.
- Khi truy vấn tài khoản của một vùng mới, hệ thống luôn trả về danh sách rỗng.
- Thao tác thêm tài khoản chỉ ghi duy nhất vào vùng được chỉ định.
- Bảo vệ an toàn 100% dữ liệu đăng nhập riêng biệt giữa các vùng.
- Kiểm thử thành công qua `run_account_isolation_test.py`.

---

## [v0.105] — Tối Ưu Vòng Đời và Dọn Tiến Trình Google (2026-11-07)

### Cải tiến Vòng đời Tiến trình
- **Khắc phục trùng lặp Lifecycle Callbacks:** Trong `AppInstrumentation`, loại bỏ việc gửi trùng callback tới `BaseInstrumentationDelegate`, đảm bảo Application và Activity của game chỉ nhận sự kiện `onCreate`/`onResume` đúng 1 lần duy nhất.
- **Hàng đợi Khởi chạy Vùng (Launch Coalescing):** Khi người dùng bấm mở liên tiếp nhiều lần vào một vùng, hệ thống hợp nhất các yêu cầu trùng lặp, chỉ giữ lại yêu cầu mới nhất khi controller đang bận xử lý, tránh spawn nhiều tiến trình game chồng chéo.
- **Dọn dẹp Tiến trình Google Khi Tắt Vùng:** Khi người dùng bấm `Tắt` một vùng, ngoài việc dừng tiến trình game chính, hệ thống tự động tìm và kết thúc toàn bộ các tiến trình dịch vụ Google liên kết (`com.google.android.gms`, `com.google.android.gsf.login`), thu hồi tức thì ~150 MiB RAM PSS cho hệ thống.

---

## [v0.104] — Tối Ưu Lưu Trữ và Chia Sẻ IL2CPP (2026-11-07)

### Cải tiến Bộ nhớ Lưu trữ
- **Tái sử dụng Metadata GMS:** Khi khởi tạo vùng mới, tái sử dụng metadata đã phân tích của Google Services từ cache hệ thống, rút ngắn thời gian chuẩn bị vùng từ hàng chục giây xuống còn 2 giây.
- **Chia sẻ Tài nguyên IL2CPP Nội dung Trùng khớp (Content-Addressed Sharing):**
  - Nhận diện các tập tin tài nguyên tĩnh dùng chung của engine Unity: `Metadata/global-metadata.dat`, `Resources/mscorlib.dll-resources.dat` và `unity.ver`.
  - Thay vì nhân bản 209 MiB cho mỗi vùng, gom về một bản lưu trữ chung 7.8 MiB.
- **Giới hạn Lưu trữ Nhật ký SDK:** Thu gọn các tập tin nhật ký `RiverLog_YYYY_MM_DD.log`, chỉ giữ tối đa 4 tập tin gần nhất với dung lượng tối đa 512 KiB mỗi file khi tắt/mở vùng.

---

## [v0.95] — Rà Soát Toàn Diện Module Container (2026-11-07)

Bản rà soát tĩnh và kiểm tra logic đầu tiên sau khi chuyển đổi từ mã nguồn gốc:
1. **Sửa lỗi quyền Overlay:** Sửa lỗi gọi kiểm tra quyền overlay nhầm package cố định `vn.antcontainer` sang lấy động từ `context.getPackageName()` (hỗ trợ các bản build experimental với applicationId khác nhau).
2. **Giới hạn thời gian chờ lệnh Root:** Bổ sung timeout và đóng process cho các lệnh shell thực thi quyền root, tránh treo luồng vô hạn.
3. **Bảo vệ BroadcastReceiver:** Đặt cờ `RECEIVER_NOT_EXPORTED` cho các receiver trên Android 13+ (API 33+) và yêu cầu quyền signature nội bộ cho các phiên bản Android cũ hơn.
4. **Sửa lỗi kéo cửa sổ Freeform:** Khắc phục lỗi kéo cửa sổ rời vị trí rồi kéo về vị trí cũ không gửi cập nhật tọa độ.
5. **Đồng bộ cơ chế đóng cửa sổ:** Thống nhất đường dẫn đóng cửa sổ đơn lẻ và đóng tất cả (`closeSingleWindow`), loại bỏ các lệnh `am task kill` lỗi.
6. **Tương thích API Android 8.0+ (minSdk 26):** Bổ sung nhánh xử lý an toàn cho `RecentTaskInfo.taskId` và `PackageInfo.getLongVersionCode`.

---

## Chuyên Đề Kỹ Thuật: Đánh Giá Tái Sử Dụng Từ VipMod/PremiBox

Khảo sát gói ứng dụng dịch ngược `VipMod-3.1.691` (gồm 1.270 files, dung lượng ~12.92 MiB, package `dev.premibox`) để đánh giá các giải pháp công nghệ có thể áp dụng cho Ant Container:

### Bảng Đánh Giá Chi Tiết Các Hạng Mục

| Mức ưu tiên | Hạng mục công nghệ | Bằng chứng mã nguồn tĩnh | Đánh giá giá trị đối với Ant Container | Hướng tiếp cận áp dụng chuẩn mực |
|---|---|---|---|---|
| **CAO** | **Giới hạn chờ khởi tạo tiến trình (Init Timeout)** | `BProcessManagerService`: `INIT_ATTACH_TIMEOUT_MS = 5000`; gọi `ConditionVariable.block(5000)` | **Rất cao:** Tránh việc một lần khởi tạo tiến trình bị treo làm engine tê liệt vĩnh viễn | Tự triển khai cơ chế timeout có dọn dẹp record thất bại, có kiểm tra cẩn thận không tắt nhầm vùng khác. *(Đã áp dụng trong v0.118)* |
| **CAO** | **Dọn dẹp tiến trình mồ côi (Orphan Stub Recovery)** | `BProcessManagerService`: `dropRecordL`, `evictOrphanStubL`, `slotIsOursL`, ghi nhận owner `user:package` | **Rất cao:** Giải quyết triệt để tình trạng tiến trình game cũ còn sống nhưng bảng quản lý mất sau khi host restart | Bổ sung xác minh owner `user:package` và thời gian chờ có hạn trước khi cấp phát lại slot tiến trình. *(Đã áp dụng trong v0.118 & v0.120)* |
| **CAO** | **Ngắt vòng lặp crash (CrashLoopBreaker)** | `CrashLoopBreaker`: Giới hạn 4 lần crash trong cửa sổ 5 giây, tạm chặn khởi động lại trong 20 giây | **Rất cao:** Ngăn chặn việc GMS hoặc game bị lỗi crash liên tục làm ngốn 100% CPU và tràn bộ nhớ logcat | Viết lại policy bằng đồng hồ đơn điệu (`SystemClock.elapsedRealtime()`), phân biệt rõ người dùng chủ động tắt với crash bất thường. *(Đã áp dụng trong v0.120)* |
| **Trung bình** | **Ghi nhận sự cố Native Crash** | `NativeCore.installCrashReporter`, `setCrashSpoolDir`, cài đặt lại signal handler trước Application | **Có ích:** Bổ sung thông tin khi crash xảy ra trong tầng C/C++/ART mà Java UncaughtExceptionHandler không bắt được | Xây dựng cơ chế chẩn đoán riêng tương thích với thư viện `libblackbox.so` của Ant Container. |
| **Thấp – Vừa** | **Tối ưu vị trí nút bong bóng nổi** | `ChatBubbleView.onDetachedFromWindow`, `setKeepClearBottom` tránh bàn phím ảo | **Có ích cho UX:** Giúp nút bong bóng không đè lên bàn phím ảo hoặc thanh điều hướng | Đã tích hợp cơ chế tự động tránh bàn phím và tính toán chiều cao danh sách trong v0.119. |
| **KHÔNG NÊN DÙNG** | **Bộ thư viện `libnbcompat.so` & `libnbgate.so`** | Thư viện nhị phân đóng gói sẵn (~1.64 MB arm64), tập JNI khác biệt | **Nguy hiểm:** Không tương thích với `NativeCore` của Ant Container, tiềm ẩn rủi ro bảo mật và không có mã nguồn để kiểm toán. | Tuyệt đối giữ nguyên `libblackbox.so` nguồn mở đã được kiểm chứng. |
| **KHÔNG NÊN DÙNG** | **Toàn bộ DEX / Engine của VipMod** | Xung đột package `top.niunaijun.blackbox`, nhiều hook bị can thiệp thô bạo | **Nguy cơ phá vỡ hệ thống:** Làm mất toàn bộ các bản vá cô lập tài khoản và tương thích Android 14–17 đã xây dựng. | Không sao chép bytecode; chỉ tham khảo ý tưởng thuật toán sạch. |
| **KHÔNG NÊN DÙNG** | **Bỏ qua Google Services (`skip_play_services`)** | Mã nguồn gỡ bỏ hoàn toàn GMS khỏi container để tiết kiệm RAM | **Không phù hợp:** Người dùng Ant Container cần đăng nhập Google Play Games và liên kết tài khoản Google cho các acc game. | Giữ nguyên kiến trúc hỗ trợ GMS và áp dụng cơ chế giải phóng tiến trình Google khi dừng vùng. |

### Đánh Giá Về Vấn Đề "Nhiều Cửa Sổ Bớt Lag":
- **Kết luận:** Khảo sát tĩnh khẳng định VipMod **không** có bất kỳ công nghệ phép màu nào giúp giảm tải phần cứng kỳ diệu khi chạy nhiều game Unity 3D cùng lúc.
- Thuộc tính `frame_rate` trong mã nguồn của họ chỉ can thiệp vào `Display.Mode` của màn hình hoặc `WindowManager.LayoutParams.preferredDisplayModeId`, thậm chí caller mặc định còn đặt `frame_rate=max`. Nó không thể can thiệp vào render pipeline bên trong Unity Engine của từng phiên game độc lập.
- Cách duy nhất để tối ưu hiệu năng đa cửa sổ trong môi trường container là:
  1. Dọn dẹp triệt để tiến trình rác, ngăn chặn vòng lặp crash ngốn CPU.
  2. Giải phóng ngay các tiến trình Google đi kèm khi không cần thiết.
  3. Chia sẻ tối đa Page Cache thông qua việc dùng chung file APK và file asset chỉ đọc.
  4. Người dùng chủ động phân bổ số lượng cửa sổ phù hợp với cấu hình RAM/CPU thực tế của thiết bị.

---

*Hồ sơ kỹ thuật được lưu trữ và duy trì bởi Ant Container Engineering Team.*
