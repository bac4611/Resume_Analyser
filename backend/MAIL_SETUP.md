# Gmail và email kết quả tuyển dụng KONEK

Khi HR lưu trạng thái `interview`, backend tạo một thông báo và một thư chờ gửi
trong collection `candidate_notifications`. Ứng viên xem thông báo qua chuông trên
Navbar. Lưu lại cùng đơn không tạo thêm thư, kể cả chuyển sang trạng thái khác rồi
quay về phỏng vấn. Những đơn đã ở trạng thái phỏng vấn từ trước khi triển khai tính
năng không bị tự động gửi thư hàng loạt.

Link trong email và thông báo mới chứa mã đơn. Nếu chưa đăng nhập, ứng viên đăng
nhập rồi được đưa về đúng kết quả; tài khoản khác không được xem đơn. Kết quả,
danh sách và số đếm phản ánh trạng thái hiện tại trong DB, kể cả khi HR đã đổi
trạng thái sau thời điểm gửi thư.

Các trạng thái `shortlisted` (Đạt vòng sơ loại), `accepted` (Trúng tuyển) và
`rejected` (Từ chối) cũng tạo email và thông báo riêng. Mỗi đơn chỉ tạo một thư
cho mỗi loại kết quả; lưu lại hoặc quay về trạng thái đã thông báo không gửi trùng.
Thư sơ loại không khẳng định trúng tuyển; thư từ chối không tự suy đoán lý do loại.

## Cấu hình Gmail

1. Bật xác minh hai bước cho tài khoản Google gửi thư.
2. Tạo **App Password** cho ứng dụng. Không dùng mật khẩu đăng nhập Gmail thông thường.
   Hướng dẫn chính thức: https://support.google.com/mail/answer/185833?hl=vi
3. Tạo/cập nhật `.env` ở thư mục gốc project, chỉ thêm các dòng cấu hình mail.
   Không ghi đè các biến JWT/MongoDB đã có và không commit `.env`.

```dotenv
MAIL_ENABLED=true
MAIL_HOST=smtp.gmail.com
MAIL_PORT=587
MAIL_USERNAME=your-account@gmail.com
MAIL_PASSWORD=your-google-app-password
MAIL_FROM=your-account@gmail.com
MAIL_SMTP_AUTH=true
MAIL_STARTTLS=true
MAIL_HELO_HOST=localhost
APP_PUBLIC_URL=http://127.0.0.1:3000
```

`MAIL_FROM` nên trùng với tài khoản Gmail hoặc alias đã được Google xác minh.
Khi triển khai, đặt `APP_PUBLIC_URL` thành URL HTTPS công khai của web, ví dụ
`https://resume.bacdz.shop`, để người nhận mở được nút trong thư.

4. Khởi động lại backend. Chạy trực tiếp bằng Maven sẽ đọc `.env` ở thư mục gốc;
   Docker Compose truyền các biến tương ứng vào container.
5. Dùng hồ sơ kiểm thử có địa chỉ email bạn quản lý, chuyển sang **Phỏng vấn** và
   kiểm tra hộp thư (kể cả Spam). Đây là bước gửi thư thật.

Không có Gmail/App Password thì để `MAIL_ENABLED=false`. Thông báo trong web vẫn
hoạt động và thư nằm ở trạng thái `pending`, không giả báo đã gửi thành công.
Sau khi bật SMTP đúng, worker sẽ gửi các thư đang chờ.

## Nội dung và vận hành

- Thư có HTML xanh navy/xanh dương, kèm bản text cho ứng dụng email không hỗ trợ HTML.
- Dùng tên ứng viên, vị trí và công ty thật. Reply-To là tài khoản HR thao tác.
- Nếu đã có lịch phỏng vấn tương lai trong `interviews`, thư ghi ngày giờ Việt Nam,
  thời lượng và hình thức/địa điểm. Nếu chưa có lịch, thư nói rõ HR sẽ xác nhận sau.
  Ghi chú nội bộ không được đưa vào thư.
- Thông báo: `GET /api/candidates/me/notifications`; đánh dấu đã đọc:
  `PATCH /api/candidates/me/notifications/{id}/read`. Chỉ tài khoản sở hữu được đọc.
- Email được lấy từ hàng đợi mỗi 10 giây, có khóa nhận việc giữa các backend.
  Lỗi SMTP được thử lại tối đa 5 lần với thời gian chờ tăng dần.
- `emailStatus`: `pending`, `sending`, `retry`, `sent`, `failed`, `cancelled`.
  `sent` nghĩa là SMTP đã chấp nhận thư, không bảo đảm vào Inbox thay vì Spam.
  Worker hủy thư đang chờ nếu đơn không còn khớp trạng thái của thông báo đó.
- Theo dõi `attempts`, `sentAt`, `lastErrorCode` trong DB. Không ghi mật khẩu hoặc
  nội dung SMTP chứa thông tin nhạy cảm vào log. Sau lỗi cấu hình đã được sửa, có
  thể đưa riêng thư `failed` về `retry`, `attempts=0`, `nextAttemptAt` là hiện tại.
- Việc nhận SMTP rồi mất kết nối trước khi xác nhận có thể dẫn tới gửi lại; SMTP
  không bảo đảm exactly-once. Mã thông báo ổn định ngăn tạo nhiều thư do HR lưu lặp.

Spring Mail: https://docs.spring.io/spring-boot/reference/io/email.html
