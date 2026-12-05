# Điều khiển Ant Container từ trình duyệt

Trong Ant Container, mở vùng ở chế độ màn ảo rồi vào **Cài đặt → Điều khiển trên web**. Chọn vùng, nhập địa chỉ và khóa tạo phiên của máy chủ, bấm **Tạo liên kết** rồi **Sao chép liên kết**. Mở liên kết bằng trình duyệt để bấm, kéo/vuốt và dùng nút **Quay lại**.

Mỗi liên kết có hạn 15 phút và cho phép một trình duyệt nhận quyền điều khiển. Nếu tải lại trang hoặc ngắt kết nối, tạo liên kết mới trong app. Nút **Dừng chia sẻ** cắt video và thao tác trên thiết bị. Màn ảo thông thường cần giữ preview đang hiển thị. Màn ảo ADB lấy hình từ phiên riêng của vùng.

## Chế độ thường trực (nhập mã trên web)

Bật **Chế độ thường trực** trong hộp thoại Điều khiển trên web để vùng có một **mã truy cập cố định** (app tự sinh, xem và đổi mã ngay trong hộp thoại). Khi phiên thường trực đang chạy, chỉ cần mở trang chủ của máy chủ, nhập mã là kết nối — không cần tạo liên kết mới. App tự gia hạn phiên trên máy chủ và tự kết nối lại khi mất kết nối; trình duyệt rời đi chỉ nhả quyền điều khiển, phòng vẫn mở cho lần vào sau. Mã là chìa khóa đứng vào vùng: máy chủ giới hạn 5 lần nhập sai trong 5 phút cho mỗi địa chỉ IP, và nên **Đổi mã** ngay khi nghi ngờ mã bị lộ. Nút **Dừng chia sẻ** trong app tắt hẳn chế độ thường trực.

## Chạy thử trên máy phát triển

Trên Windows, đặt `Start-Ant-Web-Control.cmd` cạnh `ant-web-control.exe` và mở tệp `.cmd`. Trình khởi động chép khóa vào clipboard và lưu khóa dưới dạng mã hóa theo tài khoản Windows hiện tại. Nếu clipboard đã đổi, mở lại tệp `.cmd` để chép khóa mà không dừng máy chủ. Dán khóa vào Ant Container trước khi sao chép URL HTTPS.

Nếu chạy từ mã nguồn, dùng Go 1.23 trở lên. Từ thư mục `tools/web-control`, trong Windows PowerShell hoặc PowerShell 7 chạy:

```powershell
$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
$env:ANT_WEB_PUBLISHER_KEY = [BitConverter]::ToString($bytes).Replace('-', '')
Set-Clipboard -Value $env:ANT_WEB_PUBLISHER_KEY
go run .
```

Với Android kết nối qua ADB trên cùng máy, chạy `adb reverse tcp:8080 tcp:8080` ở cửa sổ khác. Nhập `http://127.0.0.1:8080` trong app và dùng giá trị `$env:ANT_WEB_PUBLISHER_KEY` từ cửa sổ chạy máy chủ. Mở liên kết do app tạo trên trình duyệt của máy phát triển.

## Dùng từ VMOS hoặc qua Internet

Chạy bản build Go trên máy chủ có địa chỉ HTTPS mà cả VMOS và trình duyệt truy cập được. Có thể dùng reverse proxy HTTPS trước địa chỉ lắng nghe mặc định, hoặc dùng `-listen`, `-tls-cert` và `-tls-key` để phục vụ TLS trực tiếp. Đặt một khóa tạo phiên ngẫu nhiên riêng cho máy chủ và nhập khóa đó trong app một lần; app lưu cả địa chỉ máy chủ lẫn khóa tạo phiên cho các lần sau.

Đặt `ANT_WEB_ICE_SERVERS` thành một mảng JSON theo cấu hình STUN/TURN của bạn. Mỗi mục có `urls`, cùng `username` và `credential` cho TURN. Trình duyệt được cấp thông tin ICE sau khi nhận phiên, nên dùng tài khoản TURN dành riêng cho máy chủ này. TURN cần thiết khi hai đầu không tạo được kết nối ngang hàng trực tiếp. Máy chủ Go chỉ chuyển tiếp SDP để thiết lập kết nối. Video và thao tác đi qua WebRTC, trực tiếp hoặc qua TURN.

