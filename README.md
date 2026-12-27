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
- [Install with an Agent](#install-with-an-agent)
- [Manual install](#install)
- [Quick start](#quick-start)
- [Preview](#preview)
- [Contributing](#contributing)
- [Acknowledgments](#acknowledgments)
- [License](#license)

## Why Blockshell

Keep playing while an agent works. Minecraft can notify you when a thread needs attention.
Type `/t3code` anywhere or right-click the desk to read code, view screenshots, approve a request or queue a reply.
Use **F7** to switch between local projects and paired T3 Connect servers.

## Install with an Agent

Copy this prompt into a coding agent with terminal access on your Mac, such as Codex or Claude Code.

```text
Install or update Blockshell on this Mac using the latest stable GitHub release.
Fetch and follow the installation guide at
https://raw.githubusercontent.com/imggion/blockshell/main/skills/install-blockshell/SKILL.md
Use a dedicated Fabric profile, preserve my worlds and verify the installed files.
Ask me before pairing T3 Code. Tell me which profile to launch when you're done.
```

[Read the installation skill](skills/install-blockshell/SKILL.md) · [Install manually](#install)

## Install

Tested on macOS with Minecraft Java 26.4.1, Java 25 and T3 Code Nightly.

1. Create a dedicated [Fabric](https://fabricmc.net/use/installer/) profile with Loader 0.20.1. Set its game directory to `~/Library/Application Support/T3Craft` for the pairing script.
2. Put [Fabric API 0.170.0+26.4.1](https://modrinth.com/mod/fabric-api/versions?g=26.4.1) and the [latest Blockshell JAR](https://github.com/imggion/blockshell/releases/latest) in that profile’s `mods` folder. Remove older Blockshell or T3Craft JARs first.
3. Start T3 Code on port 3773. With its CLI installed at `~/.t3/bin/t3`, download and review [pair.command](pair.command), then run `zsh pair.command` from its folder.

Only install trusted mods in this profile. Pairing grants access to your T3 chats, agent actions and diagnostics. Keep `config/t3craft.session` and `Connect/` private.

## Quick start

1. Join a world and type **`/t3code`** to open the Terminal from anywhere. No crafting, cheats or operator permissions are required; spectator mode is excluded.
2. Select a thread, or click **+** to choose a project.
3. Pick a model and press **Enter** to send. **Shift+Enter** adds a line. **Esc** returns to the game.

You can also place a **Terminal** block and right-click the desk. Find it in the Creative inventory or craft it in Survival:

```text
    Glass
Iron Redstone Iron
Plank Plank Plank
```

The block and `/t3code` share your T3 session. Neither pauses the game.

## Preview

These screenshots use sample data. Select an image to see it at full size.

<table>
  <tr>
    <td width="50%" valign="top">
      <strong>Place the Terminal</strong><br>
      <a href="docs/assets/desk.png"><img src="docs/assets/desk.png" alt="A wooden desk with a computer, keyboard and mouse in a Minecraft world" width="100%"></a>
    </td>
    <td width="50%" valign="top">
      <strong>Right-click to chat</strong><br>
      <a href="docs/assets/terminal.png"><img src="docs/assets/terminal.png" alt="A remote conversation with a code block and model selector" width="100%"></a>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <strong>Choose a project</strong><br>
      <a href="docs/assets/projects.png"><img src="docs/assets/projects.png" alt="The project picker with search, server filters and keyboard shortcuts" width="100%"></a>
    </td>
    <td width="50%" valign="top">
      <strong>View images in chat</strong><br>
      <a href="docs/assets/inline-image.png"><img src="docs/assets/inline-image.png" alt="A screenshot of the Terminal inside a message with an Open button" width="100%"></a>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <strong>Browse pull requests</strong><br>
      <a href="docs/assets/pull-requests.png"><img src="docs/assets/pull-requests.png" alt="Authored and other pull requests with additions and deletions" width="100%"></a>
    </td>
    <td width="50%" valign="top">
      <strong>Track usage</strong><br>
      <a href="docs/assets/usage.png"><img src="docs/assets/usage.png" alt="Estimated daily API costs, token counts and a breakdown by model" width="100%"></a>
    </td>
  </tr>
</table>

## Contributing

Use JDK 25. The client test runs in a temporary world with sample conversations.

```sh
./gradlew build
./gradlew runClientGameTest
```

The JAR is in `build/libs/`. Bug reports and pull requests are welcome.

## Acknowledgments

Blockshell is an independent, community-built Minecraft mod that brings [T3 Code](https://github.com/pingdotgg/t3code) into the game through a native interface.

Some interaction patterns, visual conventions and protocol implementations are inspired by or adapted from T3 Code, which is distributed under the [MIT License](https://github.com/pingdotgg/t3code/blob/main/LICENSE).

Special thanks to the T3 Code team and contributors for building the tools that made Blockshell possible.

Blockshell is not affiliated with, endorsed by, or sponsored by T3 Tools Inc., Mojang Studios, Microsoft, OpenAI or Anthropic.

## License

[MIT](LICENSE) © 2026 imggion.

Third-party components retain their respective licenses. See [Third-party notices](THIRD_PARTY_NOTICES.md).
