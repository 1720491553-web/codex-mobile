[简体中文](README.md) · **English** · [日本語](README.ja.md)

<p align="center"><img src="codex-cloud.png" width="88" alt="Codex Remote cloud icon"></p>
<h1 align="center">Codex Remote</h1>
<p align="center">Continue a Codex conversation from your Android phone, follow a task as it runs, and download the finished files.</p>
<p align="center">v1.8.0 · Android 8.0+ · Windows · <a href="LICENSE">MIT</a></p>

[Android APK · 384 KiB](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/CodexRemote-v1.8.0.apk) · [Windows Skill with bridge](https://github.com/1720491553-web/codex-mobile/releases/download/v1.8.0/codex-mobile-skill-v1.8.0.zip) · [Release and checksums](https://github.com/1720491553-web/codex-mobile/releases/tag/v1.8.0)

## Who is this for?

If you already use Codex on Windows, including with a custom API endpoint or compatible model provider, you can pair your phone with that PC. This is especially useful if you lack a convenient mobile connection to your desktop. The Android app needs no separate ChatGPT sign-in or copy of your model API key. Your desktop configuration determines model access, availability and billing. This community project supplies no accounts or model credits.

> [!IMPORTANT]
> **Cross-network access in v1.8.0 is currently unavailable.** Use a trusted local network. The next release is being rebuilt around LAN first, then WebRTC peer-to-peer, with an optional self-hosted relay disabled by default. These changes are not part of the v1.8.0 downloads.

![Android home, conversation, file preview and light settings with fictional data](docs/images/overview.png)

## One Skill and one native Android app

1. Make sure Codex works on Windows with your provider and supports `app-server`. Use Node.js 24.x with built-in SQLite. Extract the full `codex-mobile` folder into `%USERPROFILE%\.codex\skills\`. Preserve existing local settings. Double-click `start.cmd` and keep the window open.
2. On the PC, open the [local pairing page](http://127.0.0.1:8788/pair) and select the network adapter reachable from your phone. Connect the phone to the same trusted network. The PC can use Ethernet.
3. Install the signed APK. Scan the QR code in the app, paste the link copied from the pairing page or choose a screenshot for local recognition. Keep pairing links and images private. They grant access to your PC.

## What you can do

- Search conversations by title or project. Rename or archive a conversation. Archives sync both ways and are read-only on mobile.
- Set a model and reasoning effort for each conversation with a slider. Defaults for new conversations are separate.
- Follow streaming responses, commands and progress. Copy, quote, share or listen to replies. Use system dictation and per-conversation drafts.
- Upload photos and files up to 11 MiB each. Preview text and images, filter the library and download the current turn’s artifacts.
- Browse plug-ins, skills and MCP tools. Add requests to a draft for review. Execution depends on the desktop setup and permissions.
- Choose light, dark or system appearance. Pin up to two shortcuts to the bottom bar.

## What travels where?

A **model API provider** handles calls from desktop Codex to a model. A **network relay** would connect your phone to the desktop. Changing phone connectivity does not replace your model provider. LAN uses HTTP and requires a trusted network. Never expose ports 8787 or 8788 to the public internet. Planned WebRTC connections may use STUN for address discovery. Some carriers and firewalls prevent direct connections. A relay operator may see data if it terminates HTTPS.

[Illustrated guide in Chinese](docs/guide.md) · [Native Android](android/java/com/xiaoyu/codexmobile/MainActivity.java) · [Desktop bridge](server.js) · [Session sync](lib/thread-store.js) · [Build and test](docs/build.md) · [Third-party notices](THIRD_PARTY_NOTICES.md)

UI screenshots use an isolated Android 14 emulator and fictional data. This is an independent community project, unaffiliated with OpenAI. The [MIT license](LICENSE) permits commercial use, modification and redistribution with its copyright and permission notice.
