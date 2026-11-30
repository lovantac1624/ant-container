## Mô tả Thay đổi (Description)
<!-- Tóm tắt ngắn gọn những thay đổi được thực hiện trong Pull Request này -->

## Loại Thay đổi (Type of Change)
- [ ] 🐛 Sửa lỗi (Bug fix không làm thay đổi API)
- [ ] ✨ Tính năng mới (New feature không làm gãy tính tương thích cũ)
- [ ] ⚡ Tối ưu hiệu năng / bộ nhớ (Performance improvement)
- [ ] 📚 Cập nhật tài liệu (Documentation update)
- [ ] 🔧 Cải tiến CI/CD hoặc Build tooling (DevOps / Gradle)
- [ ] 🛡️ Nâng cao bảo mật (Security enhancement)

## Danh sách Kiểm tra (PR Checklist)
- [ ] Mã nguồn đã được build thành công cục bộ: `.\gradlew.bat :container:assembleDebug`
- [ ] Toàn bộ test suite đã pass: `python tools\run_all_tests.py`
- [ ] Không phát sinh cảnh báo Lint mới: `.\gradlew.bat :container:lintDebug`
- [ ] Đã thêm hoặc cập nhật tài liệu tương ứng (nếu có thay đổi kiến trúc/tính năng)
- [ ] Tuân thủ quy định bảo mật trong `SECURITY.md` (không lưu token, mật khẩu vào log)

## Thiết bị đã thử nghiệm (Tested Devices)
- Thiết bị / ROM: 
- Phiên bản Android (API level): 
- Trạng thái Root: [ ] Có / [ ] Không
