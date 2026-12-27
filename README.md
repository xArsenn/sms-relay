# 短信转发器 SmsRelay

Android 应用：把收到的短信按规则自动转发到**邮箱、企业微信群、钉钉群、飞书群**或任意自定义 Webhook。

> 仅支持 Android。iOS 不允许第三方 App 读取短信。

## 功能

- 监听 `SMS_RECEIVED` 广播，通过 WorkManager 后台派发，保证进程被杀后仍能排队重试
- 规则引擎：按发件人 / 正文正则匹配，一条短信可命中多条规则、转发到多个通道
- 5 种通道：SMTP 邮箱（SSL / STARTTLS）、企业微信群机器人、钉钉群机器人（支持加签）、飞书群机器人（支持签名）、自定义 Webhook
- 转发日志：记录每次成功/失败及错误原因，可一键清空
- 隐私设置：总开关、隐藏短信正文、仅 Wi-Fi 转发、设备备注、短时去重

## 快速开始

1. 用 **Android Studio Ladybug 或更新版本**打开本目录（需 **JDK 17** + Android SDK 35），首次同步会自动下载 Gradle 8.7
   - 注意：Android Studio 2026 自带 JBR 25，而本项目使用 Kotlin 1.9.24，不兼容 Java 25。请在 **Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK** 中选择或下载 **JDK 17**，再同步工程
2. 手机开启「开发者选项 → USB 调试」，连接后点击 Run 安装到手机
3. 打开 App，授予「接收短信」权限；在「设置」页申请忽略电池优化，并在系统设置中允许后台运行/自启动
4. 到「通道」页添加至少一个目标，点「发送测试」验证
5. 到「规则」页确认「转发全部短信」规则已勾选目标通道（或新建按验证码/发件人过滤的规则）

## 各通道配置方法

### 企业微信群机器人
群设置 → 群机器人 → 添加机器人 → 复制 Webhook 地址（`https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=...`）。填入「Webhook URL」即可，无需密钥。

### 钉钉群机器人
群设置 → 智能群助手 → 添加机器人 → 自定义 → 安全设置：
- 选「自定义关键词」时，本应用转发的消息以「【短信转发」开头，可填关键词 `短信转发`
- 选「加签」时，把生成的 `SEC...` 密钥填到「加签密钥」

### 飞书群机器人
群设置 → 群机器人 → 添加机器人 → 自定义机器人 → 复制 Webhook（`https://open.feishu.cn/open-apis/bot/v2/hook/...`）。若开启了「签名校验」，把密钥填入「签名密钥」。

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
├── SmsRelayApp.kt              # Application
├── MainActivity.kt             # Compose 主界面与权限申请
├── receiver/SmsReceiver.kt     # 短信广播接收，入队 WorkManager
├── worker/ForwardWorker.kt     # 后台执行派发
├── forwarder/
│   ├── ForwardDispatcher.kt    # 规则匹配 + 目标分发 + 写日志
│   ├── MessageForwarders.kt    # 企业微信 / 钉钉 / 飞书 / 自定义 Webhook
│   └── SmtpForwarder.kt        # 原生 SMTP 客户端（SSL / STARTTLS / AUTH LOGIN）
├── data/                       # Room 实体、DAO、数据库、SharedPreferences
└── ui/                         # 规则 / 通道 / 日志 / 设置 四个页面
```

技术栈：Kotlin 1.9 + Jetpack Compose (Material 3) + Room 2.6 + WorkManager 2.9 + OkHttp 4.12，`compileSdk 35` / `minSdk 26`，无后端、无第三方中转。

## 注意事项

- **Google Play 政策**：Play 对 `RECEIVE_SMS` 权限限制严格，面向公众上架可能被拒；个人自用或企业内部分发（sideload / 内部应用市场）不受影响。
- **国产 Rom 保活**：MIUI / ColorOS / HarmonyOS 等可能拦截后台广播，务必关闭电池优化并允许自启动。双卡手机建议在系统里把本 App 设为两张卡的默认短信应用以外的监听者；部分机型在成为默认短信 App 时广播行为不同，需实测。
- **验证码短信**：转发验证码到群里存在账号安全风险，建议用「正文正则」只转发你真正需要的短信，或开启「隐藏短信正文」。
- **明文存储**：SMTP 密码和机器人密钥以明文保存在本机 SharedPreferences（已排除在备份外）。如需更强保护，后续可接入 Android Keystore / EncryptedSharedPreferences。

## 云端自动编译

仓库已配置 `.github/workflows/build-apk.yml`：每次推送到 `main` 或手动触发 Actions 时，会在 Ubuntu 云端用 JDK 17 编译 Debug APK，并在该次运行页面底部 **Artifacts → sms-relay-debug** 提供下载（保留 30 天）。不装 Android Studio 也能拿到安装包。

## 后续可扩展

- 短信模板自定义与变量替换（发件人、时间、设备名）
- 失败重发队列与通知提醒
- 加密存储密钥（Keystore）
- 支持 MMS / 中文长短信合并优化
- 按时间段免打扰
