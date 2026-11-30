# ADR-0001: Duy trì targetSdkVersion = 28 cho Engine ảo hóa

## Trạng thái
**Accepted** (Đã chấp thuận)

## Bối cảnh
Android 9.0 (API 28) bắt đầu áp dụng cơ chế hạn chế Hidden API (Dark Greylist, Blacklist). Từ Android 10 (API 29) đến Android 17 (API 37), Google liên tục siết chặt việc truy cập các API nội bộ qua Reflection và JNI. Trong Android 17, `VMRuntime.setHiddenApiExemptions` thậm chí bị chuyển sang nhóm `core-platform-api`, hoàn toàn chặn các ứng dụng bên thứ ba.

BlackBox Engine dựa trên việc hook các cấu trúc nội bộ của Android runtime (như `ActivityThread`, `ServiceManager`, `IPackageManager`, `IActivityManager`). Nếu bị chặn Hidden API, engine sẽ sụp đổ hoàn toàn trong quá trình khởi động.

## Quyết định
Cố định `targetSdkVersion = 28` cho module `:container` và tiến trình `:black`:
1. Android duy trì một chính sách mềm ("soft-enforcement policy") cho các ứng dụng có `targetSdkVersion <= 28`.
2. Khi ứng dụng truy cập các hidden API thuộc nhóm `unsupported`, hệ thống chỉ ghi cảnh báo vào logcat thay vì ném ngoại lệ `NoSuchMethodException` hoặc chặn truy cập.
3. Kết hợp với chuỗi 3 bước dự phòng (Native symbol lookup ➔ JNI fallback ➔ Natural soft policy) để bảo đảm tương thích trên mọi phiên bản từ Android 10 đến 17.

## Các phương án đã xem xét
- **Nâng targetSdk lên 34/35/36:** Khiến các cuộc gọi `ActivityThread.currentActivityThread()` bị chặn, engine không thể khởi tạo trên thiết bị chưa root.
- **Sử dụng Xposed / Magisk LSPosed:** Đòi hỏi thiết bị phải root và cài framework bên ngoài, đi ngược lại mục tiêu hoạt động độc lập trên VMOS và máy không root.

## Hệ quả
### Tích cực:
- Engine hoạt động ổn định trên toàn bộ dải Android 10, 11, 12, 13, 14, 15, 16, 17 mà không cần root.
- Không phụ thuộc vào các kỹ thuật can thiệp bạo lực vào bộ nhớ kernel.

### Tiêu cực & Đánh đổi:
- **Không thể phát hành trên Google Play Store:** Google Play bắt buộc các ứng dụng mới phải target SDK tối thiểu 34+.
- Ứng dụng chỉ được phân phối dưới dạng cài đặt trực tiếp (sideloaded APK).
- Cần tắt cảnh báo `ExpiredTargetSdkVersion` trong cấu hình Android Lint.
