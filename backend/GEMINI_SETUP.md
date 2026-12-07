# Phân tích CV bằng Gemini

Trong `.env` ở thư mục gốc (không commit), cấu hình:

```dotenv
GEMINI_API_KEY=your-key
GEMINI_MODEL=gemini-3.5-flash-lite
```

Khởi động lại backend sau khi thay đổi. Docker Compose truyền hai biến này vào
backend. Key chỉ được đọc phía server, không sử dụng biến `VITE_*`.

- CV PDF mới được tải lên sẽ vào hàng đợi khi backend có key.
- Với CV cũ đang `pending`, vào “Chi tiết kinh nghiệm & Kỹ năng”, bấm
  “Phân tích CV bằng AI”. API `POST /api/candidates/me/cvs/{id}/analyze` chỉ nhận
  CV thuộc tài khoản hiện tại. Không tự động gửi tất cả CV cũ ra ngoài.
- Backend dùng PDFBox đọc text của PDF trước. Với PDF có chữ đọc được trên mọi
  trang, chỉ text được gửi đến Gemini qua HTTPS, không gửi PDF/base64. Với bản
  scan hoặc PDF có trang không đọc đủ chữ, giữ luồng gửi PDF để không mất nội dung.
  File hỏng, có mật khẩu hoặc cấm trích xuất được báo lỗi; không gửi tự động.
  Giới hạn 5 MB, 50 trang và 100.000 ký tự. Text không được ghi vào log hay file phụ.
  Kết quả kỹ năng, kinh nghiệm, học vấn, chứng chỉ vẫn được kiểm tra schema trước khi lưu.
- Trạng thái DB giữ đúng schema `pending`, `completed`, `failed`. Lỗi an toàn được
  ghi tại `parseInfo.error`; không lưu key hoặc toàn bộ lỗi HTTP của nhà cung cấp.
- Hàng đợi `cv_extraction_jobs` có khóa nhận việc, khôi phục việc đang chạy bị gián
  đoạn, và chặn yêu cầu lặp trong 3 phút. Lỗi quá tải/kết nối tạm thời được thử lại
  tối đa 3 lần, chờ 30–60 giây giữa các lần. Lỗi key/quota không tự thử lại.
- Khi mở tab kỹ năng, frontend tải lại kết quả mỗi 5 giây lúc CV còn pending.
  Khi lỗi, hiển thị lý do và cho yêu cầu phân tích lại.
- Trích xuất chỉ cập nhật bốn nhóm thông tin trên và `parseInfo`; không thay đổi
  chủ CV, file, đơn ứng tuyển hoặc thông tin tài khoản. Lỗi phân tích lại giữ dữ liệu cũ.

Nếu key chưa cấu hình, API trả `GEMINI_NOT_CONFIGURED`. Các mã lỗi thường gặp:
`GEMINI_KEY_REJECTED`, `GEMINI_QUOTA_EXCEEDED`, `GEMINI_MODEL_UNAVAILABLE`,
`GEMINI_INVALID_REQUEST`, `GEMINI_CONNECTION_FAILED`, `CV_FILE_UNAVAILABLE`.
Kiểm tra key, quyền truy cập model và quota/billing trong Google AI Studio.

Tài liệu chính thức:
- https://aistudio.google.com/docs/document-processing
- https://aistudio.google.com/docs/structured-output
