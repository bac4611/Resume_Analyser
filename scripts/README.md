# Deploy lên Ubuntu VPS

Workflow chạy test → build/push hai image → upload Compose và monitoring qua
SSH → deploy đúng tag `sha-<commit>` → đợi health checks. Nhánh khác main và
pull request không deploy. Hướng dẫn này dành cho VPS mới, Ubuntu x86_64
(`uname -m` trả về `x86_64`), với user SSH có quyền chạy Docker không cần sudo.

## 1. Chuẩn bị Docker trên VPS

SSH vào bằng đúng user và port đã cấu hình trong GitHub. Cài Docker Engine và
Compose plugin theo [hướng dẫn Ubuntu chính thức](https://docs.docker.com/engine/install/ubuntu/).
Sau khi đã cấu hình apt repository Docker, cài các package:

```sh
sudo apt update
sudo apt install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin openssl
sudo systemctl enable --now docker
```

Với user không phải root, thêm user hiện tại vào nhóm Docker, rồi thoát SSH và
đăng nhập lại để quyền nhóm có hiệu lực:

```sh
sudo usermod -aG docker "$USER"
```

Nhóm Docker có quyền quản trị máy; chỉ cấp cho user deploy tin cậy.
Kiểm tra trong phiên SSH mới, không thêm sudo:

```sh
docker info
docker compose version
uname -m
```

User này cần có public key tương ứng với `VPS_SSH_KEY` trong
`~/.ssh/authorized_keys`. Secret `VPS_SSH_KEY` chứa toàn bộ private key,
gồm dòng BEGIN/END; workflow hiện dùng key deploy riêng không có passphrase.

## 2. Tạo file cấu hình runtime trên VPS

Chạy dưới đúng user `VPS_USER`; workflow sẽ tìm file trong home của user đó:

```sh
mkdir -p "$HOME/resume-analyser"
chmod 700 "$HOME/resume-analyser"
```

Nếu chưa có `.env`, tạo với hai secret ngẫu nhiên (không ghi đè file đã có):

```sh
if [ ! -e "$HOME/resume-analyser/.env" ]; then
  (umask 077
   printf 'JWT_SECRET=%s\n' "$(openssl rand -hex 32)"
   printf 'GRAFANA_ADMIN_USER=admin\n'
   printf 'GRAFANA_ADMIN_PASSWORD=%s\n' "$(openssl rand -hex 24)"
  ) > "$HOME/resume-analyser/.env"
fi
chmod 600 "$HOME/resume-analyser/.env"
```

Mở `nano ~/resume-analyser/.env` khi cần xem mật khẩu Grafana hoặc thêm
`SPRING_MONGODB_URI` nếu dùng MongoDB bên ngoài. Không gửi nội dung file lên chat
hoặc commit vào Git. Workflow giữ nguyên `.env` qua các lần deploy và đặt
image/tag theo commit bằng biến môi trường.

Nếu Docker Hub images là private, chạy `docker login -u bacdepzaiz7` một lần
trên VPS bằng token có quyền pull; với images public không cần bước này.

## 3. Khai báo GitHub secrets

| Secret | Nội dung |
| --- | --- |
| `DOCKERHUB_TOKEN` | Token Docker Hub có quyền push |
| `VPS_HOST` | IP v4 hoặc hostname VPS, không có `http://` hay port |
| `VPS_PORT` | Port SSH, mặc định 22 nếu bỏ trống |
| `VPS_USER` | User SSH đã chuẩn bị ở trên |
| `VPS_SSH_KEY` | Private key deploy tương ứng với authorized_keys |
| `VPS_KNOWN_HOSTS` | Dòng xác nhận SSH host key của VPS |

Username Docker Hub `bacdepzaiz7` đã có trong workflow;
`DOCKERHUB_USERNAME` trên GitHub hiện không được sử dụng.

Lấy `VPS_KNOWN_HOSTS` từ console VPS của nhà cung cấp hoặc phiên SSH đã xác minh
đúng máy. Thay `IP_VPS` bằng chính giá trị của `VPS_HOST`:

```sh
printf '%s ' 'IP_VPS'
cat /etc/ssh/ssh_host_ed25519_key.pub
```

Copy toàn bộ một dòng output, ví dụ `IP_VPS ssh-ed25519 AAAA...`, vào secret
`VPS_KNOWN_HOSTS`. Nếu SSH dùng port khác 22, thay chuỗi đầu thành
`[IP_VPS]:PORT`, ví dụ `printf '%s ' '[203.0.113.10]:2222'`.
Đây là public host key, khác public/private key đăng nhập của user.
Không dùng file `/etc/ssh/ssh_host_ed25519_key` không có đuôi `.pub`.
Workflow bật `StrictHostKeyChecking=yes`, không tự tin cậy key lấy qua mạng.

## 4. Push và kiểm tra

Commit/push các thay đổi CI/CD lên main hoặc merge pull request vào main.
Vào GitHub **Actions → CI and Docker Hub**; job cuối là **Deploy to Ubuntu VPS**.
Không cần clone repo trên VPS: pipeline tự chuyển Compose và thư mục monitoring.

Ứng dụng phục vụ HTTP ở cổng 3000 trên VPS. Với Cloudflare Tunnel đang có,
cấu hình published application route:

| Trường | Giá trị |
| --- | --- |
| Public hostname | `resume.bacdz.shop` |
| Service type | `HTTP` |
| Service URL | `localhost:3000` |

Website truy cập qua `https://resume.bacdz.shop`. Cấu hình này áp dụng khi
`cloudflared` chạy trực tiếp trên cùng VPS. Nếu connector chạy trong container,
`localhost` là container đó; cần trỏ tới frontend qua Docker network thay vì
`localhost:3000`. Pipeline không thay đổi tunnel đang có và không cần token
Cloudflare mới. Tunnel không yêu cầu mở inbound cổng 3000 trên firewall VPS.
Giữ cổng SSH cho GitHub Actions kết nối deploy.

Toàn bộ đường dẫn `/api/*` đi cùng hostname qua frontend Nginx tới backend,
không cần công khai cổng backend hoặc tạo hostname API riêng.

MongoDB không publish port; backend chỉ bind host `127.0.0.1:8081`, còn frontend
gọi API qua Nginx trong Docker network. CV upload có volume `resume-uploads`.
Grafana/Prometheus chỉ bind localhost; mở SSH tunnel từ máy cá nhân:

```sh
ssh -p PORT -L 3001:127.0.0.1:3001 -L 9090:127.0.0.1:9090 USER@IP_VPS
```

Sau đó vào http://localhost:3001 hoặc http://localhost:9090 trên máy cá nhân.

## 5. Vận hành và quay lại phiên bản trước

Pipeline dùng Compose project name cố định `resume-analyser`. Release configs
lưu ở `~/resume-analyser/releases/<commit>`, bản deploy đạt health checks được
ghi vào `~/resume-analyser/current-version`. MongoDB, CV upload và monitoring
được lưu ở named volumes, độc lập với thư mục release.

Trên VPS, xem trạng thái và logs của lần deploy thành công gần nhất:

```sh
cd "$HOME/resume-analyser"
commit=$(cat current-version)
docker compose -p resume-analyser --env-file .env -f "releases/$commit/docker-compose.yml" ps
docker compose -p resume-analyser --env-file .env -f "releases/$commit/docker-compose.yml" logs --tail=100 backend
```

Job báo lỗi nếu pull thất bại hoặc health checks không đạt. Nó không tự rollback;
có thể có container phiên bản mới đã chạy. Kiểm tra config theo commit bị lỗi
trong tab Actions khi cần chẩn đoán lần deploy đó.

Để rollback, chọn commit đã deploy trước đó vẫn còn archive/image và chạy:

```sh
bash "$HOME/resume-analyser/releases/OLD_FULL_COMMIT_SHA/scripts/deploy-remote.sh" OLD_FULL_COMMIT_SHA
```

Rollback chỉ đổi image/cấu hình; không phục hồi dữ liệu MongoDB. Cần backup
database và volume CV riêng. Archive/release cũ được giữ để rollback; dọn các
bản không dùng khi cần thêm dung lượng, không xóa Docker volumes chứa dữ liệu.

Nếu VPS đã chạy một Compose project cũ, cần lên kế hoạch chuyển volume/data
trước khi dùng project name này; project name khác sẽ tạo volume dữ liệu mới.
