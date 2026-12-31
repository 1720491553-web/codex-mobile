[简体中文](README.md) · **English** · [日本語](README.ja.md)

<p align="center"><img src="codex-cloud.png" width="82" alt="Codex Remote cloud icon"></p>
<h1 align="center">Codex Remote</h1>
<p align="center">Continue a Codex session from Android, follow the work on your PC and download the files it produces.</p>
<p align="center"><strong>v1.10.0</strong> · Native Android 8.0+ · Windows x64 · LAN and WebRTC · Optional self-hosted relay</p>

[Universal APK · about 14 MB](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-v1.10.0.apk) · [ARM64 APK · about 4 MB](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-v1.10.0-arm64-v8a.apk) · [Windows Skill](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/codex-mobile-skill-v1.10.0.zip) · [Windows plugin](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/codex-mobile-plugin-v1.10.0.zip) · [Release](https://github.com/1720491553-web/codex-mobile/releases/tag/v1.10.0)

If you already use Codex on a PC but lack a mobile remote control, this app connects to that PC. It also works with compatible API providers configured on your computer. No separate ChatGPT login or model key is required on your phone. Your existing provider determines access, usage limits and fees. This project supplies no model, account or credits.

> [!IMPORTANT]
> The v1.8.0 cross-network connection no longer works. Update **both devices** and generate a fresh one-time code. For v1.10.0, update the optional relay server as well. Older relays could read requests and responses between TLS connections. The new default keeps the content encrypted between phone and PC. Files now stay below the reply that created them. Old tunnel links cannot activate the new connection.

![Reply-specific artifacts, consent and encrypted relay status on Android](docs/images/overview.png)

## First connection

1. On Windows x64, prepare a working Codex installation with app-server support and Node.js 24.x. Choose **one** desktop ZIP. The [Skill](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/codex-mobile-skill-v1.10.0.zip) contains the bridge, dependencies and launchers. The [plugin](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/codex-mobile-plugin-v1.10.0.zip) registers the same Skill via a local marketplace and requires a Codex CLI with local plugin support. A single `SKILL.md` cannot start the bridge.
2. Extract the entire ZIP to a permanent folder. Double-click `install.cmd` and then `start.cmd`. Keep the console open. Keep the extracted plugin source in place. If an earlier bridge is busy, use `start-parallel.cmd` from the new folder. It preserves the old process and uses a separate data directory. Do not edit the same conversation from both instances.
3. Check the browser on the PC for **v1.10.0** and **电脑已就绪** (ready). The default pairing page is `127.0.0.1:8788/pair`, or `127.0.0.1:8798/pair` for parallel mode. Select **同一局域网** (LAN) and the adapter your phone can reach.
4. Install one APK. Use the universal build when unsure or using an emulator. Scan the code, paste it or import a QR image. Verify the computer address. Codes expire after ten minutes at most and work once. Under the avatar, open **连接设置 → 高级连接信息** and look for **实时推送** (live updates). **兼容模式** indicates a legacy bridge.

## Away from home

| Route | How it works |
| --- | --- |
| LAN | Connect directly on a trusted network. The LAN transport uses HTTP. |
| WebRTC | Choose **跨网直连** on the PC. Read its code on Android, generate the return code and confirm it on the same PC page. No fixed public home IP or hosted relay is required for a successful direct connection. STUN can see network addresses. NAT or firewalls may block direct access over 4G, 5G or Wi-Fi. A network change may require exchanging codes again. |
| Self-hosted relay | Off by default. Useful if direct connections fail or the PC will be unattended. The PC connects out over WSS. The phone uses HTTPS. E2E v1 protects pairing claims, requests, files and streaming responses. The relay sees traffic metadata. Only explicit legacy mode allows it to read content. There is no automatic downgrade. |

Auto mode prefers LAN, then available WebRTC. A relay can help negotiate or forward traffic only after you allow it. Keep the PC awake and the bridge running. The relay is separate from any model API provider you use.

For an optional relay, prepare a dedicated Linux server, a DNS name pointing to it, SSH access and TCP ports 80 and 443. Run `relay-setup.cmd` on Windows, select 1 and follow the prompts. Import the private configuration on the PC pairing page, create a new code with relay support and approve its domain on Android. [Setup assistant](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-Relay-v1.10.0.zip) · [Linux installer](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-Relay-v1.10.0.sh) · [Illustrated guide in Chinese](docs/relay.md) · [Offline guide](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/CodexRemote-Relay-Guide-v1.10.0.html)

## What you can do

- Follow saved progress on PC-started tasks and receive live deltas on phone-started tasks. The app retrieves missing events after a stall and filters duplicates. The foreground target is under one second from available output. Model generation and real network delays vary.
- Search by session or project, rename, archive and restore. Model choice and reasoning effort sync per conversation. Archived and busy desktop sessions are read-only.
- Keep drafts and attachments separate, take photos, pick multiple files, dictate, quote, copy, share and use system text-to-speech. Choose a light, dark or system theme.
- Preview images and text, filter the library and download artifacts under their original replies, including in archived history. Unmatched older files are listed separately. Browse plugins, Skills and MCP tools. Tool and web requests go into your draft and depend on the PC's configuration and permissions.

![Live update indicator in an isolated Android emulator with fictitious data](docs/images/live.png)

The remote connector contacts no external server by default. Configure a relay or STUN endpoint yourself before use. Saved connections can reconnect automatically. Your desktop Codex, model provider, optional tools and deployment utilities have their own network behavior. [Security and limitations](SECURITY.md) · [Implementation report](docs/implementation-1.10.0.md)

This independent community project is unaffiliated with OpenAI. Pairing grants access to local sessions and files. Use a dedicated workspace and keep backups. Keep codes and configuration private. Never expose bridge or management ports to the internet.

[Windows setup](docs/desktop.md) · [Pairing](docs/pairing.md) · [Test results](docs/release-1.10.0.md) · [Build](docs/build.md) · [Checksums](https://github.com/1720491553-web/codex-mobile/releases/download/v1.10.0/SHA256SUMS.txt)

The source is available under [MIT + NO CLAUDE (MITNC-1.0)](LICENSE) from v1.9.0, for inspection, use, modification and redistribution under its terms. Anthropic, Claude and covered affiliates and systems receive no license, including for training, distillation or evaluation. The software is provided as is, without warranty. You are responsible for deployment, data and costs. [The v1.8.0 MIT grant](licenses/v1.8.0-MIT.txt) remains in place. [Third-party licenses](THIRD_PARTY_NOTICES.md) apply separately.
