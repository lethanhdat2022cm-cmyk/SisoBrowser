# Siso Browser

Trình duyệt Android (Kotlin + WebView). Tính năng: tab, tab ẩn danh, tối/sáng, ép web nền tối,
chế độ máy tính, hình nền trang chủ, chặn quảng cáo, dịch trang (tự động hoặc thủ công),
tải video/ảnh, video nổi (PiP), proxy/VPN, dấu trang, lịch sử, tìm trong trang, cỡ chữ,
tiết kiệm dữ liệu, chọn công cụ tìm kiếm, đặt làm trình duyệt mặc định.

Mới thêm: chế độ đọc, đọc to trang (TTS), lưu trang thành PDF, mở lại tab vừa đóng,
giữ màn hình sáng, chế độ game (toàn màn hình + khóa xoay), ẩn banner cookie, đếm số quảng cáo/theo dõi đã chặn.

## Build
- **GitHub Actions**: đẩy repo lên GitHub, vào tab Actions → "Build APK" → tải `SisoBrowser.apk` ở mục Artifacts.
  Đẩy thêm tag `v1.3.0` (hoặc tạo release) thì APK được đính kèm vào mục Releases.
- Mọi bản build dùng chung một khoá ký (`app/siso.keystore`) nên cài đè lên bản cũ được, không cần gỡ.
- **Android Studio**: Open thư mục này → Run.

## Bản 1.1
- Menu ⋮ mới kiểu Opera: thẻ hồ sơ (đổi tên), nút nhanh VPN / Tiết kiệm / Chặn QC / Chế độ tối / Tự chuyển trang,
  Dấu trang, Tải xuống, Lịch sử, Trang ngoại tuyến, Hình thức, Đồng bộ và sao lưu, Mật khẩu, Thẻ, Địa chỉ.
- "Tự động chuyển trang" (tự dịch trang nước ngoài sang tiếng Việt): bật/tắt trong menu hoặc Cài đặt, mặc định TẮT.
- Giao diện mặc định là SÁNG.
- Trang ngoại tuyến: lưu trang thành tệp .mht để xem khi không có mạng.
- Sao lưu / khôi phục dấu trang, lịch sử, lối tắt ra tệp JSON trong Tải xuống/SisoBrowser.

## Bản 1.2
- Màn **Hình thức** (Cài đặt → Hình thức, hoặc menu ⋮ → Hình thức): chủ đề Theo hệ thống / Sáng / Tối (mặc định Sáng),
  9 màu nhấn, hình nền, cỡ chữ, chế độ ban đêm (lọc ánh sáng xanh), buộc web tối, hiển thị thanh tab,
  vị trí thanh tab, vị trí thanh địa chỉ (trên/dưới), ẩn thanh công cụ khi cuộn, tự động chuyển trang (mặc định tắt).
- **Thanh tab kéo thả**: giữ vào thanh tab rồi kéo tới cạnh trên / dưới / trái / phải màn hình, thả tay là đổi chỗ.

## Bản 1.3
- **Chặn theo dõi**: chặn tên miền phân tích/theo dõi và xoá tham số theo dõi (utm, fbclid, gclid…) khỏi liên kết;
  ô nhanh "Theo dõi" trong menu ⋮; tuỳ chọn chặn cookie bên thứ ba (mặc định tắt).
- **Độ dày thanh tab** chỉnh được (Cài đặt → Hình thức → Bố trí), 60%–180%.
- Sửa lỗi kéo thanh tab bị đứt giữa chừng khi vuốt.
- **Ảnh nền cho thanh công cụ** (Cài đặt → Hình thức → Dùng ảnh nền cho thanh công cụ): dùng ảnh đã chọn ở mục Hình nền
  làm nền sau thanh tab và thanh địa chỉ.
- **Menu giữ liên kết** đầy đủ hơn: mở tab mới và chuyển đến / mở tab nền / tab ẩn danh, mở bằng ứng dụng khác,
  xem trước trang, sao chép địa chỉ và văn bản liên kết, tải đường liên kết, thêm vào danh sách đọc, chia sẻ.
- **Ẩn quảng cáo thủ công**: chạm vào mục cần ẩn trên trang, app nhớ theo từng trang web (menu ⋮ hoặc giữ liên kết).
  Xoá toàn bộ ở Cài đặt → Quyền riêng tư và bảo mật.
- **Danh sách đọc** (menu ⋮ → Danh sách đọc, "Đọc sau" để thêm trang đang mở).
- **SISO Store** (https://soitrangstore.netlify.app/): có sẵn trong lối tắt trang chủ (đầu danh sách), menu ⋮ và Cài đặt → Chung.

## Bản 1.4
- **Gợi ý khi tìm kiếm**: gõ vào thanh địa chỉ sẽ hiện danh sách gợi ý từ khoá (theo công cụ tìm kiếm đang chọn) cùng dấu trang / lịch sử khớp chữ đã gõ.
  Chạm để mở, bấm ↖ để chép gợi ý lên thanh địa chỉ rồi sửa tiếp. Tắt ở Cài đặt → Gợi ý khi tìm kiếm; tab ẩn danh không gửi chữ đang gõ đi đâu cả.
- **Hiệu ứng tải mới**: thanh tải gradient theo màu nhấn, có vệt sáng và đầu phát sáng, chạy ngay khi bắt đầu mở trang và lao nốt khi xong (không còn giật layout khi bắt đầu/kết thúc tải).
  Trang mở từ thanh địa chỉ mà chậm sẽ hiện màn chờ logo sói Siso Store (vòng sáng quay, vệt sáng lướt qua logo); trang tải nhanh thì không hiện.
- Màn khởi động có logo sói. Ô **SISO Store** ở trang chủ dùng logo thay cho chữ S.
- **Phím ảo cho game web PC** (menu ⋮ → Phím ảo): tự bật chế độ máy tính, chế độ game và xoay ngang. Nút gửi phím thật vào trang; cần điều hướng WASD hoặc mũi tên;
  chạm vào chỗ trống được chuyển nguyên cho trang (làm chuột, kéo xoay camera). Bấm ✎ để tự chỉnh: kéo để di chuyển, chạm để đổi phím / nhãn / cỡ / xoá,
  thêm nút hoặc cần, chỉnh độ đậm, đặt lại. Bố cục lưu theo từng trang web.
- **Đăng nhập Google**: chạm ảnh hồ sơ hoặc nút "Đăng nhập Google" trong menu ⋮ để tự đăng nhập tài khoản của bạn; phiên này dùng chung cho Gmail, YouTube, Drive… trong các tab. Đã đăng nhập thì nút đổi thành "Đã đăng nhập Google" (mở tài khoản / đăng xuất).
