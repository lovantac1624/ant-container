# ADR-0003: Cơ chế 2 tầng UID Spoofing & GMS Signature Passthrough

## Trạng thái
**Accepted** (Đã chấp thuận)

## Bối cảnh
Khi một ứng dụng chạy bên trong môi trường ảo hóa, các dịch vụ hệ thống (như Google Play Services, Firebase SDK) và bản thân game tiến hành kiểm tra danh tính thông qua:
1. `Binder.getCallingUid()` hoặc hàm C library `getuid()`: Nếu trả về UID của container thay vì UID ảo của app, quá trình xác thực bị lỗi.
2. Kiểm tra chữ ký chứng chỉ gói ứng dụng (`PackageManager.GET_SIGNING_CERTIFICATES`): Nếu trả về chứng chỉ của Ant Container, GMS sẽ từ chối cấp token (`DEVELOPER_ERROR`).

## Quyết định
Áp dụng giải pháp 2 tầng can thiệp danh tính:
1. **Userspace UID Spoofing:**
   - *Tầng Java:* Hook `Binder.getCallingUid()` bằng Dynamic Proxy / Hooking để trả về UID ảo tương ứng trong `VUidTable`.
   - *Tầng Native:* Dùng PLT Hook trên `libc.so` thay thế hàm `getuid()` và `geteuid()`.
2. **GMS Signature Passthrough:**
   - Tại thời điểm cài đặt ứng dụng vào vùng ảo, trích xuất và lưu trữ mảng chứng chỉ chữ ký gốc (`Signature[]`).
   - Hook `IPackageManager.getPackageInfo()` để trả về chữ ký gốc khi cờ `GET_SIGNATURES` hoặc `GET_SIGNING_CERTIFICATES` được yêu cầu bởi các gói Google hoặc guest app.

## Các phương án đã xem xét
- **Bỏ qua xác thực chữ ký (Signature Bypass):** Gây lỗi bảo mật và vi phạm tính toàn vẹn của ứng dụng khách.
- **Can thiệp trực tiếp vào nhân Kernel (`SO_PEERCRED`):** Chỉ thực hiện được trên thiết bị root qua `setresuid` (đang nghiên cứu ở Milestone 2); không khả thi cho người dùng thông thường.

## Hệ quả
### Tích cực:
- Cho phép Google Play Services, Google Sign-In và Firebase khởi tạo thành công bên trong vùng ảo.
- Bảo đảm tính độc lập danh tính giữa các vùng khác nhau.

### Tiêu cực & Đánh đổi:
- Chỉ có hiệu lực trong không gian người dùng (Userspace). Socket TCP/Unix cấp kernel vẫn mang UID thật của tiến trình mẹ.
