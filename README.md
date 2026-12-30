<p align="center">
  <img src="docs/assets/readme/demo.gif" alt="BidMart Community Edition 12 秒界面演示：供需盘、客户报价、公开 H5 与归档 PDF" width="100%">
</p>

# BidMart Community Edition

**GPU 服务器与算力卡的供需、报价与归档工作台。**  
把聊天里的原始信息变成结构化供需单，让每一份客户报价都有自己的快照，让内部报价、公开 H5 与 PDF 说同一种口径。

`MIT License` · `Developer: Byang` · `v0.1.0-community`

> 本文档中的界面截图来自 Community Edition 隔离演示环境，使用合成演示数据；不包含生产服务器、管理员账号、真实客户或真实业务记录。

---

## 为什么做 BidMart

GPU 设备和算力卡的交易信息通常散落在聊天记录里：一条消息里同时有型号、数量、币种、主合同金额、原单居间、额外居间、返点上限、交易地和流程条件。到了报价环节，同一个供需单又会面对不同客户、不同价格、不同居间安排。

BidMart 把这些环节放进同一条链路：

- 从一条中文消息生成可编辑的供需单草稿；
- 供需盘统一管理出售与采购；
- 每个客户生成独立报价，按快照锁定价格；
- 多币种金额按币种合计，不做擅自折算；
- 卖价可返超过上限时可以按上限分摊，也可以全部买家返；
- 对外 H5 与 PDF 使用同一份脱敏快照，内部合并明细不暴露给买家；
- Web 与 Android 共用同一个自托管 API。

这不是一个只做展示的页面模板，而是一套围绕供需单、报价快照和对外交付规则构建的轻量业务系统。

## 核心能力

- **智能录入**：从中文原文识别标题、型号、规格、数量、币种、主合同、居间、返点、交易地、流程与强制条件，生成可核对、可编辑的草稿。
- **供需盘**：出售 / 采购统一视图，支持型号、币种、居间方式、状态、交易地和匹配筛选。
- **客户报价**：一个客户一份报价，支持报价对象备注、有效期、附件下载权限、独立链接和二维码。
- **多份额外居间**：每份额外居间可以独立列示、并入主合同或并入原单居间；只有同币种可以合并，不做折算。
- **卖价可返上限**：按每套汇总所有额外居间，系统只应用一次上限；超过上限时由报价生成人选择“按上限分摊”或“全部买家返”。
- **对外总金额**：同币种相加，异币种并列；不计算汇率，不生成虚假的单一币种总价。隐藏居间时只合计当前可见金额。
- **对外展示分层**：对外只显示正常主合同金额与中性居间行；合并成主合同的金额不出现“已含额外居间”提示，多份额外居间不显示份数编号；详细拆分保留在内部。
- **H5 分享**：公开脱敏页、责任水印、二维码、附件预览开关。
- **PDF 归档**：内部完整版与对外脱敏版；支持多页报价构成、配置单、页码、页脚免责声明。
- **Android 客户端**：Kotlin + Jetpack Compose 原生实现，不内嵌 WebView；API 地址可配置，不绑定任何生产服务器。
- **配套管理**：GPU 型号库、智能匹配、附件文件库、账号与角色、分享追溯、删除后恢复与管理员彻底清除。

## 实际界面

<table>
<tr>
<td width="50%"><img src="docs/assets/readme/web-listings.png" alt="供需盘实际界面"><br><sub>供需盘 · 出售与采购统一视图</sub></td>
<td width="50%"><img src="docs/assets/readme/web-quote-modal.png" alt="客户报价弹窗实际界面"><br><sub>内部报价 · 多份额外居间与实时金额预览</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/assets/readme/h5-quote.png" alt="公开 H5 分享页实际界面"><br><sub>公开 H5 · 对外总金额与金额构成</sub></td>
<td width="50%"><img src="docs/assets/readme/pdf-pricing.png" alt="对外 PDF 金额页实际渲染"><br><sub>PDF 归档 · 报价快照与金额构成</sub></td>
</tr>
</table>

## 核心业务规则

| 主题 | 规则 |
|---|---|
| 报价快照 | 每个客户报价保存独立价格快照和 token，之后修改供需单不会改变旧报价 |
| 资产口径 | 主合同、原单居间、额外居间与返点逐项保存，报价时按规则生成对外金额结构 |
| 对外总金额 | 按币种分别合计主合同与当前可见明细；同币种相加，异币种并列，不折算 |
| 卖价可返上限 | 按每套合计所有额外居间后只应用一次；上限内按每份去向处理，超出部分买家返 |
| 超限处理 | 生成人可选择按上限分摊或全部买家返；全部买家返时，所有额外居间不得再并入主合同或原单居间 |
| 份额合并 | 每份额外居间可选独立列示、并入主合同或并入原单居间，三者互斥；仅同币种允许合并 |
| 对外脱敏 | 对外只展示正常主合同金额与中性居间行；不显示合并入主合同的额外居间、不显示多份编号、不重复计算 |
| 历史兼容 | 旧报价快照与旧单行 payload 保持可读，不因新规则改写已经锁定的报价 |

