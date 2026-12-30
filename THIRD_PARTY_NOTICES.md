# Third-party notices

BidMart Community Edition 的自有代码按 MIT License 发布。以下第三方组件和素材保留各自许可：

## Fonts

- **Noto Sans SC / Noto Serif SC** — Google / Adobe，SIL Open Font License 1.1。
  - `licenses/OFL-NotoSansSC.txt`
  - `licenses/OFL-NotoSerifSC.txt`
  - 字体文件位于 `app/pdf_assets/fonts/` 与 Android `res/font/`。

## Python dependencies

- Flask — BSD-3-Clause
- Gunicorn — MIT
- ReportLab — BSD
- qrcode — BSD
- Pillow (via `qrcode[pil]`) — HPND / MIT 组合许可

安装后请以对应发行包自带的 LICENSE/metadata 为准。

## Android dependencies

- AndroidX / Jetpack Compose / Material 3 — Apache License 2.0
- Kotlin / kotlinx.coroutines — Apache License 2.0

## Project visual assets

- 登录纸纹、归档纸张、火漆印章、Byang 头像与项目图标为项目作者 Byang 的原创/授权素材；如你重新分发或修改，请遵守 MIT License 并保留作者署名。
- `web/icons.js` 与 Android `ic_bm_*.xml` 为项目内联/自绘 SVG 图标；如后续引入第三方图标库，请在此处补充来源和许可证。

## Data

本仓库不包含任何真实生产数据库、客户数据、上传文件或真实 PDF/截图。请勿在 Issue 或 Pull Request 中提交真实业务数据。
