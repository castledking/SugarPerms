<p align="center">
  <img alt="SugarPerms" width=100% src="https://castled.codes/assets/sugarperms-banner.png?v=1">
</p>

<p align="center">
  <a href="https://castled.codes/sugarcane/"><img alt="Try Sugarcane" src="https://raw.githubusercontent.com/castledking/CASTLEDCODEX/main/docs/assets/buttons/sugarcane@2x.png" width="176" height="48"></a>
  <a href="https://github.com/castledking/SugarPerms/blob/main/docs/compatibility.md"><img alt="Read the Wiki" src="https://raw.githubusercontent.com/castledking/CASTLEDCODEX/main/docs/assets/buttons/wiki@2x.png" width="176" height="48"></a>
  <a href="https://discord.gg/D6CeVTtJpF"><img alt="Chat with us on Discord" src="https://raw.githubusercontent.com/castledking/CASTLEDCODEX/main/docs/assets/buttons/discord@2x.png" width="252" height="48"></a>
  <br>
  <a href="https://castled.codes">CASTLED CODEX</a>
</p>

Manage permissions on a classic Minecraft server with the same groups, inheritance and temporary nodes you use on modern servers.

SugarPerms is an independent, MIT-licensed fork of [LuckPerms](https://github.com/LuckPerms/LuckPerms). It adds servers that LuckPerms doesn't support:

- **Beta 1.7.3**: Babric, Project Poseidon, UberBukkit and CraftBukkit
- **Beta 1.7.3 to 1.12.2**: Ornithe and Quilt, with Legacy Fabric from 1.3.2 and Forge from 1.6.4, all with one jar

- **1.7.10 to 1.12.2**: Paper on Java 8

The Bukkit build keeps the LuckPerms API and plugin identity, and also runs on modern servers including Sugarcane.

> **In development.** No files have been released on Modrinth yet. The compatibility matrix lists the combinations tested so far.

## On a Beta 1.7.3 server with Babric or Bukkit

- Use the server console to manage permissions with `lp` commands.
- Add [RetroCommands](https://modrinth.com/mod/retrocommands) to restrict selected commands and their aliases while preserving native operator checks.
- With [SugarTab](https://modrinth.com/mod/sugartab), use `/stsync 2` to keep visible command names up to date for one minute.
- On Bukkit, a second plugin lets Essentials, WorldEdit, LWC and other plugins that ask the old Permissions plugin follow SugarPerms.
- Bring your old groups along: `lp import Permissions` and `lp import GroupManager` read the files of Permissions 2.x and of the GroupManager for Beta, also with separate worlds.
- Apply existing GriefPrevention3D command nodes without giving the permissions provider control of claim ownership.

## With Forge, Legacy Fabric, Ornithe or Quilt

- Every command has a permission, also those of mods. Give one command to a group without making anyone an operator, or take one away from operators.
- `/lp` suggests all permissions that exist on your server. Tab completion and `/help` only show what a player may use. Minecraft before 1.3 has neither.
- Mods that use Forge's permission API, LuckPerms itself or the permission API of Legacy Fabric get their answers from SugarPerms.
- On Beta 1.7.3 it works with [RetroCommands](https://modrinth.com/mod/retrocommands) too. GriefPrevention3D follows denied command nodes there and on 1.7.10.
- Players don't need to install anything.

## Before you install

Use a test world and back up your permissions data. The server builds run on dedicated servers. On Babric, use Java 17 or newer for the base mod and Java 21 with RetroCommands 0.8.4, which needs it everywhere. The other old servers can stay on Java 8. Keep Beta name-based identities separate from verified accounts. Install only one LuckPerms provider.

Check the [compatibility matrix](https://github.com/castledking/SugarPerms/blob/main/docs/compatibility.md) for tested combinations and current limitations. Beta before 1.7.3, 1.3.1 and Forge before 1.6.4 aren't supported.

[Setup and examples](https://github.com/castledking/SugarPerms#readme) · [Source](https://github.com/castledking/SugarPerms) · [Report a problem](https://github.com/castledking/SugarPerms/issues)
