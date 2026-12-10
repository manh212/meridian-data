# Radio 2.3.0

- Trình phát chỉ phát âm thanh: bỏ "Hiện hình" và "Xoay ngang", bỏ thao tác "Mở hình truyền hình". Vị trí đó nay là nút "Thêm vào yêu thích" / "Bỏ khỏi yêu thích" cho kênh đang phát.
- Sửa lỗi trên Android 15: danh sách kênh tràn che mất hàng trên (Tìm kiếm, Bộ lọc, Tùy chọn khác) và hàng thẻ dưới (Radio, Truyền hình). Nay hai hàng này luôn nằm trong vùng nhìn thấy, không bị thanh trạng thái, thanh điều hướng hay bàn phím che.

# Radio 2.2.0

## Thao tác nhanh (TalkBack)
- Bộ lọc nhóm: mở menu thao tác (vuốt lên rồi sang phải, hoặc chạm ba ngón) để thấy danh sách các nhóm, ví dụ "VOV, 12 kênh". Chọn nhóm nào là chuyển ngay tới nhóm đó.
- Mỗi kênh trong danh sách có các thao tác: Phát, Mở lịch phát sóng, Hẹn giờ ghi âm, Mở hình truyền hình (chỉ kênh truyền hình), Thêm vào yêu thích / Bỏ khỏi yêu thích, Tùy chọn khác của kênh.
- Các mục này cũng có trong menu nhấn giữ một kênh.

## Yêu thích
- Nhóm "Yêu thích" xuất hiện đầu bộ lọc (ngay sau Tất cả nhóm) khi tab đó có kênh yêu thích.
- Lối tắt trên biểu tượng ứng dụng: ở màn hình chính, nhấn giữ biểu tượng Radio (hoặc dùng menu thao tác của TalkBack trên biểu tượng) sẽ thấy các kênh yêu thích. Chọn một kênh là phát ngay, không mở màn hình ứng dụng. Dừng bằng nút "Dừng" trên thông báo.
- Số lối tắt hiện được tùy trình khởi chạy của điện thoại (thường 4 đến 5 kênh đầu tiên trong danh sách yêu thích).
- Nguồn của kênh yêu thích tự cập nhật khi danh sách kênh được làm mới.

# Radio 2.1.0

## Giao diện mới
- Hàng trên cùng: ô Tìm kiếm (bên trái), Bộ lọc nhóm (ở giữa), nút ⋮ Tùy chọn khác (bên phải).
- Dưới cùng: hai thẻ Radio (trái) và Truyền hình (phải). Kênh APtv nằm trong Truyền hình, nhóm "APtv".
- Bỏ nút Telegram. "Thêm kênh", "Thêm danh sách APtv" và "Thoát" chuyển vào ⋮.
- Mỗi kênh hiện: tên kênh, chương trình đang phát và giờ phát (ví dụ "VOV1. Thời sự sáng. 06:00 – 06:28"). Không còn đọc số nguồn.
- Bộ lọc nhóm gọn lại, không chồng chéo:
  - Radio: VOV, VOH, Radio địa phương, Radio quốc tế.
  - Truyền hình: VTV, HTV, VTVcab, SCTV, Thiết yếu, Địa phương, Thể thao, Phim & giải trí, Thiếu nhi & giáo dục, Sự kiện trực tiếp, Quốc tế, Kênh khác.
- Tên kênh ngắn hơn (bỏ "(720p)", "– Báo và PTTH…"); kênh trùng từ nhiều danh sách được gộp làm một.

## Trình phát
- Đổi server, Lịch phát sóng, Ghi âm nằm trên một hàng ngang.
- Chọn server chỉ hiện "Server 1, Server 2…"; chọn server nào thì phát server đó, không đọc tên nguồn.
- Không còn đọc "Chuyển sang nguồn…" khi tự chuyển server dự phòng.

## Lịch phát sóng
- Tải xong hiện cả ngày từ chương trình đầu đến chương trình cuối, tự cuộn tới chương trình đang phát. Không hiện thông tin nguồn lịch.
- Xem được 7 ngày trước và 7 ngày sau (khi đài có công bố).

