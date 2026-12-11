# Changelog

## Unreleased

- Support IntelliJ Platform build 262 (2026.2) and newer, with no upper build limit.
- Build with IntelliJ Platform Gradle Plugin 2.20.1.
- Stop generating forwarding methods for platform interface defaults, removing all deprecated and experimental API usages reported by the Plugin Verifier.
- CI runs the Plugin Verifier against current JetBrains releases, weekly and on every push.
- Build with Kotlin 2.4.21, required to compile against 2026.x platform jars.
- Stop bundling the Kotlin standard library; the IDE provides it.
- Fix `verify-local-archive.sh` rejecting every archive.
- Fix `install-remote-plugin.sh` rejecting valid archives, and installing into a `plugins` subfolder the IDE ignores on Linux.
- Remote development docs: install on the backend only; correct the Linux plugins directory.

## 0.1.1

- Target IntelliJ Platform build 263 for WebStorm 2026.3 and IntelliJ IDEA Ultimate 2026.3 compatibility.

## 0.1.0

- Initial local-archive release with a React Component Graph tool window.
