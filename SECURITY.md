# Chính Sách Bảo Mật (Security Policy & Audit) — Ant Container

Tài liệu này xác định mô hình bảo mật, phân tích các kỹ thuật nhạy cảm trong hệ thống ảo hóa BlackBox/Ant Container, và hướng dẫn báo cáo lỗ hổng có trách nhiệm.

---

## 1. Mô hình Bảo mật (Security Model)

Ant Container là một môi trường ảo hóa người dùng cấp ứng dụng (Userspace Application Virtualisation Container), được thiết kế để:
- Chạy song song nhiều phiên bản độc lập (Multi-region / Multi-instance) của ứng dụng mà không cần phân vùng lại hệ điều hành hoặc can thiệp sâu vào firmware.
- Tách biệt dữ liệu người dùng (SharedPreferences, SQLite databases, Session tokens, Device IDs) giữa các vùng để ngăn ngừa xung đột và đảm bảo tính riêng tư giữa các tài khoản.

### Ranh giới Tin cậy (Trust Boundaries)
1. **Host OS (Thiết bị thật / VMOS Cloud)**: Đóng vai trò là nền tảng đáng tin cậy cao nhất.
2. **Container Host Process (`vn.antcontainer.experimental`)**: Quản lý vòng đời ảo, giao diện điều khiển (Floating Bubble), và quyền truy cập tài nguyên.
3. **Guest Sandboxed Apps (Vùng ảo)**: Được cô lập trong không gian tiến trình ảo. Dữ liệu ghi được chuyển hướng về thư mục riêng theo quy tắc:
   ```
   /data/data/vn.antcontainer.experimental/virtual/users/{userId}/{packageName}/
   ```

---

## 2. Danh mục Các Kỹ thuật Nhạy cảm & Kiểm soát Rủi ro

Do đặc thù của công nghệ ảo hóa ứng dụng trên Android (Android Application Virtualisation mà không cần root), dự án sử dụng một số kỹ thuật can thiệp runtime. Dưới đây là phân tích chi tiết:

### A. UID Spoofing (Giả mạo UID người dùng trong không gian người dùng)
- **Mục đích:** Khi một ứng dụng khách (ví dụ: Google Play Services hoặc Client SDK) gọi `Binder.getCallingUid()` hoặc `getuid()`, hệ điều hành trả về UID của Ant Container thay vì UID riêng của ứng dụng khách. Điều này gây lỗi xác thực hoặc crash tiến trình.
- **Cơ chế:**
  - *Java layer:* Hook hàm `Binder.getCallingUid()` để trả về UID ảo được gán cho vùng (`VUidTable`).
  - *Native layer:* Sử dụng PLT Hook trên `libc.so` cho hai hàm `getuid()` và `geteuid()`.
- **Phạm vi & Giới hạn:** Kỹ thuật này chỉ có tác dụng trong **Userspace**. Các socket kết nối mức kernel (`SO_PEERCRED`) vẫn mang UID thật của tiến trình mẹ. Dự án **không** tìm cách vượt qua các ranh giới bảo mật mức nhân (kernel security barriers).

### B. GMS Signature Passthrough (Khôi phục Chữ ký Thật cho Google Services)
- **Mục đích:** Khi ứng dụng khách giao tiếp với Google Play Services hoặc Firebase, hệ thống xác minh chữ ký chứng chỉ của gói gọi (Calling Package Signature). Nếu trả về chữ ký của Ant Container, quá trình xác thực sẽ thất bại (`DEVELOPER_ERROR` hoặc từ chối cấp token).
- **Cơ chế:** Intercept phương thức `IPackageManager.getPackageInfo()` và trả về chữ ký chứng chỉ gốc được trích xuất từ chính file APK tại thời điểm cài đặt.
- **Kiểm soát rủi ro:** Chữ ký trả về là chữ ký **chính xác** của file APK do nhà phát triển phát hành, không phải chữ ký giả mạo của một bên thứ ba độc hại.

### C. Cơ chế Truy cập API Ẩn (Hidden API Access via Soft Policy)
- **Mục đích:** BlackBox cần khởi tạo và tương tác với các cấu trúc nội bộ của Android runtime (như `ActivityThread`, `ServiceManager`, `Instrumentation`).
- **Cơ chế:** Pinned `targetSdkVersion = 28`. Trên Android 9.0 đến 17, hệ điều hành áp dụng chính sách mềm ("soft-enforcement policy") cho phép các ứng dụng target API <= 28 truy cập các API ẩn mức `unsupported` qua Reflection mà không bị chặn cứng.
- **Kiểm soát an toàn:** Không sử dụng các kỹ thuật can thiệp bạo lực vào bộ nhớ kernel.

---

## 3. Tuyên bố Nghiên cứu Đạo đức (Ethical Research Disclaimer)

