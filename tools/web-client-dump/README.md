# web-client-dump

公式 Web クライアント（xCloud / GeForce NOW）の HTML・JS を丸ごと取得して、手元で調査するためのスクリプト。

```
node tools/web-client-dump/dump.mjs <xcloud|xcloud-legacy|gfn|all> [--format] [--out DIR]
```

- 出力先は既定で `tools/web-client-dump/out/<service>/<日付>/`（`.gitignore` 済み。取得物は絶対にコミットしない）。
- `raw/` に取得そのまま、`--format` を付けると `pretty/` に prettier 整形済みのコピーを作る（初回は `npx` で prettier を取得する）。
- `manifest.json` に取得URL一覧と失敗分が入る。
- 必要なホスト: `play.xbox.com`, `www.xbox.com`, `assets.play.xbox.com`, `play.geforcenow.com`。クラウドセッションでは personal 環境（ネットワーク無制限）で始めるのが楽。

| service | 入口 | チャンクの辿り方 |
| --- | --- | --- |
| `xcloud` | play.xbox.com（新: Vite / React Router, ES modules） | HTML・`manifest-*.js`(`__reactRouterManifest`)・各JSの import を再帰的に辿る（約1500ファイル, 100MB超, 数分かかる） |
| `xcloud-legacy` | www.xbox.com/play（旧: webpack「playxbox」） | `client.*.js` の webpack チャンクマップ（約470ファイル）。A/B で配信されるので最大12回リトライする |
| `gfn` | play.geforcenow.com/mall/（Angular, webpack） | `runtime.*.js` のチャンクマップ（35ファイル） |

source map は xCloud・GFN とも配信されていない（`sourceMappingURL` なし, `.js.map` は 403）。ただし整形すれば識別子名は一部残り、文字列リテラル・URL・ログ文言で十分追える。調査の進め方は `.claude/skills/xcloud-web-analysis`、`.claude/skills/gfn-web-analysis` を参照。
