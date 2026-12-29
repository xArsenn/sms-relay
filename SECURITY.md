# Security Policy

## Supported versions

Only the latest tagged release receives security fixes.

## Reporting a vulnerability

Please **do not** open a public issue for a security vulnerability. Instead, contact the maintainer privately via GitHub Security Advisories on [xArsenn/sms-relay](https://github.com/xArsenn/sms-relay/security/advisories/new).

Include:
- Affected version / commit
- Reproduction steps or a minimal proof of concept
- Expected vs actual impact

We will acknowledge within 72 hours and aim to publish a fix within 14 days, with a coordinated disclosure window.

## Security design

- All SMTP passwords, WeCom App secrets, PushDeer PushKeys, bot secrets and device keys are encrypted at rest with Android Keystore AES-256-GCM (`SecretBox`).
- `android:allowBackup="false"` plus explicit backup / device-transfer exclusions for the Room DB, WAL/SHM, preferences, crash log and update packages.
- Configuration exports redact passwords, bot secrets, keyword-matched custom headers and Webhook URL query parameters, long opaque URL path segments and private ntfy topics.
- In-app updates verify the GitHub asset SHA-256 `digest` **and** the APK signing certificate before installation; a mismatched package is deleted and refused.
- `SmsReceiver` requires `android.permission.BROADCAST_SMS`, preventing forged broadcasts from third-party apps.
- Verification-code masking is **opt-in** (off by default so OTP codes are forwarded intact); custom redaction regex and "do not store body in logs" are available. When body logging is off, neither the body nor its preview is written to the database.
- Error responses are sanitised before they reach logs or notifications; failure notifications are `VISIBILITY_PRIVATE`.
- Cleartext HTTP is allowed for self-hosted / LAN endpoints but can be disabled globally in Settings ("Allow cleartext HTTP").
- User-supplied regexes run with length and time budgets to prevent catastrophic backtracking.
- No analytics, crash reporting or telemetry SDKs are included.

## Known platform constraints

- `RECEIVE_SMS` is a high-risk permission: Google Play restricts it to default SMS/assistant handlers, and Play Protect may block sideloaded APKs declaring it from browser/IM/file-manager sources. Prefer installing from F-Droid once available.
- Android 16 QPR2 delays SMS broadcasts containing SMS Retriever hashes by up to 3 hours for non-default apps.
- SMS content is inherently sensitive; forwarding verification codes to shared group chats carries account risk. Use rule filters, masking and hidden-body mode accordingly.
