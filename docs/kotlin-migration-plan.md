# Kotlin 完全移行 & APK 軽量化プラン

作成: 2026-12-05 / 対象: `main` @ a213edf（v2.9.1）

React Native (0.72.14) を撤去し、Android ネイティブ（Kotlin + Jetpack Compose）だけのアプリにする。iOS は捨てる。あわせて APK を小さくする。このドキュメントは計画のみで、コードや挙動は変えていない。

---

## 1. 現状（読んで分かったこと）

### 1.1 コード量

| 区分 | 行数 | 備考 |
|---|---|---|
| TS/TSX (`src/`, テスト除く) | 約 40,200 | FSD 構成（pages / widgets / features / entities / shared） |
| TS テスト (`__tests__`) | 約 3,760 | jest |
| Java (`android/`) | 約 13,500（86 ファイル） | 入力系・ストリーム周辺・RN ブリッジ |
| Kotlin (`android/`) | 約 11,000（63 ファイル） | Settings（Compose）、xCloud/GFN WebRTC クライアント、カタログ API、認証 |

すでに半分近くがネイティブ。RN 側から `NativeModules` 経由で 30 個の自前 ReactPackage を呼んでいる構造。

### 1.2 ネイティブ化済みのもの（そのまま流用できる）

- **Settings 画面**: Compose（`settings/ui/SettingsScreen.kt` ほか）。`SettingsActivity` で RN と独立して動く
- **WebRTC**: `xcloud/XcloudWebRtcClient.kt`, `gfn/GfnWebRtcClient.kt`, `GfnSignalingClient.kt`, `GfnSdp.kt`, `GfnInputEncoder.kt`, `XcloudInputPacket.kt`。JS 側は `webrtc-native` 経由でこれを使うのが既定（`src/features/xcloud-session/index.ts`）
- **認証の一部**: `XboxAuthClient.kt`, `XboxMsalAuthClient.kt`, `XalCrypto.kt`, `GfnDeviceAuthClient.kt`, `GfnTokenRefresh.kt`, `XboxContentAccessApi.kt`
- **カタログ API クライアント**: `catalog/*Client.kt`（xCloud / GFN / Steam 価格 / Display catalog / 人気順）
- **入力**: `input/`（USB ドライバ、DualSense、Xbox 360/One）、`GamepadManager`, `SdlGamepadManager`, `PhysicalInput`, `touchcontrols/`（AnalogStick / Button / SwipeAim ビュー）
- **映像**: `fsr/FsrVideoProcessor.java`, `webrtc/LowLatencyVideoDecoder.java`, `RTCFsrVideoView.java`（ただし `com.oney.WebRTCModule` に依存、要移植）
- **その他**: `StreamKeepAliveService`, `RecentTitlesWidget`, ショートカット, `CoverDisplayModule`, `UpdateManagerModule`
- **ストレージ**: `AppSettings.kt` は RN と同じ MMKV ファイル（`filesDir/mmkv`）を JNI で直接読む

### 1.3 まだ JS にしかないもの（移植対象）

