# Phát triển Ant Container

## Build và lint

```powershell
.\gradlew.bat --offline -I tools/build-debug.init.gradle :container:assembleDebug :container:lintDebug
```

Chỉ dùng `--offline` khi các dependency đã có trong Gradle cache. Init script xử lý cấu hình shrinker của thư viện khi build debug. Cảnh báo lint về yêu cầu target SDK của Google Play được loại riêng vì bản này cài trực tiếp và giữ target 28 cho engine; các kiểm tra lint khác vẫn hoạt động.

## Các kiểm tra host

```powershell
python tools/tests/run_account_isolation_test.py
python tools/tests/run_game_login_isolation_test.py
python tools/tests/run_region_game_identity_test.py
```

Các kiểm tra Java độc lập khác nằm trong `tools/tests`. Ví dụ, dùng JDK 17 để biên dịch và chạy:

```powershell
javac -d build/obsolete-bundle-check Bcore/src/main/java/top/niunaijun/blackbox/utils/ObsoleteGameBundles.java tools/tests/ObsoleteGameBundlesTest.java
java -cp build/obsolete-bundle-check ObsoleteGameBundlesTest
javac -d build/window-state-check container/src/main/java/vn/antcontainer/RegionWindowState.java tools/tests/RegionWindowStateTest.java
java -cp build/window-state-check vn.antcontainer.RegionWindowStateTest
```

Host tests dùng các lớp thay thế Android nhỏ; vẫn cần kiểm tra thật trên VMOS. Không nhập mật khẩu hoặc mã xác minh vào log, script hay báo cáo.

## Nguyên tắc lưu trữ

- Không sao chép tài khoản giữa các vùng, không dùng chung cơ sở dữ liệu/cookie/token.
- Chỉ di chuyển hoặc dọn cache tài nguyên khi không có game đang chạy.
- Chỉ bỏ bản tài nguyên riêng cũ khi phiên bản khởi động đã chuyển sang bản chung và file thay thế khớp checksum trong catalog của game.
- Khi không xác định được phiên bản, gặp file lạ hoặc checksum sai, giữ nguyên bản riêng.
- Không xóa tài nguyên chung theo thao tác xóa một vùng; những vùng còn lại có thể vẫn cần chúng.

Nhật ký lịch sử của engine gốc được lưu ở [docs/upstream/DEVELOPMENT.md](docs/upstream/DEVELOPMENT.md); những thử nghiệm root/WhatsApp trong đó không thuộc luồng ứng dụng hiện tại.
