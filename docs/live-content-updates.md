# Cập nhật HUD, ảnh UI và item khi mở game

Client kiểm tra gói nội dung qua kết nối TCP game hiện có (`-110`), trước khi nạp giao diện. Không cần mở thêm cổng tải tài nguyên. Bản EXE nền phải được build và cài một lần để có trình cập nhật; EXE cũ không tự có code này. Chưa chuyển project sang WebGL: khi chuyển cần hoàn thành lớp kết nối WebSocket như tài liệu Windows đã nêu.

Gói mặc định kèm hai ảnh gốc ở zoom 2 (menu và icon 2000) để kiểm chứng việc tải/giải mã PNG trên EXE thật. Nội dung ảnh giữ nguyên như bản gốc; các độ lệch HUD mặc định đều bằng 0.

## Phát hành cập nhật

1. Sửa `data/live-content/release.json`: tăng `version`, ghi `message`, chỉnh `hud`. Giá trị `dx`, `dy` là độ lệch so với vị trí gốc, tính theo pixel logic, giới hạn -256 đến 256. Giữ bằng 0 để dùng bố cục hiện tại.
2. Nếu sửa bảng item/monster hoặc dữ liệu game đã cache, tăng `dataRevision`; nếu thay ảnh/animation đã cache, tăng `imageRevision`. Hai giá trị là chuỗi chữ/số/gạch ngang/gạch dưới, dài tối đa 48 ký tự. Không đổi revision của dữ liệu không bị thay đổi.
3. Thêm PNG vào `data/live-content/art/`, khai báo trong `files`. Có thể lấy nguồn ảnh từ `data/icon/` hoặc `client/unity/Prj_Unity_Htth/Assets/Resources/`. Công cụ không cho phát hành SQL, cấu hình hay credential.
4. Từ thư mục repo chạy `node tools/content/publish.mjs`. Công cụ kiểm cấu hình, xuất manifest và PNG theo SHA-256, rồi chuyển `current.txt` sau cùng. Giữ các file trong `objects/` và `releases/` của bản cũ để client đang tải dở vẫn tải xong.
5. Đưa thư mục `data/live-content/` đã xuất lên cùng thư mục dữ liệu của server mới. Server đọc manifest lúc client yêu cầu nên đổi HUD/PNG không cần restart. Người chơi mở lại client sẽ thấy màn kiểm tra/cập nhật, sau đó vào game.

Ví dụ thay ảnh khung skill ở zoom 2:

```json
{
  "kind": "ui",
  "path": "/interface/hotkey.png",
  "zoom": 2,
  "source": "data/live-content/art/hotkey-x2.png"
}
```

Ví dụ thay icon item: server nhận ID ảnh đầy đủ, thường bằng `2000 + icon` của item. Đây là ID icon, không phải ID item.

```json
{
  "kind": "icon",
  "path": "/icons/2456.png",
  "icon": 2456,
  "zoom": 2,
  "source": "data/icon/x2/2456.png"
}
```

Mỗi zoom cần khai báo ảnh tương ứng. Gói chỉ tải file đúng zoom của client. Giữ đúng kích thước, số frame và vị trí cắt ảnh của UI cũ; manifest không thay đổi mã đọc sprite sheet.

## Những phần HUD đã được cấu hình

| `id` | Thay đổi |
|---|---|
| `player` | Vị trí bảng nhân vật/HP/MP và vùng bấm mở thông tin nhân vật |
| `target` | Vị trí bảng thông tin mục tiêu |
| `skills` | Vị trí cụm skill; tọa độ vẽ và vùng bấm dùng chung mảng |
| `buffs` | Vị trí các nút skill buff |
| `effects` | Vị trí icon hiệu ứng/buff đang có |
| `move` | Vị trí cụm di chuyển và tọa độ nhận bấm |
| `server` | Vị trí khung thông báo server |

Đây là cấu hình các thành phần đã có. Thêm loại cửa sổ, hành vi nút, cơ chế item/skill hoặc opcode mới vẫn cần sửa code và build client. Không thể gửi một file C# mới cho bản IL2CPP cũ rồi tự chạy nó.

## Item mới và dữ liệu cũ

Thêm item cùng loại đã được hỗ trợ: cập nhật bảng SQL/template của server, chuẩn bị icon và tăng `dataRevision`/`imageRevision` khi cần, rồi phát hành gói. Không thay tài khoản hay nhân vật. Java hiện nạp bảng item vào bộ nhớ khi server khởi động; thay SQL trong lúc server đang chạy không tự sửa danh mục đã nạp. Quản trị cần nạp lại danh mục qua quy trình server hoặc khởi động lại server theo lịch. Trình cập nhật nội dung không tự import SQL hoặc restart server.

Cache ảnh, bảng item và phiên bản được đặt trong namespace riêng. Tài khoản đã nhớ, hotkey và tùy chọn cá nhân vẫn dùng khóa RMS cũ. Thay phiên bản ảnh từ server không còn gọi xóa toàn bộ RMS.

Gói ảnh UI tải sẵn theo cơ chế 1.2.7 cũ vẫn giữ làm nguồn dự phòng. PNG có trong gói cập nhật được ưu tiên trước nguồn này; không đổi namespace của toàn bộ gói UI cũ vì manifest mới có thể chỉ thay một vài ảnh.

## Toàn vẹn, tải lỗi và quay lui

Giới hạn phát hành: manifest 28 KiB để tương thích bộ đọc UTF của client gốc, tối đa 256 ảnh (số thực tế còn phụ thuộc dung lượng manifest), mỗi ảnh 4 MiB, cả gói 32 MiB; truyền từng đoạn 24 KiB. Client kiểm kích thước, SHA-256 và PNG, đồng thời thử giải mã ảnh bằng Unity trước khi lưu. Chỉ tạo commit sau khi đủ tài nguyên đúng zoom. Mất mạng hoặc hash sai giữ nguyên gói đang dùng. Lúc mở game, nếu gói mới nhất trên máy bị hỏng thì tìm gói hoàn chỉnh trước đó. Server cũ không hiểu giao thức mới sẽ rơi về bản đã có sau thời hạn kiểm tra 6 giây.

SHA-256 phát hiện thay đổi/hỏng dữ liệu, không thay thế chữ ký nhà phát hành hoặc mã hóa đường truyền. Cơ chế dùng đúng kết nối game hiện có. Khi đưa bản WebGL lên Internet, kết nối nội dung cần đi qua WebSocket bảo mật cùng game.

Kiểm thử độc lập (không khởi động server game hay truy cập database):

```powershell
node tools/content/test.mjs
```

Cần JDK 17+, JAR server đã đóng gói tại `target/`, và .NET Framework C# compiler trên Windows. Bộ test biên dịch source cache/updater C# thật với lớp Unity giả ở biên; trao đổi packet với `LiveContentService` Java thật trên cổng loopback ngẫu nhiên. Kiểm tra tải nhiều đoạn, không tải lại file giữ nguyên, cập nhật HUD/item, ảnh đổi nội dung giữ nguyên kích thước, cache hỏng, tải lỗi và fallback server cũ. Biên dịch/hiển thị thực tế vẫn phải kiểm tra qua Unity build và chạy EXE.

Tham khảo đã đọc từ chat LANGLA `main2`: Android dùng manifest SHA-256 và ghi file tạm; HUD vẫn hardcode. HTTH dùng snapshot nội dung và commit sau cả gói để giữ bản trước khi có lỗi.