| JS スライス | 行数 | 中身 |
|---|---|---|
| `pages/native-stream` | 4,800 | ストリーム画面本体（3,684 行の index.tsx）、コントロールレール、タッチオーバーレイ |
| `features/xcloud-session` | 4,380 | セッション API（`xcloudSessionClient.ts`）、データチャネル（Control / Message / Input / Chat）。JS 版 WebRTC（`lib/webrtc`）は旧経路で捨てられる |
| `features/gfn-session` | 3,890 | セッション API（`session.ts`）、`streamAdapter.ts`、シグナリング、タッチジェスチャ。JS 版 `webrtcClient.ts` は旧経路 |
| `entities/catalog-title` | 2,880 | 統合カタログ、ストア価格、GFN カタログ |
| `shared/config` | 2,650 | テーマ・パレット・9 言語の文言（en/ja/zh/zht/de/pt/es/ko/hi） |
| `pages/library` + `library-title-detail` | 4,210 | ライブラリ一覧と詳細 |
| `entities/xbox-token` | 2,200 | XAL / MSAL のトークン管理（一部ネイティブと重複） |
| `features/controller-customization` + `widgets/virtual-gamepad-editor` + `pages/custom-gamepad` | 3,390 | 仮想ゲームパッドとそのエディタ |
| `pages/chart` + `features/store-charts` | 2,180 | ストアチャート |
| `shared/ui` | 1,700 | ボタン・設定行・TV フォーカス・ハンドシェイクオーバーレイ |
| 入力系（`physical-input`, `virtual-keyboard`, `gfn-input`, `entities/gamepad`, `pages/input-mapping`） | 3,380 | バインド、仮想キーボード、マウストラックパッド |
| その他（`App.tsx`, 認証フック, launch-title, cover-screen, game-map 系, hub-tab-bar, updater 等） | 約 3,000 | ナビゲーション、起動処理 |

### 1.4 RN ライブラリの置き換え先

| 今の依存 | 置き換え |
|---|---|
| react-navigation (stack / tabs) | Navigation Compose（単一 Activity） |
| ui-kitten, react-native-paper, eva | Compose Material3 + 自前コンポーネント（Settings で実績あり） |
| react-native-vector-icons（フォント 3.8MB 同梱） | 使うアイコンだけ VectorDrawable / `material-icons-core` |
| react-native-svg, svg-transformer | VectorDrawable / Compose Canvas |
| redux, react-redux | ViewModel + StateFlow |
| i18next | `res/values-*/strings.xml`（`scripts/generate-android-strings.js` が既にある） |
| react-native-mmkv | `com.tencent:mmkv`（同じファイル形式なので既存ユーザーのデータを引き継げる） |
| axios | OkHttp（既に推移的に入っている） |
| Gson | kotlinx.serialization（リフレクション不要で R8 と相性が良い） |
| moment | `java.time`（minSdk 26 で利用可） |
| react-native-webrtc 124.0.5（jitsi libwebrtc） | `org.jitsi:webrtc` を直接依存、または `io.getstream:stream-webrtc-android`。`RTCFsrVideoView` を `SurfaceViewRenderer` ベースへ移植 |
| netinfo, network-info | `ConnectivityManager` / `WifiManager` |
| orientation-locker, edge-to-edge, safe-area, screens | `Activity.requestedOrientation`, `enableEdgeToEdge()`, `WindowInsets` |
| gesture-handler, draggable | Compose の `pointerInput` / `draggable` |
| haptic-feedback | `Vibrator` / `HapticFeedback` |
| background-timer | コルーチン + 既存 `StreamKeepAliveService` |
| splash-screen | `androidx.core:core-splashscreen` |
| sdp-transform, ip-address, uuid, semver, fast-text-encoding, url-polyfill, deepmerge | Kotlin 標準 / 既存 `GfnSdp.kt` / `java.util.UUID` |
| Guava 30.1-android | 削除（使用箇所を Kotlin 標準に置換） |
| Flipper（debug のみ） | 削除 |

---

## 2. 目標アーキテクチャ

- **単一 Activity + Jetpack Compose + Navigation Compose**。Settings は既に Compose なので統一できる
- **TV**: 既存の D-pad フォーカス規約（`scripts/check-tv-focus.js` の内容）を Compose の `FocusRequester` / `focusProperties` で再現。TV 用ナビはサイドレール、スマホはボトムタブ
- **状態**: 画面ごとに `ViewModel` + `StateFlow`。FSD の「model（状態）と ui（表示だけ）を分ける」規約は Compose でもそのまま守る（`XxxScreen(state, onEvent)` は純粋関数）
- **DI**: Hilt は入れない（ビルド時間とサイズ）。`AppContainer` による手動 DI
- **パッケージ**（`:app` 単一モジュール、パッケージで所有者を分ける）

