# moristagram

Minecraft サーバー `visit.morino.party` で撮ったスクリーンショットを、Web アプリ moripath に投稿する Fabric 用クライアント mod です。

- ドキュメント: https://morinoparty.github.io/moristagram/
- ダウンロード: [GitHub のリリース](https://github.com/morinoparty/moristagram/releases)

## 使い方

Minecraft 26.3、Fabric Loader、[Fabric API](https://modrinth.com/mod/fabric-api) が必要です。
`moristagram-<バージョン>.jar` を `mods` に入れて `visit.morino.party` に接続し、F2 で撮影した後、チャットの `[もりすたぐらむに投稿する]` を押します。スマホで仕上げるときは `[スマホで投稿する]` を押し、画面に出る QR コードを読み取ります。
詳しくは[導入と使い方](docs/content/docs/introduction/getting-started.mdx)を参照してください。

## 送られる情報

- **F2 を押すたびに**、今いるゲームサーバーへ撮影トークンの要求を送ります。画像は含みません。
- **`[もりすたぐらむに投稿する]` か `[スマホで投稿する]` を押すと**、画像、シェーダー情報、撮影場所、近くのプレイヤー、同じサーバーにいたプレイヤーなどが moripath に保存されます。押さなければ、moripath には何も送りません。

この機能が無効なゲームサーバーや、ほかのサーバー、シングルプレイで撮影した場合は、何も送りません。
詳しくは[送られる情報](docs/content/docs/introduction/privacy.mdx)を参照してください。

## 開発

Java 25 が必要です。

```bash
./gradlew build   # build/libs/moristagram-<version>.jar
task docs         # ドキュメントの開発サーバー
```

[設計](docs/content/docs/development/design.mdx)と[ビルド](docs/content/docs/development/build.mdx)を参照してください。

## ライセンス

CC0-1.0
