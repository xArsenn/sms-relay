# 短信转发器 SmsRelay

Android 应用：把收到的短信按规则自动转发到**邮箱、企业微信、钉钉、飞书、ntfy、Telegram、Server 酱、PushPlus** 或任意自定义 Webhook。

> 仅支持 Android。iOS 不允许第三方 App 读取短信。

## 功能

**可靠转发**
- 监听 `SMS_RECEIVED` 广播，经 WorkManager 后台派发，进程被杀后仍能排队重试
- 失败通知提醒 + 日志页一键重发
- 滑动窗口去重（防同机型重复投递）、每小时转发上限、免打扰时段

**规则引擎**
- 正则 / 包含两种匹配模式，支持发件人与正文条件
- 优先级排序、命中即停、全局发件人白名单
- 一条短信可命中多条规则并分发到多个通道

**9 种通道**
- 邮箱 SMTP（SSL / STARTTLS / AUTH LOGIN）
- 企业微信群机器人、钉钉群机器人（加签）、飞书群机器人（签名校验）
- ntfy、Telegram Bot、Server 酱、PushPlus
- 自定义 Webhook（自定义请求头 + 自定义 JSON 请求体模板）

**隐私与可迁移**
- Android Keystore（AES-256-GCM）加密保存所有密码与机器人密钥，兼容旧版明文配置自动迁移
- 总开关、隐藏正文、仅 Wi-Fi 转发、双卡标识、设备备注
- 配置 JSON 导入 / 导出（导出自动脱敏，导入保留同名通道原密钥）

**消息模板**
- 全局模板与通道独立模板，支持变量 `{sender}` `{body}` `{time}` `{device}` `{sim}`
- 自定义 Webhook 请求体支持 `{content}` `{sender}` `{body}` `{timestamp}` `{device}` `{sim}`

## 快速开始

1. 用 **Android Studio Ladybug 或更新版本**打开本目录（需 **JDK 17** + Android SDK 35），首次同步会自动下载 Gradle 8.7
   - 注意：Android Studio 2026 自带 JBR 25，而本项目使用 Kotlin 1.9.24，不兼容 Java 25。请在 **Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK** 中选择或下载 **JDK 17**，再同步工程
2. 手机开启「开发者选项 → USB 调试」，连接后点击 Run 安装到手机；也可直接下载 GitHub Actions / Releases 提供的 APK
3. 打开 App，授予「接收短信」与「通知」权限；在「设置」页申请忽略电池优化，并在系统设置中允许后台运行/自启动
4. 到「通道」页添加至少一个目标，点「发送测试」验证
5. 到「规则」页确认「转发全部短信」规则已勾选目标通道（或新建过滤规则）

## 各通道配置方法

### 企业微信群机器人
群设置 → 群机器人 → 添加机器人 → 复制 Webhook 地址（`https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=...`）。填入「Webhook URL」即可，无需密钥。

### 钉钉群机器人
群设置 → 智能群助手 → 添加机器人 → 自定义 → 安全设置：
- 选「自定义关键词」时，默认消息以「【短信转发」开头，可填关键词 `短信转发`
- 选「加签」时，把生成的 `SEC...` 密钥填到「加签密钥」

### 飞书群机器人
群设置 → 群机器人 → 添加机器人 → 自定义机器人 → 复制 Webhook（`https://open.feishu.cn/open-apis/bot/v2/hook/...`）。若开启了「签名校验」，把密钥填入「签名密钥」。

### ntfy
自托管或公共实例（`https://ntfy.sh`），填服务地址与 topic 即可；若实例开启认证，填访问令牌。

### Telegram Bot
找 [@BotFather](https://t.me/BotFather) 创建 Bot 拿 Token，把 Bot 拉进目标群或发给自己的 Chat ID（可通过 `getUpdates` 获取）。

### Server 酱 / PushPlus
- Server 酱：在 [sct.ftqq.com](https://sct.ftqq.com/) 获取 SendKey，消息通过微信服务号推送
- PushPlus：在 [pushplus.plus](https://www.pushplus.plus/) 获取 Token，可填群组编码实现多人推送

### 邮箱 SMTP（常用示例）

| 邮箱 | SMTP 服务器 | 端口 / 加密 | 密码 |
|---|---|---|---|
| QQ 邮箱 | smtp.qq.com | 465 / SSL | 邮箱「授权码」，非登录密码 |
| 163 邮箱 | smtp.163.com | 465 / SSL | 邮箱「授权码」 |
| Gmail | smtp.gmail.com | 465 / SSL 或 587 / STARTTLS | 应用专用密码 |
| Outlook | smtp.office365.com | 587 / STARTTLS | 账户密码 / 应用密码 |

发件人留空时默认与账号一致；收件人可填多个，用逗号分隔。

## 技术结构

```
app/src/main/java/com/example/smsrelay/
├── SmsRelayApp.kt / MainActivity.kt
├── receiver/SmsReceiver.kt      # 短信广播接收，识别双卡并入队
├── worker/ForwardWorker.kt      # 后台执行派发
├── forwarder/
│   ├── ForwardDispatcher.kt     # 规则匹配 + 限流去重 + 分发 + 日志
│   ├── MessageForwarders.kt     # 8 种 HTTP 通道 + 模板渲染
│   ├── SmtpForwarder.kt         # 原生 SMTP 客户端
│   └── NotificationHelper.kt    # 失败通知渠道
├── data/
│   ├── Entities.kt / Daos.kt / SmsRelayDatabase.kt  # Room v2（含 v1→v2 迁移）
│   ├── Preferences.kt           # 设置、去重窗口、限流、免打扰、白名单
│   ├── SecretBox.kt / TargetStore.kt                # Keystore 加密存取
│   └── ConfigBackup.kt          # 配置导入导出（脱敏）
└── ui/                          # 规则 / 通道 / 日志 / 设置 四个页面
```

技术栈：Kotlin 1.9 + Jetpack Compose (Material 3) + Room 2.6 + WorkManager 2.9 + OkHttp 4.12，`compileSdk 35` / `minSdk 26`，无后端、无第三方中转。

## 注意事项

- **Google Play 政策**：Play 对 `RECEIVE_SMS` 权限限制严格，面向公众上架可能被拒；个人自用或企业内部分发（sideload / 内部应用市场）不受影响。
- **国产 Rom 保活**：MIUI / ColorOS / HarmonyOS 等可能拦截后台广播，务必关闭电池优化并允许自启动。双卡手机建议实测广播行为。
- **验证码短信**：转发验证码到群里存在账号安全风险，建议用「正文正则」或「发件人白名单」只转发需要的短信，或开启「隐藏短信正文」。
- **免打扰说明**：免打扰时段内 WorkManager 会延迟重试，时段结束后自动补发，且不消耗去重与限流配额；实际恢复时间取决于系统调度。

## 云端自动编译与发版

- `.github/workflows/build-apk.yml`：推送到 `main`、提 PR 或手动触发时，在 Ubuntu 云端编译 Debug APK，产物 `sms-relay-debug` 保留 30 天
- `.github/workflows/release.yml`：推送 `v*` 标签（如 `git tag v1.0.0 && git push origin v1.0.0`）时自动创建 GitHub Release 并附上 APK
