# Contributing

感谢你改进 BidMart Community Edition。

## 开发流程

1. Fork 仓库并创建功能分支；
2. 修改后运行 `app/` 下的解析与佣金语义测试；
3. 如修改 PDF，补充生成测试并检查页数、金额与页脚声明；
4. 如修改 Android，至少运行 `gradle -PbidmartApiBaseUrl=https://bid.example.com assembleDebug`；
5. 提交 Pull Request，说明动机、行为变化和测试结果。

## 禁止提交

- 真实服务器 IP、域名、密码、Token、API Key；
- 真实管理员 / 客户账号与手机号；
- 真实数据库、合同、附件、客户截图；
- Android 签名 keystore / `signing.properties`；
- 生产备份、部署脚本和内部测试证据。

提交代码即表示你同意以 MIT License 授权你的贡献，并确认相关素材有权再分发。
