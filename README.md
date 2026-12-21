# Siso Browser

Trình duyệt Android (Kotlin + WebView). Tính năng: tab, tab ẩn danh, tối/sáng, ép web nền tối,
chế độ máy tính, hình nền trang chủ, chặn quảng cáo, dịch trang (tự động hoặc thủ công),
tải video/ảnh, video nổi (PiP), proxy/VPN, dấu trang, lịch sử, tìm trong trang, cỡ chữ,
tiết kiệm dữ liệu, chọn công cụ tìm kiếm, đặt làm trình duyệt mặc định.

Mới thêm: chế độ đọc, đọc to trang (TTS), lưu trang thành PDF, mở lại tab vừa đóng,
giữ màn hình sáng, chế độ game (toàn màn hình + khóa xoay), ẩn banner cookie, đếm số quảng cáo/theo dõi đã chặn.

## v1.20.3 — Icon sát bộ icon mẫu hơn
- Nét mảnh hơn (1,7 trên lưới 24), đầu mũi tên nhỏ lại.
- Vẽ lại: bánh răng 8 răng, nhà có mái hiên và cửa, chìa khóa dọc, bút chì, đồng bộ (hai mũi tên xoay), tạm dừng bằng hai nét mảnh, dừng là ô vuông viền, mũi tên hai chiều, xem trước 5 cột sóng, sao chép hai ô chồng, giỏ hàng (thay túi mua sắm), kính lúp, mặt trời, ghim vị trí.

## v1.20.2 — Thay nốt ký tự còn sót bằng icon
- Hộp thoại (tìm trong trang, chọn sắp xếp, menu giữ liên kết, userscript, ghi macro) hiện icon thay ký tự.
- Nhãn mũi tên hướng của Huấn luyện viên AI (vẽ bằng Canvas) cũng dùng icon: `Ic.draw` và `Ic.measure` thay cho `drawText` và `measureText`.
- Ba trang HTML (siso-os, studio, codequest) tự đổi ký tự thành icon SVG cùng bộ, giữ màu chữ; không đụng tới ô code, ô nhập và danh sách chọn.
- Toast của Android không hiện được icon nên các câu có ký tự đã đổi sang lời ("nút bút", "nút X").

## v1.20.1 — Đổi ký tự thành icon nét mảnh
- Các ký tự dùng làm icon (← → ↓ ⌂ ✎ ⚙ ▶ ● ★ ♪ ...) nay hiện thành icon nét mảnh bo tròn theo kiểu bộ icon line: nút thanh trên, menu ⋮, danh sách cài đặt, nút nổi Auto Click, menu hỗ trợ game, quản lý tệp, Ống kính AI, terminal.
- Làm trong `Ic.kt`: lớp `TextView` của package tự đổi ký tự thành hình vẽ, lấy đúng màu và cỡ chữ của ô chữ nên không phải sửa từng nút. Mũi tên đơn chỉ đổi khi đứng làm nút hoặc nhãn; "Cài đặt → Ứng dụng" giữa câu giữ nguyên.
- Muốn đổi icon nào: sửa đường vẽ tương ứng trong bảng `defs` của `Ic.kt` (lưới 24x24), hoặc đổi ánh xạ ký tự trong bảng `glyphs`.

## v1.18.0 — Quản lý tệp và kho lưu trữ (kiểu RS Duyệt tập tin + ZArchiver)
- Menu ⋮ → **Quản lý tệp** (cũng có nút "Quản lý tệp" trong hộp Tải xuống, mở thẳng thư mục Tải xuống/SisoBrowser). Lần đầu cần cấp quyền truy cập tệp.
- Duyệt bộ nhớ trong và thẻ nhớ, đường dẫn bấm được, sắp xếp (tên, dung lượng, ngày, loại, đảo chiều), hiện/ẩn tệp ẩn, đánh dấu thư mục yêu thích, kéo xuống để làm mới, tìm theo tên trong cả thư mục con.
- Nhấn giữ để chọn nhiều mục: sao chép, cắt, dán, xóa, đổi tên, chia sẻ, thông tin (dung lượng, MD5/SHA-1/SHA-256). Tạo thư mục / tệp văn bản mới. Việc dài có hộp tiến trình và nút Hủy.
- **Nén**: ZIP (4 mức nén), TAR.GZ, TAR. **Xem và giải nén**: ZIP, JAR, APK, TAR, TAR.GZ, GZ; duyệt thư mục bên trong, mở thử từng tệp, giải nén tất cả hoặc riêng một thư mục, chọn nơi giải nén. Có chặn đường dẫn "../" thoát khỏi thư mục đích.
- Tệp văn bản mở bằng Siso Code (sửa và lưu thẳng vào tệp gốc), tệp khác mở bằng ứng dụng hệ thống, APK bấm để cài.
- Chưa hỗ trợ: 7z, RAR, BZ2, XZ và ZIP có mật khẩu (cần thêm thư viện ngoài).

## v1.17.50 — Chọn nguồn giọng đọc: Máy hoặc Gemini
- Menu ⋮ → "Giọng đọc và tốc độ" và Cài đặt Hỗ trợ game có mục **Nguồn giọng: Máy / Gemini (AI)**. Máy chỉ có một giọng tiếng Việt thì chọn Gemini để có nhiều giọng: 6 giọng nữ, 6 giọng nam (chung, riêng nam, riêng nữ khi bật "Nhận giọng nam/nữ"). Tốc độ và âm lượng áp dụng cho cả hai nguồn.
- Giọng Gemini cần mạng và tốn lượt Gemini cho mỗi câu, trễ thêm khoảng một giây. Hết lượt hoặc lỗi mạng thì câu đó tự đọc bằng giọng máy. Mặc định vẫn là giọng máy.

## v1.17.49 — Chỉnh âm lượng giọng đọc
- Mục "Âm lượng giọng đọc" (10–100%, bước 10) trong Cài đặt Hỗ trợ game và trong menu ⋮ → "Giọng đọc và tốc độ"; dùng chung cho đọc dịch giọng và đọc dịch chữ game, đổi xong có đọc thử. Đây là mức nhỏ hơn so với âm lượng máy; muốn to hơn thì tăng âm lượng của máy.

## v1.17.48 — Đọc to bản dịch (video và chữ game) ổn định hơn
- Đọc to dịch giọng video: bộ đọc nay phát kiểu "trợ lý" (theo thanh âm lượng phương tiện, vẫn không bị thu lại để dịch tiếp). Bộ đọc hỏng giữa chừng thì tự tạo lại, thay vì im lặng mãi.
- Nếu bộ đọc của máy báo lỗi khi đọc bản dịch chữ, app tự tạo lại bộ đọc một lần rồi đọc lại; còn lỗi thì hiện thông báo thay vì im lặng.

## v1.17.47 — Dịch giọng: không cần bấm xác nhận thêm; menu web và game giống nhau
- Khi đã bật dịch vụ Trợ năng **Siso Auto Click**, bấm **Dịch giọng** (menu ⋮ hoặc Hỗ trợ game) sẽ tự bấm "Bắt đầu ngay" ở hộp thoại thu màn hình/âm thanh của Android. Chỉ tự bấm trong 10 giây sau khi bạn bấm Dịch giọng và chỉ với hộp thoại của hệ thống; chưa bật dịch vụ thì vẫn hiện hộp thoại như cũ.
- Menu ⋮ có mục **Dịch giọng video** với đủ tùy chọn như Hỗ trợ game: Dịch giọng, Đọc dịch giọng, Lọc nhạc/ồn, Nam/nữ, và "Giọng đọc và tốc độ" (tốc độ, giọng chung, giọng nam / nữ, nghe thử). Hai nơi dùng chung một bộ cài đặt, đổi ở đâu cũng có hiệu lực ở đó. Tên nút đã thống nhất: "Dịch giọng", "Đọc dịch giọng" (đọc bản dịch giọng nói) và "Đọc dịch chữ" (đọc bản dịch chữ game).
- Bấm Dịch giọng từ menu Hỗ trợ game không còn bị chuyển sang cửa sổ Siso Browser: màn hình xin quyền chạy ở tác vụ riêng, trong suốt, nên game vẫn ở nguyên phía sau.
- Cần **tắt rồi bật lại** dịch vụ Siso Auto Click trong Cài đặt → Trợ năng một lần sau khi cài bản này (dịch vụ thêm quyền đọc cửa sổ để thấy nút).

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

