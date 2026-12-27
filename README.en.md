# SmsRelay — Android SMS Forwarder

[中文说明](README.md)

Automatically forward incoming Android SMS to **email, WeCom, DingTalk, Feishu, ntfy, Telegram, Bark, ServerChan, PushPlus** or any custom Webhook.

> Android only. iOS does not allow third-party apps to read SMS.
> To receive notifications on iPhone, install the Bark app and add a Bark channel.

## Features

**Reliable delivery**
- Incoming SMS are persisted to a Room pending queue before dispatch; process death, offline state and quiet hours do not lose messages
- Exact alarm rescheduling after quiet hours, plus boot / timezone recovery
- Automatic exponential backoff (up to 3 attempts) for transient failures, retrying only failed targets
- Failure notifications with a one-tap "Resend" action; log filtering and manual resend
- Sliding-window deduplication, hourly cap, log auto-expiry

**Rules**
- Regex or substring matching on sender and body; optional SIM card condition (`卡 1` / `卡 2`)
- Priority ordering, stop-on-match, global sender whitelist
- Rule dry-run: preview matched rules and target channels without sending

**10 destinations**
- Email SMTP (SSL / STARTTLS, AUTH PLAIN / LOGIN)
- WeCom, DingTalk (signed) and Feishu (signed) group bots
- ntfy, Telegram Bot, Bark (iOS), ServerChan, PushPlus
- Custom Webhook with custom headers and JSON body template

**Privacy & security**
- Passwords and bot secrets encrypted with Android Keystore (AES-256-GCM)
- Verification code masking enabled by default + custom redaction regex
- Optional hidden body, no-body-in-logs, configurable log retention, biometric app lock
- One-tap status diagnostics for permissions, battery optimization and exact alarms
- Configuration export redacts passwords, bot secrets, Webhook URL keys and auth headers
- No backend, no analytics, no tracking SDKs — see [PRIVACY.md](PRIVACY.md)

**Templates**
- Global and per-channel templates with `{sender}` `{body}` `{time}` `{device}` `{sim}`
- Custom Webhook body supports `{content}` `{sender}` `{body}` `{timestamp}` `{device}` `{sim}`

## Getting started

1. Build with **JDK 17** + Android SDK 35 (Android Studio 2026 ships JBR 25, incompatible with Kotlin 1.9.24 — select JDK 17 in Gradle JDK settings), or download a signed release APK from GitHub Releases.
2. On first launch, follow the four-step wizard: grant permissions → add a channel → send a test → bind the default rule.
3. Check the **Settings → Run status diagnostics** card if forwarding does not work; it points directly to the missing system permission.

## Installation notes

- Google Play restricts `RECEIVE_SMS` to default SMS / assistant handler apps. This project is distributed via GitHub Releases and (once accepted) F-Droid.
- Play Protect may block sideloaded APKs declaring `RECEIVE_SMS` when installed from a browser, IM app or file manager. Installing via the F-Droid client avoids this internet-sideload check.
- Android 16 QPR2 delays SMS broadcasts containing SMS Retriever hashes by up to 3 hours for non-default apps.

## Build & test

```bash
./gradlew testDebugUnitTest assembleDebug
```

CI runs unit tests and builds Debug APK on every push; signed Release APK is built when keystore secrets are configured.

## Documentation

- [Privacy policy](PRIVACY.md)
- [Contributing](CONTRIBUTING.md)
- [Security policy](SECURITY.md)
- [Changelog](CHANGELOG.md)
- [License](LICENSE) (MIT)
