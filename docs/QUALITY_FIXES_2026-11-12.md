# Các sửa đổi bảo mật / kiểm thử / chất lượng — 12-11-2026

## Mức độ hoàn thành

| Mục | Sửa đổi | Kiểm chứng đã thực hiện |
|---|---|---|
| P1 bootstrap provider | Non-exported 50 provider; kiểm tra calling UID và payload trước khi trả Binder; bảo vệ bổ sung 201 activity/service/receiver proxy khác + 50 ProxyPendingActivity; giữ 50 JobService có BIND_JOB_SERVICE | Static audit PASS; kiểm thử IPC thực trên Android chưa chạy |
| P1 unit test | Sửa 2 chỗ khởi tạo VisualBoardFrame không còn rawRowCount/rawColCount | 3 bài test matcher chạy bằng Kotlin/JVM + stubs, PASS; chưa có full Android Gradle test |
| P2 security audit | Không miễn trừ Proxy; phát hiện exported thiếu quyền, quyền quá yếu, provider thiếu exported; lỗi trả exit status 1; kiểm manifest hợp nhất nếu có; bỏ câu '100% PASSED' | 10 regression tests audit PASS; source-manifest audit PASS |
| P2 JaCoCo | Bao gồm đường dẫn class của Kotlin và Java; ép thất bại nếu thiếu Kotlin output/execution data; CI kiểm XML có XepGachSession và XepGachVisualMatcher | 2 Python regression tests PASS; chưa sinh báo cáo thật do thiếu Android SDK/Gradle |
| P2 cấu trúc + lint | Tách phần lấy màu và occupancy khung board ra `XepGachBoardFrameSampler.kt`; session chỉ điều phối; thêm test synthetic frame; lint app `abortOnError true` | Kotlin/JVM smoke test sampler PASS; chưa chạy lintGradle/Android SDK |

**Không giả định rằng bản sửa đã build thành công APK**: môi trường kiểm tra không có Android SDK, chưa có kiểm chứng trên ROM hoặc thiết bị thật. `XepGachSession.kt` vẫn lớn (>4.400 dòng): đây là bước tách module đầu tiên, không phải tái cấu trúc hoàn toàn.

## Cách chạy đầy đủ trên Windows

Mở PowerShell/CMD tại thư mục `ant-container`, cấu hình Android SDK theo Android Studio:

```bat
python -m unittest discover -s tools/tests -p "test_*.py" -v
python tools/security_audit.py
python tools/run_all_tests.py
gradlew.bat -I tools/build-debug.init.gradle :container:assembleDebug
gradlew.bat :container:testDebugUnitTest :Bcore:testDebugUnitTest :container:jacocoTestReport :Bcore:jacocoTestReport
gradlew.bat -I tools/build-debug.init.gradle :container:lintDebug
python tools/verify_coverage.py
python tools/security_audit.py
```

Chạy **security audit sau build** để rà manifest hợp nhất. Nếu lint thất bại, xử lý từng lỗi trước khi phát hành; không tắt lint để cho CI chạy qua. Chạy kiểm thử IPC và chức năng khởi tạo guest trên thiết bị Android trước khi phân phối APK.

## Rủi ro còn lại

- Hành vi các stub khi `exported="false"` cần được regression-test qua Android 13/14 và ROM cụ thể. Stub dùng qua app khác (khác UID) sẽ bị chặn theo chủ đích; nếu tính năng hợp lệ cần được gọi qua app ngoài, phải thiết kế cổng IPC đã xác thực thay vì mở lại mọi stub.
- `Binder.getCallingUid()` không là ranh giới cách ly giữa các guest đang chạy dưới cùng UID. Không phát hành sản phẩm dựa vào kiểm tra UID đơn lẻ.
- JaCoCo chỉ đo test JVM của module Gradle; 7 host suites và regression test Python được báo cáo riêng. Coverage Bcore có thể vẫn thấp, cần bổ sung test thích hợp chứ không thay thế bằng tỷ lệ cộng dồn sai lệch.
- Chưa đo được coverage/lint thực tế. Không khẳng định lỗi lint đã hết hoặc độ bao phủ đã tăng tới ngưỡng nào.