Nếu dùng Cloudflare Realtime TURN trên Windows, chạy `Enable-Cloudflare-TURN.ps1` cạnh tệp `.cmd` **một lần**. Nhập **TURN Token ID** và **TURN API token** của Realtime; script kiểm tra thông tin, lưu mã hóa bằng DPAPI trên máy rồi khởi động lại máy chủ. Từ đó máy chủ tự xin thông tin TURN mới trước khi hết hạn (mỗi thông tin có hạn một giờ) và mọi lần mở `Start-Ant-Web-Control.cmd` về sau đều tự bật TURN qua TLS cổng 443 — không cần chạy lại script. Cũng có thể đặt trực tiếp hai biến môi trường `ANT_WEB_TURN_KEY_ID` và `ANT_WEB_TURN_API_TOKEN` cho máy chủ. Cửa sổ Cloudflare Tunnel vẫn chạy và địa chỉ HTTPS vẫn dùng được.

### Khởi động 1 click trên Windows và mã truy cập theo vùng

Chạy `Enable-Cloudflare-TURN.ps1` một lần để lưu khóa TURN, sau đó mỗi lần chỉ cần mở **`Start-Ant-All.cmd`**: tệp này khởi động máy chủ (kèm TURN tự làm mới), mở Cloudflare Tunnel nếu có `cloudflared.exe` đặt cạnh, rồi hiện bảng trạng thái gồm **địa chỉ web**, **mã truy cập của từng vùng** và **đường dẫn vào thẳng từng vùng** (dạng `https://…/#code=<mã>` — mở là vào, không cần nhập mã).

Mã truy cập của từng vùng do **máy chủ cấp và lưu bền vững** trong tệp `ant-rooms.json` cạnh tệp thực thi (đổi đường dẫn bằng biến `ANT_WEB_STATE_FILE`). App tự hỏi máy chủ để nhận mã của vùng khi bật chia sẻ thường trực (`POST /api/regions/code`, khóa tạo phiên), nên mã trong app, trên bảng trạng thái và trên web luôn khớp nhau. Danh sách vùng kèm trạng thái trực tuyến xem tại `GET /api/regions` (khóa tạo phiên). Muốn cấp mã mới cho một vùng, xóa mục của vùng đó trong `ant-rooms.json` rồi khởi động lại máy chủ.

Trong app, chế độ thường trực là mặc định và tùy chọn **Tự động chia sẻ thường trực khi mở vùng** (mặc định bật) khiến vùng tự lên sóng ngay khi màn ảo được mở, dùng địa chỉ và khóa tạo phiên đã lưu — không cần mở hộp thoại Điều khiển trên web. Địa chỉ tunnel kiểu dùng thử (trycloudflare) vẫn thay đổi mỗi lần khởi động lại tunnel. Muốn địa chỉ cố định vĩnh viễn: chạy `Setup-Ant-Tunnel.cmd` một lần duy nhất (cần một tên miền đã có trong tài khoản Cloudflare) — nó tạo named tunnel `ant-container`, trỏ `ant.<tên-miền>` về máy chủ và lưu cấu hình cạnh các file chạy; từ đó `Start-Ant-All.cmd` tự dùng tunnel đặt tên và bảng trạng thái in địa chỉ cố định `https://ant.<tên-miền>`. Nhập địa chỉ đó một lần vào app là xong, khởi động lại bao nhiêu lần cũng không đổi.

### Chia sẻ trực tiếp qua HTTPS

Để dùng luồng trực tiếp qua HTTPS, cập nhật APK rồi mở `Start-Fast-HTTPS.cmd` trong bộ máy chủ Fast HTTPS. Tệp khởi động chuyển máy chủ Ant Container trên cổng 8080 sang bản mới. Giữ cửa sổ tunnel chạy và tạo liên kết mới trong app.

Bản mới ưu tiên WebSocket cho khung hình JPEG và thao tác. Nhịp gửi mục tiêu là khoảng 12 khung hình/giây, với cạnh dài tối đa 800 pixel. Thao tác được chuyển tiếp riêng, không phải chờ khung hình kế tiếp. Khi mạng chậm, app có thể bỏ qua lần lấy hình và máy chủ giữ khung hình mới nhất. Luồng HTTP thông thường vẫn phục vụ phiên từ APK cũ hoặc khi kết nối WebSocket ban đầu bị chặn.