```
com.xstreaming
├── app/          … Application, MainActivity, NavHost, AppContainer   [skeleton]
├── core/
│   ├── ui/       … テーマ, palette, 共通コンポーネント, TV フォーカス   [skeleton → ui-kit]
│   ├── data/     … MMKV ラッパ, OkHttp, JSON, 設定ストア           [skeleton]
│   └── i18n/     … （文言は res/values-*/strings_<feature>.xml）
├── auth/         … Xbox XAL/MSAL, GFN アカウント                   [auth]
├── catalog/      … 統合カタログ, ストア価格, チャート用データ         [catalog]
├── library/      … ライブラリ画面, タイトル詳細                    [library]
├── chart/        … チャート画面                                   [chart]
├── stream/
│   ├── xcloud/   … セッション API, データチャネル, 既存 WebRTC      [xcloud]
│   ├── gfn/      … セッション API, シグナリング, 既存 WebRTC         [gfn]
│   └── ui/       … ストリーム画面, レール, オーバーレイ              [stream-ui]
├── input/        … 既存 USB/ゲームパッド + 物理入力バインド, 仮想キーボード [input]
├── gamepad/      … 仮想ゲームパッド, エディタ, 入力マッピング画面       [gamepad-editor]
├── settings/     … 既存 Compose Settings                           [platform]
└── platform/     … アップデータ, ウィジェット, ショートカット, カバーディスプレイ [platform]
```

- **文言は機能ごとのファイル**（`strings_library.xml` など）に分ける。Android はリソースを自動でマージするので、並列セッションが同じ `strings.xml` を取り合わない
- **ナビの登録**は skeleton が全ルートをスタブで用意し、各ストリームは自分のスタブ関数の中身だけを書く

### 移行方式: ストラングラー（RN と共存しながら置き換え）

Settings で既にやっている方式を全画面に広げる。

1. skeleton が新しい `NativeMainActivity`（Compose NavHost）を **dev フレーバーだけ** のランチャーにする。prod は今の RN のまま
2. 各ストリームが自分の画面・ロジックを Kotlin で完成させる。RN 側は触らない（壊さない）
3. 全画面が揃ったら cutover で prod を切り替え、RN を一括削除

こうすると、どの時点でも `main` は今のユーザーにとって動くアプリのまま。

---

## 3. 並列ワークストリーム

### フェーズ 0（直列・1 セッション）

**S0. skeleton** — 他の全ストリームの前提（実装済み。担当表と契約は [kotlin-migration-ownership.md](./kotlin-migration-ownership.md)）
- ツールチェーンは据え置き（Kotlin 1.8.10 / AGP 8.0 / Compose BOM 2023.03）。RN 0.72 がこの組み合わせを固定しているので、更新は cutover（S12）で行う
- `NativeMainActivity` + NavHost、全ルートのスタブ（Library, TitleDetail, Chart, Settings, Stream, GameMap, GameMapDetail, InputMapping, CustomGamepad, CoverScreen）
- `core/ui`: `palette.ts` → `Palette.kt`、テーマ、TV フォーカスヘルパー、ボタン・設定行の基本部品（Settings の `SettingsRows.kt` を昇格）
- `core/data`: `KeyValueStore`（RN と共存する間は既存の reactnativemmkv.so 経由。2 つ目の MMKV を入れると同じファイルを別々に開いて壊れるため。`com.tencent:mmkv` への切り替えは cutover）、OkHttp シングルトン、`SettingsRepository`、`AppContainer`。JSON は当面 Gson のまま
- 機能別の空 `strings_<feature>.xml`。`scripts/generate-android-strings.js` は今 Settings のキーを en/ja だけ出力するので、全キー・対象言語（§5-7）を機能別ファイルへ出力するよう拡張して既存の文言を変換する
- `docs/kotlin-migration-ownership.md`: パッケージごとの所有ストリーム表
- 所有ファイル: `android/build.gradle`, `android/app/build.gradle`, `settings.gradle`, `AndroidManifest.xml`, `app/`, `core/`

