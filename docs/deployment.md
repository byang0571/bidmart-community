# 部署建议

## 推荐拓扑

```text
Internet
  └─ HTTPS reverse proxy (Nginx / Caddy)
       └─ BidMart container · 127.0.0.1:8000
            ├─ SQLite + uploads（持久卷 /data）
            ├─ Web / PWA / H5 / PDF
            └─ Flask + Gunicorn
```

社区版适合单机、小团队自托管。SQLite 与附件放在同一个持久化卷中；不要同时运行多个复制实例共享同一个 SQLite 文件。

## Docker Compose（推荐）

仓库根目录提供：

- `Dockerfile`：Python 3.11 slim 基础镜像，包含 Flask、Web 静态文件、H5、PDF 字体与非 root 运行用户；
- `docker-compose.yml`：应用容器、持久卷、环境变量、本机端口绑定与健康检查；
- `.dockerignore`：避免把本地数据、虚拟环境、密钥和构建产物送进镜像。

### 首次启动

```bash
cp .env.example .env
# 编辑 .env：至少设置 BIDMART_SECRET、BIDMART_BASE_URL、
# BIDMART_ADMIN_PHONE、BIDMART_ADMIN_PASSWORD
docker compose up -d --build
docker compose run --rm bidmart python bootstrap_admin.py
```

浏览器访问 `http://127.0.0.1:8000`（对外服务请使用 HTTPS 反向代理）。

创建管理员的命令必须在同一个 Compose 服务和持久卷上运行。创建完成后可删除 `.env` 中的明文管理员密码，不会影响已经创建的管理员。

### 持久化与升级

```bash
docker compose ps
docker compose logs -f bidmart
docker compose pull  # 若使用已发布镜像
docker compose up -d --build
```

数据、上传附件、SQLite 和首次生成的应用密钥保存在命名卷 `bidmart-data` 的 `/data` 目录下。不要执行 `docker compose down -v`，除非确定要连同数据一起清除。

备份建议：

```bash
docker compose exec -T bidmart python - <<'PY'
import shutil, sqlite3
src = sqlite3.connect('/data/bidmart.db')
dst = sqlite3.connect('/data/backup-bidmart.db')
src.backup(dst)
dst.close(); src.close()
print('backup ready: /data/backup-bidmart.db')
PY
docker compose cp bidmart:/data/backup-bidmart.db ./backup-bidmart.db
```

上传附件位于 `/data/uploads`，请与 SQLite 备份一起归档；备份文件不要放到公开静态目录。

### 反向代理

Compose 默认只绑定 `127.0.0.1:8000`。Nginx/Caddy 负责 HTTPS 证书与转发到该端口。  
如需其他主机端口，可在 `.env` 设置 `BIDMART_PORT`；如明确允许非本机访问，可设置 `BIDMART_BIND`，但更推荐使用反向代理。

### OCR 可选依赖

默认镜像不安装 Tesseract，配置单图片识别为可选功能；若需要 OCR，可在部署镜像的构建阶段安装 `tesseract-ocr` 与中文语言包，或自行扩展 Dockerfile。后端其余功能不依赖 OCR。

### 非 Docker 部署

不使用容器时，按 README 的“快速开始 → 后端”方式直接运行 Python/Gunicorn，并使用 `BIDMART_DATA` 指向本机可写目录即可。PDF 字体已包含在 `app/pdf_assets/fonts/`，无需从外部下载。

## 生产注意事项

- 使用 HTTPS；Android 社区版默认禁止明文 HTTP。
- 设置 `BIDMART_SECRET` 为随机长字符串，不提交到仓库。
- 首次启动运行 `python bootstrap_admin.py`，使用自己的账号与强密码。
- 将 `BIDMART_BASE_URL` 设置为公开 HTTPS 域名。
- 只让 Gunicorn 监听本机，反向代理负责 TLS、访问日志与请求体大小限制。
- 备份 SQLite 与上传目录；备份文件不要放到公开静态目录。
- 仓库不包含生产 Nginx、系统服务或服务器运维脚本，请按自己的环境自行托管。
