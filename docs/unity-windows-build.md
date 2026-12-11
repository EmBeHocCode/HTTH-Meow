# Build EXE Windows từ Unity PRJ gốc

`client/unity/Prj_Unity_Htth/` chứa `Assets/`, `Packages/` và `ProjectSettings/` của PRJ Unity gốc. Đã bổ sung script build trong `Assets/Editor/`; không đưa keystore Android, license, thông tin đăng nhập hoặc cache vào Git.

## Cấu hình đã chuẩn bị

- Unity Editor **2022.3.27f1**, client/protocol **1.2.7**.
- Windows x64, **IL2CPP**, giữ backend đang có trong PRJ.
- Startup scene thật: `Assets/Scenes/SampleScene.unity`, có component `Main`.
  Build script truyền scene này trực tiếp vì hai mục scene gốc đều tắt và
  `Assets/hs.unity` không tồn tại.
- Workflow **Build Unity Windows EXE** chỉ chạy khi bấm **Run workflow**.
  Máy GitHub `windows-2022` chạy Unity trong container; không cài Editor lên máy em.
- Đầu ra dự kiến: `HTTH-Meow.exe`, `HTTH-Meow_Data/`, `UnityPlayer.dll`,
  `GameAssembly.dll`, `build-info.json` và các file runtime đi kèm.

## Phần cấp phép còn cần hoàn tất

