# Prometheus và Grafana

Prometheus lấy metrics backend mỗi 15 giây qua
`http://backend:9091/actuator/prometheus`. Grafana được provision datasource
`http://prometheus:9090` và dashboard **Resume Analyser - Backend** tự động.
Datasource dùng UID `resume-prometheus` để tái sử dụng datasource đang có trong
volume Grafana production. Các panel dashboard tham chiếu cùng UID này.

## Chạy lần đầu

1. Tại thư mục gốc, sao chép `.env.example` thành `.env` nếu chưa có.
   Nếu đã có `.env`, giữ nội dung hiện tại và bổ sung hai biến Grafana.
2. Điền `JWT_SECRET` ngẫu nhiên tối thiểu 32 bytes; điền
   `GRAFANA_ADMIN_USER=admin` và `GRAFANA_ADMIN_PASSWORD` với mật khẩu mạnh.
   Các biến này dùng trên máy chạy Compose; không cần thêm secret GitHub mới.
3. Build lại backend để image có thư viện Prometheus:

```sh
docker compose up -d --build
docker compose ps
```

Nếu dùng image từ Docker Hub, cần đợi pipeline publish phiên bản backend mới,
sau đó chạy `docker compose pull` và `docker compose up -d --no-build`.
Chỉ thêm container monitoring vào image backend cũ sẽ chưa có metrics endpoint.

## Kiểm tra

- Grafana: http://localhost:3001 — đăng nhập bằng tài khoản từ `.env`, mở
  **Dashboards → Resume Analyser → Resume Analyser - Backend**.
- Prometheus: http://localhost:9090 — mở trang **Targets**, kiểm tra job
  `resume-backend` có trạng thái **UP**, hoặc query `up{job="resume-backend"}`.
- Truy cập ứng dụng http://localhost:3000 và gọi API để tạo dữ liệu HTTP;
  đợi khoảng 30–60 giây cho các biểu đồ rate/latency có dữ liệu.

Dashboard có scrape status, uptime, CPU process, bộ nhớ heap, request/giây,
tỷ lệ lỗi 5xx, latency p95 theo route và số JVM threads.
Scrape UP chỉ xác nhận Prometheus đọc được metrics, không xác nhận MongoDB khỏe.
Monitoring hiện theo dõi backend JVM/HTTP và Prometheus; chưa có exporter
cho MongoDB, host/container hoặc metrics trình duyệt frontend.

## Cổng và lưu trữ

- Cổng management `9091` chỉ dùng trong Docker network, không publish lên host.
  API vẫn dùng cổng host `8081`; request metrics ẩn danh trên API bị chặn.
  Vì vậy `curl http://127.0.0.1:8081/actuator/prometheus` trả 401 là đúng.
  Lệnh kiểm tra metrics nội bộ ở phần chẩn đoán bên dưới phải trả HTTP 200.
  Nginx trả 404 cho `/actuator` và `/actuator/*` trên website công khai.
- Grafana `3001` và Prometheus `9090` chỉ bind `127.0.0.1` trên máy chạy Docker.
  Nếu chạy trên server, có thể dùng SSH tunnel từ máy cá nhân:
  `ssh -L 3001:127.0.0.1:3001 -L 9090:127.0.0.1:9090 user@server`.
- Volume `prometheus-data` lưu metrics tối đa 15 ngày hoặc khoảng 2 GB dữ liệu
  block; dung lượng đĩa thực tế có thể lớn hơn do WAL và dữ liệu đang ghi.
  Volume `grafana-data` lưu tài khoản và cấu hình Grafana.
- `GRAFANA_ADMIN_PASSWORD` chỉ khởi tạo tài khoản trên volume mới. Với volume
  cũ, đổi mật khẩu trong Grafana; đổi `.env` không reset mật khẩu đã lưu.
- Dashboard được quản lý bằng JSON trong repo; chỉnh
  `monitoring/grafana/dashboards/backend.json` để lưu thay đổi lâu dài.
- Prometheus và Grafana có healthcheck riêng. Deploy chỉ báo thành công sau
  khi cả hai endpoint readiness/health đều đạt.

## Chẩn đoán

```sh
docker compose logs --tail=100 backend prometheus grafana
docker compose exec backend curl -fsS http://localhost:9091/actuator/prometheus
docker compose exec prometheus promtool check config /etc/prometheus/prometheus.yml
```

Nếu target DOWN: kiểm tra backend đã build/pull image mới, backend khởi động
thành công với `JWT_SECRET` hợp lệ và các service cùng network.

Tài liệu: [Spring Boot metrics](https://docs.spring.io/spring-boot/reference/actuator/metrics.html),
[Prometheus configuration](https://prometheus.io/docs/prometheus/latest/configuration/configuration/),
[Grafana provisioning](https://grafana.com/docs/grafana/latest/administration/provisioning/).
