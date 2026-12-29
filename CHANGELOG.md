# Changelog

## 2.1.2 (versionCode 8)

- **Fix cleartext HTTP webhooks**: allow plain `http://` endpoints (e.g. self-hosted / LAN services such as `http://10.x.x.x:port/...`) via a network security config; previously requests failed with "CLEARTEXT communication ... not permitted by network security policy"

## 2.1.1 (versionCode 7)

- **In-app updates**: Settings → App updates checks the latest GitHub Release, downloads the signed APK with progress and installs it in place via FileProvider (rules, targets and logs are kept)
- **MIUI / HyperOS diagnostics**: detect the MIUI "notification SMS" permission (app op 10018) and "autostart" permission (app op 10008) that silently drop `SMS_RECEIVED` broadcasts, with one-tap shortcuts to the system settings pages
- **SMTP**: clearer hint when the server rejects authentication (535) — Tencent Exmail / QQ Mail require a client-specific password or authorization code

## 2.1.0 (versionCode 6)

- **New channels**: WeCom App message (`corpId` / `secret` / `agentId` / `toUser`, access-token cache) and PushDeer
- **Channel enhancements**: custom email subject template, Webhook GET/POST support, Bark `sound` / `icon` / `group` / `isArchive`
- **Device events**: missed call forwarding (`READ_CALL_LOG`, deduped via `seenCallKeys`), low battery alert with threshold & cooldown, boot notification
- **Rule engine v5**: exclude pattern, AND/OR sender+body logic, per-rule time window (including overnight) and weekdays, rule grouping, one-click presets (OTP / banking / logistics)
- **Filters & privacy**: sender blacklist (higher priority than whitelist and rules)
- **Logs**: keyword search, success/failure counts, CSV export to clipboard
- **UI**: manual language switch (System / 中文 / English), theme switch (System / Light / Dark)
- Room v4→v5 migration + JVM tests for rule exclusion/logic/schedule, backup redaction and migration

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
