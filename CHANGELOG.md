# Changelog

## 2.0.0 (versionCode 5)

- **Breaking**: application ID changed from `com.example.smsrelay` to `com.github.xarsenn.smsrelay`; uninstall older versions before installing
- First-run four-step setup wizard (permissions → channel → test → bind rule)
- Optional biometric / device-credential app lock
- Signed release APK builds via GitHub Actions Secrets; reproducible archive order and timestamps
- Fastlane metadata (en-US), English README, privacy policy, contributing and security policy
- JVM tests for Room v1→v2→v3→v4 migration SQL

## 1.2.0 (versionCode 4)

- Rule dry-run preview and dual-SIM rule conditions
- One-tap runtime status diagnostics with system settings shortcuts
- Automatic exponential backoff retry for transient failures, retrying only failed targets
- Custom redaction regex rules
- Bark channel (iOS push notification), notification bar "Resend" action
- Room v3→v4 migration

## 1.1.0 (versionCode 3)

- Pending queue persisted in Room with AlarmManager rescheduling and boot recovery
- Deep redaction of Webhook URL secrets and auth headers in configuration export
- SMTP AUTH PLAIN / LOGIN negotiation and STARTTLS timeout fix
- Keystore decrypt failure degradation without crashing
- Verification code masking, log retention and optional no-body logs
- Unit tests in CI

## 1.0.0 (versionCode 2)

- Keystore AES-256-GCM encryption, failure notifications and manual resend
- Quiet hours, hourly limit, sliding-window dedup, message templates
- Enhanced rules (regex/contains, priority, stop-on-match, whitelist)
- Added ntfy, Telegram Bot, ServerChan, PushPlus; custom Webhook JSON body template
- Fixed DingTalk / Feishu HmacSHA256 signing order
- GitHub Actions Release workflow

## 0.1.0 (versionCode 1)

- Initial Android project: SMS broadcast receiver, rule engine, Room logs, Compose UI
- SMTP, WeCom, DingTalk, Feishu and generic Webhook channels
