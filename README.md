# HTTH-Meow

Source game HTTH gốc: server Java, dữ liệu game, SQL đầy đủ và Unity client.
Repo private: [EmBeHocCode/HTTH-Meow](https://github.com/EmBeHocCode/HTTH-Meow).

## Nội dung

| Đường dẫn | Nội dung |
| --- | --- |
| `src/main/java/`, `pom.xml` | Server Java, entry point `core.Start`, cấu hình biên dịch Java 17 |
| `data/` | Dữ liệu server, bản đồ, icon, template và các gói ảnh tải về cho client |
| `database/haitacmeow.sql` | Nguyên dump MySQL 22 bảng, gồm tài khoản và nhân vật hiện có |
| `client/unity/Prj_Unity_Htth/` | PRJ Unity **2022.3.27f1**, client **1.2.7**, kèm script build Windows x64 IL2CPP |
| `client/HaiTacMieow/`, `client/HaiTacMieow.jar` | Client đóng gói có sẵn để lưu trữ; EXE trong thư mục này là **1.2.4**, không phải bản vừa build |

`src/main/java1/` giữ các bản source dự phòng có sẵn. Maven biên dịch từ
`src/main/java/`; không thêm thư mục dự phòng vào source path để tránh trùng class.
Chi tiết kiểm kê nằm trong [docs/source-import.json](docs/source-import.json).

## Chuẩn bị server

1. Cài JDK 17 trở lên, Maven và MySQL/MariaDB tương thích file dump.
2. Tạo database riêng, mặc định tên `haitacmeow`, rồi import
   `database/haitacmeow.sql` bằng phpMyAdmin hoặc MySQL CLI. Chọn database mới để
   không trộn dữ liệu với database đang chạy.
3. Sao chép `htth.conf.example` thành `htth.conf`, điền `mysql-host`, `mysql-user`,
   `mysql-password`, `mysql-database` của máy chạy server. File thật được Git bỏ qua.
4. Chạy ở thư mục gốc repo: `mvn -B -ntp verify`.
5. Chạy `java -server -jar target/htth-project-1.0-jar-with-dependencies.jar`,
   hoặc mở `run.bat` trên Windows. Giữ thư mục làm việc là gốc repo để server đọc `data/`.

Mật khẩu MySQL hardcode ở nhánh cấu hình dự phòng đã được bỏ khỏi bản đưa lên Git;
ba bản `Manager.java` đều đọc mật khẩu thực tế từ file cấu hình. Không thay dữ liệu SQL.

## Unity client và build EXE

PRJ nằm tại `client/unity/Prj_Unity_Htth`. Startup scene hiện có là
`Assets/Scenes/SampleScene.unity`, có component `Main`. Script build chọn scene
này trực tiếp vì danh sách scene cũ đều đang tắt.

Workflow **Build Unity Windows EXE** ở tab **Actions** dùng máy GitHub để build;
không yêu cầu cài Unity Editor lên máy người tải EXE. Quy trình này cần ba
Actions Secrets của **repo mới này**: `UNITY_LICENSE`, `UNITY_EMAIL`, `UNITY_PASSWORD`.
Secret ở repo trước không tự chuyển sang đây. Xem [hướng dẫn build](docs/unity-windows-build.md).

Sau khi workflow thành công, tải artifact, giải nén đầy đủ rồi chạy `HTTH-Meow.exe`.
Phải giữ EXE, thư mục `_Data` và các DLL cạnh nhau. Source được đưa lên repo
không đồng nghĩa đã biên dịch hoặc đăng nhập chơi thử thành công.

## Kết nối game

Server Java dùng cổng cấu hình `port`, mặc định `2239`. Client hiện mặc định
kết nối `127.0.0.1:2239`; khi chạy trên máy khác cần địa chỉ server của em.
Client mới chưa có cache còn cần server gửi ảnh/gói dữ liệu từ `data/datafromsver/`.

Chỉ việc push source lên GitHub chưa tạo một server online. Để chơi qua Internet,
cần chạy server Java và database trên máy/VPS có thể truy cập từ client.
