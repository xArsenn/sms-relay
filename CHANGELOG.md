# Changelog

## 2.4.0 (versionCode 18)

- **Config backup as a file**: the existing JSON backup (clipboard export / paste import) now also supports saving to a user-chosen `.json` file via the system file picker and restoring from a file — the reliable path for reinstalling the app, reconfiguring after disabling MIUI optimization, or migrating to a new phone. Secrets stay redacted on export and are restored from matching local channels on import
- README: badges, section icons and quick links

## 2.3.0 (versionCode 17)

- **Periodic MIUI permission watchdog**: MIUI can reset the "Notification SMS" (op 10018) and "Autostart" (op 10008) appops at any time — not only on app updates — silently dropping verification SMS. The existing permission check only ran at app start / UI open, so a mid-run reset went unnoticed while the service kept running. A watchdog now runs on every 30-second fallback scan: the moment either permission flips to restricted it posts a high-priority alert notification (tap to open app settings), and the notification auto-clears once permissions are restored
- State transitions are persisted (`miui_ops_allowed`) so the alert fires exactly once per reset, not on every scan

## 2.2.1 (versionCode 16)

- **Authoritative SIM slot detection**: `simLabelFor` now resolves `subId → slot` directly from `SubscriptionManager` instead of trusting a persisted map seeded by sorting-guessed legacy `known_subs_json`. When `subId` values are not ordered by physical slot (e.g. slot 0 = subId 3, slot 1 = subId 1), the old map silently swapped 卡 1 / 卡 2 on MIUI devices where `SMS_RECEIVED` broadcasts are dropped. The real slot now overwrites any stale mapping on every capture; the legacy sort-based migration is removed
- **READ_PHONE_STATE** is requested alongside `READ_SMS` so the app can query the system's `subId → slot` mapping; on devices where it is denied, broadcast slot indices and the persisted map remain as fallback

## 2.2.0 (versionCode 15)

- **Baseline-independent fallback scanning**: the SMS fallback no longer relies on a single monotonic `_id` baseline that could get stuck past unprocessed messages. It scans the last 15 minutes of incoming SMS and deduplicates by a persisted set of processed `_id`s, so a missed broadcast can never cause permanent loss of future messages
- **Stable SIM slot mapping**: replaced sorting-guessed subscription IDs with a persisted `subId → slot` map calibrated by real slot indices from SMS broadcasts; new subscription IDs take an unoccupied slot instead of shifting existing ones
- **Hourly limit per message**: the hourly forwarding cap now counts once per SMS instead of once per target channel
- **Fallback service guard**: the observer service no longer registers a ContentObserver when foreground start fails
- **Diagnostics**: fallback scanner logs its window, scanned count and newly captured count

## 2.1.8 (versionCode 14)

- **SMS fallback reliability**: the observed `_id` baseline is now committed only after a message has been evaluated and enqueued, so a freshly arrived SMS can never be permanently marked as "already seen" when filtered
- **No service-start-time dependency**: fallback capture no longer ignores SMS based on the observer service's `startedAt`; only the SMS's own 10-minute freshness window and existing dedup guards apply, so restarting the app cannot swallow new messages
- **Periodic scan safety net**: a 30-second alarm scans the SMS provider and drains the queue even if a ROM drops both `SMS_RECEIVED` broadcasts and `ContentObserver` notifications

## 2.1.7 (versionCode 13)

- **Per-target deduplication**: dedup key now includes the target channel ID. When both SIMs receive the same SMS (e.g. a verification code), channels already forwarded are skipped while channels not yet sent (such as the email on SIM 2) still deliver — no duplicate group messages and no false "duplicate" failures
- **Resend for skipped logs**: system log entries (no rule matched / dedup / hourly limit, `targetId = 0`) now re-run the current rule engine on resend instead of failing with "original channel was deleted"
- **SIM rule whitespace normalization**: `卡1`, `卡 1` and `卡 1 Annie` all match the same SIM label
- **Log UI**: system skip entries are labeled "Skipped" and excluded from the failed count

## 2.1.6 (versionCode 12)

- **Fallback safety**: only capture SMS arriving around service start, so an unreliable SMS-provider `_id` baseline can never replay older messages after an update or process restart

## 2.1.5 (versionCode 11)

- **SMS fallback capture**: a foreground service with a `ContentObserver` on the SMS provider feeds new inbox messages into the existing forwarding pipeline, so forwarding keeps working when MIUI/HyperOS drops `SMS_RECEIVED` broadcasts (`MIUI Permission Skip`, `Greezer Denial`)
- **READ_SMS permission** requested once at launch, with a diagnostics check and one-tap grant
- **Process-wide ingest guard** dedupes broadcast + observer capture (also covered by the existing dedup window); baseline `_id` avoids replaying history
- **Silent foreground notification** on its own low-importance channel (no message content, hideable), plus a proactive notification when MIUI custom permissions are reset
- **Settings → Broadcast fallback** toggle to disable the resident service at any time

## 2.1.4 (versionCode 10)

**New features**

