[简体中文](README.md) · [English](README.en.md) · **日本語**

<p align="center"><img src="codex-cloud.png" width="88" alt="Codex Remote のクラウドアイコン"></p>
<h1 align="center">Codex Remote</h1>
<p align="center">Windows の Codex で始めた作業を Android スマートフォンから続け、進捗を確認し、完成したファイルを受け取れます。</p>
<p align="center">v1.8.0 · Android 8.0 以上 · Windows · <a href="LICENSE">MIT</a></p>

[Android APK・384 KiB](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-v1.8.0.apk) · [ブリッジ同梱の Windows 用 Skill](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/codex-mobile-skill-v1.8.0.zip) · [リリースと検証用ハッシュ](https://github.com/1720491553-web/codex-mobile/releases/tag/v1.8.0)

## こんな方におすすめ

PC では Codex が使えても、外出先や手元のスマートフォンから作業を確認する手段がない方に向けたアプリです。PC で独自の API エンドポイントや互換サービスを利用している場合も、既存の設定を使います。スマートフォンで ChatGPT に別途ログインしたり、モデルの API キーを入力したりする必要はありません。モデルの利用条件や料金は PC 側のサービスによって決まります。アカウントや利用枠の提供はありません。

> [!IMPORTANT]
> **v1.8.0 では現在、異なるネットワーク間の接続を利用できません。** 信頼できる同一 LAN でご利用ください。開発中の次期版では LAN を優先し、次に WebRTC で直接接続を試みます。自分で運用する中継サーバーは任意で、初期設定では無効です。配布中の v1.8.0 にこの新機能は含まれません。

![架空のデータを使ったホーム、会話、ファイルとライトモードの画面](docs/images/overview.png)

## Skill と Android アプリで始める

1. Windows で Codex が動作し、`app-server` が利用できることを確認します。SQLite 内蔵の Node.js 24.x を推奨します。既存の設定を保管したうえで、`codex-mobile` フォルダーを丸ごと `%USERPROFILE%\.codex\skills\` に展開します。`start.cmd` をダブルクリックし、ウィンドウを開いたままにします。
2. PC のブラウザーで[ペアリング画面](http://127.0.0.1:8788/pair)を開き、スマートフォンから接続できるネットワークアダプターを選びます。スマートフォンと PC は同じ LAN に接続してください。PC は有線接続でも構いません。
3. Android に署名済み APK をインストールし、QR コードを読み取ります。リンクの貼り付け、画像からの読み取りにも対応しています。リンクや画像を持つ人は PC を操作できるため、他人と共有しないでください。

## 主な機能

- 会話名やプロジェクトで検索し、名前の変更、アーカイブ、復元ができます。アーカイブは双方向に同期し、スマートフォンでは読み取り専用です。
- 会話ごとにモデルと推論の強度を選びます。スライダーを使って、新しい会話の既定値とは別に調整できます。
- 応答やコマンドの進捗をリアルタイムで表示します。コピー、引用、共有、読み上げ、音声入力、会話別の下書きに対応しています。
- 写真やファイルを 1 件あたり 11 MiB まで送信できます。画像とテキストのプレビュー、ライブラリの絞り込み、成果物のダウンロードもできます。
- プラグイン、Skill、MCP ツールの説明を確認し、依頼を下書きに追加できます。実行には PC 側の設定と権限が必要です。
- ライト、ダーク、システム設定に対応し、よく使う機能を 2 個まで下部に固定できます。

## 通信とプライバシー

モデル API の中継サービスは PC とモデルをつなぎます。ネットワーク中継はスマートフォンと PC をつなぐためのものです。両者の設定は独立しています。LAN では HTTP を使うため、信頼できるネットワークでご利用ください。8787 と 8788 をインターネットに直接公開しないでください。次期版ではアドレスの確認に STUN を利用する場合があります。通信事業者やファイアウォールによっては直接接続できません。HTTPS を終端する中継事業者は通信内容を読み取れる場合があります。

[画像付きガイド（中国語）](docs/guide.md) · [Android](android/java/com/xiaoyu/codexmobile/MainActivity.java) · [ブリッジ](server.js) · [会話の同期](lib/thread-store.js) · [ビルドとテスト](docs/build.md) · [第三者ライセンス](THIRD_PARTY_NOTICES.md)

画面例は Android 14 エミュレーターと架空データによるものです。OpenAI 公式の製品ではありません。自作コードは [MIT ライセンス](LICENSE) に従い、著作権表示と許諾文の保持を条件に商用利用、変更、再配布が可能です。
