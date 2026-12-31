# 📱 短信转发器 SmsRelay

[![Latest Release](https://img.shields.io/github/v/release/xArsenn/sms-relay?sort=semver&label=%E6%9C%80%E6%96%B0%E7%89%88&color=blue)](https://github.com/xArsenn/sms-relay/releases/latest)
[![CI](https://img.shields.io/github/actions/workflow/status/xArsenn/sms-relay/build-apk.yml?branch=main&label=CI)](https://github.com/xArsenn/sms-relay/actions/workflows/build-apk.yml)
[![Release Build](https://img.shields.io/github/actions/workflow/status/xArsenn/sms-relay/release.yml?label=Release%20Build&color=teal)](https://github.com/xArsenn/sms-relay/actions/workflows/release.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-3ddc84)
![Language](https://img.shields.io/badge/Kotlin-2.5-7f52ff)

[English](README.en.md) · [隐私政策](PRIVACY.md) · [贡献指南](CONTRIBUTING.md) · [安全策略](SECURITY.md) · [更新日志](CHANGELOG.md)

> 🔽 **直接下载**：[Releases 最新版 APK](https://github.com/xArsenn/sms-relay/releases/latest) · 📖 **新用户看这里**：[快速开始](#-快速开始) · [MIUI 权限注意事项](#️-注意事项)

Android 应用：把收到的短信按规则自动转发到**邮箱、企业微信群机器人/应用消息、钉钉、飞书、ntfy、Telegram、Bark、Server 酱、PushPlus、PushDeer** 或任意自定义 Webhook；同时支持**未接来电、低电量、开机**等设备事件转发。

> 仅支持 Android。iOS 不允许第三方 App 读取短信。

## ✨ 功能

**🔁 可靠转发**
- 首次启动四步向导（权限 → 建通道 → 发测试 → 绑定规则），装完即可用
- 收到短信立即写入 Room 待发队列，再由 WorkManager 后台派发；进程被杀、断网、免打扰都不丢短信
- 免打扰时段结束后由系统闹钟（AlarmManager）定点补发，开机 / 时区变化自动恢复调度
- 临时失败（5xx / 超时 / 断网）自动退避重发，重试次数可配置（0~10 次，默认 3 次），且只重试失败通道；永久失败（4xx / 鉴权错）直接记日志与通知
- 同发件人合并窗口：窗口内同一号码的多条短信合并为一条转发，避免群机器人刷屏（0~600 秒，默认关闭）
- 失败通知带「重发」快捷按钮，不必打开 App；日志页也可一键重发或手动补发待发队列
- 滑动窗口去重、每小时转发上限
- 日志成功 / 失败筛选、关键词搜索、成功/失败统计、CSV 导出，自动过期清理（可配置天数，上限 500 条）
- 未接来电转发（通话记录权限 + 去重）、低电量预警（阈值与冷却时间）、开机恢复通知
- 界面语言切换（跟随系统 / 中文 / English）与主题切换（跟随系统 / 浅色 / 深色）

**🧩 规则引擎**
- 正则 / 包含两种匹配模式，支持发件人与正文条件及 AND / OR 组合
- 排除关键字 / 正则（如「退订」「广告」）、单规则生效时段（支持跨午夜）与星期、规则分组
- 一键套用常用模板（验证码 / 银行 / 物流）
- 优先级排序、命中即停、全局发件人白名单与黑名单、双卡（卡 1 / 卡 2）条件
- 规则试跑器：输入模拟发件人和正文，不发送即预览命中规则与目标通道
- 一条短信可命中多条规则并分发到多个通道

**📡 12 种通道**
- 邮箱 SMTP（SSL / STARTTLS，AUTH PLAIN / LOGIN 自动协商，自定义主题模板）
- 企业微信群机器人、企业微信应用消息（Token 缓存与自动刷新）、钉钉群机器人（加签）、飞书群机器人（签名校验）
- ntfy、Telegram Bot、Bark（iOS 推送，音效/图标/分组/归档）、Server 酱、PushPlus、PushDeer
- 自定义 Webhook（GET / POST、自定义请求头 + 自定义 JSON 请求体模板）

**🔒 隐私与可迁移**
- Android Keystore（AES-256-GCM）加密保存所有密码与机器人密钥，兼容旧版明文配置自动迁移；密钥失效时降级提示而不闪退
- 验证码自动打码（可选，把 4~8 位验证码替换为 `*`）+ 自定义脱敏正则（如身份证号、手机号）
- 运行状态自检：一键检查短信权限、通知权限、电池优化、精确闹钟、通道绑定与待发队列
- 总开关、隐藏正文、仅 Wi-Fi 转发、「允许内网明文 HTTP」开关、双卡标识、设备备注、日志不保存正文开关、生物识别 / 锁屏密码应用锁
- 配置 JSON 导入 / 导出：按关键字脱敏密码、机器人密钥、自定义认证请求头、**Webhook URL 中的密钥参数 / 路径片段**；导入同名通道时保留本机原密钥
- 应用内更新先校验 Release 附件的 SHA-256 与 APK 签名证书，再交给系统安装器
- 待发队列是唯一可信源：入队即安排精确闹钟兜底，不同用途的调度互不覆盖，各类拦截原因都会写入日志

**📝 消息模板**
- 默认模板**短信正文在前**，元信息在后：`{body}` + 分隔线 + 发件人 / 时间 / 设备 / SIM；升级时自动迁移未自定义的旧默认模板，设置页可一键恢复默认
- 全局模板与通道独立模板，支持变量 `{sender}` `{body}` `{time}` `{device}` `{sim}` `{code}`（自动提取验证码，识别不到时为空串）
- 自定义 Webhook 请求体支持 `{content}` `{sender}` `{body}` `{timestamp}` `{device}` `{sim}` `{code}`

## 🚀 快速开始

1. 包名已改为 `com.github.xarsenn.smsrelay`；**若已安装 1.x 版本，需先卸载旧版再安装新版**（Android 不允许跨包名覆盖升级）
2. 用支持 AGP 9.5 的 **Android Studio** 打开本目录（需 **JDK 17** + Android SDK Platform 37.1 + build-tools 36.0.0），首次同步会自动下载 Gradle 9.9.4
   - 注意：请在 **Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK** 中选择 **JDK 17**（AGP 9.5 的默认 JDK），再同步工程
3. 手机开启「开发者选项 → USB 调试」，连接后点击 Run 安装到手机；也可直接下载 GitHub Actions / Releases 提供的 APK
4. 打开 App 会进入四步向导；也可在设置页使用「运行状态自检」逐项检查。授予「接收短信」与「通知」权限；在「设置」页申请忽略电池优化，并在系统设置中允许后台运行/自启动；Android 12+ 如提示"闹钟权限"，请允许以保证免打扰后准时补发
5. 到「通道」页添加至少一个目标，点「发送测试」验证
6. 到「规则」页确认「转发全部短信」规则已勾选目标通道（或新建过滤规则）

## 📡 各通道配置方法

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

### Bark（iPhone 接收推送）
在 iPhone 安装 Bark App，复制其 Device Key；默认服务地址 `https://api.day.app`（可填自托管地址），即可把 Android 短信推送到 iPhone。

### 企业微信应用消息
在企业微信管理后台创建自建应用，填写 CorpID、应用 Secret、AgentID 与接收成员（默认 `@all`）。应用自动调用 `gettoken` 并缓存 access_token，过期或失效时自动刷新。

### PushDeer
在 [PushDeer](https://github.com/easychen/pushdeer) 获取 PushKey，默认服务地址 `https://api2.pushdeer.com`（可自托管）。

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

## 🏗️ 技术结构

```
app/src/main/java/com/github/xarsenn/smsrelay/
├── SmsRelayApp.kt / MainActivity.kt / SetupWizardActivity.kt  # 入口与首次向导
├── receiver/
│   ├── SmsReceiver.kt          # 短信广播接收，识别双卡并统一入队
│   ├── BatteryAlertReceiver.kt # 低电量广播
│   ├── PendingAlarmReceiver.kt # 闹钟触发补发
│   ├── BootReceiver.kt         # 开机/时区变化恢复调度与事件补查
│   └── ResendActionReceiver.kt # 通知栏「重发」按钮
├── worker/
│   ├── EventEnqueuer.kt        # 短信/未接来电/低电量/开机统一入队
│   ├── MissedCallWatcher.kt    # 通话记录监听与去重
│   ├── DeviceEventMonitor.kt   # 低电量与开机事件
│   ├── ForwardWorker.kt        # WorkManager 触发队列消费
│   ├── PendingQueueDrainer.kt  # 待发队列消费、网络与免打扰判断、日志清理
│   └── PendingScheduler.kt     # AlarmManager 精确/兼容闹钟调度
├── forwarder/
│   ├── ForwardDispatcher.kt    # 规则匹配 + 去重限流 + 分发 + 临时失败判定 + 日志
│   ├── MessageForwarders.kt    # 11 种 HTTP 通道 + 模板渲染 + 响应容错
│   ├── SmtpForwarder.kt        # 原生 SMTP 客户端（PLAIN/LOGIN）
│   ├── VerificationCodeMasker.kt # 验证码与自定义正则打码
│   └── NotificationHelper.kt   # 失败通知渠道
├── data/
│   ├── Entities.kt / Daos.kt / SmsRelayDatabase.kt / SmsRelayMigrations.kt  # Room v5（v1→v2→v3→v4→v5 迁移 SQL 单一来源）
│   ├── Preferences.kt / QuietHours.kt / RuleSchedule.kt # 设置、去重、限流、免打扰、规则时段
│   ├── SecretBox.kt / TargetStore.kt                # Keystore 加密存取
│   ├── ConfigBackup.kt         # 配置导入导出（深度脱敏）
│   └── StatusDiagnostics.kt    # 运行状态一键自检
└── ui/                          # 规则 / 通道 / 日志 / 设置 四个页面 + 双语/主题
app/src/test/java/               # JUnit 单元测试（脱敏、验证码、免打扰、规则、模板、Room 迁移）
```

技术栈：Kotlin 2.5（AGP 9.5 内置）+ Jetpack Compose (Material 3) + Room 2.8 + WorkManager 2.12 + OkHttp 4.12，`compileSdk 37.1` / `minSdk 26`，无后端、无第三方中转。

## 🧪 测试与构建

```bash
./gradlew testDebugUnitTest assembleDebug
```

CI 在每次 push / PR 时都会运行单元测试并编译 Debug APK。

## ⚠️ 注意事项

- **Google Play 政策**：Play 对 `RECEIVE_SMS` 权限限制严格，面向公众上架可能被拒；个人自用或企业内部分发（sideload / 内部应用市场）不受影响。
- **国产 Rom 保活**：MIUI / ColorOS / HarmonyOS 等可能拦截后台广播与闹钟，务必关闭电池优化并允许自启动、后台运行。双卡手机建议实测广播行为。
- **验证码短信**：默认会对 4~8 位验证码打码，但转发验证码到群里仍有账号安全风险，建议用「正文正则」或「发件人白名单」只转发需要的短信，或开启「隐藏短信正文」。
- **免打扰说明**：短信先落库为待发队列，免打扰时段结束后由系统闹钟补发，不消耗去重与限流配额；实际恢复时间取决于系统省电策略。

## 📦 分发与政策说明

- **Google Play**：`RECEIVE_SMS` 属短信权限组，Play 要求应用先被设为默认短信/助理处理程序并提交权限声明表单，本项目以侧载 / F-Droid 分发为主。
- **Play Protect**：从浏览器、IM 或文件管理器安装声明 `RECEIVE_SMS` 的 APK 可能被自动拦截；通过 F-Droid 客户端安装不受该「互联网旁加载」规则影响。
- **Android 16 QPR2**：对非默认应用，含 SMS Retriever 哈希的短信会被延迟约 3 小时投递。
- 仓库已按 Fastlane 结构准备 `fastlane/metadata/android/en-US/` 元数据，便于后续提交 F-Droid。

## ⚙️ 云端自动编译与发版

- `.github/workflows/build-apk.yml`：推送到 `main`、提 PR 或手动触发时，运行单元测试并编译 Debug APK；若配置了仓库 Secrets（`SMSRELAY_KEYSTORE_BASE64` / `SMSRELAY_KEYSTORE_PASSWORD` / `SMSRELAY_KEY_ALIAS` / `SMSRELAY_KEY_PASSWORD`），同时产出正式签名 Release APK
- `.github/workflows/release.yml`：推送 `v*` 标签时自动创建 GitHub Release，优先附正式签名 Release APK（无密钥时回退 Debug APK）