### 一把尺子：内部与对外分层

内部报价关心“这笔钱从哪里来、归到哪里去”；对外报价关心“客户最终看到的总金额和可见金额构成”。BidMart 在服务端生成并保存两层信息，H5 和 PDF 对外展示时不再自行重算，避免不同出口口径不一致。

## 技术架构

```mermaid
flowchart LR
    WEB["Web / PWA<br/>原生 HTML · CSS · JavaScript"] --> API["Flask REST API"]
    H5["公开 H5<br/>脱敏分享页"] --> API
    AND["Android<br/>Kotlin · Jetpack Compose"] --> API

    API --> DB[("SQLite<br/>业务数据与报价快照")]
    API --> PARSE["parser<br/>消息解析与金额识别"]
    API --> MATCH["matching<br/>供需匹配"]
    API --> PDF["ReportLab<br/>PDF 生成"]
    API --> OCR["可选 OCR<br/>配置单识别"]
```

### 技术路线

- **后端**：Python 3、Flask、SQLite。单体应用、单进程即可起步，适合小团队私有部署；报价计算、权限和快照都在服务端完成。
- **Web**：原生 HTML / CSS / JavaScript，无构建步骤，由 Flask 同源提供。PWA 使用 Service Worker 缓存基础资源。
- **H5**：独立分享页，使用报价快照中的公开价格结构，不直接依赖内部工作台状态。
- **PDF**：ReportLab 服务端排版，内部完整版与对外脱敏版共用同一份数据源。
- **Android**：Kotlin + Jetpack Compose + Material 3；API 基地址通过 Gradle 属性 `bidmartApiBaseUrl` 写入 `BuildConfig`。
- **部署边界**：社区版不包含生产域名、生产更新服务器、签名密钥、备份脚本或服务器配置；适合自托管、二次开发和私有部署。

### 当前实现与后续方向

**当前已实现**

- 供需盘、智能录入、客户报价与多客户快照；
- 多份额外居间、同币种合并、卖价可返上限与全部买家返；
- 对外总金额与内部/对外展示分层；
- 公开 H5、二维码、脱敏 PDF 与附件权限；
- Android 原生客户端；
- 账号角色、报价权限、分享追溯、删除管理与恢复。
- Docker Compose 部署、持久化卷、健康检查与管理员初始化。

**近期计划**

- 更完整的自动化测试与 GitHub Actions；
- 合成演示数据脚本；
- API 文档与 OpenAPI 描述；
- 更完善的备份、恢复与升级指南。

**可选方向**

- PostgreSQL 存储适配；
- 可选对象存储附件后端；
- 多语言界面；
- 插件化外部渠道与通知；
- 更细粒度的审计与权限策略。

> 路线图是计划项，不应当作当前功能使用；实际能力以代码与测试为准。

## 快速开始

### 1. Docker Compose（推荐）

需要 Docker Engine 24+ 与 Compose v2。

```bash
cp .env.example .env
# 编辑 .env：设置 BIDMART_SECRET、BIDMART_BASE_URL、
# BIDMART_ADMIN_PHONE、BIDMART_ADMIN_PASSWORD
docker compose up -d --build
docker compose run --rm bidmart python bootstrap_admin.py
```

默认只在本机 `127.0.0.1:8000` 暴露服务；正式环境由 Nginx/Caddy 提供 HTTPS。  
数据、附件和应用密钥保存在命名卷 `bidmart-data` 的 `/data`；升级、反向代理、备份与 OCR 可选依赖说明见 [docs/deployment.md](docs/deployment.md)。

### 2. 后端

要求 Python 3.10+（推荐 3.11+）。

```bash
cd app
python -m venv .venv
# Windows: .venv\Scripts\activate
source .venv/bin/activate
pip install -r requirements.txt
```

复制 `.env.example` 为 `.env`，或者直接导出环境变量：

```bash
export BIDMART_ADMIN_PHONE=10000000000
export BIDMART_ADMIN_PASSWORD='replace-with-a-long-random-password'
export BIDMART_SECRET='replace-with-a-long-random-secret'
export BIDMART_BASE_URL='https://bid.example.com'
```

初始化第一个管理员：

```bash
python bootstrap_admin.py
```

启动：

```bash
gunicorn -w 2 -b 127.0.0.1:8000 app:app
```

