# ADR-0002: Giới hạn duy nhất ABI arm64-v8a cho Container Module

## Trạng thái
**Accepted** (Đã chấp thuận)

## Bối cảnh
BlackBox Engine và game mục tiêu (Ant Legion) chứa nhiều thư viện nhị phân C/C++ (JNI so files). Việc đóng gói đa kiến trúc (`armeabi-v7a`, `arm64-v8a`, `x86`, `x86_64`) làm tăng kích thước APK lên gấp nhiều lần và gây lãng phí bộ nhớ RAM khi chạy trong môi trường ảo hóa đám mây (Cloud Phone / VMOS).

## Quyết định
Giới hạn cấu hình `ndk.abiFilters` trong `container/build.gradle` duy nhất kiến trúc `arm64-v8a`:
1. Môi trường triển khai trọng tâm (VMOS Cloud Android 13/14) và 99% thiết bị Android từ 2020 trở lại đây đều sử dụng kiến trúc vi xử lý 64-bit ARM.
2. Giảm dung lượng file cài đặt APK từ ~15 MB xuống còn ~1.4 MB - 4.6 MB.
3. Tiết kiệm tài nguyên nạp thư viện động vào bộ nhớ (page cache và heap).

## Các phương án đã xem xét
- **Hỗ trợ cả 32-bit (`armeabi-v7a`):** Chỉ cần thiết cho các máy đời rất cũ (Android 7 trở về trước), không thuộc đối tượng người dùng của Ant Container.
- **Tạo Universal APK (Fat APK):** Kích thước file lớn, thời gian tải và cài đặt lâu trên cloud.

## Hệ quả
### Tích cực:
- Kích thước APK cực kỳ nhỏ gọn (~1.4 MB cho bản slim).
- Giảm tải bộ nhớ khi chạy đồng thời nhiều vùng.

### Tiêu cực & Đánh đổi:
- Không thể cài đặt trên các thiết bị hoặc giả lập thuần 32-bit cũ.
