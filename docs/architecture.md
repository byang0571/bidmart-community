# 架构说明

## 后端

- `app/app.py`：Flask API、登录与权限、供需单、报价快照、公开 H5 API、PDF 与附件接口；
- `app/db.py`：SQLite schema、迁移辅助与数据访问；
- `app/parser.py`：中文聊天消息解析、金额与交易条件提取；
- `app/pdfgen.py`：内部 / 对外 PDF 生成；
- `app/matching.py`：采购与出售候选匹配；
- `app/preview_utils.py`：附件预览（可选）；
- `app/config_ocr.py`：配置单图片 OCR 辅助（可选，依赖系统 Tesseract）。

## 报价快照

每份客户报价创建时保存：

- 当前 listing 的公开快照；
- `pricing` 对外展示结构：主合同金额、明细行、总金额、返点/上限；
- `snapshot.internal` 内部信息：原始主合同、原单居间、额外居间及 `merge_target`、`cap_over_mode` 等。

之后修改供需单不会改变旧报价，只影响新生成报价。

## 对外口径

- 对外总金额按币种分别合计，不折算；
- 合并入主合同的金额不重复显示；
- 对外不展示额外居间的逐份编号；多份对外可见居间合并为中性记录；
- 隐藏居间金额时只合计当前可见金额，避免泄露隐藏项。

## Web

`web/` 为无构建依赖的原生 SPA：

- `app.js` 管理工作台、详情、报价、录入与设置；
- `share.js` 渲染公开 H5；
- `app.css` 响应式界面；
- `sw.js` 为 PWA 缓存；
- 路由与登录态由前端与 Flask 同源 API 协同。

## Android

`android/BidMartNative` 为 Kotlin + Jetpack Compose 原生客户端：

- API 基地址由 Gradle 属性 `bidmartApiBaseUrl` 写入 `BuildConfig.API_BASE_URL`；
- 默认 applicationId 为 `com.byang.bidmart.community`；
- 不含生产签名配置，正式发布请使用自己的签名；
- 社区版代码不内置生产更新包或生产服务器地址。