### フェーズ 1（並列）

| # | ストリーム | 範囲 | 所有パッケージ / ファイル | 依存 |
|---|---|---|---|---|
| S1 | **auth** | XAL/MSAL トークン取得・更新、GFN デバイス認証、ログイン画面。JS `entities/xbox-token`, `gfn-account`, `features/*-auth`, `Authentication.ts` を既存 Kotlin に統合 | `auth/`, 既存 `settings/Xbox*`, `settings/Gfn*Auth*` を移動 | S0 |
| S2 | **catalog** | 統合カタログ、ストア価格、GFN カタログ、チャートデータ。Repository インターフェースを最初に公開してから実装 | `catalog/` | S0 |
| S3 | **library** | ライブラリ一覧、タイトル詳細、起動導線（launch-title）、game-map 系、cover-screen | `library/` | S0、S2 のインターフェース（偽実装で先行可） |
| S4 | **chart** | ストアチャート画面 | `chart/` | S0、S2 のインターフェース |
| S5 | **xcloud** | `xcloudSessionClient.ts` とデータチャネル（Control / Message / Input / Chat）を Kotlin へ。既存 `XcloudWebRtcClient` に統合。`XcloudWebRtcModule`（RN ブリッジ）を不要にする | `stream/xcloud/`, 既存 `xcloud/` | S0、S1（トークン） |
| S6 | **gfn** | `session.ts`, `streamAdapter.ts`, `signaling.ts`, タッチジェスチャ、入力エンコードを Kotlin へ。既存 `gfn/` に統合 | `stream/gfn/`, 既存 `gfn/` | S0、S1 |
| S7 | **stream-ui** | ストリーム画面（`native-stream` 3,684 行）、コントロールレール、ハンドシェイクオーバーレイ、FSR ビュー（`RTCFsrVideoView` の `com.oney` 依存を外す）、PiP、keep-alive | `stream/ui/`, `fsr/`, `webrtc/` | S0。S5/S6 とは `StreamSession` インターフェース（S0 で定義）越しに接続 |
| S8 | **input** | 物理入力バインド、仮想キーボード、GFN マウストラックパッド、ゲームパッド状態。既存 `input/`, `GamepadManager` などの RN ブリッジを外す | `input/` | S0 |
| S9 | **gamepad-editor** | 仮想ゲームパッド、エディタ（1,600 行）、カスタムゲームパッド、入力マッピング画面 | `gamepad/`, 既存 `touchcontrols/` | S0、S8 のバインドモデル |
| S10 | **platform** | アップデータ（ABI 別 APK 対応込み）、ホームウィジェット、ショートカット、カバーディスプレイ、設定エクスポート、スプラッシュ、Settings を NavHost に統合 | `platform/`, `settings/` | S0 |
| S11 | **build-size** | R8 フルモード、リソース縮小、ABI 別 APK、CI 更新（§4）。RN が残っている間でも効く項目から先にやる | `android/app/proguard-rules.pro`, `android/app/size.gradle`（新規・`apply from`）, `.github/workflows/` | S0 の後すぐ |

**衝突を避けるルール**
- 自分の所有パッケージ以外は読むだけ。共通部品が足りなければ `core/` に足さず、自分のパッケージに置いて PR で「core に上げたい」と書く（skeleton 担当か cutover でまとめて昇格）
- `build.gradle` の依存追加が必要なときは、そのストリームの PR で 1 行だけ足す（バージョンは `libs.versions.toml`）
- 純粋ロジックの jest テスト（touchGesture, storeLogic, steamCharts, gfnCatalog など）は同じケースを JUnit に移植する