Trong tài liệu nghiên cứu upstream ([docs/upstream/ROADMAP.md](docs/upstream/ROADMAP.md)) và [ADR-0004](docs/adr/0004-milestone2-kernel-companion-design.md) có đề cập đến các hướng nghiên cứu nâng cao (như Path B — CVE-2026-43499 trên thiết bị thử nghiệm):
- **Phạm vi nghiêm ngặt:** Toàn bộ thử nghiệm kỹ thuật nhân (kernel research) chỉ nhằm mục đích nghiên cứu cơ chế `setresuid` phục vụ giao thức ghép nối thiết bị (Companion Link) trên các thiết bị thuộc sở hữu cá nhân của nhóm phát triển.
- **Cam kết không khai thác:** Dự án **tuyệt đối không** phát hành hoặc nhúng mã độc, exploit payload, hoặc bất kỳ công cụ tấn công nào nhằm mục đích xâm nhập thiết bị người dùng khác hoặc phát tán phần mềm độc hại.

---

## 4. Quyền Hệ Thống & Cấu Hình Manifest

Trong tệp `container/src/main/AndroidManifest.xml`:
- **`AntAutoClickService` (`android:exported="true"`)**:
  - Dịch vụ này yêu cầu quyền `android.permission.BIND_ACCESSIBILITY_SERVICE`.
  - Android bắt buộc các `AccessibilityService` phải được khai báo `exported="true"` để dịch vụ Accessibility của hệ thống có thể kết nối.
  - An toàn bảo mật được đảm bảo bởi vì **chỉ duy nhất hệ điều hành Android** có thể cấp quyền `BIND_ACCESSIBILITY_SERVICE` cho một client bind tới service này. Các ứng dụng thông thường bên ngoài không thể bind vào dịch vụ.
- **Các BroadcastReceivers nội bộ**: Đều được đánh dấu `android:exported="false"`, ngăn ngừa việc kích hoạt trái phép từ các ứng dụng khác trên thiết bị.
- **Quyền nội bộ**: Được bảo vệ bằng mức `android:protectionLevel="signature"`.

---

## 5. Quy trình Báo cáo Lỗ hổng (Responsible Disclosure)

Nếu bạn phát hiện bất kỳ vấn đề bảo mật hoặc rủi ro tiềm tàng nào trong Ant Container:
1. **Không** tạo Issue công khai trên GitHub.
2. Vui lòng gửi email mô tả chi tiết kèm Proof-of-Concept (nếu có) tới đội ngũ phát triển.
3. Chúng tôi cam kết phản hồi trong vòng **48 giờ** và cung cấp bản vá trong thời gian sớm nhất.

---

## 5. Kiểm toán IPC & giới hạn của static audit (12/11/2026)

- `ProxyContentProvider$P0..P49` dùng để bootstrap tiến trình **chỉ nội bộ**:
  `android:exported="false"`. `call("_Black_|_init_process_")` cũng kiểm tra
  `Binder.getCallingUid() == Process.myUid()` trước khi giải mã cấu hình và
  trả Binder, đồng thời từ chối yêu cầu không có `AppConfig` hợp lệ.
- Các stub `ProxyActivity`, `TransparentProxyActivity`, `ProxyPendingActivity`,
  `ProxyService` và `ProxyBroadcastReceiver` được chuyển thành non-exported.
  `ProxyJobService` vẫn exported vì hệ thống cần bind qua quyền đặc biệt
  `android.permission.BIND_JOB_SERVICE`.
- **Cùng UID không đồng nghĩa với cùng mức tin cậy.** Guest chạy trong tiến trình
  host có thể mang cùng UID; những lớp bảo vệ này chủ yếu chặn ứng dụng bên ngoài.
  Không xem chúng là cơ chế cô lập IPC giữa các guest cùng UID.
- `python tools/security_audit.py` là kiểm toán tĩnh fail-closed: không miễn trừ
  theo tên chứa `Proxy`, exported component thiếu quyền bảo vệ làm lệnh thất bại;
  nếu có manifest hợp nhất sau build, script kiểm tra luôn bản hợp nhất.
  Kết quả PASSED **không** thay thế pentest hoặc kiểm tra thực tế trên Android.

### Kiểm chứng bổ sung trên thiết bị Android

1. Cài APK từ build đã được lint/test. Cho host khởi tạo một guest bình thường;
   xác nhận tiến trình `:p0`/slot tương ứng hoạt động được (cần thử trên Android 13).
2. Từ shell không thuộc UID host, thử gọi provider nội bộ:

   ```sh
   adb shell 'content call --uri content://vn.antcontainer.experimental.proxy_content_provider_0 --method _Black_|_init_process_'
   ```

   Kỳ vọng hệ thống từ chối truy cập (`SecurityException` hoặc Permission Denial),
   **không** trả Binder hay khởi tạo guest.
3. Kiểm tra toàn bộ flow của virtual activity, service, PendingIntent,
   JobScheduler, thông báo / receiver và đa tài khoản; các stub đổi `exported`
   cần được kiểm chứng tương thích ROM khác nhau trước khi phát hành.
