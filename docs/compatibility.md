# Compatibility and architecture

## Evidence

| Platform | Adapter and scope | Evidence |
| --- | --- | --- |
| Babric b1.7.3, Fabric Loader 0.19.3 | Dedicated server, Java 17 bytecode, standalone LuckPerms engine | Boot, console and shutdown on Java 17 without optional mods |
| Babric with RetroCommands 0.8.4 | Java 21, targeted Brigadier requirements, visible roots, redirect aliases, opt-in synthetic restrictions | Two simultaneous protocol 14 clients, live updates, world-specific group wildcard, temporary grant, expiry, denial, operator preservation, H2 restart |
| Babric with RetroAPI standalone 0.5.7 | Same dispatcher interface, version-gated | Boot only. RetroAPI requires a matching modded client and rejected the vanilla test client |
| Babric with GP3D 19.3.9 | Separate test, GP3D canonical command operation and staff permission lookup | Two clients, explicit claimslist denial including an alias, second player retained access, restart |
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
| Ornithe Fabric/Quilt Beta through 1.12.2, Legacy Fabric 1.3–1.12.2, Forge 1.7.10–1.12.2 | Need target-specific game descriptors, lifecycle and command hooks | No release claim. Babric mixins must stay on the Babric server mapping |
| Other upstream platforms, storage backends and web editor | Retained upstream implementations | No new end-to-end verification |

The GP3D and RetroCommands probes ran separately. Both frameworks intercept Beta chat commands. Combined dispatch order, older pre-Brigadier RetroCommands, arbitrary subcommands, hardcoded staff checks, redirects beyond a direct root, and arbitrary mod-owned argument values remain unverified. No global operator mutation is used.

## Upstream audit

The base is [LuckPerms aeeb949](https://github.com/LuckPerms/LuckPerms/commit/aeeb94944334df5a2ed14197a9df0dff0b349be8). The local mc-26.3 history brought signed duration changes, track and parent handling and chat completion. The later combined-meta-temp work adds inherited chat values and descending priority suggestions. Full upstream history stays reachable through main.

* The API module and common engine retain the data model, inheritance, caching, contexts, event bus, asynchronous storage and messaging. Babric loads the standalone jar through LuckPerms' isolated loader. The application provides an overridable directory and online identity snapshot. The public API reports the standalone platform. Beta console management uses the standard command executor.
* The server tick records dimension names. Checks query current cached data using the static contexts plus world. Storage loads asynchronously on join. Missing or loading players fail closed for managed checks. Disconnect and respawn retire the old player object. The API supports lookups by UUID. The standalone player adapter does not implement all modern platform subject methods.
* Modern Bukkit retains FoliaSchedulerAdapter and BukkitCommandListUpdater. Entity work goes through the entity scheduler, block senders use the region scheduler and console work uses the global scheduler. Command list refresh checks shutdown before scheduling. No Beta hooks run in this artifact. Sugarcane logged its existing PlayerLoginEvent warning with LuckPerms installed, so reconfiguration APIs were unavailable. Plugin hot reload and cross-region stress still need testing.
* The [Fabric Permissions API](https://github.com/lucko/fabric-permissions-api) is MIT licensed. The independent Beta subset uses its v0 package and common method names. It accepts a live server player as Object. It is not binary-compatible with modern game descriptors. The first defined provider result wins. An explicit false overrides a true fallback. Unknown online nodes use the caller's default. Options return cached metadata. Offline overloads and modern permission levels are pending.
* [RetroCommands](https://github.com/matthewperiut/retrocommands) declares CC0 and [RetroAPI](https://github.com/matthewperiut/retroapi) declares MIT in its mod metadata. Neither is bundled. The old CommandRegistry in these releases forwards into the same dispatcher. A return hook can only narrow canUse. The manual lookup and completion paths also check eligibility. SugarTab evaluates fresh player sources on the server thread once per second during an opt-in subscription. It sends changed labels only. It never receives permission records. Execution independently runs the dispatcher checks. This Beta transport has no argument or tooltip channel.
* GP3D's optional hook uses the existing griefprevention namespace after alias parsing. Explicit denials can restrict the command. Grants retain all GP3D ownership and staff checks. No synthetic claim ownership or privileges are created.

## Beta Bukkit

One jar covers the four servers above. It compiles the calculators and permissible classes of the modern Bukkit module unchanged, and replaces what Beta lacks: events, scheduler, sender, configuration and login handling.

* **Logins.** Poseidon V2 loads a player's data in its asynchronous pre-login event. Poseidon 1 and UberBukkit put the login on hold until the data is there, and other plugins can still refuse it. CraftBukkit has no pre-login event with `online-mode=false`, so the data loads during the login on the main thread, for up to five seconds. Use a local database there. If loading fails, the login is refused.
* **Commands without a permission.** `plugins/LuckPerms/commands.properties` can add one, either to single commands or with `command.*=auto`. The automatic node is `<plugin>.command.<command>` and covers aliases. It's granted to everyone until an explicit denial. The command keeps its own checks and its plugin stays in charge. A denial also applies to operators, who otherwise keep every permission they had. Commands with a permission of their own keep it, and entries for unknown commands are reported as unsupported in the log.
* **Limits.** Commands which plugins handle in a chat event, and commands of the server itself, can't be given a permission. `Server.broadcast(message, permission)` ignores the permission on Poseidon 1 and UberBukkit with or without this plugin. Plugins which edit permission attachments by reflection aren't followed. There is no support for the "Permissions" 2.x/3.x plugin API from before Bukkit had permissions. Economy, chat and placeholder bridges are not included.
* **Unverified.** Online mode and proxies, MySQL and other remote databases, messaging, and long-running servers.

## Java 8

LuckPerms needs Java 11. Its engine has no real reason to, so SugarPerms compiles `common` for Java 8, which took a change of two calls. On Java 8 to 10 the server downloads Caffeine 2.9.3 and HikariCP 4.0.3 in place of the versions which need 11. Both are pinned by checksum. On Java 11 and newer nothing is different from upstream.

## Identity and migration

Beta keys are Java name UUIDs over UTF-8 `SugarPerms:beta:` plus the exact login name. Case changes yield separate IDs. The offline helper uses `OfflinePlayer:` and the authenticated adapter accepts an already verified UUID. The Babric path never selects either automatically. The Beta Bukkit plugin uses the same name-based keys by default. With `legacy-identity: auto` it only uses an account ID if the server runs in online mode and checked that login. Poseidon also looks up account IDs by name in offline mode, and UberBukkit has a list of names which skip the check. Neither proves who is playing, so neither is used. Shared username indexes are risky even with distinct UUIDs. Keep storage and messaging isolated by trust domain.

1. Stop writes and back up both databases, configurations and an LP export. Test restoration on an isolated copy.
2. Verify each old ID and each destination account independently. For Poseidon, verify the online authentication chain and exclude offline UUID fallbacks. Document a one-to-one mapping and resolve collisions manually. Leave uncertain entries untouched.
3. With messaging disabled on the copy, use explicit UUIDs in LP management commands. Recreate reviewed parents, permissions, metadata and contexts. Preserve absolute expiry and skip expired grants. Never match on display names alone.
4. Test an allowed user, a denied user and an unrelated user after restart. Compare effective permissions and audit records. Switch the backed-up store only after review. Roll back from the original snapshot on discrepancies.
