---
name: xcloud-web-analysis
description: xCloud 公式Webクライアント(play.xbox.com)のJS/HTMLを取得して中身を調べる手順。xCloud のセッション開始API・WebRTC・データチャネル・入力プロトコルなど公式実装の挙動を確認したいときに使う。
---

# xCloud 公式Webクライアントの調査

## 取得

```
node tools/web-client-dump/dump.mjs xcloud --format      # 新クライアント(play.xbox.com)
node tools/web-client-dump/dump.mjs xcloud-legacy --format  # 旧クライアント(www.xbox.com/play, webpack)
```

- 出力: `tools/web-client-dump/out/xcloud/<日付>/{raw,pretty,manifest.json}`。以降の grep は `pretty/` に対して行う。取得物はコミットしない（`.gitignore` 済み）。
- 必要ホスト: `play.xbox.com`, `www.xbox.com`, `assets.play.xbox.com`。クラウドセッションの Default 環境は limited なので、personal 環境（無制限）で始める。足りなければ `update_environment` で許可を取る。
- 新クライアントは約1500ファイル・100MB超で数分かかる。バックグラウンドで走らせる。
- 旧クライアントは A/B 配信（同じURLでも新しい方へ 307 されることがある）。スクリプトが最大12回リトライする。

## 構造（2026-12-19 時点）

新クライアント（Vite + React Router, ES modules, `/assets/Name-hash.js`）:
- 入口HTMLに `__reactRouterManifest`（`manifest-*.js`）があり、全ルートのモジュールが列挙されている。
- ストリーム本体: `WebRtcStreamV1-*.js`（RTCPeerConnection, createOffer, データチャネル `chat` ほか `ChannelName` を持つ各チャネル）、`StreamClient-*.js`, `NativeStreamClient-*.js`。
- セッションAPI: `PlayService-*.js`（`/v5/sessions/cloud/play`, `/v5/sessions/home/play`, `/v5/sessions/cloud/active`）、`GameStreamingApi-*.js`。
- 画面/ルート: `GameStreamPage`, `CloudConsoleStreamRoute`, `RemotePlayStreamRoute`, `OfferingStreamRoute`。入力設定は `InputTab`, `DeviceGameInputPage`。
- 共通基盤は `shared-cone-*.js`（RTCPeerConnection, getGamepads, gssv 周りも含む）、`service-adaptors-*.js`。

旧クライアント（webpack, `assets.play.xbox.com/playxbox/static/js/`）:
- `client.*.js` がランタイム、チャンクマップは `n.u=e=>"static/js/"+(...)`。
- `web-rtc-stream.*.chunk.js`（データチャネル chat/control/input）、`8128.*.chunk.js`（`/v5/sessions`）、`2091.*.chunk.js`（createOffer）。

## 調べ方のコツ

- source map は無い。文字列リテラル・URL・ログ文言・`ChannelName` で grep して辿る（minify 後でも残る）。
- `grep` は `LC_ALL=C /usr/bin/grep` が速い（ugrep だと長い正規表現で複雑度エラーになる）。
- まず `grep -l` でキーワードが入っているファイルを絞る: `RTCPeerConnection`, `createDataChannel`, `/v5/sessions`, `getGamepads`, `gssv`, `keyframe`。
- 既存実装との突き合わせ先: `docs/1.Auth.md`, `docs/2.Web.md`, `docs/3.Stream.md`（本リポジトリの xCloud 実装メモ）。

## 注意

- 取得したJSは Microsoft の著作物。リポジトリ・PR・ドキュメントに貼らない。調査結果は要点（エンドポイント、メッセージ形式、フロー）だけを自分の言葉で書く。
- 認証情報（ログイン済みトークン等）は扱わない。このスキルは未ログインで取得できる静的ファイルだけが対象。
