# Husky Tube — bản 1.0
App Android xem YouTube không quảng cáo, tắt màn hình vẫn nghe.
© VTA Studio — Võ Thái Anh

## Có gì
- Giao diện YouTube thật (đăng nhập được, xem danh sách, kênh đã đăng ký).
- Chặn quảng cáo 3 lớp: chặn tên miền quảng cáo, xoá dữ liệu quảng cáo trong video, tự tua + bấm Bỏ qua nếu còn lọt.
- Tắt màn hình / ra màn hình chính vẫn phát. Thông báo có nút Lùi 10s / Dừng / Tới 10s / Tắt, điều khiển được trên màn hình khoá và tai nghe bluetooth.
- Chia sẻ link YouTube từ app khác → chọn Husky Tube để mở.
- Nút Back ở trang đầu: app ẩn xuống chứ không tắt, nhạc vẫn chạy. Muốn tắt hẳn: bấm "Tắt" trên thông báo rồi vuốt app khỏi đa nhiệm.

## Build APK (giống Husky Browser)
1. Tạo repo mới trên GitHub, ví dụ `husky-tube`.
2. Bỏ toàn bộ thư mục này lên repo (Add file → Upload files, kéo cả thư mục `.github` và `app`).
3. Vào tab Actions → "Build APK" → đợi ~5 phút → tải `HuskyTube-v1.0` ở mục Artifacts.

## Lưu ý trên điện thoại
- Lần đầu mở, cho phép Thông báo (để hiện trình phát nền).
- RedMagic / máy Trung Quốc hay tự giết app nền: vào Cài đặt → Pin → Husky Tube → "Không giới hạn".
