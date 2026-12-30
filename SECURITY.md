# Security Policy

## Reporting a vulnerability

请不要在公开 Issue 中提交密码、Token、服务器地址、客户数据或可被直接利用的漏洞细节。

请通过 GitHub 仓库的 Security Advisories 私下联系维护者 Byang；如果仓库尚未启用 Advisories，请先通过 Issue 说明“需要私下安全联系渠道”，不要在 Issue 中公开敏感内容。

报告时建议提供：

- 受影响的版本或提交；
- 复现步骤与影响范围（不含真实业务数据）；
- 已采取的临时缓解措施。

## 自托管安全基线

- 首次部署立即替换示例管理密码，使用独立的高强度密码；
- 设置随机 `BIDMART_SECRET`；
- 仅在本机监听 Gunicorn，外网由 HTTPS 反向代理提供；
- 不要提交 `.env`、数据库、上传目录、私钥和签名文件；
- 定期备份 SQLite 与上传目录，并测试恢复；
- 公开 H5/PDF 前确认附件下载开关与居间隐藏规则。