License Personal hiện trong Unity Hub trên máy em không tự cấp phép cho runner GitHub.
Theo [hướng dẫn GameCI](https://game.ci/docs/github/activation/), quy trình này cần ba
**repository Actions secrets**:

| Tên secret | Nội dung |
| --- | --- |
| `UNITY_LICENSE` | Toàn bộ nội dung license `.ulf` hợp lệ |
| `UNITY_EMAIL` | Email tài khoản Unity sở hữu license |
| `UNITY_PASSWORD` | Mật khẩu tài khoản Unity |

Em nhập secret trực tiếp ở **GitHub → EmBeHocCode/HTTH-Meow → Settings → Secrets and variables → Actions**.
Không gửi mật khẩu hoặc license vào chat, không commit chúng vào Git.

Vị trí `.ulf` thường dùng trên Windows: `C:\ProgramData\Unity\Unity_lic.ulf`.
Nếu Hub hiện Personal nhưng chưa có file này, GameCI hướng dẫn vào **Unity Hub →
Settings → Licenses → Add license → Get a free personal license** để tạo license;
em tự đọc và đồng ý điều khoản trong Hub nếu muốn tiếp tục. Một số bản Hub chỉ có license theo
entitlement và không tạo `.ulf`; nếu gặp trường hợp đó, cần xác minh phương thức
build được Unity hỗ trợ cho tài khoản hiện có trước khi chạy CI. Không dùng file
license của người khác hoặc tự trích thông tin đăng nhập từ dữ liệu Hub.

Repo mới `EmBeHocCode/HTTH-Meow` có bộ Actions Secrets riêng. `UNITY_LICENSE` đã được lưu vào repo mới để tiếp tục công việc build. Chủ tài khoản cần tự thêm `UNITY_EMAIL` và `UNITY_PASSWORD` trực tiếp trên GitHub trước khi chạy workflow. Nội dung license không được đưa vào Git hoặc log.

Workflow kiểm tra secret trước và dừng trước khi tải image Unity nếu thiếu.
Ngày 11/12/2026 đã cấu hình đủ ba secret và build thành công; xem phần kết quả
kiểm tra bên dưới. Các secret vẫn được giữ riêng trong GitHub Actions.

Workflow dùng đúng revision GameCI đã ghim, checkout dưới `.local/unity-builder`
và điều chỉnh cấu hình chờ tiến trình cấp phép từ 5/10 giây thành 60/30 giây.
Lần build đầu đã đăng nhập Unity thành công nhưng dừng ở `exit 199` sau 5 giây
chờ kênh LicensingClient trong container Windows. Các giá trị mới tương ứng
[mặc định Unity cho Editor 2020.3 trở lên](https://docs.unity.com/en-us/licensing-server/client-config).
Nếu vẫn lỗi, workflow chỉ in những dòng chẩn đoán liên quan đã lọc thông tin nhạy cảm.

## Kiểm tra và lấy bản build

1. Chạy `node tools/unity/verify-project.mjs` để kiểm tra cấu hình source.
2. Khi license/secret đã sẵn sàng, vào **Actions → Build Unity Windows EXE → Run workflow**.
3. Chỉ sau khi job Unity và bước kiểm tra artifact đều thành công, tải artifact
   `HTTH-Meow-Windows-<commit>` ở cuối trang run.
4. Giải nén toàn bộ thư mục rồi mở `HTTH-Meow.exe`; không tách riêng `.exe` khỏi `_Data` và DLL.
5. Kiểm tra màn hình game thực tế, sau đó đăng nhập/nhân vật bằng server game Java
   tương thích. `build-info.json` và `SHA256SUMS.txt` ghi nguồn commit và mã kiểm tra file.

`node tools/unity/verify-build.mjs <thu-muc-da-giai-nen>` kiểm tra định dạng Windows x64,
report, DLL và dữ liệu IL2CPP. Bước này không thay thế việc chạy EXE và đăng nhập thử.

Build dùng `CompressWithLz4HC`, nên các file scene và `globalgamemanagers` được gói
trong `HTTH-Meow_Data/data.unity3d`. Bộ kiểm tra chấp nhận dạng archive UnityFS
này và dạng file rời. Nếu Unity đã biên dịch thành công nhưng kiểm tra đầu ra lỗi,
workflow giữ lại một artifact `Windows-candidate` để chẩn đoán, không coi đó là bản
đã kiểm chứng chạy được.

## Kết quả kiểm tra ngày 11/12/2026

[Run 48765829007](https://github.com/EmBeHocCode/HTTH-Meow/actions/runs/48765829007)
đã thành công trên source commit `4bce33ec08c00e0222ad43321eb6a05e7512991a`.
Unity 2022.3.27f1 đã xuất Windows x64 IL2CPP, client 1.2.7. Bộ kiểm tra xác nhận
EXE/DLL x64, dữ liệu IL2CPP, archive UnityFS và nguồn commit; có 253 file trong
artifact. Bản tải về đã được kiểm tra lại trên máy Windows.

Đã chạy đúng EXE vừa build và quan sát màn hình đăng nhập Hải Tặc Tí Hon với nhãn
`Ver: 1.2.7`. Log client ghi `host: 127.0.0.1`, `port: 2239`; Windows xác nhận
kết nối TCP established từ tiến trình EXE mới tới server local đó. Server Java
đã nạp dữ liệu từ database `haitacmeow` hiện có và lắng nghe cổng 2239.

Chưa xác minh đăng nhập tài khoản, chọn nhân vật hoặc gameplay sau đăng nhập.
Người dùng tự nhập tài khoản game cũ để kiểm tra phần này; không đưa thông tin
đăng nhập vào source, report hoặc log bàn giao.

## Giới hạn cần biết khi chạy

Client hiện dùng TCP của server Java gốc, mặc định `127.0.0.1:2239` ở logic kết nối
`GameCanvas`. Cần server đó hoạt động hoặc cấu hình đúng địa chỉ server game của em.
Supabase và Worker của bản web không thay trực tiếp được giao thức này.

PRJ chỉ có một phần ảnh khởi động trong `Resources`; nhiều ảnh giao diện được tải
từ server vào cache. Máy chưa có cache cần server tải ảnh hoạt động để qua màn hình
cập nhật. Vì vậy “build EXE thành công”, “mở được game” và “đăng nhập chơi online”
phải kiểm tra riêng. Cấu hình cửa sổ trong `Main.cs` được giữ theo bản PC gốc.
