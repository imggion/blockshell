<div align="center">
  <img src="src/main/resources/assets/t3craft/icon.png" alt="Blockshell Phosphor terminal" width="180">
  <h1>Blockshell</h1>
  <p><strong>Place a block. Right-click. Talk to your coding agents.</strong></p>
  <p>
    <a href="https://github.com/imggion/blockshell/releases/latest"><img src="https://img.shields.io/github/v/release/imggion/blockshell?style=flat-square&amp;color=28a878" alt="Latest release"></a>
    <img src="https://img.shields.io/badge/Minecraft-26.4.1-538b40?style=flat-square" alt="Minecraft 26.4.1">
    <img src="https://img.shields.io/badge/Fabric-0.20.1-8c7963?style=flat-square" alt="Fabric Loader 0.20.1">
    <img src="https://img.shields.io/badge/Java-25-e76f24?style=flat-square" alt="Java 25">
    <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-4769bc?style=flat-square" alt="MIT license"></a>
  </p>
  <p>
    A placeable computer for Minecraft Java Edition.<br>
    Chat with Codex and Claude Code through <a href="https://t3.codes">T3 Code</a> in a native Minecraft screen.
  </p>
</div>

## Contents

- [Why Blockshell](#why-blockshell)
- [Install](#install)
- [Quick start](#quick-start)
- [Preview](#preview)
- [Contributing](#contributing)
- [License](#license)

## Why Blockshell

Keep playing while an agent works. Minecraft can notify you when a thread needs attention.
Right-click the desk to read code, view screenshots, approve a request or queue a reply.
Use **F7** to switch between local projects and paired T3 Connect servers.

## Install

Tested on macOS with Minecraft Java 26.4.1, Java 25 and T3 Code Nightly.

1. Create a dedicated [Fabric](https://fabricmc.net/use/installer/) profile with Loader 0.20.1. Set its game directory to `~/Library/Application Support/T3Craft` for the pairing script.
2. Put [Fabric API 0.170.0+26.4.1](https://modrinth.com/mod/fabric-api/versions?g=26.4.1) and the [latest Blockshell JAR](https://github.com/imggion/blockshell/releases/latest) in that profile’s `mods` folder. Remove older Blockshell or T3Craft JARs first.
3. Start T3 Code on port 3773. With its CLI installed at `~/.t3/bin/t3`, download and review [pair.command](pair.command), then run `zsh pair.command` from its folder.

Only install trusted mods in this profile. Pairing grants access to your T3 chats, agent actions and diagnostics. Keep `config/t3craft.session` and `Connect/` private.

## Quick start

1. Open a Creative world, find **Terminal** in the inventory and place it.
2. Right-click the desk and select a thread, or click **+** to choose a project.
3. Pick a model and press **Enter** to send. **Shift+Enter** adds a line. **Esc** returns to the game.

## Preview

![Blockshell showing a sample remote chat in the Quartz theme](docs/assets/terminal.png)

## Contributing

Use JDK 25. The client test runs in a temporary world with sample conversations.

```sh
./gradlew build
./gradlew runClientGameTest
```

The JAR is in `build/libs/`. Bug reports and pull requests are welcome.

## License

[MIT](LICENSE) © 2026 imggion. Bundled libraries and fonts retain their [own licenses](src/main/resources).
