# e2e テスト（JVM 層）

実機・エミュレータなしで、アプリ全体（`NativeMainActivity` → タブ → 各画面）を Robolectric + Compose UI テストで動かす層。**外部サービスへの通信は全てスタブ**で、本物のネットワークには出ない。テストは `android/app/src/test/java/com/xstreaming/e2e/`。

## 実行

```
cd android
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew testDevDebugUnitTest            # 単体テスト + e2e
JAVA_HOME=... ./gradlew testDevDebugUnitTest --tests 'com.xstreaming.e2e.*'           # e2e だけ
```

CI（`build-android.yml`）は APK ビルドの前にこれを実行し、失敗時はレポートを `test-report` アーティファクトに上げる。初回は Robolectric が `android-all` の jar を Maven Central から取得する（CI は `~/.m2/repository/org/robolectric` をキャッシュ）。

## 何を確かめ、何を確かめないか

| 確かめる | 確かめない |
|---|---|
| 起動 → 各タブの遷移、画面の文言と一覧 | 実際の描画・レイアウトの見た目（Robolectric の疑似描画） |
| カタログ取得 → 統合 → 一覧表示までの流れ（HTTP は固定レスポンス） | WebRTC・映像・音声・ゲームパッド入力（`StreamSessionFactory` を Fake にしている） |
| 設定変更が `user.settings` に既存のキー・JSON 形で保存されること | Xbox の WebView サインイン、GFN/MSAL のデバイスコード（`AuthRepository` を Fake にしている） |
| 未スタブの通信が 1 件でもあればテスト失敗（`E2eRule` が終了時に自動で確認） | 実サービスの仕様変更（フィクスチャは固定） |

実機でしか分からないものは、次の層（エミュレータ、下記）で扱う。

## 仕組み

外部との境界は 3 か所だけで、どれも本番では何もしない差し込み口（コード側に `Test seam` とコメントがある）。

- **HTTP**: `core/data/CoreHttp.kt` の `HttpStubHook`。アプリが作る OkHttpClient（`CoreHttp`、`CatalogHttpClient`、`GfnSignalingClient`。そこから `newBuilder()` で派生したものも）に入っているインターセプタで、テストが `StubNetwork` を差すとそのリクエストがここで応答される。接続先ホストはコードに直書きなので、URL の書き換えではなくホストとパスで応答を引く。
- **保存先**: `MmkvDefault.useBackendForTest`。MMKV の JNI は JVM で読めないため、メモリ上の `InMemoryKeyValueStore` に差し替える。注入される `KeyValueStore` と `MmkvDefault` を直接読むコード（設定・認証・xCloud）が同じ中身を見る。
- **依存**: `AppContainer.installForTest`。`keyValueStore`・`auth`・`streams` を差し替える。

`E2eRule` がこれらを組んで後始末までする。テストごとに:

```kotlin
@RunWith(RobolectricTestRunner::class)
class MyE2eTest {
    @get:Rule val e2e = E2eRule()

    @Test fun something() {
        e2e.network.stubEverything()      // 起動時に取りに行く先を全部スタブ
        e2e.launchApp()                   // スタブしてから起動する
        e2e.waitForText("Stub Racer")     // IO スレッドの読み込みを待つ
        e2e.compose.tab("Settings").performClick()
    }
}
```

`E2eRule` が持つもの: `store`（保存先）、`network`（`StubNetwork`）、`auth`（`FakeAuthRepository`）、`streams`（`FakeStreamSessionFactory`）、`compose`。

## スタブ・フィクスチャ・シナリオを足す