## v1.5.0 — Trình code tích hợp (✐)
- Nút **✐** trên thanh trên: bấm để mở HTML của trang đang xem trong trình code; **giữ** để mở trình code trống. Cũng có trong menu ⋮ ("Xem/sửa HTML trang", "Trình code").
- Trình code dùng khung CodeQuest Playground (`app/src/main/assets/codequest.html`, màn hình `CodeActivity`): nhiều ngôn ngữ, tô màu, số dòng, xem trước, kéo chia khung, trả lại/trở lại.
- Với HTML: nút **↗ Mở trong tab** mở bản đã sửa thành tab mới trong trình duyệt.

## v1.5.0 (tiếp) — Mở rộng không gian lập trình: 23 ngôn ngữ, theo 6 nhóm
- Thêm **12 ngôn ngữ mới**: CSS, TypeScript, Rust, Kotlin, Dart, R, Julia, SQL, Lua, Shell, Solidity, Assembly —
  cộng với 11 ngôn ngữ cũ (HTML, JavaScript, Python, PHP, Java, C#, Go, Ruby, C, C++, Swift) thành **23 ngôn ngữ**,
  nhóm theo Web / Backend / Hệ thống / Mobile / Data-AI / Khác (`LANG_GROUPS` trong `codequest.html`).
- **Nút (i) Mức hỗ trợ**: bảng chú thích phân biệt rõ 4 việc khác nhau — tô màu cú pháp, gợi ý mã, chạy/thực thi, gỡ lỗi —
  và ghi rõ mức hỗ trợ thật của từng ngôn ngữ, tránh gây hiểu nhầm "tô màu được" nghĩa là "chạy được":
  - ✓ Chạy thật: HTML, CSS, JavaScript (CSS được áp thật vào một trang mẫu, không phải mô phỏng).
  - ◐ Chạy thử: TypeScript (tự lược bỏ phần khai báo kiểu rồi chạy như JavaScript thật — không phải trình biên dịch TypeScript đầy đủ).
  - ○ Chỉ xem trước: Python, Java, C++, C, C#, PHP, Ruby, Go, Swift, Rust, Kotlin, Dart, R, Julia, Lua, Shell
    (dò lệnh in ra màn hình để mô phỏng kết quả, không biên dịch/chạy code thật).
  - ✎ Chỉ tô màu + gợi ý: SQL, Solidity, Assembly (chưa có cách mô phỏng hợp lý trong khung này).
- Mỗi ngôn ngữ mới có: khởi tạo mẫu, hướng dẫn cú pháp cơ bản ((?)), từ khoá gợi ý khi gõ, tô màu cú pháp riêng
  (CSS có bộ tô màu riêng cho comment khối `/* */`, chọn phần tử `.lop`/`#id`), và mẫu có sẵn (≡) để chèn nhanh.
- **Gợi ý chữ khi gõ từng ký tự được mở rộng**: ngoài từ khoá cố định của ngôn ngữ, giờ còn gợi ý luôn các tên
  biến/hàm bạn đã tự gõ ở chỗ khác trong bài (tự hoàn thành kiểu IDE) — gõ vài ký tự đầu là thấy, chạm vào gợi ý để điền nốt.

## Sửa lỗi: app không nhớ các tab đang mở
- Trước đây app luôn mở lại đúng 1 tab Trang bắt đầu mỗi lần mở lên — chưa hề lưu lại các tab đang mở, nên thoát app
  (hoặc hệ thống tự tắt app) rồi vào lại là mất hết các tab đang xem.
- Giờ danh sách tab (trừ tab ẩn danh) được lưu lại mỗi khi rời khỏi app (bấm Home, chuyển app khác, tắt màn hình...)
  và mỗi khi đóng một tab, rồi tự mở lại đúng các tab đó (đúng tab đang chọn trước đó) ở lần mở app kế tiếp.
  Nếu mở app bằng cách bấm vào một liên kết từ app khác, các tab cũ vẫn được mở lại ở nền, còn liên kết đó mở thêm tab mới lên trước.

## Search Switcher — chuyển công cụ tìm kiếm ngay trên thanh tìm kiếm, không cần vào Cài đặt
- Bấm vào thanh tìm kiếm (dù đang để trống hay đang gõ chữ) sẽ thấy một hàng nút tròn Google / Bing / DuckDuckGo /
  Cốc Cốc ngay phía trên — chạm vào tên công cụ nào là chuyển luôn sang công cụ đó, không phải mở menu ⋮ → Cài đặt nữa.
- Vẫn giữ nguyên bàn phím và các gợi ý đang có, bấm xong là tìm tiếp bằng công cụ mới ngay.
- Lựa chọn dùng chung với mục "Công cụ tìm kiếm" trong Cài đặt → hai nơi luôn đồng bộ.

## v1.8.0 — SISO OS (PC / PE)
- Trong **Terminal** gõ `os`: hiện menu chọn **PC** (bản máy tính, giao diện desktop) hoặc **PE** (bản điện thoại).
- Cả hai dùng khung HTML `app/src/main/assets/siso-os.html`.
- **PE là launcher thật**: có ô **Ứng dụng** (liệt kê app cài trong máy, bấm để mở) và nút **Kích hoạt launcher** để đặt làm màn hình chính.
  Mục HOME (`OsHome`) trong manifest mặc định tắt, chỉ bật khi kích hoạt ở PE; bản **PC không có** kích hoạt launcher.

## v1.8.1 — đo tốc độ tải
- Cài đặt → **Hiện thời gian tải trang**: sau mỗi trang báo "Hiện hình" (lúc thấy nội dung đầu tiên) và "Tải xong".
- Tra DNS trước khi bấm Enter (lúc đang gõ địa chỉ); màn chờ logo tự ẩn sau tối đa 5 giây (trước là 10 giây).

## v1.15.4 — Kéo thả biểu tượng trên màn hình nền
- **Giữ rồi kéo** biểu tượng trên màn hình nền launcher sang ô khác (cảm ứng: giữ khoảng 0,3 giây rồi kéo; chuột: kéo luôn). Có ô đích hiện nét đứt; thả lên ô đã có biểu tượng thì hai biểu tượng **đổi chỗ**. Vị trí được lưu lại.
- Giữ biểu tượng app đã ghim rồi **nhả tay không kéo** vẫn hiện menu (Mở, ghim, thông tin, gỡ cài đặt) như trước.
- Chuột phải vào màn hình nền → **Sắp xếp lại biểu tượng** để đưa về thứ tự mặc định.

## v1.15.3 — Start hiện 10 app gần đây, mở dạng popup
- Menu Start của launcher PE: mục **Gần đây** hiện 10 app mở gần nhất qua launcher, **Siso Browser luôn đứng đầu**; thiếu thì bù bằng app đã ghim rồi A–Z. Danh sách tự cập nhật sau mỗi lần mở app. App SISO OS (Tệp, Game Center...) vẫn mở được từ **Tất cả ứng dụng**, thanh tác vụ và ⌘.
- Mở **Siso Browser** từ launcher (Start, thanh tác vụ, màn hình nền, tìm kiếm) không còn chuyển sang trang khác: hiện thành **cửa sổ nổi (popup)** ngay trên launcher, có trình duyệt riêng (lùi, tiến, tải lại, ô địa chỉ/tìm kiếm). Kéo thanh tiêu đề để dời, kéo góc phải dưới để đổi cỡ, ⤢ mở trang đó trong Siso Browser đầy đủ, ✕ đóng. Cần quyền "Hiển thị trên ứng dụng khác" (chỉ xin một lần; chưa cấp thì mở bản đầy đủ như cũ).
- App khác của máy cũng được yêu cầu mở dạng cửa sổ tự do (freeform) nếu máy hỗ trợ; máy không hỗ trợ thì mở bình thường.
- Bật/tắt chế độ popup trong cửa sổ **Ứng dụng** của launcher (mặc định bật).

## v1.15.2 — Bớt emoji
- Giao diện game không còn emoji màu: bong bóng điều khiển hiện chữ **GAME**, thanh công cụ trên cùng dùng nhãn chữ (CHỤP, QUAY, DỌN, DND, MENU), bỏ biểu tượng ở nút Tăng tốc, Quay video, hẹn giờ và nút Lưu. Chỉ còn các ký hiệu hình học đơn sắc.

## v1.15.1 — Giao diện Gaming Mode
- Màn **Hỗ trợ chơi game** làm lại theo kiểu gaming: luôn nền tối, màu nhấn neon (màu nhấn xám của trình duyệt thì đổi sang xanh ngọc), thẻ và nút vát góc có viền sáng, tiêu đề mục viết hoa kèm vạch màu.
- Đầu trang là banner **GAMING MODE** có ba đèn trạng thái: Trợ năng, Overlay, Gán phím (ON / OFF).
- Thanh chỉnh phím trên game cũng đổi sang khung vát góc viền neon.

## v1.15.0 — Thêm dạng tâm ảo, nút ảo dời chỗ
- **Tâm ảo 12 kiểu** (thêm 8): chữ T, chữ X, vòng + vạch, góc ngắm, vòng đôi, hình thoi, mũi tên, bắn tỉa; thêm chỉnh **độ dày nét** 50–250% (trong Hỗ trợ game và trong bảng điều khiển → Tâm ảo). Bốn kiểu cũ giữ nguyên số thứ tự nên cài đặt cũ vẫn đúng.
- **Nút ảo dời chỗ**: game không cho đổi chỗ nút nên tạo một nút ảo ở chỗ tiện tay hơn. Chạm nút ảo = giữ ngón tay trên nút gốc của game, nhả = nhấc ngón. Thêm ở Hỗ trợ game → Gán phím → **＋ Nút ảo dời chỗ**, hoặc ngay trên game (Chỉnh phím → **＋ Nút dời** / **＋ Cần dời**). Mỗi nút gồm hai dấu: nút ảo (chỗ bạn bấm) và vòng **GỐC** nét đứt (chỗ chạm thật); kéo từng dấu tới đúng chỗ, ✕ xoá cả cặp.
- **Cần ảo dời chỗ**: ngón kéo lệch tâm nút ảo bao nhiêu thì điểm chạm lệch tâm cần gốc bấy nhiêu (tối đa bán kính Cần −/+). Dùng để dời cần lái của game sang chỗ khác.
- **Nút ảo → macro**: nút nổi trên màn hình, chạm để chạy / dừng macro (không cần phím vật lý).
- Nút ảo chỉ hiện khi Gán phím đang bật và đang ở đúng app (đặt trong "Chỉ áp dụng cho"); ẩn khi đang chỉnh phím hoặc đang ở trong Siso Browser. Thanh chỉnh phím trên game chia hai hàng cho vừa màn hình hẹp.
- Lưu ý: đừng đặt nút ảo đúng chỗ macro / nút gốc sẽ chạm, vì cú chạm giả lập sẽ trúng chính nút ảo.

## v1.14.0 — Quay video và mọi công cụ game dạng nổi
- **Quay video màn hình** (nút Quay trên bảng điều khiển hoặc thanh công cụ trên cùng): lần đầu Android hỏi quyền quay màn hình ngay trên game rồi tự đóng, không mở giao diện Siso. Video MP4 tối đa 1080p, 30 khung hình/giây, lưu vào **Phim / SisoRec** (Android 10 trở lên). Có tuỳ chọn **Mic khi quay**. Dừng bằng nút Dừng trên bảng, thanh công cụ hoặc thông báo. Mã mới: `RecordService`, `RecordActivity`.
- **Cài đặt nổi trong game**, không còn nhảy sang app Siso: bảng điều khiển có thêm trang **Thông số** (chọn mục, ping, cỡ chữ, độ đậm, khoá vị trí, nhắc nghỉ), **Tâm ảo** (kiểu, màu, cỡ, độ đậm, lệch), **Thiết bị kết nối**, và nút **Chỉnh phím** mở thẳng trình chỉnh phím trên game.
- Còn phải rời game một lần khi cấp quyền hệ thống (Không làm phiền, chỉnh độ sáng, hiển thị trên app khác, Trợ năng). Chạm một app ở thanh bên cạnh thì mở app đó (Android không cho hiện app khác dạng cửa sổ nổi).

## v1.13.1 — Trình chỉnh phím ngay trên game
Hỗ trợ game → Gán phím → **Chỉnh phím trên game**, rồi mở game. Mọi thao tác làm trực tiếp trên màn hình game, không cần quay lại cài đặt:
- **＋ Chạm**: nhấn một phím thật, nút hiện giữa màn hình, kéo tới chỗ cần chạm. **＋ Cần lái**: thêm cần W A S D (hoặc phím mũi tên nếu WASD đã dùng), chỉnh to nhỏ bằng Cần − / Cần +.
- Chạm vào một nút để **đổi phím**, bấm **✕** ở góc nút để xoá, **↺ Khôi phục** về bản đã lưu, **Lưu** để áp dụng.
- Mở được cả khi chưa gán phím nào; Lưu xong tự bật Gán phím.

## v1.13.0 — Game Center và bảng Tăng tốc
- **Game Center** (Siso OS → Game Center): game của bạn thành thẻ lớn vuốt ngang, có RAM và pin ở trên, nút **Bắt đầu chơi**. Cài đặt chế độ chơi nằm ở thanh dưới cùng.
- **Bảng điều khiển trong game** (bong bóng điều khiển): thanh app mở nhanh bên cạnh (Siso, Facebook, Messenger, Zalo, YouTube... nếu đã cài), số liệu RAM / pin / nhiệt,
  **Tăng tốc** (tắt tiến trình nền của app cài thêm, game đang chơi không bị đóng), **Giải phóng dung lượng** (xoá bộ nhớ đệm của Siso), **Chụp màn hình**
  (qua dịch vụ Trợ năng Siso Auto Click, Android 9 trở lên), **Hẹn giờ** 15 / 30 / 45 / 60 phút.
- **Thanh công cụ trên cùng**: RAM, pin, Hz và nút chụp, dọn RAM, không làm phiền, mở bảng. Bật trong Hỗ trợ game.
- Giới hạn của Android: app thường không quay được video màn hình nền game nếu thiếu quyền ghi màn hình, không đọc được FPS của game khác, không xoá được cache của app khác.

## v1.12.0 — Hỗ trợ chơi game
Menu ⋮ → **Hỗ trợ game** (◉), hoặc chạm bong bóng điều khiển nổi ngay trong game. Mã mới: `GameActivity` (cài đặt), `GameService` (overlay nổi),
`GameKeys` (gán phím + macro, chạy trong dịch vụ Trợ năng Siso Auto Click), `GameAssist` (tiện ích, dữ liệu).
- **Thông số nổi**: pin + sạc, nhiệt độ (pin, thêm CPU nếu máy cho đọc), RAM, xung CPU, tốc độ mạng ↓↑, **ping** (đo thời gian kết nối TCP, chọn Google / Cloudflare / máy chủ game của bạn),
  tần số quét (Hz), giờ, giờ chơi. Chọn từng mục, chỉnh cỡ chữ / độ đậm, kéo đổi vị trí hoặc khoá để cảm ứng xuyên qua.
  *Giới hạn của Android*: app thường không đọc được FPS của game khác. Khung hiện Hz màn hình; riêng game web chơi trong Siso Browser thì hiện thêm **FPS thật của trang** (đếm bằng `requestAnimationFrame`).
- **Tâm ảo**: 4 kiểu (dấu cộng, chấm, vòng tròn, chữ thập hở), 6 màu, cỡ, độ đậm, lệch ngang / dọc. Không chặn cảm ứng.
- **Auto Click**: mở nhanh hoặc hiện thanh nổi ngay từ menu game / bong bóng.
- **Tắt thông báo, vẫn nhận cuộc gọi**: dùng Không làm phiền ở chế độ ưu tiên cho cuộc gọi, người gọi lặp lại, báo thức và âm thanh game / nhạc; tắt đi thì trả lại đúng chính sách cũ. Cần cấp quyền "Không làm phiền".
- **Độ sáng**: thanh trượt + nút −/+ (và trong bong bóng). Cần quyền "Sửa đổi cài đặt hệ thống".
- **Thiết bị kết nối**: tay cầm, bàn phím, chuột, tai nghe / loa (kể cả Bluetooth), USB, mạng (Wi-Fi kèm tốc độ liên kết).
- **Macro**: chính là kịch bản Auto Click. Ghi macro mới (chế độ Ghi lại), chạy / dừng từ menu, bong bóng, hoặc gán một phím; số vòng lặp 0–99 (0 = lặp đến khi dừng).
- **Gán phím (phím vật lý)**: biến bàn phím / tay cầm / phím cứng thành chạm để chơi game không hỗ trợ phím.
  - *Phím → chạm*: giữ phím = giữ ngón tay, nhả = nhấc ngón tay, nhiều phím cùng lúc (cần Android 8+; máy cũ chỉ chạm một lần mỗi lần bấm).
  - *Cần lái*: 4 phím (WASD, mũi tên hoặc tự chọn) kéo một cần ảo, bấm 2 phím đi chéo.
  - *Phím → macro*: bấm để chạy / dừng macro.
  - "Đặt vị trí nút": các nút hiện ngay trên game để kéo tới đúng chỗ cần chạm (Lưu / ✕ Hủy, Cần −/+ chỉnh bán kính). Vị trí lưu theo tỉ lệ màn hình nên xoay ngang dọc vẫn đúng.
  - Chỉ nhận phím của thiết bị thật (không nhận bàn phím ảo), có thể giới hạn cho một app; tạm ngừng khi đang ở trong Siso Browser. Cần gạt analog của tay cầm không đọc được (dịch vụ Trợ năng chỉ nhận phím bấm).
- **Thời gian chơi**: đếm từ lúc bật overlay, hiện trong khung thông số, nhắc nghỉ sau N phút.
- Cần bật dịch vụ **Siso Auto Click** (Trợ năng) cho macro và gán phím; overlay cần quyền "Hiển thị trên ứng dụng khác" (như Overlay thông số cũ).
- Quyền mới trong manifest: `ACCESS_NOTIFICATION_POLICY`, `WRITE_SETTINGS`, `ACCESS_WIFI_STATE`.

## v1.11.0 — Hoàn thiện trình duyệt + nhiều tính năng mới
- **Đồng bộ đám mây (WebDAV)**: Menu → Đồng bộ và sao lưu, hoặc Cài đặt → Đồng bộ đám mây. Đồng bộ dấu trang, lịch sử, danh sách đọc và lối tắt trang chủ qua Nextcloud, Synology, Koofr… hoặc PC/VPS chạy `rclone serve webdav`. Dữ liệu được gộp, không ghi đè; tự đồng bộ khi mở và rời app. Xoá mục ở máy này chưa lan sang máy khác.
- **Sửa YouTube báo "Đã xảy ra lỗi" ở chế độ máy tính**: UA máy tính dùng đúng số phiên bản Chrome của WebView và đồng bộ client hints (Linux, không mobile).
- **Sửa tải video ra `.bin`**: tự đoán đuôi theo loại tệp thật, tham số `mime=` trong liên kết hoặc đuôi đường dẫn; video không rõ loại sẽ lưu `.mp4`.
- **Hộp thoại JavaScript**: `alert` / `confirm` / `prompt` của trang giờ hiện thật (trước đây bị nuốt mất, làm một số trang web không chạy đúng).
- **Quyền của trang web**: trang xin dùng camera / micro / vị trí sẽ hỏi trước (họp video, ghi âm, bản đồ chạy được). Tick \"Nhớ lựa chọn\" để lần sau khỏi hỏi; xem và xoá ở Cài đặt → Quyền của trang web. Tab ẩn danh không bao giờ lưu lựa chọn.
- **Đăng nhập HTTP** (hộp tên/mật khẩu cho trang có xác thực cơ bản) và **cảnh báo chứng chỉ SSL** (mặc định quay lại cho an toàn, vẫn có thể tiếp tục).
- **Chỉ dùng HTTPS** (Cài đặt hoặc Menu → Tiện ích): tự nâng `http://` lên `https://`; trang không hỗ trợ thì tự mở bằng HTTP.
- **Xóa dữ liệu khi thoát**: xoá cookie, bộ nhớ đệm, lịch sử và phiên tab khi đóng hẳn app.
- **Userscript**: JavaScript tự chạy sau khi trang tải xong, lọc theo tên miền (`*` = mọi trang), bật/tắt/sửa/xoá. Menu → Tiện ích → Userscript.
- **Thông tin trang**: địa chỉ, mã hoá HTTPS, chứng chỉ (cấp cho/bởi/hạn), số cookie, nút xoá dữ liệu riêng của trang đó.
- **Chụp màn hình** trang đang xem (lưu vào Ảnh/SisoBrowser), **Nhân đôi tab**, **Đóng tab khác**.
- **Tìm trong trang** mới: đếm kết quả (vd 2/9), nút Trước / Tiếp, Enter để tìm.
- **Phím tắt bàn phím rời**: Ctrl+T tab mới, Ctrl+Shift+T mở lại tab, Ctrl+Shift+N tab ẩn danh, Ctrl+W đóng tab, Ctrl+L thanh địa chỉ, Ctrl+R / F5 tải lại, Ctrl+F tìm, Ctrl+D dấu trang, Ctrl+Tab chuyển tab, Alt+← / → lùi / tiến.
- **Tìm bằng Siso**: bôi đen chữ ở app khác → \"Siso Browser\" để tìm ngay; nhận cả lệnh tìm kiếm web của hệ thống.
- **Lối tắt khi nhấn giữ biểu tượng app**: Tab mới, Tab ẩn danh, Dấu trang.
- Mã mới nằm trong `WebExtras.kt`; quyền mới trong manifest: CAMERA, RECORD_AUDIO, MODIFY_AUDIO_SETTINGS, ACCESS_*_LOCATION (đều chỉ dùng sau khi người dùng đồng ý).

## v1.10.13 — Menu kiểu cũ, tắt nút AI nổi, sửa kích hoạt launcher
- **Menu ⋮** trở lại kiểu cũ: thẻ hồ sơ có nút "Sao lưu dữ liệu" / "Đăng nhập Google", 6 nút tròn Bật/Tắt (VPN, Tiết kiệm, Chặn QC, Theo dõi, Chế độ tối, Tự chuyển), lối tắt rộng 2 cột, hàng danh sách có mô tả, rồi mục Công cụ. Nhãn nhóm có màu nhấn. Không còn nút "Xem thêm" (mọi thứ nằm trong một lần cuộn).
- **SISO OS**: tắt nút trợ lý AI nổi (✦). Vẫn gọi được AI từ ô tìm kiếm của SISO OS.
- **Kích hoạt launcher**: mục HOME `OsHome` nay luôn bật (trước đây bị tự tắt đúng lúc hộp thoại chọn launcher đang mở nên không đặt được). Nếu máy chặn hộp thoại, hiện hướng dẫn + nút "Chọn lại mặc định" (mục HOME tạm `FakeHomeActivity`).

## v1.10.10 — Hình nền tùy chọn, overlay nổi, độ rộng, sáng/tối, hiệu ứng
- **Hình nền:** SISO Design → Hình nền → "+ Tải ảnh, GIF hoặc video" (mở hộp chọn tệp của máy). Ảnh được thu nhỏ và nhớ lại ở lần mở sau. Mục **Hình nền máy** dùng thẳng hình nền hệ thống làm nền launcher. Tự đổi hình nền vẫn hoạt động.
- **Overlay thông số nổi trên app khác** (Siso Hub → Overlay thông số): pin + sạc, nhiệt độ pin, RAM, tốc độ mạng, xung CPU (nếu máy cho đọc), tần số quét, giờ. Cần cấp quyền "Hiển thị trên ứng dụng khác"; kéo khung để đổi vị trí; tắt từ launcher hoặc từ thông báo. Android không cho đọc tải CPU/GPU và FPS của app khác nên không có hai số đó.
- **Độ rộng Launcher:** SISO Design → thanh trượt 40–100%, nút nhanh 100/90/75/60/50%, chọn canh trái / giữa / phải.
- **Sáng / Tối / Theo máy:** có hình nền Siso bản sáng, nhãn biểu tượng đổi màu theo giao diện; nút Chế độ tối ở bảng nhanh vẫn dùng được.
- **Hiệu ứng:** nút nhấn, di chuột, mở / đóng / thu nhỏ / phóng to cửa sổ, Start, bảng nhanh, menu chuột phải, thông báo, đổi hình nền và đổi sáng/tối đều có chuyển động nhẹ. Bật / tắt trong SISO Design (tự tắt nếu máy bật "giảm chuyển động").

## v1.10.9 — Giao diện Siso cho SISO OS + mở tính năng trình duyệt từ launcher
- Hình nền mặc định mới: nền xanh đêm của Siso với dải ruy-băng ánh tím phỏng theo logo; màu nhấn mặc định đổi sang tím Siso (#6E5BFF); giao diện mặc định tối.
- Font Siso Sans (Inter, đủ dấu tiếng Việt) nhúng thẳng trong app, không cần mạng.
- Ô **Siso Hub** (màn hình nền, Start, thanh tác vụ PE): mở thẳng Tab mới, Tab ẩn danh, Dấu trang, Lịch sử, Tải xuống, Danh sách đọc, Trang ngoại tuyến, SISO Store, Siso Studio, Trình code, Sửa HTML trang, Terminal, Auto Click, Hình thức, Cài đặt.
- Thêm biểu tượng riêng trên màn hình nền (PC và PE): Trình duyệt, Siso Studio, Trình code, Auto Click; cũng có trong Start và ô tìm kiếm.
- Người dùng bản cũ: màu nhấn và hình nền được đặt lại về mặc định mới một lần; bố cục và ghim giữ nguyên.

## v1.10.8 — Sửa thông số launcher lệch máy
- Mỗi thông số đọc riêng: một mục lỗi không còn làm cả bảng rơi về số mẫu.
- Độ phân giải lấy kích thước màn hình thật; tần số quét lấy mức tối đa máy hỗ trợ (trước hay hiện 60 Hz).
- Hiện đúng số máy báo (RAM, bộ nhớ, tên máy), không làm tròn; chip có thêm hãng, bỏ qua giá trị "unknown".

## v1.10.7 — Thông số launcher đúng với máy
- SISO OS (PC và PE) đọc thông số thật của điện thoại: tên máy, chip, số nhân, ABI, GPU (WebGL), RAM đang dùng / tổng, bộ nhớ trong, độ phân giải + tần số quét + dpi, pin + sạc + nhiệt độ pin, bản Android, thời gian bật máy.
- Hiện ở Thông tin hệ thống, Hiệu năng, Ổ đĩa (chỉ còn ổ bộ nhớ trong thật), lệnh `neofetch`, overlay game và tiện ích (thay thời tiết mẫu bằng pin).
- Android không cho app đọc tải CPU / GPU nên hai số này vẫn là ước tính theo chế độ, có ghi chú "(ước tính)". Mở bằng trình duyệt thường (không có app) thì vẫn hiện số mẫu như cũ.

## v1.10.6 — Màu Auto Click
- Màn Auto Click bỏ bảng màu xanh lá riêng, dùng đúng chủ đề sáng / tối và màu nhấn của trình duyệt (kể cả thanh trạng thái). Màu trạng thái dịch vụ (bật / chưa bật) và các điểm nhấp nổi trên màn hình giữ nguyên.

## v1.10.5 — Đồng bộ màu
- Siso Studio và Trình code theo đúng chủ đề sáng / tối và màu nhấn đang chọn ở Cài đặt → Hình thức (kể cả thanh trạng thái và thanh điều hướng), không còn luôn tối.
- Trình code vẫn có nút đổi sáng / tối nhưng lần mở sau sẽ theo trình duyệt.

## v1.10.4 — Chọn giao diện SISO OS mặc định
- Menu ⋮ có ô **SISO OS** (◇): mở thẳng giao diện mặc định; nếu để "Hỏi mỗi lần" thì hiện bảng chọn PC / PE.
- Menu ⋮ → **Giao diện SISO OS mặc định**: chọn Hỏi mỗi lần / PC / PE. Trong bảng chọn của lệnh `os` (Terminal) cũng có mục "Đặt giao diện mặc định...".
- Terminal: `os pc` hoặc `os pe` mở thẳng; `os` một mình luôn hiện bảng chọn (giao diện mặc định có ghi chú).

## v1.10.3 — Launcher PE chạy Siso Browser
- Chạm Siso Browser trong danh sách app của PE mở thẳng trình duyệt (không qua launcher của hệ thống), tab đang mở vẫn giữ nguyên.
- Lần đầu dùng PE (chưa ghim gì), Siso Browser tự được ghim vào Start, thanh tác vụ và màn hình nền. Đã có ghim từ trước thì nhấn giữ Siso Browser rồi chọn ghim.

## v1.10.2 — Trình code nhận tệp để chỉnh sửa
- **Mở từ app khác**: trong trình quản lý tệp / app khác chọn "Mở bằng" hoặc "Chia sẻ" một tệp văn bản, mã, JSON, XML, SVG → chọn **Sửa bằng Siso Code**.
- **Nút Mở tệp** trong trình code: chọn tệp bất kỳ trong máy (văn bản, tối đa 2 MB). Ngôn ngữ tự nhận theo đuôi tệp; đuôi lạ (.txt, .json, .svg, .obj…) mở như HTML.
- **Nút Lưu tệp**: lưu đè lên tệp gốc nếu ứng dụng chứa tệp cho phép ghi, không thì lưu bản mới vào Tải xuống/SisoBrowser.
- **Siso Studio → Sửa mã**: mở SVG (Vector), HTML (Giao diện), .obj (3D) thẳng trong trình code.

## v1.10.1 — Siso Studio mở rộng
- **Vector**: công cụ Bézier (chạm các điểm, đường cong mượt, "Kết thúc đường").
- **Đa phương tiện**: cắt và ghép âm thanh (thêm nhiều đoạn vào hàng, lưu WAV); cắt video theo khoảng thời gian (lưu WebM, chạy theo thời gian thực nên mất bằng đúng độ dài đoạn cắt).
- **3D**: nhập .obj và .glb (hình học tam giác, bỏ qua vật liệu/hoạt ảnh/nén Draco), xuất .obj.
- **Giao diện**: nhiều màn hình, gán "Chuyển đến" cho từng phần tử, nút Chạy thử, xuất HTML có điều hướng.

## v1.10.0 — Siso Studio (môi trường đồ họa tích hợp)
- Menu ⋮ → **Siso Studio** (◈), hoặc gõ `studio` trong Terminal. Chạy offline, khung `app/src/main/assets/studio.html`, màn `StudioActivity`.
- 5 tab dùng chung một **thư viện tài nguyên**: nút "Gửi vào thư viện" ở mọi tab, rồi chèn ảnh đó vào tab Giao diện.
  - **Vẽ 2D**: cọ / tẩy, nhiều lớp (thêm, chọn, ẩn/hiện), hoàn tác, chèn ảnh, xuất PNG.
  - **Vector**: chữ nhật, elip, đường, di chuyển, màu tô / viền / độ dày, xuất SVG.
  - **Giao diện**: khung điện thoại, kéo thả Nút / Ô nhập / Thẻ / Chữ / Ảnh, chỉnh nội dung, màu, bo góc, cỡ chữ, xuất HTML (wireframe / prototype tĩnh).
  - **Đa phương tiện**: ảnh có bộ lọc (sáng, tương phản, xám, mờ, đổi màu) xuất PNG; phát thử âm thanh / video, chỉnh tốc độ.
  - **3D**: khối lập phương / chóp / bát diện, kéo để xoay, tô bóng hoặc khung dây, xuất PNG.
- Tệp xuất lưu ở Tải xuống/SisoBrowser (Android 10+); máy cũ hơn lưu trong thư mục riêng của app.

## v1.9.5 — Launcher PE theo khung Win 11
- Menu Start: mục **Đã ghim** có cả app thật của máy; nút **Tất cả ứng dụng** xếp A–Z (gồm app SISO OS và app thật); ô tìm kiếm tìm được cả hai, gõ không dấu vẫn ra.
- Ô tìm kiếm trên thanh tác vụ và nút ⌘ tìm được cả lệnh lẫn ứng dụng; Enter mở kết quả đầu tiên.
- Menu chuột phải / nhấn giữ: Mở, Tác vụ (shortcut), Ghim vào Start, Ghim vào thanh tác vụ, Tạo lối tắt trên màn hình nền, Thông tin ứng dụng, Gỡ cài đặt. Menu đổi màu theo theme sáng hoặc tối.
- Ba danh sách ghim lưu riêng (Start, thanh tác vụ, màn hình nền); tự đổi từ danh sách ghim của bản 1.9.4.
- Sửa: thả tay sau khi nhấn giữ lâu không còn mở nhầm app; dùng menu không làm Start tự đóng; nút Back đóng menu, tìm kiếm hoặc Start trước.

## v1.9.4 — Launcher PE đầy đủ hơn
- Nhấn giữ một ứng dụng: ghim lên màn hình chính, thông tin ứng dụng, gỡ cài đặt, shortcut của app (shortcut chỉ có khi SISO OS là launcher mặc định).
- App ghim hiện thành biểu tượng ở màn hình chính, 4 app đầu hiện thêm ở thanh dưới như dock. Danh sách ghim được lưu lại.
- Hiện cả app trong hồ sơ công việc (có huy hiệu), dùng LauncherApps; tự quay về cách cũ nếu không dùng được.
- Tự làm mới khi cài hoặc gỡ app ở mọi hồ sơ. Thêm quyền REQUEST_DELETE_PACKAGES cho việc gỡ app.

## v1.9.3 — Sửa launcher SISO OS PE
- Bấm Home khi đang là launcher: cập nhật đúng trạng thái, Back không còn thoát launcher; Back đóng cửa sổ trên cùng trước.
- Launcher chạy task riêng (`taskAffinity`), bấm Home không còn dọn mất tab của trình duyệt.
- Danh sách ứng dụng tự cập nhật khi cài hoặc gỡ app, icon được cache.

## v1.9.0 — Auto Click toàn màn hình
- Menu ⋮ → **Auto Click** (◎). Cần bật dịch vụ **Siso Auto Click** trong Cài đặt → Trợ năng (dùng để gửi nhấp/vuốt/giữ; không đọc nội dung màn hình).
- 6 chế độ: Điểm đơn, Điểm đa (nhấp + vuốt), Đồng bộ (nhiều điểm nhấp cùng lúc, tối đa 10), Ghi lại, Nhấn và Giữ, Tất cả trong một.
- Thanh điều khiển nổi: ▶/II chạy-dừng, + thêm điểm, ↗ thêm vuốt, ◉ thêm nhấn giữ, − xoá điểm cuối, ▣ lưu, ◐ ẩn/hiện điểm, ⚙ mở cài đặt, ✥ kéo di chuyển thanh, ⌂ về app, ✕ đóng. Kéo các điểm đánh số để đặt vị trí.
- Chế độ Ghi lại: bấm ● rồi thao tác trên màn hình (lớp ghi chặn thao tác xuống ứng dụng bên dưới), bấm ■ để dừng, sau đó ▶ để phát lại.
- Cài đặt: số vòng lặp, khoảng nghỉ, thời gian giữ/vuốt, trễ khi bắt đầu, tự dừng sau N giây, Chế độ Game, thanh tự gấp, thanh nằm ngang, ngẫu nhiên hóa thời gian/vị trí, kích thước/độ trong suốt/chế độ tối của điểm và thanh.
- Kịch bản được lưu trong máy (giữ lâu một kịch bản để xoá).

## v1.16.0 — Ống kính AI: gửi ảnh để tìm thông tin và dịch ảnh (kiểu Google Lens)
- Mở bằng: nút **◎** trong ô tìm kiếm ở trang chủ, hoặc menu ⋮ → **Ống kính AI**, hoặc **giữ vào một ảnh trên trang web → "Tìm bằng ảnh / Dịch ảnh"**.
- Chọn ảnh từ **Thư viện** (nút Ảnh) hoặc **Chụp ảnh** (nút Chụp, hỏi quyền máy ảnh lần đầu).
- 4 thao tác nhanh: **Tìm thông tin** (nhận diện vật thể/sản phẩm/món ăn/địa điểm/logo…, kèm nút "Tìm … trên web" mở thẻ mới),
  **Dịch ảnh** (chép chữ trong ảnh rồi dịch, chọn ngôn ngữ đích ở nút "Dịch sang"), **Chép chữ** (OCR), **Giải bài** (chép đề và giải từng bước).
  Có ô hỏi thêm về ảnh (cùng một cuộc trò chuyện) và nút **Sao chép** cho mỗi câu trả lời.
- Dùng chung khóa API ở Cài đặt → Trợ lý AI (Ai.kt). Ảnh được thu nhỏ tối đa 1568px, xoay đúng chiều theo EXIF rồi chỉ gửi tới api.anthropic.com khi bạn bấm một thao tác;
  đóng màn hình là xoá ảnh khỏi bộ nhớ của Ống kính. Ảnh chụp tạm nằm trong cache của app.
- Mã: `Lens.kt` (màn hình + xử lý ảnh), nối vào `MainActivity.kt` (launcher chọn/chụp ảnh, menu ⋮, menu giữ ảnh, đường dẫn `siso.home/lens`), `HomePage.kt`, `file_paths.xml`.

## v1.16.1 — Bảng Hỗ trợ game làm lại theo kiểu GameTurbo, tách riêng "Chỉnh vị trí nút"
- Bảng nổi (bấm bong bóng GAME) dựng lại: khối trên gồm 2 ô lớn **Dọn RAM** / **Giải phóng dung lượng** và thẻ **Hiển thị** (Thông số, Tâm ảo, Thanh công cụ trên, nút Dừng mọi overlay);
  tiếp theo là 2 hàng ô biểu tượng (Không làm phiền, Chụp màn hình, Quay video, Cài đặt / Gán phím, Auto Click, Dock ứng dụng, Mic khi quay);
  rồi **Chỉnh vị trí nút** và **Hẹn giờ**; dưới cùng là độ sáng và macro. Thanh app nhanh bên trái giữ nguyên.
- **Chỉnh vị trí nút** thành nút riêng (viền nhấn) trên bảng, không còn lẫn trong hàng Auto Click.
- Ô **Cài đặt** mở trang mới gom: Cài đặt thông số, Cài đặt tâm ảo, Thiết bị kết nối, Đặt lại giờ chơi.
- Màn Hỗ trợ game: tách mục **Đổi vị trí nút** khỏi mục **Gán phím**. Gán phím chỉ còn phím → chạm / cần lái / macro; nút "Chỉnh vị trí nút trên game", nút ảo dời chỗ và nút ảo → macro nằm ở mục mới.

## v1.16.2 — Thanh app bên cạnh bảng Hỗ trợ game: 10 app dùng gần đây
- Thanh biểu tượng bên trái bảng giờ gồm **Siso Browser luôn đầu tiên**, rồi **10 app dùng gần đây nhất** (mới nhất trước; bỏ launcher và SystemUI). Cao hơn màn hình ngang thì cuộn dọc.
- Cần quyền **Truy cập dữ liệu sử dụng**: bảng → Cài đặt → "Cấp quyền để hiện app gần đây" → chọn Siso Browser → bật. Chưa cấp quyền thì thanh vẫn hiện các app quen thuộc đã cài (Facebook, Zalo, Telegram, YouTube, Chrome…).
- Thêm quyền `PACKAGE_USAGE_STATS` và khai báo `queries` cho launcher (Home) trong AndroidManifest.

## v1.16.3 — Bấm app ở thanh bên mở dạng cửa sổ nổi
- Bấm biểu tượng ở thanh app bên cạnh bảng Hỗ trợ game: **Siso Browser** mở bằng cửa sổ nổi riêng (PopupBrowserService); **app khác** được xin Android mở thành cửa sổ tự do (freeform, ~60% x 78% màn hình, giữa màn hình) để game không bị đẩy ra nền.
- **Giữ** biểu tượng để mở toàn màn hình như thường.
- Máy chưa bật cửa sổ tự do thì Android vẫn có thể mở app toàn màn hình; app nhắc một lần: bật "Enable freeform windows" (và "Force activities to be resizable") trong Tùy chọn nhà phát triển.

## v1.16.4 — Chỉnh vị trí nút nhanh: chạm thay vì kéo
- Trước đây mỗi nút ảo phải kéo hai dấu bằng tay (nút ảo, rồi vòng GỐC kéo trùng đúng nút của game trong khi các dấu che mất game) nên rất lâu mới dùng được.
- Giờ **＋ Nút dời / ＋ Cần dời** chỉ cần **chạm 2 lần** trực tiếp lên màn hình game: (1) chạm đúng nút / cần gốc của game, (2) chạm chỗ tiện tay muốn đặt. Nút tạo xong ngay, hiện vòng nét đứt ở bước 2 để biết đang chọn chỗ nào.
- **＋ Chạm**: nhấn phím rồi chạm đúng nút của game. **＋ Cần lái**: chạm vào tâm cần lái của game. Vẫn kéo để tinh chỉnh nếu lệch, nút Hủy ở thanh dưới để thoát bước chọn.

## v1.16.5 — Nút ảo màu xám trong, đánh số ở giữa
- Nút (cả lúc chỉnh phím lẫn lúc chơi) đổi sang **xám trong** với viền xám sáng; số thứ tự to ở giữa (có bóng đen để đọc được trên nền game).
- Nút ảo và vòng GỐC (nét đứt) của nó **cùng một số** để biết cặp nào đi với nhau. Nút chạm / cần lái / macro có thêm chữ nhỏ bên dưới số (tên phím, "gốc", tên macro).
- Xoá một nút thì các nút còn lại tự đánh số lại; số lúc chơi khớp với số lúc chỉnh.

## v1.16.6 — Sửa: 2 thao tác cùng lúc trên nút ảo không nhận
- Nguyên nhân: mỗi nút ảo là một cửa sổ nổi riêng; thiếu cờ `FLAG_SPLIT_TOUCH` nên ngón thứ hai đặt lên nút khác bị Android dồn về cửa sổ của ngón thứ nhất (thành ACTION_POINTER_DOWN, bị bỏ qua).
- Sửa: mọi cửa sổ nút ảo / dấu chỉnh phím có `FLAG_SPLIT_TOUCH`, mỗi ngón được giao cho đúng nút nó chạm. Phần gửi chạm vào game vốn đã hỗ trợ nhiều ngón (tối đa theo `getMaxStrokeCount`, thường 10).
- Lưu ý: đang chạy macro thì cử chỉ của macro có thể ngắt cử chỉ đang giữ của nút ảo (Android chỉ chạy một cử chỉ tại một thời điểm).

## v1.16.7 — Nút ảo: chỉnh được kích thước vùng chạm
- Mỗi nút ảo (nút dời, cần dời, nút chạy macro) có **vùng chạm riêng**, độc lập với kích thước hiển thị: 100%–300% so với hình nút. Hình nút giữ nguyên, chỉ vùng nhận chạm to ra nên bấm trúng dễ hơn khi chơi.
- Cách chỉnh: **Gán phím → Chỉnh vị trí nút trên game**, chạm một nút ảo để chọn (hiện khung nét đứt = vùng chạm thật), rồi bấm **Vùng chạm − / Vùng chạm +** (mỗi lần 10%). Chưa chọn nút nào thì chỉnh tất cả nút ảo. Bấm Lưu để áp dụng.
- Phím ảo trong menu ⋮ (bản cũ): hộp thoại sửa nút có thêm thanh **Vùng chạm** (60%–300%), có vòng chấm nhỏ hiện vùng chạm khi đang sửa.
- Bố cục cũ không bị ảnh hưởng (mặc định 100% / như trước).

## v1.16.8 — 1 nút ảo = nhiều thao tác cùng lúc
- Một nút ảo (nút thường) giờ có thể chạm **nhiều điểm trong game cùng một lúc** (tối đa 9 điểm): chạm nút ảo là mọi điểm cùng được nhấn, nhả tay là cùng nhả. Hợp cho combo kiểu bắn + nhảy + kỹ năng.
- Cách thêm: **Chỉnh vị trí nút trên game** → chạm chọn một nút ảo → **＋ Điểm gốc** → chạm vào điểm thêm trong game. Mỗi điểm thêm hiện vòng nét đứt "gốc 2, gốc 3…" cùng số với nút; kéo để chỉnh, ✕ trên vòng để xoá riêng điểm đó. Bấm Lưu để áp dụng.
- Không áp dụng cho cần ảo (kéo ngón). Số ngón đồng thời bị giới hạn bởi Android (thường 10).

## v1.16.9 — Vòng tròn dung lượng trong menu Hỗ trợ chơi game
- Đầu menu Hỗ trợ chơi game có thêm **vòng tròn bộ nhớ trong**: cung màu là phần còn trống, giữa vòng ghi % còn trống, bên cạnh là GB còn lại / đã dùng / tổng. Xanh khi còn trên 20%, vàng dưới 20%, đỏ dưới 10%. Số liệu cập nhật mỗi lần mở lại menu.

## v1.17.0 — Tối ưu hiệu năng một chạm
- Menu Hỗ trợ chơi game có mục **Tối ưu hiệu năng**: hiện RAM đang dùng / còn trống, bấm **⚡ TỐI ƯU NGAY** để chạy các bước đã bật: dọn app chạy nền (nhường RAM), xoá bộ nhớ đệm Siso, bật Không làm phiền (cần quyền). Mỗi bước có công tắc riêng, nhớ lựa chọn.
- Xong hiện kết quả: số MB RAM giải phóng, số app đã dọn, dung lượng cache đã xoá.
- Lưu ý: Android không cho đóng game đang chạy nền trước và không cho xoá cache app khác.

## v1.17.1 — Dự đoán thời gian dùng / sạc pin
- Menu Hỗ trợ chơi game có thẻ **Pin // Dự đoán**, tự cập nhật mỗi 2 giây:
  - Đang xả: "Dùng được ~x giờ y phút" theo mức tiêu thụ hiện tại.
  - Đang sạc: "Sạc đầy sau ~…" theo tốc độ sạc hiện tại, kèm loại sạc (cắm tường / USB / không dây). Gần đầy pin sẽ sạc chậm lại nên ước tính chỉ là mốc tham khảo.
  - Số liệu: dòng điện **mA** (trung bình 8 lần đo), tốc độ **%/giờ**, điện tích **mAh** còn lại / dung lượng đầy ước tính.
- Một số máy không báo dòng điện hoặc điện tích: các dòng đó hiện "máy không báo".

## v1.17.2 — Sửa: bấm Lưu xong nút ảo biến mất
- Nguyên nhân: các cửa sổ nổi của Siso (nút ảo, dấu chỉnh phím, thanh chỉnh) cũng bắn sự kiện cửa sổ mang tên Siso. Khi bấm Lưu và các cửa sổ này đóng đi, Siso tưởng bạn đã rời game sang chính Siso nên ẩn luôn nút ảo, và không có gì kéo chúng hiện lại.
- Sửa: chỉ tính là "đang ở trong Siso" khi đó là màn hình (Activity) thật của Siso; bỏ qua sự kiện từ cửa sổ nổi, và bỏ qua thêm 2 giây sau khi đóng trình chỉnh.
- Nếu Android từ chối hiện nút ảo thì có thông báo "Không hiện được nút ảo: …" kèm lý do.

## v1.17.3 — Dự đoán pin hiện thẳng trên khung thông số nổi
- Khung **thông số nổi** trong game (và khung của Siso OS) giờ có thêm dưới dòng Pin: **Còn ~xgyyp** (hoặc **Đầy sau ~…** khi đang sạc), **Xả / Sạc … mA · …%/h**, và **mAh còn / dung lượng đầy**.
- Bật / tắt bằng mục **Dự đoán pin** trong "Chọn mục cần hiện" (menu Hỗ trợ chơi game) hoặc trong bảng Thông số của bong bóng. Mặc định bật.
- Máy không báo dòng điện thì dòng mA, %/h, mAh tự ẩn, chỉ còn "Pin: đang đo…".

## v1.17.4 — Tự mở menu khi vào app
- Menu Hỗ trợ chơi game có công tắc **Tự mở menu khi vào app**: vào bất kì app / game nào (trừ màn hình chính, bàn phím và chính Siso) thì bảng menu hỗ trợ tự hiện ra, **tự đóng sau 8 giây** nếu không chạm vào; chạm vào bảng thì bảng ở lại.
- Cùng một app chỉ tự mở lại sau 30 giây, để chuyển qua lại giữa các app không bị bảng nhảy liên tục.
- Cần bật dịch vụ Trợ năng Siso Auto Click (để nhận biết app đang mở) và quyền hiện trên ứng dụng khác. "Tắt mọi overlay" cũng tắt chế độ này.

## v1.17.5 — Sửa: đăng nhập bằng Gmail trên web khác bị treo
- Nguyên nhân: nút "Đăng nhập bằng Google" (và Facebook, Apple…) trên web khác mở một **cửa sổ bật lên** (window.open) rồi gửi kết quả về trang gốc. Trình duyệt chưa hỗ trợ cửa sổ bật lên nên cửa sổ đó không bao giờ mở, trang cứ quay mãi.
- Sửa: bật cửa sổ bật lên (`setSupportMultipleWindows` + `javaScriptCanOpenWindowsAutomatically`). Cửa sổ đăng nhập mở thành một tab riêng có liên kết với trang gốc; đăng nhập xong trang gọi `window.close()` thì tab tự đóng và quay về trang gốc, kết quả đã gửi về. Bấm Back cũng đóng tab đó.
- Liên kết `target="_blank"` giờ mở ở tab mới (như trình duyệt thường) thay vì đè lên trang hiện tại. Chống spam: tối đa một cửa sổ bật lên mỗi 0,7 giây. Tab bật lên không được lưu vào phiên và không vào danh sách "mở lại tab vừa đóng".

## Menu game tự mở — bật/tắt 1 chạm
- Bảng menu game: thẻ "Hiển thị" có hàng **Tự mở menu** (Bật/Tắt), và Cài đặt trong bảng có nút **Tự mở menu**.
- Menu ⋮ của trình duyệt có ô **Tự mở menu game** (giữ nguyên menu khi bấm). Chưa cấp quyền hiển thị trên app khác thì tự mở màn cấp quyền.
- "Dừng mọi overlay" cũng tắt luôn tự mở menu.
- Launcher (SISO OS PE) → Game Center: nút **☰** trên thanh trên bật/tắt nhanh menu game tự mở; trang "Cài đặt chế độ chơi game" có công tắc **Tự mở menu game khi vào app** (kèm nút mở Trợ năng nếu thiếu).
- Bảng menu game: hàng cuối có **↺ Đặt lại menu** (đưa vị trí và tinh chỉnh về mặc định, giữ nguyên các công tắc) và **⏻ Tắt menu** (hiện màn xác nhận rồi mới tắt). "Dừng mọi overlay" cũng phải xác nhận.
- Sửa nút ảo (Gán phím) khi bấm nhiều thao tác cùng lúc: nhiều ngón trên cùng một nút không làm mất nút; nút có nhiều điểm gốc bắt đầu/nhả trong cùng một cử chỉ; có bộ canh giờ gỡ trạng thái kẹt khi hệ thống không báo lại cử chỉ; bị huỷ nhiều lần thì tự dựng lại các nút còn đang giữ thay vì bỏ hẳn.
- **Kiểu mở menu game: kéo từ viền màn hình.** Bảng menu → Cài đặt → "Kiểu mở" đổi Bong bóng ⇄ Kéo từ viền (cũng có công tắc trong Cài đặt Game). Dải mỏng sát mép trái/phải: kéo vào trong hoặc chạm để mở menu; chỉnh viền trái/phải, vị trí dọc, độ cao vùng kéo. Bảng mở ra sát bên viền đó.
- Nút ảo 2 ngón (1 giữ, 1 bấm): thử lại khi hệ thống huỷ cử chỉ tới 8 lần (giãn dần); thêm **Chẩn đoán nút ảo** (bảng menu → Cài đặt) hiện số cử chỉ gửi / xong / bị huỷ / bị từ chối / kẹt / lỗi cuối để biết lỗi nằm ở bước nào.
- Nút ảo: cảm ứng thật luôn huỷ cử chỉ giả đang chạy (chẩn đoán: gửi 3, xong 0, huỷ 3). Nút nhả nhanh bị huỷ giữa chừng được bắn lại thành một cú chạm trọn vẹn sau khi cảm ứng thật xong; thử lại tới 12 lần, mỗi 35ms.

## v1.17.17 — Huấn luyện viên AI (Gemini) trong Hỗ trợ game
- Hỗ trợ game → **Hỗ trợ (dự đoán)** (đầu mục ghi "Phù hợp cho game MOBA"), hoặc bảng nổi → Cài đặt → "Huấn luyện viên AI". Bật bằng một nút, cấp quyền lớp phủ + ghi màn hình.
- Cứ vài giây chụp màn hình game (ảnh thu nhỏ) gửi Gemini nhận diện: nhân vật mình, địch đang hiện, điểm đánh dấu, skill đang bay.
  Từ vài lần nhận diện liên tiếp app tính vận tốc, **bù độ trễ** rồi vẽ mũi tên: hướng địch (kèm "lại gần / ra xa"), hướng skill (cam: địch, xanh: mình), "Tới nơi ~Ns" cho điểm đánh dấu.
- Chỉnh được: số giây báo trước, chu kỳ chụp, bật/tắt từng loại mũi tên. Mũi tên mờ = mới thấy hoặc vừa đổi hướng.
- Màn hình đứng yên thì không gọi Gemini; gặp 429 (hết lượt) tự giãn chu kỳ.
- **Hai khóa riêng**: một cho hướng đi của địch, một cho hướng skill (mỗi khóa có hạn mức riêng, nên lấy từ hai dự án khác nhau). Chỉ dán một khóa thì dùng chung.
- Chỉ vẽ hướng của **địch** (không vẽ hướng của mình), **ghi tên địch trên đầu** (đọc từ tên hiện trên game) để khỏi nhầm đồng đội; Gemini được dặn loại đồng đội theo màu đội của game.
- Khóa Gemini: dán trong app (lưu trên máy). Tùy chọn đóng gói sẵn lúc build bằng biến môi trường/gradle property `GEMINI_API_KEY` (dùng chung) hoặc `GEMINI_API_KEY_MOVE` + `GEMINI_API_KEY_SKILL` (hai khóa riêng cho hai luồng) (GitHub Actions: Secrets). Đừng ghi khóa vào file trong repo.
- Mã mới: `GeminiCoach.kt` (khóa, gọi Gemini, bám vận tốc), `CoachService.kt` (chụp màn hình, vòng lặp, lớp phủ).
- **Cảnh báo chung**: khi bám không chắc (mới thấy, game nhanh, camera xoay) chỉ hiện "Có thể có địch gần" giữa trên màn hình, không chỉ vị trí hay hướng. Công tắc "Chỉ cảnh báo chung" tắt hẳn mũi tên hướng địch (hợp game góc nhìn thứ nhất).
- **Bật thẳng từ menu game, không rời game**: khi Trợ năng Siso Auto Click đang bật (Android 11+), huấn luyện viên chụp màn hình bằng Trợ năng nên **không còn hộp thoại xin quyền ghi màn hình**; menu và viền màn hình giữ nguyên. Lớp phủ mũi tên ẩn tạm ~0,1 giây lúc chụp để Gemini không đọc nhầm nhãn. Nếu chưa bật Trợ năng thì quay về cách cũ (hộp thoại xin quyền), lần này menu không còn bị đóng và tự dựng lại sau khi cấp quyền.
- Mọi địch được dự đoán đều có mũi tên chỉ: có hướng đi thì mũi tên hướng đi (mờ khi hướng chưa chắc); mới thấy hoặc đứng yên thì mũi tên chỉ xuống đầu, kèm tên. "Chỉ cảnh báo chung" (tắt mặc định) mới bỏ mũi tên.
- Chữ dự đoán (hướng địch, skill, "Tới nơi") gom thành một khối ở giữa màn hình, cỡ chữ to hơn, chỉnh được độ cao trong Hỗ trợ (dự đoán). Tên địch vẫn ghi trên đầu.
- **Chỉ vẽ mũi tên khi chắc chắn địch tự di chuyển**: app đo chuyển động chung của nền (camera/người chơi dịch chuyển) giữa các khung hình rồi trừ đi, nên chỉ phần địch tự di chuyển mới ra hướng. Cần hai lần đo cùng hướng liên tiếp mới vẽ; nền phẳng, camera quay nhanh hoặc xoay góc nhìn thì đo không chắc nên không vẽ, chỉ ghi "Tên chưa chắc hướng" ở khối chữ giữa màn hình. Mũi tên, điểm đánh dấu và "Tới nơi" cũng trượt theo nền cho khỏi lệch khi bạn di chuyển. Chế độ Trợ năng chụp thêm khoảng 2 ảnh/giây để đo nền (tốn pin hơn một chút).
