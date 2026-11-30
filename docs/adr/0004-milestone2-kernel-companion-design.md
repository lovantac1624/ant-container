# ADR-0004: Thiết Kế Cầu Nối Nhân (Kernel Daemon Bridge) & Ptrace Injection cho Milestone 2 (Companion Linking)

## 📌 Bối cảnh (Context)

Ở **Milestone 1**, Ant Container đã hoàn thiện cơ chế **Userspace UID Spoofing** 2 tầng (ADR-0003):
- Tầng Java: Hook `Binder.getCallingUid()` và `IPCThreadState`.
- Tầng Native: Hook bảng GOT/PLT cho `getuid()`, `geteuid()`, `getgid()`.

Cơ chế này hoạt động hoàn hảo với 99% ứng dụng Android bao gồm game (Ant Legion, Google Play Games, RiverSDK), Google Play Services, và Firebase.

Tuy nhiên, ở **Milestone 2 (WhatsApp Companion Linking & Advanced IPC)**, một số tiến trình hệ thống hoặc daemon bảo mật cao cấp (như WhatsApp internal IPC socket) sử dụng socket UNIX domain cục bộ và đọc quyền thông qua hàm kernel:
```c
getsockopt(fd, SOL_SOCKET, SO_PEERCRED, &ucred, &len);
```
Trong nhân Linux/Android, `SO_PEERCRED` được kernel gán trực tiếp từ cấu trúc `struct cred` của tiến trình gửi tại thời điểm kết nối socket. Vì nằm hoàn toàn trong không gian nhân (kernel space), hook GOT trong userspace không thể làm giả giá trị trả về của `ucred.uid`.

---

## 🎯 Giải Pháp Kỹ Thuật (Architectural Solution)

Để giải quyết triệt để rào cản này mà không làm ảnh hưởng tới tính ổn định của máy không root, Ant Container áp dụng kiến trúc **3 Tầng Thích Ứng (3-Tier Adaptive Architecture)**:

```mermaid
flowchart TD
    App["Ứng dụng trong Container (WhatsApp / Companion)"] --> Check{"Môi trường thiết bị"}
    
    Check -->|"Có Root (VMOS Cloud / Magisk / KernelSU)"| RootBridge["Tầng 1: Magisk/KernelSU Daemon Bridge"]
    Check -->|"Không Root (Physical Device)"| Fallback["Tầng 2: Graceful Degradation (QR Web Pairing)"]
    
    RootBridge --> SocketDaemon["/dev/socket/ant_uid_helper (root)"]
    SocketDaemon -->|"SCM_RIGHTS / FD Passing"| KernelCreds["Kernel Socket với SO_PEERCRED Thật"]
    
    Fallback --> UserNotice["Thông báo giao diện: Chuyển sang QR Web Linking"]
```

### 1. Tầng 1: Root Daemon RPC Bridge (Dành cho VMOS Cloud / Thiết bị đã Root)
- Một binary daemon nhẹ (`ant_uid_helper`) được khởi chạy dưới quyền `root` thông qua Magisk module hoặc VMOS su service.
- Daemon lắng nghe trên domain socket nội bộ `/dev/socket/ant_uid_helper` (SELinux context: `u:r:magisk:s0` hoặc `u:r:su:s0`).
- Khi tiến trình khách trong container cần thiết lập kết nối IPC yêu cầu UID thật:
  1. Tiến trình khách gửi yêu cầu mở socket qua RPC tới `ant_uid_helper`.
  2. Daemon root chuyển `setresuid(target_uid, target_uid, target_uid)` trong một worker thread riêng.
  3. Tạo socket kết nối tới đích (ví dụ WhatsApp main daemon).
  4. Chuyển file descriptor đã kết nối (với `SO_PEERCRED` hợp lệ) về cho tiến trình khách thông qua cơ chế **UNIX FD Passing (`SCM_RIGHTS`)**.

### 2. Tầng 2: Ptrace Injection Fallback (Dành cho môi trường Debuggable / Local ADB)
- Sử dụng Android Debug Bridge (ADB không dây) đã tích hợp sẵn trong Ant Container (`LocalAdbClient`).
- Khi ADB đã ghép nối thành công, tiến trình ADB shell (UID `shell`, 2000) có quyền debug các tiến trình ứng dụng thông qua `ptrace` để đồng bộ trạng thái bộ nhớ mà không cần can thiệp kernel.

### 3. Tầng 3: Graceful Degradation (Dành cho thiết bị vật lý không Root)
- Đối với người dùng thông thường trên thiết bị vật lý chưa root và không bật ADB:
  - Ant Container chủ động phát hiện việc không thể giả lập `SO_PEERCRED`.
  - Thay vì để ứng dụng crash hoặc treo vô tận, hệ thống trả về mã lỗi có kiểm soát (`ERR_KERNEL_CRED_UNAVAILABLE`).
  - Giao diện container tự động gợi ý người dùng chuyển sang cơ chế liên kết chuẩn qua giao thức quét mã QR Web (WhatsApp Linked Devices) hoạt động hoàn toàn trên tầng mạng TCP cục bộ.

---

## ⚖️ Đánh Đổi & Hệ Quả (Consequences & Trade-offs)

### Điểm tích cực (Pros):
- **Bảo toàn tính an toàn:** Không cố gắng khai thác các lỗ hổng nhân trái phép trên máy người dùng, tuân thủ nghiêm ngặt chính sách nghiên cứu đạo đức tại [`SECURITY.md`](../../SECURITY.md).
- **Trải nghiệm mượt mà trên Cloud Phone:** Trên môi trường trọng tâm là Cloud Phone (VMOS Cloud) nơi Ant Container vận hành 4 vùng game, quyền root luôn sẵn có, giúp Tầng 1 hoạt động tức thì với hiệu năng tối đa.
- **Tương thích ngược 100%:** Các ứng dụng không yêu cầu `SO_PEERCRED` vẫn chạy bình thường trên máy không root mà không bị ảnh hưởng.

### Hạn chế (Cons):
- Tính năng liên kết trực tiếp ở tầng kernel socket không khả dụng trên các thiết bị unrooted thuần túy nếu không cấp quyền ADB hoặc Root.

---

## 📌 Quyết Định (Decision)

**Chấp thuận (Accepted)** làm quy chuẩn kỹ thuật chính thức cho lộ trình phát triển Milestone 2 của Ant Container.