- **スタブを足す**: `StubNetwork.stub(host, path, body, method = ..., prefix = ...)`、または本文を `src/test/resources/fixtures/` に置いて `stubFixture(host, path, "xxx.json")`。後から足したものが優先されるので、既定を上書きできる。よく使う組は `E2eStubs.kt`（`stubXcloudCatalog`、`stubXboxChart`、`stubNoAppUpdate`）。
- **フィクスチャ**: 実サービスの応答と同じ形で最小限に。クライアントが読むキーだけあればよい（読み方は `catalog/XcloudCatalogClient.kt` など）。
- **未スタブの通信**: アプリは通信エラーを握りつぶすので、そのままではテストが「通ってしまう」。`StubNetwork` は未スタブの要求を記録して `IOException` で落とし、`E2eRule` がテスト終了時（読み込みが静かになるのを待った後）にその一覧付きで失敗させる。わざと未スタブの通信を起こすテストだけ `E2eRule().apply { allowUnstubbedRequests = true }` にして自分で確認する（`NetworkGuardE2eTest`）。新しい画面のテストで失敗したら、出てきた URL をスタブする。
- **別の状態**: `e2e.auth` の `xbox` / `gfn`（サインイン状態）、`xcloud`（トークン）を `launchApp()` の前に変える。`e2e.store.putString("user.settings", ...)` で保存済みの状態から始めることもできる。
- **画面の中身**: タブは `compose.tab("Store")`。一覧の行など複数のテキストが 1 ノードにまとまるものは、要素ごとに照合される（`"#1, Stub Racer"` ではなく `"#1"` と `"Stub Racer"`）。待機は `compose.waitUntil` ではなく `e2e.waitForText`（メインスレッドへの戻りを毎回処理する）。失敗時はリクエスト一覧と画面のツリーが出る。

## 既知の制約

- 「未スタブの通信は失敗」が保証するのは上の 3 つの OkHttpClient 経由の通信だけ。これを通らないもの（ホームウィジェットの `HttpURLConnection`、サインイン用の WebView）は見えない。新しい `OkHttpClient.Builder()` を足すときは `HttpStubHook.interceptor` も入れる。
- カタログやライブラリの読み込みはアプリ全体のコルーチンで動き、Activity を閉じても止まらない。`E2eRule` は後始末の前に通信が静かになるのを少し待つ。テストの最後は `waitForText` などで読み込み完了を確認してから終える。コンテナ・スタブ・メモリ上の保存先は、次のテストが差し替えるまで入れたままにする（遅れて動いた処理が本物の通信や空の保存先に当たらないように）。
- プロセス全体の `object`（`RemoteImages` の画像キャッシュなど）はテスト間で作り直さない。各テストは新しい `AppContainer` と空の保存先で始まるので、今あるシナリオは実行順に依存しないが、`object` にキャッシュを足したら確認する。
- Robolectric 4.10 は API 33 まで（`robolectric.properties`）。ツールチェーン更新（S12 以降）で上げる。
- 画面サイズは `w411dp-h891dp-xhdpi` 固定（`robolectric.properties`）。TV 向けレイアウト（`rememberIsTelevision`）はこの層では試していない。
- D-pad のフォーカス移動（`performKeyInput` の `DirectionDown` など）は、部品単位なら再現できる（`core/ui/TvFocusNavigationTest`: 長い LazyColumn / LazyVerticalGrid / 配信中のサイドパネルを実際のフォーカス表示つきで走らせる）。ただし、キー入力を使う Compose テストクラスをもう 1 つ足すと、同じ JVM の 2 つ目以降が「Compose did not get idle」で固まることがある。足すときは `TvFocusNavigationTest` に同居させる。`Robolectric.buildActivity` ではなく `launchComposeContent`（`ActivityScenario` 経由）で起動する。
- フォーカスの見た目の modifier（`tvFocusRing` / `tvFocusBold` / `tvFocusRow`）は、フォーカスの有無で modifier の並びを変えない（透明な枠・倍率 1f・zIndex 0f のまま値だけ変える）。並びを変えると、遅延リスト内で次の D-pad 操作が `FocusTargetModifierNode.fetchFocusProperties` で落ちる（Compose 1.4）。
- ストリーム画面は未カバー（WebRTC のネイティブ依存）。`FakeStreamSessionFactory` は用意してあり、映像なしの導線（`StreamRequest` が作られるところまで）から足せる。

## 次の層: エミュレータ（androidTest）

予定。`androidTest` に同じシナリオを置き、実機に近い描画・WebView・ゲームパッド入力まで確かめる。今回のスタブ層（`StubNetwork`、フィクスチャ、`Fake*`、`HttpStubHook` / `AppContainer` の差し込み口）はそのまま使い回せるよう、Robolectric 依存は `E2eRule` と `TestApplication` に閉じてある。CI では KVM 付きのエミュレータ起動が要るため、別ジョブ（main への push と手動実行）にする想定。
