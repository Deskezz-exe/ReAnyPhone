<div align="center">

<img src="docs/images/logo.png" width="120" alt="ReAnyPhone logo">

# ReAnyPhone

**AI agents that live on your Android phone.**<br>
Linux inside an app, no root: the agent edits video, makes pictures, writes code and text, and builds websites right on the device.

[![Latest release](https://img.shields.io/github/v/release/Deskezz-exe/ReAnyPhone?include_prereleases&label=download&color=F5741C)](https://github.com/Deskezz-exe/ReAnyPhone/releases/latest)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![arm64](https://img.shields.io/badge/CPU-arm64-555)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
[![Instagram @deskezz.exe](https://img.shields.io/badge/Instagram-@deskezz.exe-E4405F?logo=instagram&logoColor=white)](https://www.instagram.com/deskezz.exe/)

**English** · [Русский](README.ru.md)

<img src="docs/images/home.png" width="860" alt="ReAnyPhone home screen with agents, speech models and tools">

</div>

## What it is

ReAnyPhone is an Android app that sets up a small Debian system inside itself (through proot, no root needed) and runs a coding agent in it. The agent has a real Linux shell with Node.js, Python, ffmpeg and ImageMagick, so it can do whatever the phone's hardware can: cut a video, convert pictures, write and run code, make a website and show it in the browser.

Everything runs on the phone. The agent talks to its AI model over the internet, but your files, the tools and the work itself stay on the device.

## What it can do

| Feature | What you get |
|---|---|
| **Three agents** | [OpenCode](https://opencode.ai), [Claude Code](https://www.anthropic.com/claude-code) and [Codex](https://openai.com/codex). Install the ones you want and remove them with a long press. Each one is updated to its latest version. |
| **Easy controls** | Each agent runs in its own terminal, with simple controls around it: an input field with the microphone, keys for Esc and the arrows, a **/** key for the agent's commands, files to attach, the model and effort. The side panel keeps each agent's chats by folder and lists its MCP servers and plugins: switch them on and off, remove them, add new ones. |
| **Voice input** | Tap the microphone and speak. Speech is recognised on the phone, without the internet: **GigaAM** for Russian and English, **Whisper** for other languages. |
| **Your phone's files** | One switch lets the agent see Download, DCIM, Movies and the other shared folders. Turn it off and the agent only sees its own workspace. |
| **Linux terminal** | A full terminal with Esc, Tab, arrows and the microphone in its bar. Install anything with `apt`, `npm` or `pip`. |
| **Programs get icons** | A program you install from the terminal shows up on the home screen by itself. Tap it to run it, hold it to hide it. |
| **Works in the background** | The agent keeps working while you use other apps or the screen is off. Settings show what Android needs to allow for that. |
| **Files** | A simple file manager for the agent's workspace: add files from the phone, save results back, share, rename, delete. |
| **Memory and cleanup** | A meter shows how much memory is in use, and **Optimize** lists what runs inside so you can stop a command that hangs. Cleanup removes only caches that programs download again when needed. |
| **Updates** | The app finds new versions on GitHub and installs them for you. |
| **English and Russian** | Follows the phone's language, or pick one in Settings. |

<div align="center">

<img src="docs/images/opencode.png" width="860" alt="OpenCode open in ReAnyPhone with the phone files switch at the top">

*OpenCode with the phone files switch at the top and the microphone at the bottom.*

<img src="docs/images/mic.gif" width="860" alt="Speaking into the microphone puts the text into the agent's input field">

*Tap the microphone, speak, and the words land in the input field. Recognised on the phone by GigaAM.*

<img src="docs/images/terminal.gif" width="860" alt="Installing http-server in the terminal makes its icon appear on the home screen">

*`npm i -g http-server` in the terminal, and the program gets its own icon.*

</div>

## Quick start

1. Download `ReAnyPhone-*.apk` from the [latest release](https://github.com/Deskezz-exe/ReAnyPhone/releases/latest).
2. Open it. Android will ask you to allow installing apps from your browser or file manager: allow it.
3. Start ReAnyPhone and tap **Install**. It downloads about 850 MB: Linux, OpenCode and the GigaAM speech model. Wi‑Fi is a good idea.
4. When the home screen opens, tap **OpenCode**. It can start right away with its free models, or connect your own provider.
5. Want another agent? Tap its icon on the home screen and it installs. Claude Code and Codex sign in through your browser.

Tip: in **Settings → Working in the background**, allow ReAnyPhone to run without battery restrictions, so Android does not stop a long task.

## Requirements

- Android 8.0 or newer.
- A 64-bit ARM processor (arm64-v8a). Almost every phone from recent years has one.
- About 3 GB of free space to start; more for your projects and extra agents.
- The more RAM, the better. The memory meter shows how much is free.

## Tested on

| Device | Chip | Android |
|---|---|---|
| Xiaomi Mi Pad 6 | Snapdragon 870 | 14 |

Ran it on another device? Open an issue with the model and how it went, and it goes on this list.

## FAQ

**Does it need root?**<br>
No. Linux runs inside the app through proot.

**Is it free?**<br>
The app is free and open source. The agents use AI models: some are free, others need an account or an API key with the provider.

**Where are my files?**<br>
The agent works in `/root/workspace`, which you can browse in **Files**. With the phone files switch on, the phone's shared storage is at `/sdcard`.

**Why not in Google Play?**<br>
The app is distributed through GitHub releases and updates itself from there.

**Something broke. What now?**<br>
Open an [issue](https://github.com/Deskezz-exe/ReAnyPhone/issues) and say what you did and what you saw.

## Under the hood

- [proot](https://proot-me.github.io/) and [Debian](https://www.debian.org/) for Linux
- [Node.js](https://nodejs.org/), [Bun](https://bun.sh/), [pnpm](https://pnpm.io/), Python, ffmpeg, ImageMagick
- [xterm.js](https://xtermjs.org/) for the terminal
- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) with [GigaAM](https://github.com/salute-developers/GigaAM), and [whisper.cpp](https://github.com/ggml-org/whisper.cpp) for speech
- Kotlin and Jetpack Compose for the app

The agents, their names and logos belong to their owners. ReAnyPhone is not affiliated with OpenCode, Anthropic or OpenAI.

## Author

Made by **Deskezz**. News, demos and what the agents make on a phone: [Instagram @deskezz.exe](https://www.instagram.com/deskezz.exe/).

## License

[MIT](LICENSE)
