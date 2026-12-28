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
- `android:allowBackup="false"` prevents secrets from entering cloud backups.
- Configuration exports redact passwords, bot secrets, sensitive Webhook URL query parameters and authentication headers.
- `SmsReceiver` requires `android.permission.BROADCAST_SMS`, preventing forged broadcasts from third-party apps.
- Verification codes are masked by default; custom redaction regex and "do not store body in logs" are available.
- No analytics, crash reporting or telemetry SDKs are included.

## Known platform constraints

- `RECEIVE_SMS` is a high-risk permission: Google Play restricts it to default SMS/assistant handlers, and Play Protect may block sideloaded APKs declaring it from browser/IM/file-manager sources. Prefer installing from F-Droid once available.
- Android 16 QPR2 delays SMS broadcasts containing SMS Retriever hashes by up to 3 hours for non-default apps.
- SMS content is inherently sensitive; forwarding verification codes to shared group chats carries account risk. Use rule filters, masking and hidden-body mode accordingly.
