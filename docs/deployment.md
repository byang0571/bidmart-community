# 部署建议

## 推荐拓扑

```text
Internet
  └─ HTTPS reverse proxy (Nginx / Caddy)
       └─ Gunicorn 127.0.0.1:8000
            └─ BidMart Flask app
                 ├─ SQLite ($BIDMART_DATA/bidmart.db)
                 └─ Uploads ($BIDMART_UPLOADS)
```

## 生产注意事项

- 使用 HTTPS；Android 社区版默认禁止明文 HTTP。
- 设置 `BIDMART_SECRET` 为随机长字符串，不提交到仓库。
- 首次启动运行 `python bootstrap_admin.py`，使用你自己的手机号/账号与强密码。
- 将 `BIDMART_BASE_URL` 设置为你的公开 HTTPS 域名。
- 只让 Gunicorn 监听本机，反向代理负责 TLS、访问日志与请求体大小限制。
- 备份 SQLite 与上传目录；备份文件不要放到公开静态目录。
- 仓库不包含生产 Nginx、系统服务或服务器运维脚本，请按你的环境自行托管。

## Docker 提示

可自行基于 `python:3.11-slim` 构建镜像，将 `app/` 与 `web/` 放入容器，`BIDMART_DATA` 指向持久卷。  
PDF 字体已包含在 `app/pdf_assets/fonts/`，无需从私有服务器下载。
