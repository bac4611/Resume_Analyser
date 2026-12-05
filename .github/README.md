# GitHub Actions

## Cấu trúc project

```text
Resume_Analyser/
├── .github/
│   ├── workflows/
│   │   └── ci.yml          # Test, build, publish và deploy VPS
│   └── README.md          # Hướng dẫn CI/CD
├── backend/
│   ├── .mvn/              # Cấu hình Maven Wrapper
│   ├── src/
│   ├── Dockerfile
│   └── pom.xml
├── frontend/
│   ├── src/
│   ├── Dockerfile
│   ├── nginx.conf
│   └── package.json
├── mobile/                # Chưa nằm trong workflow web/backend
├── monitoring/            # Prometheus, Grafana provisioning và dashboard
├── scripts/               # Upload cấu hình và deploy qua SSH
├── .env.example           # Mẫu cấu hình chạy Docker Compose
├── docker-compose.yml
└── README.md
```

## Luồng chạy

- Mỗi push, pull request hoặc lần chạy thủ công: chạy frontend tests/build
  và backend `verify` song song; chỉ build Docker khi cả hai thành công.
- Backend dùng Java 21, Maven Wrapper và MongoDB 8.0 riêng trên runner để
  chạy cả các integration test bật qua `RESUME_TEST_MONGO_URI`.
- Frontend dùng Node 20 và `npm ci` theo lockfile, cùng phiên bản major với Dockerfile.
- Pull request và nhánh khác `main` chỉ build Docker, không đăng nhập/push.
- Push nhánh `main`, hoặc chạy thủ công trên `main`: publish hai image
  `bacdepzaiz7/resume-frontend` và `bacdepzaiz7/resume-backend`.
- Mỗi image có tag `latest` và `sha-<full-commit-sha>` để chọn đúng phiên bản.
- MongoDB dùng image chính thức; không đóng gói dữ liệu riêng vào Docker Hub.
- Sau khi cả hai image được publish trên main, job deploy upload cấu hình
  qua SSH và chạy Compose trên VPS với tag chính xác `sha-<commit>`.
  Xem [chuẩn bị VPS và SSH secrets](../scripts/README.md) trước lần chạy đầu.
- `sonar-project.properties` được giữ cho cấu hình phân tích riêng;
  workflow hiện chưa chạy SonarQube/Quality Gate.

## Cấu hình GitHub và Docker Hub

1. Trên Docker Hub, tạo hai repository `resume-frontend` và `resume-backend`
   thuộc tài khoản `bacdepzaiz7` (public nếu muốn pull không cần đăng nhập).
2. Tạo Docker Hub access token có quyền Read & Write.
3. Trong GitHub repository, vào **Settings → Secrets and variables → Actions →
   New repository secret**, thêm `DOCKERHUB_TOKEN` với token vừa tạo.
   Username `bacdepzaiz7` đã được cấu hình trong workflow.
4. Push các file này lên GitHub. Xem kết quả ở tab **Actions → CI and Docker Hub**.
   Có thể dùng **Run workflow** sau khi file workflow có trên nhánh mặc định.

Để job deploy thành công, cấu hình thêm `VPS_HOST`, `VPS_PORT`, `VPS_USER`,
`VPS_SSH_KEY`, `VPS_KNOWN_HOSTS` và chuẩn bị `.env` trên VPS theo
[hướng dẫn deploy Ubuntu](../scripts/README.md).

## Chạy image đã publish

Trên máy/server có Docker Compose, từ thư mục gốc repo:

```sh
cp .env.example .env
```

Điền `JWT_SECRET` ngẫu nhiên dài tối thiểu 32 bytes trong `.env`; có thể tạo bằng
`openssl rand -hex 32`. Điền thêm `GRAFANA_ADMIN_PASSWORD` để khởi tạo tài khoản
Grafana. Không commit `.env` hay Docker Hub token.
Trên PowerShell dùng `Copy-Item .env.example .env` để sao chép file.

```sh
docker compose pull
docker compose up -d --no-build
docker compose ps
```

Frontend: `http://localhost:3000`; backend: `http://localhost:8081`.
Grafana: `http://localhost:3001`; Prometheus: `http://localhost:9090`.
Xem [hướng dẫn monitoring](../monitoring/README.md).
Compose tự tạo network, MongoDB lưu dữ liệu ở volume `mongo-data` và database
mới sẽ trống. Backend kết nối MongoDB qua hostname `mongodb` trong network.
Để dùng database ngoài, đổi `SPRING_MONGODB_URI` trong `.env`.

Để triển khai một commit cụ thể, đặt `VERSION=sha-<full-commit-sha>` trong `.env`
rồi chạy lại `pull` và `up -d --no-build`. Nếu image private, đăng nhập bằng
`docker login -u bacdepzaiz7` trước khi pull.

Để build và chạy trực tiếp từ mã nguồn (vẫn cần `.env` có `JWT_SECRET`):

```sh
docker compose up -d --build
```

Tham khảo: [Docker Build với GitHub Actions](https://docs.docker.com/build/ci/github-actions/).
