# Contributing to AirFlix

Thank you for your interest in contributing to **AirFlix**! AirFlix is a 100% native Android streaming client built with Kotlin, Jetpack Compose, and AndroidX Media3 / ExoPlayer.

## Code of Conduct

By participating in this project, you agree to abide by our [Code of Conduct](CODE_OF_CONDUCT.md).

## How Can I Contribute?

### Reporting Bugs
- Check the [Issue Tracker](https://github.com/d0x-dev/AirFlix/issues) to ensure the bug hasn't already been reported.
- Open a new issue with a clear title and description.
- Include reproduction steps, device specifications (Android version, device model), and logcat outputs if relevant.

### Requesting Features
- Open an issue describing the feature, the problem it solves, and how it aligns with AirFlix's native experience.

### Submitting Pull Requests
1. Fork the repository and create your branch from `main`:
   ```bash
   git checkout -b feature/my-cool-feature
   ```
2. Follow our coding standards:
   - Written in idiomatic Kotlin and modern Jetpack Compose.
   - Maintain the Apple Liquid Glass / Dark Mode aesthetic.
   - Strictly no emoji icons in the UI (use vector XML drawables).
   - Ensure clean memory handling for media players and downloads.
3. Validate your changes locally:
   ```bash
   ./gradlew test
   ./gradlew :app:compileReleaseKotlin
   ```
4. Commit your changes with descriptive commit messages following the Conventional Commits specification (`feat:`, `fix:`, `refactor:`, `chore:`).
5. Push to your fork and submit a Pull Request against `main`.

## Development Setup
- Android Studio Ladybug / Meerkat (or newer)
- JDK 17 or JDK 21
- Android SDK 35 (compileSdk) with minimum supported API level 24

## Licensing
By contributing to AirFlix, you agree that your contributions will be licensed under the project's [GNU General Public License v3.0](LICENSE).
