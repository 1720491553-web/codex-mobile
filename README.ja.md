[简体中文](README.md) · [English](README.en.md) · **日本語**

<p align="center"><img src="codex-cloud.png" width="82" alt="Codex Remote の雲のアイコン"></p>
<h1 align="center">Codex Remote</h1>
<p align="center">パソコンの Codex の続きを Android から。進捗の確認、追加の指示、成果物のダウンロードができます。</p>
<p align="center"><strong>v1.9.0</strong> · Android 8.0 以上 · Windows x64 · LAN と WebRTC による直接接続 · 任意の自前中継</p>

[汎用 APK 約 14 MB](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/CodexRemote-v1.9.0.apk) · [ARM64 版 約 4 MB](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/CodexRemote-v1.9.0-arm64-v8a.apk) · [Windows 用 Skill](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/codex-mobile-skill-v1.9.0.zip) · [プラグイン版](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/codex-mobile-plugin-v1.9.0.zip) · [リリース一覧](https://github.com/1720491553-web/codex-mobile/releases/tag/v1.9.0)

パソコンですでに Codex を使っていて、外出先から作業を確認したい方のための軽量なネイティブアプリです。パソコンに設定済みの互換 API やモデルの中継サービスも引き続き利用できます。スマートフォンでの ChatGPT への追加ログインや API キーの再入力は不要です。利用できるモデル、上限、料金はパソコン側の契約に従います。このプロジェクトではアカウントや利用枠を提供していません。

> [!IMPORTANT]
> v1.8.0 の旧ネットワーク間接続は利用できません。**パソコンとスマートフォンを両方とも更新**し、新しいワンタイムコードを発行してください。v1.9.0 では WebRTC と任意の中継を使う方式に変わりました。

![初回の接続画面、会話ごとの設定、リアルタイム配信の状態](docs/images/overview.png)

## 初めて接続する

1. Windows x64 に app-server 対応の Codex と Node.js 24.x を用意します。パソコン用はどちらか一方を選びます。[Skill 版](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/codex-mobile-skill-v1.9.0.zip) にはブリッジ、依存ファイル、起動ツールが含まれます。[プラグイン版](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/codex-mobile-plugin-v1.9.0.zip) は同じ Skill をローカルのマーケットプレイス経由で登録します。対応する Codex CLI が必要です。`SKILL.md` だけでは接続できません。
2. ZIP を固定のフォルダーにすべて展開し、`install.cmd` をダブルクリックします。完了後に `start.cmd` を起動し、ウィンドウを開いたままにします。プラグイン版は展開したフォルダーを残してください。
3. パソコンのブラウザーで「v1.9.0」と「电脑已就绪」を確認します。通常は `127.0.0.1:8788/pair` です。旧版で作業中なら、新しいフォルダーの `start-parallel.cmd` を使います。専用のデータ領域を使い、接続ページは `127.0.0.1:8798/pair` になります。両方から同じ会話を同時に操作しないでください。
4. 「同一局域网」を選び、スマートフォンから接続できるネットワークを指定します。スマートフォンには APK を一つインストールします。機種が不明な場合やエミュレーターでは汎用版を選んでください。QR コードのスキャン、文字列の貼り付け、画像の読み取りに対応します。接続先を確認してから確定します。コードは最長 10 分間、1 回だけ有効です。
5. 右上のアイコンから「连接设置 → 高级连接信息」を開き、「实时推送」と表示されるか確認します。「兼容模式」と表示された場合はパソコン側のバージョンと起動先を確認してください。

## 外出先から使う

| 接続方法 | 手順と注意点 |
| --- | --- |
| LAN | 同じルーターに接続します。標準は HTTP なので、信頼できるネットワークでのみ使用してください。 |
| WebRTC | パソコンで「跨网直连」を選び、スマートフォンでコードを読み取ります。スマートフォンで生成した返信コードを同じパソコンの画面で確定します。直接接続には自宅の固定グローバル IP や中継サーバーは不要です。STUN にネットワークアドレスが伝わる場合があります。4G、5G、Wi-Fi から試せますが、NAT やファイアウォールによっては接続できません。回線の変更後は再度コードの交換が必要になることがあります。 |
| 自前の中継 | 初期設定では無効です。直接接続できないときや無人のパソコンを使うときの選択肢です。パソコンは WSS で外向きに接続し、スマートフォンは HTTPS で接続します。中継サーバーは転送内容を読めるため、自分で管理し信頼できるものを使用してください。 |

自動モードは LAN、利用可能な WebRTC の順に試します。許可した場合だけ中継を接続の調整やデータ転送に使います。パソコンのスリープを解除し、ブリッジを起動しておいてください。モデル API の中継と端末間の中継は別の機能です。

中継を使う場合は専用の Linux サーバー、ドメイン、SSH 接続、TCP 80 と 443 を用意します。Windows の `relay-setup.cmd` を開き、1 を選択して案内に従います。パソコンの接続ページで設定を取り込み、中継を含むコードを発行し、スマートフォンでドメインを確認して許可します。[Windows 用ツール](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/CodexRemote-Relay-v1.9.0.zip) · [Linux 用スクリプト](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/CodexRemote-Relay-v1.9.0.sh) · [図解（中国語）](docs/relay.md) · [オフライン版](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/CodexRemote-Relay-Guide-v1.9.0.html)

## 主な機能

- パソコン側で始めたタスクの保存済み進捗と、スマートフォンから始めたタスクの差分を表示します。配信が止まった場合は不足分を取得し、重複を取り除きます。表示中は取得可能になった更新を 1 秒以内に反映することを目標にしています。モデルの応答時間や実際の通信時間は環境によって変わります。
- 会話やプロジェクトの検索、名前の変更、アーカイブと復元に対応します。モデルと推論の強さは会話ごとに同期します。アーカイブ済みの会話やパソコンで実行中の会話は読み取り専用です。
- 下書きと添付を会話ごとに保持します。撮影、複数ファイルの選択、音声入力、コピー、引用、共有、読み上げに対応します。ライト、ダーク、システム連動を選べます。
- ライブラリで画像やテキストをプレビューし、今回の成果物をダウンロードできます。プラグイン、Skill、MCP、ウェブ検索の依頼は下書きに追加されます。実行はパソコンの設定と権限に依存します。

![独立した Android テスト環境でリアルタイム配信を確認する手順。データは架空の例です](docs/images/live.png)

OpenAI とは独立したコミュニティプロジェクトです。ペアリングするとスマートフォンから会話やファイルを操作できます。専用の作業フォルダーを使い、バックアップを保管してください。コードや設定を共有せず、管理用ポートとブリッジをインターネットに直接公開しないでください。

[パソコン側の導入](docs/desktop.md) · [ペアリング](docs/pairing.md) · [測定結果](docs/release-1.9.0.md) · [ビルド](docs/build.md) · [SHA256](https://github.com/1720491553-web/codex-mobile/releases/download/v1.9.0/SHA256SUMS.txt)

v1.9.0 以降の自作部分は [MIT + NO CLAUDE（MITNC-1.0）](LICENSE) に基づいてソースを公開しています。特定の主体を対象とする制限があります。[v1.8.0 の MIT 許諾](licenses/v1.8.0-MIT.txt)は維持されます。[第三者のライセンス](THIRD_PARTY_NOTICES.md)は個別に適用されます。