## Key khách hàng và trang quản lý

Ngoài mã vùng (dành cho chủ máy), máy chủ còn cấp **key khách hàng** bán theo thời gian: mỗi key gồm 12 ký tự dễ nhập (dạng `XXXX-XXXX-XXXX`), gắn với **một hoặc nhiều vùng** và một hạn dùng chung, lưu trong `ant-keys.json` cạnh file exe (đổi đường dẫn bằng `ANT_WEB_KEYS_FILE`). Khách mở trang điều khiển và nhập key (hoặc mở link vào thẳng `/#k=<key>`): key một vùng thì vào thẳng vùng đó; key nhiều vùng thì trang hiện tất cả các máy đã thuê với hai kiểu xem — **Danh sách** (xem/điều khiển từng máy, bấm tab để chuyển máy) và **Lưới** (mọi máy phát cùng lúc, chạm vào ô nào điều khiển ô đó). Trang hiện thời gian còn hiệu lực của key và tự ngắt toàn bộ máy khi key hết hạn. Key hết hạn hoặc bị thu hồi thì không vào mới được, và phiên đang chơi cũng bị app đóng ở lần gia hạn phòng kế tiếp (tối đa ~4 phút). Mỗi vùng tại một thời điểm chỉ có một người điều khiển. Nếu vùng của key đang tắt, trang hiện nút **Mở máy**: app giữ một kết nối chờ (long-poll) tới máy chủ, nhận lệnh là mở vùng ngay trên điện thoại, vùng mở xong tự chia sẻ và trang tự kết nối — nút chỉ hiện khi điện thoại đang liên lạc được với máy chủ.

Khách còn có **chế độ chỉ xem**: khi máy của key đang có người khác điều khiển (hoặc khách chỉ muốn ngó qua), trang cho xem trực tiếp hình máy dạng ảnh chụp cập nhật vài giây một lần mà không chiếm quyền điều khiển — điện thoại chỉ gửi ảnh xem trước cho vùng đang có người xem (đường truyền CPU/HTTPS; phiên dùng GPU zero-copy thì không có ảnh xem trước).

Trang quản lý còn có bảng **Tất cả vùng**: app báo cáo toàn bộ vùng (tên + đang mở hay đang tắt) kèm mỗi lần chờ lệnh, nên /admin liệt kê mọi máy với trạng thái trực tuyến / đang mở / đang tắt và nút **Mở máy / Đóng máy** cho từng vùng — lệnh đóng đi qua cùng kênh chờ lệnh với lệnh mở và app đóng vùng bằng đúng đường đóng của menu nổi.

Trang quản lý ở địa chỉ `/admin` đăng nhập bằng **khóa quản trị riêng** — không phải khóa tạo phiên (khóa tạo phiên nằm trong app và các script, không nên đồng thời là khóa đúc/thu hồi key bán). Máy chủ tự sinh khóa quản trị ở lần chạy đầu và lưu vào `ant-admin.txt` cạnh file exe (bảng trạng thái cũng in ra), hoặc đặt sẵn qua biến môi trường `ANT_WEB_ADMIN_KEY`. Nếu không sinh/lưu được khóa quản trị thì /admin mới quay về dùng khóa tạo phiên như trước.

Về độ tin cậy kết nối: app gia hạn phòng mỗi 4 phút (hạn phòng 15 phút) và tự thử lại có giãn cách khi rớt; máy chủ còn theo dõi kênh lệnh của app — app im lặng quá 3 phút (crash, bị tắt, mất điện thoại) thì các vùng của nó hiện là đang tắt thay vì để khách ghép nối vào phiên chết cho tới khi hết hạn 15 phút.

Trang quản lý ở địa chỉ `/admin` (đăng nhập bằng khóa quản trị): tạo key theo các vùng (nhập cách nhau dấu phẩy) + thời hạn (theo phút — cho key dùng thử — theo giờ hoặc theo ngày, tối thiểu 5 phút) + tên khách, xem danh sách key với trạng thái và lần dùng cuối, thu hồi key, gia hạn key, và xem vùng nào đang trực tuyến. Đầu trang admin có **tổng quan** (số key theo trạng thái, số máy đang mở/đang có khách, điện thoại còn liên lạc với máy chủ không), cuối trang có **nhật ký sử dụng** (ai vào bằng key nào, lúc nào, có mở máy từ web không; lưu ở `ant-usage.jsonl` cạnh file exe), và nút **xuất danh sách key ra CSV**. File `ant-keys.json` mỗi lần ghi đều giữ bản trước thành `ant-keys.json.bak`.