- `{code}` template variable: extracts the verification code from the SMS body (supports "code is 123456", "123456 is your code", "verification code: 123456" and Chinese 验证码 / 校验码 / 动态码 / 确认码 / 安全码 phrasing). Works in the global template, per-channel template, and Custom Webhook GET query / POST JSON body; empty string when no code is found
- **Same-sender merge window**: when enabled, multiple SMS from the same sender inside the window are forwarded as one message (oldest first, timestamp of the latest), avoiding bot spam. Configurable 0–600 s, 0 = off (default off); non-consecutive messages from the same sender still merge
- **Configurable retries**: temporary-failure retry count is now a setting (0–10, default 3); 0 means fail immediately without retry

**Full English copy**

- All UI, status diagnostics, notifications, setup wizard, log labels and forwarding error messages now follow the in-app language switch (previously several data-layer and diagnostic strings were Chinese-only)
- Push notification titles (ntfy / PushPlus / Bark), SMTP subject default and SMTP error hints are localised
- Type / mode / logic label maps have English variants

**Toolchain**

- Android Gradle Plugin 8.5.2 → **9.5.3** (built-in Kotlin), Kotlin **2.5.0** via the Compose compiler plugin, KSP **2.3.16**, Gradle **9.9.4**
- `compileSdk` **37.1** (`compileSdkMinor = 1`), `targetSdk` 37, build-tools 36.0.0, minSdk stays 26
- Compose BOM 2024.06.00 → **2026.12.00**; core-ktx 1.20.0, lifecycle 2.11.1, activity-compose 1.13.1, fragment 1.9.2, Room 2.8.5, WorkManager 2.12.0, coroutines 1.10.2
- CI workflows install SDK platform 37.1 + build-tools 36.0.0; logs screen uses Compose `LocalLocale` for date formatting

**Quality**

- 38 JVM unit tests pass (6 new v2.1.4 tests for code extraction, merging, payload rendering)
- Lint: 0 errors

## 2.1.3 (versionCode 9)

**Reliability — fixes the "sometimes SMS are not forwarded" issue**

- **Immediate alarm fallback**: every enqueued SMS now schedules an `AlarmManager.setExactAndAllowWhileIdle` backup trigger (1.5 s), so a ROM-suspended WorkManager no longer leaves messages stuck until the app is opened
- **No more scheduler collisions**: distinct request codes / PendingIntents per reason (enqueue, retry, quiet hours, network, boot, drain); `drain()` re-schedules when the queue still has items instead of cancelling everything
- Unique WorkManager names now include a random suffix, so two messages from the same sender in the same millisecond are no longer deduplicated by the scheduler
- **Silent drops are logged**: master switch off, whitelist/blacklist, no matched rule, dedup hit and hourly limit each write a SYSTEM log with the reason
- Rule time windows are evaluated against the SMS arrival time, not the replay time
- Queue hygiene: max 500 pending / 7 days retention, bounded 8 s DB write in `goAsync()`, exponential retry with an "abandoned" log after 3 attempts
- Relaxed network detection (VPN / campus networks without `NET_CAPABILITY_INTERNET`), cross-midnight weekday fix, stricter MIUI app-op reporting (`MODE_FOREGROUND` flagged as possibly restricted)

**Message format**

- Default template is now **SMS body first**, metadata after: `{body}\n\n———\n发件人：{sender}\n时间：{time}\n设备：{device} {sim}`
- Existing installs that never customised the template are migrated on upgrade; custom templates stay untouched, and Settings has a "Reset to default" button

**Security**

- In-app update verifies the GitHub Release asset SHA-256 `digest` and the APK signing certificate before installation
- `allowCleartext` setting ("Allow cleartext HTTP", default on for LAN/self-hosted endpoints); when off, any `http://` target is blocked, and the network security config documents the risk
- Error responses are sanitised before reaching logs or the lock screen (URLs, opaque tokens, echoed SMS body stripped); failure notifications are `VISIBILITY_PRIVATE`
- `storeBodyInLogs=false` no longer stores the first 60 characters of the body
- Configuration export redaction now uses keyword matching (`auth|token|key|secret|password|pwd|sign|cookie|credential|code`) for custom headers and URL query params, plus long opaque URL path segments and private ntfy topics; restore keeps user-modified non-secret params
- Backup / device-transfer rules explicitly exclude Room DB, WAL/SHM, preferences, crash log and update packages
- User regexes are bounded by pattern/input length and a 300 ms matching budget (no catastrophic backtracking); `$` in custom redaction replacements is treated literally
- URL / SMTP port validation at save time; Webhook/bot settings require a valid host and port 1..65535

**Quality**

- Removed an accidentally committed JVM crash log; added `hs_err_pid*.log` / `replay_pid*.log` to `.gitignore`
- Lint: 0 errors, 12 informational warnings (dependency updates, Play battery policy)
- 32 JVM unit tests pass, including 8 new v2.1.3 regression tests
- MainActivity / SetupWizard labels and ViewModel context handling cleaned up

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
