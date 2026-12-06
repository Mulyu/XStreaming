# AnyStreaming

An Android (and Android TV) client for cloud and console game streaming: Xbox Cloud Gaming and Xbox console streaming, and GeForce NOW, with one library across all of them.

> **Fork notice.** AnyStreaming is a fork of [Geocld/XStreaming](https://github.com/Geocld/XStreaming) (MIT), which was itself inspired by [Greenlight](https://github.com/unknownskl/greenlight). It is an independent project and is not affiliated with or endorsed by the original author.

> **Disclaimer.** AnyStreaming is not affiliated with Microsoft or NVIDIA. Xbox and GeForce NOW are trademarks of their respective owners.

## Features

- Xbox Cloud Gaming (xCloud) and Xbox console streaming
- GeForce NOW
- One library across services: ownership, Game Pass catalog marks, store prices and sales
- Android TV support (D-pad navigation, long-press OK for details)
- Virtual and Bluetooth/USB (Android input) gamepads, rumble, physical keyboard and mouse

## Build

Requirements: JDK 17 and the Android SDK (platform 34, build-tools 34.0.0). The app is Kotlin with Jetpack Compose.

```
git clone https://github.com/Mulyu/XStreaming
cd XStreaming/android
./gradlew assembleProdRelease
```

APKs land in `android/app/build/outputs/apk/prod/release/`, one per ABI (`-Pxstreaming.abis=arm64-v8a` builds just one). CI (`.github/workflows/build-android.yml`) builds every pull request and reports the APK sizes.

Architecture notes are in [`.claude/knowledge/architecture.md`](./.claude/knowledge/architecture.md). Protocol notes inherited from the original project are in [`docs/`](./docs).

## License

AnyStreaming is licensed under the [MIT License](./LICENSE), the same license as the upstream project it forked from (Copyright (c) 2024 Geocld).