**並べ方の目安**（同時に走らせる数）
1. S0（単独）
2. S1, S2, S8, S10, S11 を同時に開始
3. S2 の Repository インターフェースが出たら S3, S4。S1 が出たら S5, S6。S8 が出たら S9。S7 は S0 直後から開始可

### フェーズ 2（直列・1 セッション）

**S12. cutover**
- ツールチェーン更新: AGP 8.x、Kotlin 2.x（Compose Compiler プラグイン）、JDK 17、`gradle/libs.versions.toml`。依存のミラーを `google()` / `mavenCentral()` 優先に戻す
- `KeyValueStore` を `com.tencent:mmkv`（同じルートディレクトリと instance id）に切り替え、Gson を kotlinx.serialization に置換
- prod のランチャーを `NativeMainActivity` に切り替え
- 既存ユーザーのデータ引き継ぎ確認（MMKV の全キー: `user.settings`, `gfn.tokens`, Xbox トークン、お気に入り、ゲームパッド配置）
- RN の一括削除: `src/`, `index.js`, `package.json`, `yarn.lock`, `.yarn*`, `babel/metro/jest/eslint/prettier/tsconfig`, `patches/`, `__mocks__`, `__tests__`, `Gemfile`, 全 `*Package.java` / `*Module.java` ブリッジ、`com.facebook.react` プラグインと依存、`settings.gradle` の node_modules 参照
- CI を Gradle のみに（Node / Yarn / NDK 不要に）
- README とチェックスクリプト（`check-palette.js`, `check-tv-focus.js`）の Kotlin 版または lint 化

### フェーズ 3（任意）
- 残りの Java（約 13,500 行）を Kotlin へ変換。機能は変わらないので急がなくてよい

---

## 4. 軽量化プラン

### 4.1 計測値（2026-08-13 公開の `xstreaming-latest.apk`、4 ABI ユニバーサル）

APK 合計 **111.0 MB**（計測）。

| 中身 | 圧縮後 | 備考 |
|---|---|---|
| `lib/x86_64` | 27.5 MB | |
| `lib/x86` | 26.6 MB | |
| `lib/arm64-v8a` | 25.4 MB | うち WebRTC 11.4 MB、RN/Hermes/Fresco/MMKV 約 13.0 MB、libc++ 1.0 MB |
| `lib/armeabi-v7a` | 16.5 MB | |
| dex（3 ファイル） | 9.3 MB（展開時 25.6 MB） | R8 無効のまま |
| `assets/fonts`（vector-icons） | 2.0 MB | 19 フォント全部入り |
| `assets/index.android.bundle`（Hermes） | 1.5 MB | |
| `resources.arsc` | 1.0 MB | ライブラリの全ロケール文言込み |
| `res` / その他 | 0.5 MB | |

- ネイティブライブラリは非圧縮で格納されている（`.so` の圧縮後 = 生サイズ）
- 全 ABI 合計で WebRTC が 43.1 MB、RN 系ネイティブが約 49 MB
- arm64 端末に必要な部分だけを足すと **約 39.7 MB**（計測値の合算）。今のユーザーは毎回 111 MB をダウンロードしている

### 4.2 施策と効果（arm64 端末 1 台が受け取る APK の大きさで比較）

| 施策 | 効果 | 根拠 | いつ |
|---|---|---|---|
| ABI 別 APK（`splits.abi`）＋アップデータが端末の ABI を選ぶ | 111 → 39.7 MB | 計測 | S11（RN のままでも可） |
| R8 有効化（`minifyEnabled true`, `shrinkResources true`, フルモード） | dex 9.3 → 4〜5 MB（RN 残存時） | 推定 | S11 |
| `androidResources.localeFilters` を対応言語だけに（§5-7） | arsc 1.0 → 約 0.3 MB | 推定 | S11 |
| vector-icons フォント削除 | −2.0 MB | 計測 | cutover（アイコン置換後） |
| RN / Hermes / Fresco / JS バンドル削除 | −13.0 MB（.so）−1.5 MB（バンドル） | 計測 | cutover |
| RN・Guava・Gson・SVG・Flipper 撤去後の R8 | dex → 2.5〜3.5 MB | 推定 | cutover |
| `.so` を APK 内で圧縮（`packaging.jniLibs.useLegacyPackaging = true`） | WebRTC 11.4 → 5.4 MB（ダウンロード時）。インストール後のサイズは増える | zlib -9 で計測 | 判断待ち（§5） |
| libwebrtc を必要なコーデック・機能だけで自前ビルド | WebRTC 11.4 → 5〜7 MB | 推定（工数大） | 任意・最後 |

