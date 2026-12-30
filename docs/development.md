# 开发指南

## 后端

```bash
cd app
python -m venv .venv
source .venv/bin/activate   # Windows: .venv\Scripts\activate
pip install -r requirements.txt
python test_parser.py
python test_commission_semantics.py
```

本地运行：

```bash
set BIDMART_DATA=./data
set BIDMART_SECRET=dev-only-secret
python bootstrap_admin.py
python app.py
```

## Web

Web 由 Flask 同源提供，无需单独构建。修改 `web/` 文件后刷新页面即可。若改了 Service Worker，请在浏览器中清理站点缓存或提升 `web/sw.js` 中的 CACHE 名称。

## Android

需要 JDK 17、Android SDK 36、Gradle 8.11.x：

```bash
cd android/BidMartNative
gradle -PbidmartApiBaseUrl=https://bid.example.com assembleDebug
```

正式 release 请在本地配置自己的 signingConfig；不要提交 keystore 或密码。

## 提交前检查

- 不包含 `.env`、`secret.key`、SQLite、上传文件、日志；
- 不包含真实域名、服务器 IP、管理员手机号/密码；
- 不包含 keystore、`signing.properties`、`local.properties`；
- PDF/报价测试使用合成数据。