Web 静态文件默认位于 `../web`，由 Flask 同源提供。本地开发也可运行 `python app.py`，访问 `http://127.0.0.1:8000`。

### 3. Android

要求 JDK 17、Android SDK 36、Gradle 8.11.x。

```bash
cd android/BidMartNative
gradle -PbidmartApiBaseUrl=https://bid.example.com assembleDebug
```

默认 API 地址是占位地址 `https://bid.example.com`；正式运行前必须换成你自己的 HTTPS 后端。  
社区版 applicationId 为 `com.byang.bidmart.community`，与生产自用版隔离。仓库不包含签名密钥；发布正式包请使用自己的签名配置。

## 配置

| 环境变量 | 默认值 | 说明 |
|---|---|---|
| `BIDMART_DATA` | `app/data` | 数据目录，存放 SQLite、密钥和上传目录 |
| `BIDMART_DB` | `$BIDMART_DATA/bidmart.db` | SQLite 文件路径 |
| `BIDMART_UPLOADS` | `$BIDMART_DATA/uploads` | 附件目录 |
| `BIDMART_WEB` | `../web` | Web 静态资源目录 |
| `BIDMART_BASE_URL` | 空 | 对外 H5 / PDF 使用的站点地址 |
| `BIDMART_SECRET` | 本地生成 | Flask Session 密钥，生产必须设置随机长字符串 |
| `BIDMART_ADMIN_PHONE` | 无 | 首次管理员初始化使用的账号 |
| `BIDMART_ADMIN_PASSWORD` | 无 | 首次管理员密码，至少 8 位 |
| `BIDMART_ADMIN_NAME` | `Byang` | 首次管理员显示名 |
| `bidmartApiBaseUrl` | `https://bid.example.com` | Android 构建时的 API 地址 |
| `BIDMART_BIND` | `127.0.0.1` | Compose 宿主监听地址 |
| `BIDMART_PORT` | `8000` | Compose 宿主端口 |

更多说明见 [docs/configuration.md](docs/configuration.md) 和 [docs/deployment.md](docs/deployment.md)。

## 项目结构

```text
app/                           Flask API、SQLite、解析、报价、PDF 与测试
  bootstrap_admin.py           首次超级管理员初始化
  pdf_assets/                  归档纸张、印章与 Noto 字体
web/                           原生 Web / PWA 静态资源
android/BidMartNative/         Android Kotlin + Compose 源码
docs/                          架构、配置、部署、开发与隐私说明
docs/assets/readme/            README 使用的社区版实际截图
licenses/                      Noto OFL 字体许可证
```

## Community Edition 与生产自用版

| 项目 | 生产自用版 | Community Edition |
|---|---|---|
| 默认域名 | 私有 | `https://bid.example.com` |
| 管理员 | 私有 | 首次用环境变量创建 |
| 数据 | 私有 | 不包含，用户自己的空库或数据 |
| Android applicationId | 私有 | `com.byang.bidmart.community` |
| 签名 | 私有 | 不包含，使用自己的签名 |
| 更新服务器 / APK | 私有 | 不包含，不自动连接生产服务 |
| 版本 | 私有发布版本 | `0.1.0-community` |

## 安全与隐私

- 仓库不包含真实生产数据库、管理员账号、客户数据、真实附件、真实报价或生产截图；
- 首次部署必须立即替换示例密码，并设置随机 `BIDMART_SECRET`；
- Gunicorn 默认只监听本机，外网通过 HTTPS 反向代理暴露；
- 不要把 `.env`、数据库、上传文件、日志、keystore 或签名配置提交到仓库；
- 定期备份 SQLite 与上传目录，并测试恢复；
- 公开分享前检查附件下载开关、居间隐藏设置和对外金额口径。

详见 [SECURITY.md](SECURITY.md) 与 [docs/privacy.md](docs/privacy.md)。

## 测试与贡献

解析器与佣金语义测试：

```bash
cd app
python test_parser.py
python test_commission_semantics.py
python test_schedule_cx.py
python test_supply_type.py
```

提交 PR 前请先阅读 [CONTRIBUTING.md](CONTRIBUTING.md)，不要在 Issue 或 PR 中加入真实数据、生产地址或密钥。

## 许可证与署名

- 项目自有代码：[MIT License](LICENSE)
- 第三方字体、依赖与素材：[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)
- 字体许可证：[licenses/OFL-NotoSansSC.txt](licenses/OFL-NotoSansSC.txt)、[licenses/OFL-NotoSerifSC.txt](licenses/OFL-NotoSerifSC.txt)

**Developer & Designer: Byang**

项目：<https://github.com/byang0571/bidmart-community>

本软件按“现状”提供，不附带任何明示或暗示担保。Community Edition 不代表任何生产服务的可用性、合规性或数据恢复承诺。