### 4.3 移行後の見込み（arm64）

| 構成 | APK サイズ |
|---|---|
| 今（ユニバーサル、実際に配っているもの） | **111.0 MB**（計測） |
| 今の arm64 部分だけ | 39.7 MB（計測の合算） |
| S11 だけ適用（RN のまま ABI 分割 + R8） | 約 33〜35 MB（推定） |
| cutover 後（Kotlin のみ、`.so` 非圧縮） | **約 15〜17 MB**（推定） |
| cutover 後 + `.so` 圧縮 | **約 9〜11 MB**（推定） |
| さらに libwebrtc 自前ビルド | 約 6〜8 MB（推定） |

残る最大要素は WebRTC（11.4 MB）。これより下は libwebrtc 自体を削らない限り下がらない。

### 4.4 その他
- ユニバーサル APK も手動ダウンロード用に残すかは任意（Android TV の x86 機向け）。アップデータは ABI 別を取りに行く
- Play ストアで配るなら AAB にすれば ABI・言語・画面密度の分割は自動

---

## 5. ユーザーが決めること

2026-12-06 時点の進め方（ユーザーから「互換性を壊すなどリスクが高い変更以外は任せる」と回答あり）: 1 は据え置き、2 は非圧縮のまま（S11 で再検討）、3 は GitHub Release のまま、4 は後回し、5 は旧 JS WebRTC 経路のみ捨てる、6 は Compose、7 は 9 言語とも維持（機能を減らさない）。

1. **最小 Android バージョン**: 今は API 26（Android 8.0）。据え置きを推奨（古い TV ボックス対応）。サイズにはほぼ影響しない
2. **`.so` を圧縮するか**: ダウンロードは約 6 MB 小さくなるが、インストール後の容量は増え、初回起動がわずかに遅くなる
3. **配布方法**: 今の GitHub Release + アプリ内アップデータのままか、Play ストアも使うか（AAB にするか）
4. **残りの Java も Kotlin にするか**（フェーズ 3）。機能・サイズには影響しない
5. **捨てる機能があるか**: 候補は旧 JS 版 WebRTC 経路（既定では未使用、捨てる前提で計画済み）、カバーディスプレイ（PoC と書かれている）、`tools/` 内の WebView APK
6. **UI**: Compose を前提にしている（Settings で実績あり）。Views にする理由は特に見当たらない
7. **対応言語**: JS 版は 9 言語（en/ja/zh/zht/de/pt/es/ko/hi）。今の Compose Settings は指示どおり en/ja だけ。Kotlin 版を 9 言語にするか en/ja に絞るか。絞ると文言変換の作業と arsc が少し減る

---

## 6. 移行中に気づいたこと

- `android/gradle.properties` にリリース鍵のパスワードが平文でコミットされている。CI は prod リリースを公開済みの `debug.keystore` で署名しており、アプリ内アップデータはその APK を入れる。移行とは別に、署名鍵を Secrets 管理に移すことを勧める
- 依存解決が Aliyun ミラー優先で、CI で 502 によるリトライが入っている。skeleton で `google()` / `mavenCentral()` 優先に戻す
- `.claude/knowledge/workflow.md` は「検証が通ったら即マージ」としている。並列セッションで RN を壊さないよう、各ストリームの PR は RN 側のファイルを変更しないことを条件にする
