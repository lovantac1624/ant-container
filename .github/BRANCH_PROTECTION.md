# Quy định Bảo vệ Nhánh (Branch Protection Rules)

Tài liệu này hướng dẫn cấu hình Branch Protection Rules trên GitHub cho repository **Ant Container** nhằm đảm bảo độ tin cậy và chất lượng mã nguồn trước khi merge vào nhánh chính.

---

## 1. Các nhánh áp dụng
- `main` / `master` (Nhánh production/release)
- `develop` (Nhánh phát triển tích hợp)

---

## 2. Cấu hình đề xuất trên GitHub

Điều hướng tới **Settings** → **Branches** → **Branch protection rules** → **Add branch ruleset / protection rule**:

### A. Require a pull request before merging
- ✅ **Bắt buộc**: Bật tính năng này để ngăn chặn commit/push trực tiếp vào nhánh được bảo vệ.
- **Require approvals**: Tối thiểu `1` phê duyệt từ reviewer/peer.
- **Dismiss stale pull request approvals when new commits are pushed**: Bật để bảo đảm code mới luôn được duyệt lại.
- **Require review from Code Owners**: Khuyến nghị nếu có nhiều module độc lập (Bcore vs container).

### B. Require status checks to pass before merging
- ✅ **Bắt buộc**: Yêu cầu CI hoàn thành và pass trước khi merge.
- **Status checks cần thiết**:
  - `build-and-test` (Job chạy trong `.github/workflows/build-container.yml`)
  - Unit tests (`:container:testDebugUnitTest`, `:Bcore:testDebugUnitTest`)
  - Lint validation (`:container:lintDebug`)
  - Host isolation tests (Python / Java)
- **Require branches to be up to date before merging**: Bật để tránh conflict ngầm.

### C. Require conversation resolution before merging
- ✅ Tất cả thảo luận, ghi chú trên PR phải được giải quyết (Resolve conversation) trước khi merge.

### D. Do not allow bypassing the above settings
- ✅ Áp dụng cho cả Administrators (trừ trường hợp khẩn cấp).

---

## 3. Quy trình làm việc (Git Flow)

1. Tạo feature/fix branch từ `develop`:
   ```bash
   git checkout -b feature/ten-tinh-nang develop
   ```
2. Thực hiện commit theo chuẩn conventional commits:
   ```bash
   git commit -m "feat(container): mo ta thay doi"
   ```
3. Chạy test và lint cục bộ trước khi push:
   ```powershell
   .\gradlew.bat -I tools/build-debug.init.gradle :container:assembleDebug :container:lintDebug
   python tools/tests/run_account_isolation_test.py
   ```
4. Mở Pull Request vào `develop`.
5. Đợi CI chạy pass và có review approval trước khi merge (Squash and merge hoặc Rebase and merge).