Trang công khai `/status` cho khách chưa có key: danh sách máy với trạng thái trống/đang bận/đang tắt và mục mua key — tiêu đề, bảng giá và liên hệ lấy từ biến môi trường `ANT_WEB_SHOP_TITLE`, `ANT_WEB_SHOP_PRICES`, `ANT_WEB_SHOP_CONTACT` của máy chủ (để trống thì ẩn mục mua). Trang khách hiện tên máy như trong app, phân biệt máy đang có người điều khiển, có nút toàn màn hình, và đếm ngược hạn key đổi màu khi còn dưới 10 phút. Ở dạng lưới, ô đang điều khiển phát hình đầy đủ còn các ô nền tự xin điện thoại hạ độ phân giải xuống bậc nhỏ nhất để nhiều máy phát cùng lúc vẫn nhẹ.

## Nhiều thiết bị, một shop (đa máy chủ)

Một máy chủ có thể phục vụ **nhiều thiết bị** chạy app cùng lúc. Mỗi thiết bị có một **Mã máy chủ** (trong app: hộp thoại Điều khiển trên web → trường "Mã máy chủ"; chữ thường, số, `-`, `_`, tối đa 32 ký tự). Một "máy" trên web là cặp **(mã máy chủ, số vùng)**: vùng 1 của thiết bị `pad2` và vùng 1 của thiết bị chính là hai máy khác nhau ở mọi nơi — mã phòng, key gắn máy, lệnh mở/đóng/xóa dữ liệu và bảng trạng thái đều tách theo thiết bị, và lệnh chỉ đi tới đúng thiết bị sở hữu máy đó. Trang /admin nhóm máy theo thiết bị kèm trạng thái kết nối từng thiết bị; trang /status gộp tất cả máy của mọi thiết bị thành một bể chung; key "máy bất kỳ" được cấp máy trống trên bất kỳ thiết bị nào.

Thiết bị chưa đặt mã (app cũ, hoặc để trống) thuộc về máy chủ **`main`** — chính là thế giới một thiết bị trước đây: toàn bộ dữ liệu có sẵn (`ant-rooms.json`, `ant-keys.json`) được hiểu là của `main` mà không cần chuyển đổi, nên nâng cấp không mất gì. Tạo key gắn máy ở thiết bị phụ trên /admin bằng cách viết `pad2:3` trong ô Máy (máy ở thiết bị chính viết số vùng như cũ).

Lưu ý vận hành: **mỗi thiết bị phải có một mã khác nhau**. Hai thiết bị trùng mã sẽ tranh nhau đúng như một thiết bị xuất hiện hai lần (danh sách máy nhảy qua lại, lệnh mở máy đi nhầm thiết bị). Đổi mã trên một thiết bị đang có khách chơi sẽ làm các phiên của thiết bị đó mất hiệu lực sau ít phút — hãy đổi khi máy trống.

Đổi mã để lại "bóng" của mã cũ trên máy chủ (danh sách máy và mã phòng của lần báo cáo cuối). Dọn bóng bằng nút **Xóa máy chủ** trên tiêu đề nhóm của thiết bị đó ở trang /admin (chỉ hiện khi thiết bị đang mất kết nối), hoặc `POST /api/admin/hosts/{mã}/delete`. Máy chủ chỉ cho xóa khi thiết bị đang mất kết nối, không key còn hiệu lực nào gắn vào máy của nó, không có wipe bàn giao đang chờ và không có phiên khách đang chạy — bị chặn ở đâu, máy chủ trả rõ lý do đó. Xóa là vĩnh viễn: thiết bị dùng lại mã cũ về sau sẽ nhận mã phòng mới.

## Kiểm thử máy chủ

```sh
go test ./...
```

Trong app, hộp thoại Nhật Ký có thêm lựa chọn "Gửi lên máy chủ Windows" (menu của nút Xuất .txt): báo cáo chẩn đoán được tải thẳng lên server bằng khóa tạo phiên và lưu trong thư mục `ant-logs` cạnh file exe (đổi chỗ bằng biến `ANT_WEB_LOG_DIR`), tên file kèm thời gian nhận.
