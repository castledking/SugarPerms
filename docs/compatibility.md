# Compatibility and architecture

## Evidence

| Platform | Adapter and scope | Evidence |
| --- | --- | --- |
| Babric b1.7.3, Fabric Loader 0.19.3 | Dedicated server, Java 17 bytecode, standalone LuckPerms engine | Boot, console and shutdown on Java 17 without optional mods |
| Babric with RetroCommands 0.8.4 | Java 21, targeted Brigadier requirements, visible roots, redirect aliases, opt-in synthetic restrictions | Two simultaneous protocol 14 clients, live updates, world-specific group wildcard, temporary grant, expiry, denial, operator preservation, H2 restart |
| Babric with RetroAPI standalone 0.5.7 | Same dispatcher interface, version-gated | Boot only. RetroAPI requires a matching modded client and rejected the vanilla test client |
| Babric with GP3D 19.3.9 and a 20.0.0 development build | Separate test, GP3D canonical command operation and staff permission lookup | Two clients, explicit claimslist denial including an alias, second player retained access, restart |
| Beta Fabric Permissions API subset | Source adapter for player checks, options, defaults and registration | Unit tests plus live permission checks through the RetroCommands and GP3D adapters |
| SugarTab Beta | Optional chat label snapshots with live replacements, capped at eight 90-character lines | Real Babric and Ornithe Beta clients connected to Babric with RetroCommands. Both removed and restored whoami in an open list on denial and reset |
| Sugarcane 26.4.1 | Upstream Bukkit/Folia, SugarTab 1.12.2 Ornithe, ViaVersion 5.13.3 snapshot, ViaBackwards 5.13.2, ViaRewind installed | Connected real client. A non-op's open list updated on live LP grant and explicit denial. Alias, plugin hiding, region-owned arguments, descriptions, op/deop, items and parse errors passed |
| Bukkit Legacy | Unmodified upstream platform | Built only |
| Project Poseidon 1.1.12 | Beta Bukkit plugin, Java 8 or newer. Tried on 8, 11 and 17 | Two simultaneous protocol 14 clients: grants, denials, defaults, child permissions, broadcasts, groups, wildcards, world context, temporary grants, attachments, operators on and off, synthetic command permissions, H2 restart, `/reload`, refusal without a database |
| Project Poseidon V2 2.0.0-rc-5 | Same jar, Java 25 | Same checks |
| UberBukkit 2.0.2 | Same jar, Java 8 or newer. Tried on 8 and 17 | Same checks, protocol 14 clients only |
| CraftBukkit b1092 for Beta 1.7.3 | Same jar, Java 8 or newer. Tried on 8 and 21 | Same checks. No pre-login event exists in offline mode, see below |
| Beta Bukkit with GP3D 19.3.9 | GP3D's own `griefprevention.*` nodes | On all four servers: denied claimslist including an alias, second player kept access |
| Beta Bukkit with the SugarTab companion | `/stsync 1` once, `/stsync 2` live | On all four servers: denials and grants updated the list of the player who asked and nobody else. Real Babric and Ornithe clients followed them on Poseidon 1.1.12 |
| CraftBukkit 1060 and older, other Beta versions | Written against the same API | Unverified. Builds before 1.7.3 have no permission attachments, so they can't be supported this way |
| Forge 1.7.2, 1.7.10, 1.8.9, 1.10.2 and 1.12.2 | One server mod for all of these loaders, Java 8 | Real servers with up to twelve simultaneous protocol clients: grants, denials, fallbacks, operators, `/execute`, aliases, groups, wildcards, tab completion, `/help`, temporary grants, world and game mode contexts, respawn, `/lp` for players and over RCON, the same account twice, H2 restart, refusal without permissions |
| Legacy Fabric, Ornithe (first and second generation of names) and Quilt, each on 1.7.2, 1.7.10, 1.8.9, 1.10.2 and 1.12.2 | Same jar, Java 8 or newer. Tried on 8 everywhere, and on 17, 21 and 25 with three servers each | Same checks |
| Legacy Fabric with its second generation of names, 1.8.9, 1.10.2 and 1.12.2 | Same jar | Same checks |
| Forge 1.6.4, and Legacy Fabric, Ornithe (first and second generation of names) and Quilt, each on 1.3.2, 1.4.7, 1.5.2 and 1.6.4 | Same jar, Java 8. Also tried on 17 (Legacy Fabric 1.6.4), 21 (Ornithe 1.5.2) and 25 (Quilt 1.4.7, Legacy Fabric 1.3.2) | Same checks, except for `/execute`, which is newer. The clients use the packet code of Mojang's own server |
| 1.4.2, 1.4.5, 1.4.6, 1.5.1, 1.6.1 and 1.6.2 | Same jar, one loader each | Same checks |
| Minecraft 1.7.4 to 1.12 between the versions above | The names of the game's classes are known for these too | Unverified |
| Forge with FTB Utilities 5.4.1.131, Paradigm 12.0.7 or ExtraCMDs 1.1.5 on 1.12.2, TpSetHome 1.0.0 on 1.7.10 and 1.12.2 | Permissions of their commands, Forge's permission API, API of LuckPerms | Two clients: grants, denials, fallbacks and operators for their commands. FTB Utilities keeps its ranks, and its chat follows a denial. Paradigm finds LuckPerms and uses it |
| Legacy Fabric with Yeth's TPA on 1.8.9 and 1.12.2, Repair Commands 1.0.3 on 1.7.10 and 1.12.2 | Permissions of their commands | Same for their commands |
| Alternate Current 1.9.0 on Ornithe 1.3.2, 1.4.7, 1.5.2 and 1.6.4, ClearLag 2.1.0.1 and Spawn N' Warps 1.7.0.7 on Forge 1.6.4 | Permissions of their commands | Same for their commands |
| Permission APIs of Forge (1.10.2, 1.12.2), Fabric (`me.lucko.fabric.api.permissions.v0`) and Legacy Fabric | Asked by a test mod | Set, denied, unset and options. Legacy Fabric API 1.11.1 on 1.8.9 and 1.12.2, 1.13.3 on 1.7.10. On Ornithe 1.12.2, API 1.25.0 with OSL 0.27.0 only was seen to use SugarPerms, as it doesn't register the test's command |
| Minecraft 1.3.1 | It ignores all commands of players who are no operators, before any command is asked | Not supported. 1.3.2 fixed this |
| Forge before 1.6.4 | Loads mods in another way and can't read classes for Java 8 | Not supported |
| Release versions before 1.3 | Commands are written into the server, and nothing can be asked | Not supported yet |
| Other upstream platforms, storage backends and web editor | Retained upstream implementations | No new end-to-end verification |

