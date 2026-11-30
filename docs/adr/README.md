# Architecture Decision Records (ADRs)

Thư mục này lưu trữ các hồ sơ quyết định kiến trúc (Architecture Decision Records) của dự án **Ant Container**. Mỗi tài liệu ghi lại bối cảnh, lý do kỹ thuật, các phương án đã xem xét, và hệ quả kỹ thuật của từng quyết định kiến trúc cốt lõi.

---

## Danh mục ADR

| Mã số | Tiêu đề | Trạng thái | Ngày quyết định |
|:---:|---|:---:|:---:|
| [ADR-0001](0001-targetsdk-28-soft-policy.md) | Duy trì `targetSdkVersion = 28` cho Engine ảo hóa | **Accepted** | 2026-08-12 |
| [ADR-0002](0002-arm64-v8a-single-abi.md) | Giới hạn duy nhất ABI `arm64-v8a` cho Container Module | **Accepted** | 2026-11-01 |
| [ADR-0003](0003-userspace-uid-spoofing-and-gms-signature.md) | Cơ chế 2 tầng UID Spoofing & GMS Signature Passthrough | **Accepted** | 2026-08-12 |
| [ADR-0004](0004-milestone2-kernel-companion-design.md) | Thiết kế Cầu Nối Nhân & Ptrace Injection cho Milestone 2 | **Accepted** | 2026-11-12 |
