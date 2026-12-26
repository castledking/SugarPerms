<p align="center">
  <img alt="SugarPerms" width=100% src="https://castled.codes/assets/sugarperms-banner.png?v=1">
</p>

<p align="center">
  <a href="https://discord.com/invite/pCKdCX6nYr"><img alt="Discord" src="https://img.shields.io/badge/Discord-Community-5865F2?style=for-the-badge&logo=discord&logoColor=white"></a>
  <a href="https://castled.codes"><img alt="CASTLED CODEX" src="https://castled.codes/assets/logo-banner.png" width="140" height="35"></a>
</p>

Manage permissions on a classic Minecraft server with the same groups, inheritance and temporary nodes you use on modern servers.

SugarPerms is an independent, MIT-licensed fork of [LuckPerms](https://github.com/LuckPerms/LuckPerms). The first experimental server mod targets **Beta 1.7.3 with Babric**. A separate Bukkit build keeps the LuckPerms API and plugin identity for modern servers including Sugarcane.

> **In development.** No files have been released on Modrinth yet. The compatibility matrix lists the combinations tested so far.

## On a Beta server

- Use the server console to manage permissions with `lp` commands.
- Add [RetroCommands](https://modrinth.com/mod/retrocommands) to restrict selected commands and their aliases while preserving native operator checks.
- With [SugarTab](https://modrinth.com/mod/sugartab), use `/stsync 2` to keep visible command names up to date for one minute.
- Apply existing GriefPrevention3D command nodes without giving the permissions provider control of claim ownership.

## Before you install

Use a test world and back up your permissions data. The Babric build runs on the dedicated server. Use Java 17 or newer for the base mod and Java 21 with RetroCommands 0.8.4. Keep Beta name-based identities separate from verified accounts. Install only one LuckPerms provider.

Check the [compatibility matrix](https://github.com/castledking/SugarPerms/blob/main/docs/compatibility.md) for tested combinations and current limitations. Other legacy versions and loaders are still under investigation.

[Setup and examples](https://github.com/castledking/SugarPerms#try-the-beta-server) · [Source](https://github.com/castledking/SugarPerms) · [Report a problem](https://github.com/castledking/SugarPerms/issues)
