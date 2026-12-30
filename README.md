# BidMart Community Edition

GPU 服务器 / 加速卡供需信息、报价与归档工作台。  
**开源社区版 · MIT License · Developer: Byang**

> 这是独立维护的开源社区版，不是线上生产实例。仓库不包含任何生产服务器地址、管理员账号、真实客户数据、真实附件、签名密钥或生产部署脚本。

## 功能

- 供需盘：出售 / 采购、状态、型号、规格、交易地、数量、货物标签、重点推荐；
- 智能录入：中文消息解析为结构化草稿，再由人工确认；
- 报价：多客户独立报价、快照锁定、买返 / 卖返 / 卖价可返上限；
- 多份额外居间：独立列示、并入主合同、并入原单居间、同币种合并；
- 卖价可返上限：按上限分摊或全部买家返；
- 对外总金额：同币种合计、异币种并列、不折算，隐藏居间不泄露；
- H5 分享：公开脱敏页、责任水印、二维码、附件开关；
- PDF 归档：内部完整版 / 对外脱敏版，支持多页配置单；
- Android：Kotlin + Jetpack Compose 原生客户端；
- 附件、型号库、智能匹配、审计与删除管理。

## 社区版与生产版差异

| 项目 | 生产自用版 | 本仓库 Community Edition |
|---|---|---|
| 默认域名 | 不公开 | `bid.example.com` |
| 管理员账号 | 不公开 | 首次通过环境变量创建 |
| 真实数据 | 不公开 | 不包含，使用你自己的空库 |
| 更新通道 | 私有 | 默认关闭 / 由自托管服务自行提供 |
| Android applicationId | 私有 | `com.byang.bidmart.community` |
| Android 签名 | 私有 | 不包含，请用自己的签名 |
| 版本 | 私有发布版本 | `0.1.0-community` |

## 技术栈

- 后端：Python 3、Flask、SQLite、ReportLab、qrcode
- Web：原生 HTML/CSS/JavaScript、PWA Service Worker
- Android：Kotlin、Jetpack Compose、Material 3

## 目录

```text
app/                 Flask API、SQLite、解析、报价、PDF
web/                 Web 前端静态资源
android/BidMartNative/ Android 原生工程源码
docs/                架构、配置、部署、隐私说明
licenses/            Noto 字体 OFL 许可证
```

## 快速开始

### 1. 后端

要求 Python 3.10+（推荐 3.11+）。

```bash
cd app
python -m venv .venv
# Windows: .venv\Scripts\activate
source .venv/bin/activate
pip install -r requirements.txt
```

设置环境变量（可参考 `.env.example`）：

```bash
export BIDMART_ADMIN_PHONE=10000000000
export BIDMART_ADMIN_PASSWORD='replace-with-a-long-random-password'
export BIDMART_SECRET='replace-with-a-long-random-secret'
export BIDMART_BASE_URL='https://bid.example.com'
```

初始化第一个超级管理员：

```bash
python bootstrap_admin.py
```

启动：

```bash
gunicorn -w 2 -b 127.0.0.1:8000 app:app
```

默认 `BIDMART_WEB` 指向 `../web`，前端由 Flask 同源提供。  
本地没有域名时也可直接 `python app.py`（以 Flask 开发服务器运行）。

### 2. Android

需要 JDK 17、Android SDK 36 和 Gradle 8.11.x。API 地址通过 Gradle 属性传入：

```bash
cd android/BidMartNative
gradle -PbidmartApiBaseUrl=https://bid.example.com assembleDebug
```

默认 API 地址是占位地址 `https://bid.example.com`，正式运行前必须替换为你自己的 HTTPS 后端。  
社区版使用独立 applicationId `com.byang.bidmart.community`，正式发布请使用你自己的签名配置；仓库不包含任何签名密钥。

## 配置

主要环境变量：

| 变量 | 说明 |
|---|---|
| `BIDMART_DATA` | 数据目录；默认 `app/data` |
| `BIDMART_DB` | SQLite 路径；默认 `$BIDMART_DATA/bidmart.db` |
| `BIDMART_UPLOADS` | 上传文件目录；默认 `$BIDMART_DATA/uploads` |
| `BIDMART_WEB` | Web 静态目录；默认 `../web` |
| `BIDMART_BASE_URL` | 对外访问地址，用于 H5 / PDF 链接 |
| `BIDMART_SECRET` | Flask session 密钥；生产必须设置为随机长字符串 |
| `BIDMART_ADMIN_*` | 首次管理员初始化脚本使用 |

更多配置见 [docs/configuration.md](docs/configuration.md)。

## 运行测试

解析器与佣金语义测试可直接运行：

```bash
cd app
python test_parser.py
python test_commission_semantics.py
python test_schedule_cx.py
python test_supply_type.py
```

任何真实数据库、上传附件、`.env`、签名文件和生产测试报告都不应提交到仓库。

## 设计与开发

**Developer: Byang**  
项目与界面原始设计：Byang。

## 许可证

本项目自有代码采用 [MIT License](LICENSE)。

第三方字体、依赖和素材的许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 与 [licenses/](licenses/)。

## 安全与贡献

- 漏洞报告：见 [SECURITY.md](SECURITY.md)
- 贡献指南：见 [CONTRIBUTING.md](CONTRIBUTING.md)
- 隐私说明：见 [docs/privacy.md](docs/privacy.md)

本软件按“现状”提供，不附带任何明示或暗示担保。社区版不提供生产环境的可用性、合规性或数据恢复承诺。
