# 隐私政策 / Privacy Policy

SmsRelay 是一个**纯本地、无后端**的 Android 短信转发工具。我们不运营任何服务器，不收集任何个人信息，也不嵌入广告、统计或崩溃上报 SDK。

## 数据流向

```
手机短信 → 本应用内存 → 你自行配置的邮箱 / 群机器人 / Webhook
```

- 短信内容**只**在你设备本地按规则匹配、打码、渲染，然后直接发往你自己配置的目标地址。
- 不经过任何中转服务器；开发者无法看到你的短信、密钥或转发记录。
- 不含 Google Play 服务、Firebase、Crashlytics 或任何第三方追踪库。

## 本地存储的数据

| 数据 | 位置 | 说明 |
|---|---|---|
| 规则、通道配置、转发日志、待发队列 | Room 数据库 `sms_relay.db` | 仅存本机；`allowBackup=false`，不进入云备份 |
| 密码 / 机器人密钥 | Room 中经 Android Keystore AES-256-GCM 加密 | 明文密钥不会落盘 |
| 开关、模板、白名单/黑名单、脱敏规则、已读未接来电键 | SharedPreferences | 仅存本机，不存通话内容或联系人姓名 |
| 去重哈希、限流时间戳 | SharedPreferences | 只存 SHA-256 摘要和时间，不存短信原文 |

**日志正文**：默认会在本机日志中保留已打码的短信正文，用于失败重发。可在「设置 → 日志不保存正文」关闭——关闭后正文与正文摘要都不会写入数据库。可配置「日志保留天数」（默认 30 天，上限 500 条）或随时清空。转发失败的错误文本在落库前会清洗 URL、长令牌与回显的短信正文；通知只显示通道名与错误码，且为 `VISIBILITY_PRIVATE`。

**云备份**：除 `allowBackup=false` 外，`backup_rules.xml` / `data_extraction_rules.xml` 还显式排除了 Room 数据库（含 WAL/SHM）、SharedPreferences、崩溃日志与更新包目录。

## 权限用途

| 权限 | 为什么需要 |
|---|---|
| `RECEIVE_SMS` | 监听新到短信并自动转发（核心功能） |
| `INTERNET` | 向你配置的邮箱 / Webhook 发送请求 |
| `ACCESS_NETWORK_STATE` | 判断是否联网、是否仅 Wi-Fi |
| `POST_NOTIFICATIONS` | 转发失败时提醒，并提供「重发」快捷按钮 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 防止国产 Rom 拦截后台广播与补发闹钟 |
| `RECEIVE_BOOT_COMPLETED` | 重启后恢复待发队列的定时补发 |
| `SCHEDULE_EXACT_ALARM` | 免打扰结束后准时补发（未授予时退化为非精确闹钟） |
| `READ_CALL_LOG` | **仅当开启「转发未接来电」后使用**：读取未接来电号码与时间；不读取通话内容、不读取联系人姓名，默认关闭 |

## 配置导出

导出 JSON 会按关键字（`auth|token|key|secret|password|pwd|sign|cookie|credential|code`）脱敏所有密码、应用 Secret、PushDeer PushKey、机器人密钥、自定义认证请求头与 Webhook URL 密钥参数，并隐藏 URL 路径中的长不透明片段和私密 ntfy topic。你分享导出的配置不会泄露密钥。

## 如何彻底清除数据

在系统设置 → 应用 → SmsRelay → 存储 → 清除数据；或卸载应用。Android Keystore 中的加密密钥会随应用卸载一并删除。

## 第三方条目

各转发目标（邮箱服务商、企业微信、钉钉、飞书、ntfy、Telegram、Bark 等）由你自己注册和选择，消息发往哪些服务完全由你决定，其数据处理遵循各服务自身的隐私政策。

---

## English summary

SmsRelay is a local-only Android SMS forwarding app with **no backend, no analytics, no ads and no third-party tracking SDKs**. Incoming SMS are matched, masked and sent directly from your device to the destinations you configure. Passwords and bot secrets are encrypted with Android Keystore (AES-256-GCM); exported configurations are redacted. All rules, logs and pending messages are stored only on-device with `allowBackup=false`. Clear app data or uninstall to erase everything.
