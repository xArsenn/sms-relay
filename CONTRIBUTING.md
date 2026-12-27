# Contributing to SmsRelay

Thanks for helping improve SmsRelay. Bug reports, translations, documentation and code are all welcome.

## Development setup

- Android Studio Ladybug or newer
- **JDK 17** (Android Studio 2026 ships JBR 25, which Kotlin 1.9.24 cannot parse; set Gradle JDK to 17 in Studio settings)
- Android SDK 35 + build-tools 35.0.0

```bash
./gradlew testDebugUnitTest assembleDebug
```

## Before opening a PR

1. Run `./gradlew testDebugUnitTest assembleDebug` locally; CI runs the same checks.
2. Add or update unit tests for behavior changes (rule matching, masking, backup redaction, quiet hours, migrations).
3. Keep new dependencies free and open source — the project targets F-Droid inclusion and must not add GMS, Firebase or proprietary SDKs.
4. Do not commit signing keys, `local.properties`, or build outputs (see `.gitignore`).
5. Update `README.md`, `README.en.md`, `PRIVACY.md` and `CHANGELOG.md` when changing user-visible behavior or permissions.

## Adding a forwarding channel

1. Add a config data class in `data/Entities.kt` and register it in `TargetType` and `TargetConfig.fromJson`.
2. Implement `MessageForwarder` in `forwarder/MessageForwarders.kt` (or a dedicated file), mark retryable HTTP/network errors with `ForwardException(..., retryable = true)`.
3. Register in `ForwardDispatcher.forwarderFor` and add secret keys to `ConfigBackup.SECRET_KEYS` if applicable.
4. Add the form in `ui/TargetsScreen.kt` and the quick-setup option in `SetupWizardActivity.kt`.
5. Document platform setup steps in both READMEs and add a JVM unit test for payload construction.

## Translation

Metadata follows the Fastlane structure at `fastlane/metadata/android/<locale>/`. Copy `en-US` to a new locale directory and translate the short/full description and changelogs.

## Code of conduct

Be respectful and constructive. Do not submit code that weakens privacy or silently collects user data.
