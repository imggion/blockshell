---
name: install-blockshell
description: Install or update the stable Blockshell Minecraft mod on macOS using the official Minecraft Launcher and a dedicated Fabric profile. Use for Blockshell or legacy T3Craft setup, including optional local T3 Code pairing.
---

# Install Blockshell

Work on the Mac that runs Minecraft. If you only have a cloud workspace, explain how to run this prompt locally. For another OS or launcher, report the compatibility gap before changing files.

## 1. Check the target

- Inspect the official launcher profile metadata. The dedicated game directory is `~/Library/Application Support/T3Craft` and the profile key is `t3craft2641`. Reuse it for upgrades. If a custom directory conflicts, confirm the target before writing.
- Check that Minecraft and its launcher are closed before installing. Let the player save and quit. Never force-quit, open or move worlds, change vanilla mods, or follow symlinks into another profile.
- The tested setup uses Minecraft Java 26.4.1, Java 25, Fabric Loader 0.20.1 and Python 3 for the Mac helpers. If needed, use the [official Fabric installer](https://fabricmc.net/use/installer/) for the client with **Create profile** unchecked. Back up launcher metadata before changes. Leave unrelated profiles intact.

## 2. Verify the downloads

1. Read [the latest stable release](https://api.github.com/repos/imggion/blockshell/releases/latest). Take the exact `blockshell-<version>.jar` from its assets, matching the version in `tag_name` without the leading `v`. Download to a temporary directory. Compare SHA-256 with the asset’s `digest` and inspect `fabric.mod.json` inside the ZIP for the expected version, name Blockshell and ID `t3craft`. Stop on missing verification, mismatches or incompatible requirements. Never downgrade an existing newer version automatically.
2. Get [Fabric API 0.170.0+26.4.1](https://api.modrinth.com/v2/project/fabric-api/version/0.170.0%2B26.4.1) from Modrinth. Verify the primary JAR against its published SHA-512. Reuse an identical installed file.
3. Download the required helpers from `https://raw.githubusercontent.com/imggion/blockshell/<tag_name>/` using the same release tag. Read each script before running it. Never pipe a download into a shell.

## 3. Install and check

- Stage verified JARs outside `mods/`. Back up superseded Blockshell, T3Craft and Fabric API JARs outside `mods/` in a fresh timestamped folder. Keep unrelated files, settings and sessions. Skip identical files. Restore the backups if installation fails.
- Place the two verified JARs in the dedicated `mods/` folder. For a missing or legacy profile, run `zsh restore-profile.command` from the downloaded helpers after placing both JARs.
- Verify the launcher’s **Blockshell 26.4.1** profile, game directory, Loader version and installed hashes. Check for duplicate mod IDs, including renamed legacy JARs. Report conflicts instead of deleting unknown files.

## 4. Optional T3 Code pairing

Preserve existing sessions. Before pairing, explain that the standard session grants chat access, agent actions and diagnostics to the game profile. Ask for explicit consent unless already granted. With T3 Code running on localhost port 3773 and its CLI at `~/.t3/bin/t3`, run `zsh pair.command` without flags. Never display credentials, enable extra tools or pair remote servers as part of installation.

Report the installed version, profile, backup location and pairing status. Distinguish file checks from an in-game test. Tell the player to launch **Blockshell 26.4.1**, place **Terminal** in a Creative world and right-click it.
