---
name: gfn-web-analysis
description: GeForce NOW 公式Webクライアント(play.geforcenow.com)のJS/HTMLを取得して中身を調べる手順。GFN のセッション開始(cloudmatch)・シグナリング・WebRTC・入力プロトコルなど公式実装の挙動を確認したいときに使う。
---

# GeForce NOW 公式Webクライアントの調査

## 取得

```
node tools/web-client-dump/dump.mjs gfn --format
```

- 出力: `tools/web-client-dump/out/gfn/<日付>/{raw,pretty,manifest.json}`。以降の grep は `pretty/play.geforcenow.com/mall/` に対して行う。取得物はコミットしない（`.gitignore` 済み）。
- 必要ホスト: `play.geforcenow.com` のみ。取得は数十秒（35ファイル, raw 約14MB / 整形後 約24MB）。
- クラウドセッションの Default 環境は limited なので、personal 環境（無制限）で始めるか、ホスト許可を取る。

## 構造（2026-12-19 時点, アプリ名 `gfn-mall`）

Angular + webpack。`index.html` が `runtime / polyfills / vendor / main` を読み、`runtime.*.js` のチャンクマップ（`t.u=e=>...`）から遅延チャンクを読み込む。URL は `https://play.geforcenow.com/mall/<name>.<hash>.js`。

- `main.*.js`（約4MB）: アプリ本体。`prod.cloudmatchbeta.nvidiagrid.net`（セッション API）、`api.gdn.nvidia.com/cloudvariables`、`als.geforcenow.com`、telemetry 先などのURLがここにある。
- `vendor.*.js`（約3.5MB）: ライブラリ。`/v2/session`, `x-nv-` ヘッダ、`nvst`, `ragnarok`, シグナリング周りの断片。
- チャンク `74.*`（約2.3MB）: ストリーム画面。`Ragnarok`, `nvst`, `ClientInputService`, `getGamepads`, `SessionHotkeySettings`, ポストセッション、貼り付け入力(`PasteInputComponent`)など。
- チャンク `496.*` / `531.*`: WebRTC 実装（RTCPeerConnection, createOffer, setRemoteDescription, sdp, シグナリング, attachStream）。
- チャンク `829.*`, `25.*`, `512.*`, `540.*`: gamepad / keyframe / webrtc 関連の記述あり。

チャンク番号とハッシュはビルドごとに変わる。再取得したら `grep -l` で場所を探し直す。

## 調べ方のコツ

- source map は無い（`sourceMappingURL` なし, `.map` は 403）。文字列リテラル・URL・ログ文言・エラー名（`InvalidSessionStatus`, `StreamConfigurationError` など）で辿る。
- `grep` は `LC_ALL=C /usr/bin/grep` が速い（ugrep だと長い正規表現で複雑度エラーになる）。
- まず `grep -l` でファイルを絞る: `cloudmatch`, `RTCPeerConnection`, `createOffer`, `nvst`, `ragnarok`, `/v2/session`, `getGamepads`, `keyframe`。
- 既存実装との突き合わせ先: 本リポジトリの GFN 実装（`play.geforcenow.com`, `cloudmatchbeta.nvidiagrid.net`, `login.nvidia.com` を使うコード）と `docs/3.Stream.md`。

## 注意

- 取得したJSは NVIDIA の著作物。リポジトリ・PR・ドキュメントに貼らない。調査結果は要点（エンドポイント、ヘッダ、メッセージ形式、フロー）だけを自分の言葉で書く。
- 認証情報（ログイン済みトークン等）は扱わない。このスキルは未ログインで取得できる静的ファイルだけが対象。