The GP3D and RetroCommands probes ran separately. Both frameworks intercept Beta chat commands. Combined dispatch order, older pre-Brigadier RetroCommands, arbitrary subcommands, hardcoded staff checks, redirects beyond a direct root, and arbitrary mod-owned argument values remain unverified. No global operator mutation is used.

## Upstream audit

The base is [LuckPerms aeeb949](https://github.com/LuckPerms/LuckPerms/commit/aeeb94944334df5a2ed14197a9df0dff0b349be8). The local mc-26.3 history brought signed duration changes, track and parent handling and chat completion. The later combined-meta-temp work adds inherited chat values and descending priority suggestions. Full upstream history stays reachable through main. Messages also keep their text now while LuckPerms loads new translations. Before, one that was sent in that moment showed only its key, mostly on the first start.

* The API module and common engine retain the data model, inheritance, caching, contexts, event bus, asynchronous storage and messaging. Babric loads the standalone jar through LuckPerms' isolated loader. The application provides an overridable directory and online identity snapshot. The public API reports the standalone platform. Beta console management uses the standard command executor.
* The server tick records dimension names. Checks query current cached data using the static contexts plus world. Storage loads asynchronously on join. Missing or loading players fail closed for managed checks. Disconnect and respawn retire the old player object. The API supports lookups by UUID. The standalone player adapter does not implement all modern platform subject methods.
* Modern Bukkit retains FoliaSchedulerAdapter and BukkitCommandListUpdater. Entity work goes through the entity scheduler, block senders use the region scheduler and console work uses the global scheduler. Command list refresh checks shutdown before scheduling. No Beta hooks run in this artifact. Sugarcane logged its existing PlayerLoginEvent warning with LuckPerms installed, so reconfiguration APIs were unavailable. Plugin hot reload and cross-region stress still need testing.
* The [Fabric Permissions API](https://github.com/lucko/fabric-permissions-api) is MIT licensed. The independent Beta subset uses its v0 package and common method names. It accepts a live server player as Object. It is not binary-compatible with modern game descriptors. The first defined provider result wins. An explicit false overrides a true fallback. Unknown online nodes use the caller's default. Options return cached metadata. Offline overloads and modern permission levels are pending.
* [RetroCommands](https://github.com/matthewperiut/retrocommands) declares CC0 and [RetroAPI](https://github.com/matthewperiut/retroapi) declares MIT in its mod metadata. Neither is bundled. The old CommandRegistry in these releases forwards into the same dispatcher. A return hook can only narrow canUse. The manual lookup and completion paths also check eligibility. SugarTab evaluates fresh player sources on the server thread once per second during an opt-in subscription. It sends changed labels only. It never receives permission records. Execution independently runs the dispatcher checks. This Beta transport has no argument or tooltip channel.
* GP3D's optional hook uses the existing griefprevention namespace after alias parsing. It applies to any GP3D version that has the methods it needs. If they are missing, the console says that griefprevention permissions have no effect. Explicit denials can restrict the command. Grants retain all GP3D ownership and staff checks. No synthetic claim ownership or privileges are created.

## Beta Bukkit

One jar covers the four servers above. It compiles the calculators and permissible classes of the modern Bukkit module unchanged, and replaces what Beta lacks: events, scheduler, sender, configuration and login handling.

* **Logins.** Poseidon V2 loads a player's data in its asynchronous pre-login event. Poseidon 1 and UberBukkit put the login on hold until the data is there, and other plugins can still refuse it. CraftBukkit has no pre-login event with `online-mode=false`, so the data loads during the login on the main thread, for up to five seconds. Use a local database there. If loading fails, the login is refused.
* **Commands without a permission.** `plugins/LuckPerms/commands.properties` can add one, either to single commands or with `command.*=auto`. The automatic node is `<plugin>.command.<command>` and covers aliases. It's granted to everyone until an explicit denial. The command keeps its own checks and its plugin stays in charge. A denial also applies to operators, who otherwise keep every permission they had. Commands with a permission of their own keep it, and entries for unknown commands are reported as unsupported in the log.
* **Limits.** Commands which plugins handle in a chat event, and commands of the server itself, can't be given a permission. `Server.broadcast(message, permission)` ignores the permission on Poseidon 1 and UberBukkit with or without this plugin. Plugins which edit permission attachments by reflection aren't followed. There is no support for the "Permissions" 2.x/3.x plugin API from before Bukkit had permissions. Economy, chat and placeholder bridges are not included.
* **Unverified.** Online mode and proxies, MySQL and other remote databases, messaging, and long-running servers.

## Forge, Legacy Fabric, Ornithe and Quilt

One jar for the dedicated servers of Minecraft 1.3.2 to 1.12.2, on Forge from 1.6.4. It finds the game's classes with a table of the names that each loader uses, and adds calls to them when they load: before a player is let in, when they join, respawn and leave, once per tick, and wherever the game asks a command if the sender may use it. If one of these places isn't there, the server doesn't start. If LuckPerms itself doesn't start, nobody can join.

* **Commands.** The game asks every command if the sender may use it, to run it, to list it and to complete it. A permission replaces the answer to that one question, so nobody becomes an operator. The permission is `minecraft.command.<name>` or `<mod id>.command.<name>` and covers aliases. If it isn't set, the command decides as before. Command blocks, the console and RCON are never restricted. `/execute` keeps the permissions of the player behind it.
* **Limits.** A command can check for operators once more while it runs, and mods can act on chat or clicks without a command. These checks stay as they are. Commands that a mod hides behind a class of another mod are named `unknown.command.<name>`, or after that mod.
* **Configuration.** `config/luckperms/commands.properties` switches this off (`synthetic-command-permissions=false`), limits it to some commands (without `command.*=auto`) or uses another permission (`command.home=mywarps.home`). Entries for commands that nobody registered are reported as unsupported in the log.
* **Permission APIs.** Forge's `PermissionAPI` asks SugarPerms first, and its own handler if nothing is set. So the defaults of mods and the ranks of FTB Utilities still work. The same goes for the API of Legacy Fabric. The Fabric Permissions API is included, without the types of the game in its methods: mods have to be compiled against this version of it. Forge lists the mod as `luckperms`, except on 1.6.4 and 1.7.2, and Fabric as `sugarperms`, which provides `luckperms`.
* **Legacy Fabric API.** Its versions before 1.10 have a permission API that needs a class from clients. SugarPerms logs a warning and goes on without it.
* **Before 1.7** the game has no ids for players. Everyone gets the one that later versions use in offline mode, made from the name, even if the server is in online mode. So permissions belong to a name there, as operator rights do, and survive an update to 1.7 only in offline mode. Capitals count: `Maple` and `maple` have separate permissions.
* **Chat before 1.6** is cut off after 119 characters, so `/lp` breaks longer lines, and suggests only as much as fits. The game itself doesn't take care of this for commands: from 1.3.2 to 1.5.2, pressing tab after a lone `/` disconnects anyone who may use most commands. Operators have this problem without SugarPerms too.
* **Players** keep the ids that the game gives them, which are based on names if the server is in offline mode. Contexts are `world`, `dimension-type` and `gamemode`.
* **Servers with Bukkit plugins.** On Forge servers that also run Bukkit plugins, this mod does nothing except for pointing at the Bukkit-Legacy jar. Neither is tested there.
* **Newer Java versions.** Minecraft 1.8.9 and 1.10.2 can't read from players on Java 17 and newer unless `server.properties` has `use-native-transport=false`. This isn't related to SugarPerms. Forge for these versions needs Java 8.
* **Unverified.** Online mode and proxies, remote databases, messaging, single player and long-running servers.

## Java 8

LuckPerms needs Java 11. Its engine has no real reason to, so SugarPerms compiles `common` for Java 8, which took a change of two calls. On Java 8 to 10 the server downloads Caffeine 2.9.3 and HikariCP 4.0.3 in place of the versions which need 11. Both are pinned by checksum. On Java 11 and newer nothing is different from upstream.

## Identity and migration

Beta keys are Java name UUIDs over UTF-8 `SugarPerms:beta:` plus the exact login name. Case changes yield separate IDs. The offline helper uses `OfflinePlayer:` and the authenticated adapter accepts an already verified UUID. The Babric path never selects either automatically. The Beta Bukkit plugin uses the same name-based keys by default. With `legacy-identity: auto` it only uses an account ID if the server runs in online mode and checked that login. Poseidon also looks up account IDs by name in offline mode, and UberBukkit has a list of names which skip the check. Neither proves who is playing, so neither is used. Shared username indexes are risky even with distinct UUIDs. Keep storage and messaging isolated by trust domain.

1. Stop writes and back up both databases, configurations and an LP export. Test restoration on an isolated copy.
2. Verify each old ID and each destination account independently. For Poseidon, verify the online authentication chain and exclude offline UUID fallbacks. Document a one-to-one mapping and resolve collisions manually. Leave uncertain entries untouched.
3. With messaging disabled on the copy, use explicit UUIDs in LP management commands. Recreate reviewed parents, permissions, metadata and contexts. Preserve absolute expiry and skip expired grants. Never match on display names alone.
4. Test an allowed user, a denied user and an unrelated user after restart. Compare effective permissions and audit records. Switch the backed-up store only after review. Roll back from the original snapshot on discrepancies.