## Nghe lại chương trình đã phát
- Trong Lịch phát sóng, chương trình đã phát có chữ "Nghe lại". Bấm vào, chọn "Nghe lại" để nghe trong trình phát; nút Trước/Tiếp thành Lùi/Tới 30 giây.
- VOH (FM 99.9, 95.6, 92.5, 87.7, AM 610): lấy bản nghe lại VOH đăng trên voh.com.vn, khớp theo giờ phát sóng.
- VOV Giao thông Hà Nội: bản nghe lại của các chương trình trong ngày (nghelai.vovgiaothong.vn).
- Chương trình mà đài chưa đăng bản nghe lại sẽ báo "Chưa có bản nghe lại cho chương trình này".

# Radio 2.0.0

## Kênh lấy từ Tổng Hợp Giải Trí
- Radio: luồng chính thức của VOV và đài địa phương, danh sách chính, iptv-org, Server 2 và Radio Browser (Việt Nam).
- Truyền hình: danh sách chính, iptv-org và Server 2, chia nhóm VTV, HTV, VTVCab, SCTV, Thiết yếu, Địa phương…
- Một kênh có nhiều nguồn (ví dụ VOV1) chỉ hiện một lần, kèm số nguồn. Các nguồn còn lại là dự phòng.
- Kênh có mã hóa bản quyền (DRM) không được đưa vào.
- Có thêm ô lọc theo nhóm kênh. Tìm kiếm không cần gõ dấu.
- Danh sách được lưu trên máy và tự làm mới sau 6 giờ, hoặc qua ⋮ > Làm mới danh sách kênh.

## Nguồn dự phòng và chọn server
- Nếu nguồn 1 không phát được (lỗi, hoặc quá 15 giây với radio / 20 giây với truyền hình), app tự chuyển sang nguồn 2, rồi nguồn 3… đến hết.
- Nếu đang phát mà mất kết nối, app thử lại đúng nguồn đó một lần, rồi mới chuyển nguồn.
- Nút "Đổi server (n/N)" trong trình phát, và mục "Chọn server" khi nhấn giữ kênh. Nguồn đã chọn hoặc vừa phát được sẽ được thử đầu tiên ở lần sau.

## Lịch phát sóng
- Nhấn giữ kênh > Lịch phát sóng, hoặc nút "Lịch phát sóng" trong trình phát. Dùng chung nguồn lịch với Tổng Hợp Giải Trí.
- Bấm một chương trình chưa kết thúc > "Hẹn ghi âm chương trình này". App ghi sớm 1 phút và thêm 2 phút ở cuối.

## Ghi âm
- Nút "Bật ghi âm" / "Tắt ghi âm" trong trình phát, kèm thời gian đã ghi. Cũng bật/tắt được từ thanh thông báo.
- Đang ghi âm thì đóng trình phát vẫn ghi tiếp. Nút "Đang ghi âm: …" ở màn hình chính để mở lại.
- Hẹn giờ ghi âm (nhấn giữ kênh): chọn giờ bắt đầu và số phút. App tự ghi khi tắt màn hình, không phát ra loa.
- Tệp .m4a (AAC) được lưu vào Music/Radio ghi âm. Trên Android 9 trở xuống, tệp nằm trong thư mục Music của ứng dụng.
- ⋮ > Bản ghi âm: nghe, chia sẻ, xóa. ⋮ > Lịch hẹn ghi âm: xem, hủy, dừng.

## Giữ nguyên từ bản cũ
- Ba nhóm Radio / Truyền hình / APtv.
- Thêm Kênh, Telegram, Đóng; sửa/xóa kênh; xuất/nhập dữ liệu; xóa tất cả trong nhóm.
- Hẹn giờ dừng, âm lượng riêng, Hiện hình / Xoay ngang, đọc thông báo bằng giọng nói.

## Thay đổi khác
- ⋮ > Hiện lại kênh đã xóa.
- Bản cũ tự thêm VTV1–VTV10 bằng link đã hết hạn. Các link đó được bỏ một lần khi cập nhật.
