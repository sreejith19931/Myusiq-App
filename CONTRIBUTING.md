# Contributing to Myusiq

Thank you for your interest in contributing to Myusiq! We welcome contributions from everyone.

## How to Contribute

1. **Report Bugs**: If you find a bug, please open an issue on GitHub with a clear description and steps to reproduce.
2. **Suggest Features**: Have an idea for a new feature? Open an issue to discuss it.
3. **Submit Pull Requests**:
   - Fork the repository.
   - Create a new branch for your feature or bugfix.
   - Write clean, documented code following the project's style.
   - Ensure all tests pass.
   - Submit a PR with a clear description of your changes.

## Building and Testing

Use JDK 17 and run the commands from the project root.

```bash
# Unit tests (JVM only, no device needed)
./gradlew :app:testDebugUnitTest

# Debug APK, no signing needed -> app/build/outputs/apk/debug/
./gradlew :app:assembleDebug

# Release APK, R8 on -> app/build/outputs/apk/release/
./gradlew :app:assembleRelease
```

The release build needs a signing key. Put `storeFile`, `storePassword`, `keyAlias` and `keyPassword` in a `keystore.properties` file in the project root (copy `keystore.properties.example`), or set the `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` environment variables. When the key or a password is missing, `assembleRelease` stops with an error on purpose: a build signed with the debug key breaks app updates. `:wear` uses the same key, so build it the same way.

## Code Style

- Use Kotlin for new features.
- Follow the official [Kotlin Coding Conventions](https://kotlinlang.org/docs/coding-conventions.html).
- Keep UI consistent with Material 3 guidelines.

## Community

Be respectful and helpful to others in the community.
