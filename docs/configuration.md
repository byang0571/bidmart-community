# 配置说明

## 后端环境变量

| 变量 | 默认值 | 说明 |
|---|---|---|
| `BIDMART_DATA` | `app/data` | 数据目录，保存 SQLite、密钥与上传目录 |
| `BIDMART_DB` | `$BIDMART_DATA/bidmart.db` | SQLite 文件路径 |
| `BIDMART_UPLOADS` | `$BIDMART_DATA/uploads` | 附件目录 |
| `BIDMART_WEB` | `../web` | 前端静态目录 |
| `BIDMART_BASE_URL` | 空 | H5/PDF 外部链接的站点地址，例如 `https://bid.example.com` |
| `BIDMART_SECRET` | 本地生成 | Flask session 密钥 |

## 首次管理员

```bash
export BIDMART_ADMIN_PHONE=10000000000
export BIDMART_ADMIN_PASSWORD='your-long-random-password'
export BIDMART_ADMIN_NAME=Byang
cd app
python bootstrap_admin.py
```

脚本只创建第一个 `superadmin`；已存在时不会覆盖。

## Android API 地址

```bash
gradle -PbidmartApiBaseUrl=https://your-domain.example assembleDebug
```

默认值为 `https://bid.example.com`。由于 `usesCleartextTraffic=false`，请使用 HTTPS。  
Android applicationId 为 `com.byang.bidmart.community`，与生产自用版隔离。

## 可选更新机制

后端保留 `/api/app/update` 接口；若需要自托管更新，可在 `app/app_update.json` 中放置自己的清单（该文件不随公开仓库提供）。若不提供，客户端不会获得新的更新信息。
