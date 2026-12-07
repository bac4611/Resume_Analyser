# Resume Analyser

Ứng dụng gồm frontend React/Vite, backend Spring Boot (Java 21), MongoDB và mobile.

GitHub Actions kiểm thử/build frontend và backend, kiểm tra Docker build, sau đó
push image lên Docker Hub `bacdepzaiz7` và deploy lên VPS qua SSH khi push
nhánh `main` thành công. Cần [chuẩn bị VPS và SSH secrets](scripts/README.md)
trước lần deploy đầu tiên.

Xem [cấu trúc CI/CD và hướng dẫn cấu hình](.github/README.md).

HR chuyển đơn sang phỏng vấn, đạt sơ loại, trúng tuyển hoặc từ chối sẽ tạo thông báo
cho candidate và email HTML màu xanh tương ứng. Mỗi loại chỉ gửi một lần cho mỗi đơn.
Xem [cấu hình Gmail SMTP và hàng đợi email](backend/MAIL_SETUP.md).

Phân tích kỹ năng CV bằng Gemini ưu tiên đọc text PDF tại backend, chỉ gửi PDF
trực tiếp với bản scan. Xem [cấu hình và luồng phân tích Gemini](backend/GEMINI_SETUP.md).

Docker Compose có sẵn Prometheus và Grafana với dashboard backend tự nạp.
Xem [hướng dẫn monitoring](monitoring/README.md).

Địa chỉ triển khai: `https://resume.bacdz.shop`, qua Cloudflare Tunnel tới
`http://localhost:3000` trên VPS. Xem [cấu hình tunnel](scripts/README.md).
