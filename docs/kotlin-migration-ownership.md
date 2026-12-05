# Kotlin 移行: ストリームごとの担当範囲

計画は [kotlin-migration-plan.md](./kotlin-migration-plan.md)。各セッションはこの表の「所有」だけを編集し、他は読むだけにする。パスは `android/app/src/main/java/com/xstreaming/` からの相対。

## 共通ルール

- RN 側（`src/`, `index.js`, `package.json`, `patches/` など）は cutover（S12）まで触らない。prod は RN のまま動き続ける
- 契約ファイル（`*Contract.kt`, `app/navigation/Routes.kt`）は「デフォルト値付きのメンバー追加」だけ自由。変更・削除は全呼び出し元を同じ PR で直す
- `XxxModule.create(container)` と `XxxEntry(...)` のシグネチャは変えない。中身を差し替える
- 既存ユーザーのデータを壊さない: MMKV のキー名と、そこに入れる JSON の形は変えない。ストレージは `core/data/KeyValueStore`（今は RN と同じ reactnativemmkv.so 経由）だけを使う。2 つ目の MMKV 依存は入れない
- 文言は `res/values*/strings_<feature>.xml`（自分専用のファイル）に置く
- 依存の追加は自分の PR で `android/app/build.gradle` に 1 行足すだけ。Kotlin 1.8.10 / Compose BOM 2023.03.00 / Compose Compiler 1.4.3 で動く版を選ぶ（RN 0.72 がこの組み合わせを固定しているため。ツールチェーン更新は cutover で行う）
- 共通部品が欲しくなったら、まず自分のパッケージに置き、PR 説明に「core に上げたい」と書く
- 動作確認は dev フレーバー（`com.dev.xstreaming`）に追加された 2 つ目のランチャー「AnyStreaming (Kotlin)」で行う

## 担当表

| ストリーム | 所有 | 実装する契約 / 入口 | 依存する契約 |
|---|---|---|---|
| S0 skeleton（完了） | `app/`, `core/`, `stream/StreamContract.kt`, `stream/StreamModule.kt`, `stream/UnavailableStreamSession.kt`, `res/values*/strings_app.xml`, `src/dev/AndroidManifest.xml` | — | — |
| S1 auth | `auth/`, `settings/Xbox*.kt`, `settings/Gfn{DeviceAuth,TokenRefresh,AccountLinking}*.kt`, `XalManager.java`, `strings_auth.xml` | `auth/AuthContract.kt` → `AuthModule.create` | — |
| S2 catalog | `catalog/`, `strings_catalog.xml` | `catalog/CatalogContract.kt` → `CatalogModule.create` | `AuthRepository`（Game Pass 状態） |
| S3 library | `library/`, `strings_library.xml` | `LibraryEntry`, `TitleDetailEntry` | `CatalogRepository`, `StreamRequest`, `Routes` |
| S4 chart | `chart/`, `strings_chart.xml` | `ChartEntry` | `CatalogRepository` |
| S5 xcloud | `stream/xcloud/`, `xcloud/` | `XcloudStreamModule.create`（`StreamSession`） | `AuthRepository`, `GamepadFrame` ほか入力型 |
| S6 gfn | `stream/gfn/`, `gfn/` | `GfnStreamModule.create`（`StreamSession`） | `AuthRepository`, 入力型 |
| S7 stream-ui | `stream/ui/`, `fsr/`, `webrtc/`, `StreamKeepAlive*.java`, `strings_stream.xml` | `StreamEntry` | `StreamSession`, `StreamSessionFactory`, 入力型 |
| S8 input | `input/`, `GamepadManager.java`, `SdlGamepadManager.java`, `PhysicalInput*.java`, `UsbRumble*.java`, `strings_input.xml` | `input/InputContract.kt` → `InputModule.create` | `SettingsRepository` |
| S9 gamepad-editor | `gamepad/`, `touchcontrols/`, `gamepadtest/`, `strings_gamepad.xml` | `CustomGamepadEntry`, `InputMappingEntry`, `GameMapEntry`, `GameMapDetailEntry` | `InputBindingsRepository` |
| S10 platform | `platform/`, `settings/ui/`, `settings/SettingsActivity.kt`, `UpdateManagerModule.java`, `RecentTitlesWidget*.java`, `TitleShortcutManagerModule.java`, `CoverDisplayModule.kt`, `ConfigTransferModule.java`, `strings_platform.xml` | `PlatformNavigation` | `SettingsRepository` |
| S11 build-size | `android/app/proguard-rules.pro`, `android/app/size.gradle`（新規、`apply from`）, `.github/workflows/` | — | — |
| S12 cutover | 上記以外すべて + RN の削除 | — | 全部 |

## 契約の一覧

- `app/AppContainer.kt`: `keyValueStore`, `http`, `settings`, `auth`, `catalog`, `inputBindings`, `streams`
- `app/navigation/Routes.kt`: `LIBRARY`, `CHART`, `titleDetail(key)`, `stream(StreamRequest)`, `CUSTOM_GAMEPAD`, `INPUT_MAPPING`, `gameMap(button, keyCode)`, `gameMapDetail(button)`
- `core/ui`: `Palette`, `XsTheme`, `Modifier.tvFocusRing/tvFocusBold/tvFocusRow`, `rememberIsTelevision()`, `NotMigratedScreen`
- `core/data`: `KeyValueStore`, `CoreHttp.client`, `SettingsRepository`
- `auth/AuthContract.kt`: `AuthRepository`, `XboxAccountState`, `GfnAccountState`, `StreamToken`
- `catalog/CatalogContract.kt`: `CatalogTitle`, `XcloudEntry`, `GfnEntry`, `GfnVariant`, `CatalogState`, `CatalogRepository`
- `input/InputContract.kt`: `GamepadFrame`, `GamepadButtons`, `KeyInput`, `PointerInput`, `GamepadControl`, `InputBindingsRepository`
- `stream/StreamContract.kt`: `StreamRequest`, `StreamState`, `ConnectPhase`, `StreamStats`, `StreamSession`, `StreamSessionFactory`
