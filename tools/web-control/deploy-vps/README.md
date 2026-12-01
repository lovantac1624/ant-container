# Dọn Web Control lên VPS — hướng dẫn từng bước

Mục tiêu: server chạy cố định trên VPS (Singapore), địa chỉ web **không bao giờ đổi**,
TURN tự chủ bằng coturn, máy tính Windows **không cần bật** nữa.
Toàn bộ cài đặt gói trong 1 lần dán lúc tạo VPS — không cần mở terminal.

## Cần mua 2 thứ

1. **VPS**: Vultr (vultr.com) → Deploy → Cloud Compute → **Singapore** →
   **Ubuntu 24.04** → gói rẻ nhất **1 CPU / 1 GB RAM (~$6/tháng)** là đủ.
   (Hetzner Singapore cũng được, rẻ hơn một chút.)
2. **Tên miền riêng**: mua ở Porkbun hoặc Cloudflare Registrar, ~$10/năm.
   Lưu ý: phải là domain gốc (ví dụ `antcuaban.com`) — subdomain miễn phí
   kiểu `ggff.net` không dùng được cho việc này.

## Bước 1 — Chuẩn bị file cloud-init

Mở file `cloud-init.yaml` trong thư mục này, sửa **5 chỗ** đánh dấu `<<<<< >>>>>`:

| Chỗ | Điền gì | Lấy ở đâu |
|---|---|---|
| `DOMAIN` | Tên miền vừa mua | — |
| `PUBLISHER_KEY` | Khóa tạo phiên **đang dùng hiện tại** (giữ nguyên thì app không phải đổi khóa) | Mở app → Web Control |
| `ADMIN_KEY` | Khóa admin hiện tại | File `ant-admin.txt` cạnh exe Windows (hoặc bảng trạng thái Show-Ant-Status) |
| `ant-keys.json` | Toàn bộ nội dung file `ant-keys.json` | Cạnh exe Windows hiện tại |
| `ant-rooms.json` | Toàn bộ nội dung file `ant-rooms.json` | Cạnh exe Windows hiện tại |

## Bước 2 — Tạo VPS và dán cloud-init

Lúc tạo VPS trên Vultr, ở mục **Additional Features / User Data (Cloud-Init)**,
dán toàn bộ nội dung file `cloud-init.yaml` đã sửa vào, rồi bấm Deploy.

VPS tự cài mọi thứ trong khoảng 5–10 phút: build server từ GitHub, cài coturn,
cấp HTTPS, mở tường lửa, tự chạy lại khi khởi động lại máy.

## Bước 3 — Trỏ tên miền về VPS (làm ngay sau khi VPS có IP)

Ở trang quản lý domain (Porkbun/Cloudflare) → DNS → thêm bản ghi:

- Type: **A**, Name: **@**, Value: **địa chỉ IP của VPS**

Caddy sẽ tự xin chứng chỉ HTTPS khi thấy bản ghi này (có thể mất vài phút).

## Bước 4 — Kiểm tra và chuyển app sang địa chỉ mới

1. Mở `https://<ten-mien>/status` — thấy trang trạng thái các vùng là server đã sống.
2. Mở app → **Web Control** → đổi **địa chỉ server** thành `https://<ten-mien>`
   (khóa tạo phiên giữ nguyên như cũ) → Lưu.
3. Vào Cài đặt → **Kiểm tra kết nối** — các mục phải xanh.
4. Gửi 1 khách link mới `https://<ten-mien>/#k=...` để thử vào vùng.

Xong thì **tắt server trên máy Windows** (không chạy Start-Ant-All nữa) để tránh
nhầm lẫn — từ nay chỉ còn một server duy nhất trên VPS.

## Lưu ý

- Link khách từ nay cố định theo tên miền, in/gửi một lần dùng mãi.
- Khóa khách, mã vùng, nhật ký sử dụng nằm trong `/opt/antweb/` trên VPS.
- Muốn cập nhật server khi có bản mới: bản cloud-init này build từ nhánh
  `main` trên GitHub tại thời điểm tạo VPS; khi cần nâng cấp, báo Muse để
  được hướng dẫn cách cập nhật 1 lệnh.
