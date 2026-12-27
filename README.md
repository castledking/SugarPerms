![SugarPerms](https://castled.codes/assets/sugarperms-banner.png?v=1)

# SugarPerms

SugarPerms is an independent, MIT-licensed fork of [LuckPerms](https://github.com/LuckPerms/LuckPerms) for Minecraft servers. Its experimental additions are for old servers:

* **Beta 1.7.3**: Babric, and Bukkit servers such as Project Poseidon, UberBukkit and CraftBukkit
* **Beta 1.7.3 to 1.12.2**: Ornithe and Quilt, with Legacy Fabric from 1.3.2 and Forge from 1.6.4
* **1.7.10 to 1.12.2**: Paper, also on Java 8

Use the [compatibility matrix](docs/compatibility.md) to see what has been tried on real servers. The original [LuckPerms README](UPSTREAM.md), [MIT license](LICENSE.txt), upstream Git history and `net.luckperms.api` packages are preserved. Please report distribution issues [here](https://github.com/castledking/SugarPerms/issues).

## Beta 1.7.3 with Babric or Bukkit

### Babric

1. Use a private test world with Babric's **server** intermediary for Beta 1.7.3 and Fabric Loader 0.19.3. Use Java 17 for the base mod or Java 21 with RetroCommands 0.8.4.
2. Put the SugarPerms Babric jar in `mods/`. Remove other LuckPerms or Fabric Permissions API providers first. Allow the usual LuckPerms library downloads on first boot.
3. Run `lp info` in the **server console**. Configuration and the default H2 database live in `config/sugarperms/`. The dedicated server owns the terminal.
4. For per-command restrictions, install [RetroCommands 0.8.4 for Babric](https://modrinth.com/mod/retrocommands/version/uqzfitdL). Edit `config/sugarperms/commands.properties` and restart.

```properties
synthetic-command-permissions=true
command.whoami=auto
command.msg=chat.private
```

After Maple has joined, try these console commands.

```text
lp user Maple permission set retrocommands.command.whoami false
lp user Maple permission set chat.private false
lp user Maple permission unset chat.private
```

The second command blocks the registered redirects `/tell` and `/w` too. The third restores the native fallback. Existing operator and command requirements always apply. Only explicitly configured canonical roots participate. Use `/stsync 2` with [SugarTab](https://github.com/castledking/SugarTab) to subscribe to visible labels for one minute.

### Poseidon, UberBukkit and CraftBukkit

1. Any Java version from 8 works, so keep the one your server has (Poseidon V2 needs 25).
2. Put the SugarPerms Bukkit-Beta jar in `plugins/`, without another permission manager. Start the server and run `lp info` in the console.
3. Configuration and the default H2 database live in `plugins/LuckPerms/`. Plugins see ordinary Bukkit permissions.
4. Many Beta plugins have commands without a permission. `plugins/LuckPerms/commands.properties` can add one, so that you can take a command away from someone. Restart after editing it.

```properties
synthetic-command-permissions=true
# <plugin>.command.home
command.home=auto
# or every command without a permission
command.*=auto
```

Everyone keeps their access until you set a node to false.

Most Beta plugins, such as Essentials, WorldEdit and LWC, ask the old Permissions plugin instead of Bukkit. Remove `Permissions.jar` and put the SugarPerms PermissionsBridge-Beta jar in `plugins/` next to SugarPerms. Then they follow it too.

#### Keep your old groups

SugarPerms reads the files of **Permissions 2.x** and of the **GroupManager** for Beta. Leave them where they are, in `plugins/Permissions/` or `plugins/GroupManager/`, replace the old plugin as described above, and run one of these in the console:

```text
lp import Permissions
lp import GroupManager
```

Groups, players, prefixes and all other values come along, also if each world has its own. Everyone can do what they could before, even where the old plugin had other rules than SugarPerms. The console lists everything that couldn't be taken over. The files stay as they are, so you can start over. `--replace` replaces what SugarPerms has for these groups and players, otherwise the import adds to it.

It works on all other platforms of SugarPerms too, with the old folder next to its configuration. On a server that verifies accounts, a name in an old file doesn't prove who owns the account today, so these players are left out. If you trust the names, add `--accounts`. Permissions 3 isn't supported. More about it [here](docs/compatibility.md#import-of-old-files).

The [matrix](docs/compatibility.md#beta-bukkit) lists what was tried and what isn't supported.

### Player identity

**Beta identity matters.** A player who can sign in under someone else's name can use their name-based permissions. Keep unverified servers isolated from authenticated databases. See [identity and migration](docs/compatibility.md#identity-and-migration) before assigning privileges.

## Forge, Legacy Fabric, Ornithe and Quilt, Beta 1.7.3 to 1.12.2

1. Put the SugarPerms Legacy-Mods jar in the `mods/` folder of the **server**. One jar works for all of these loaders and versions. Players don't need it. Keep the Java version that your server has.
2. Start the server and run `lp info` in the console. Configuration and the default H2 database live in `config/luckperms/`.
3. Every command has a permission, also those of mods. Players who are no operators get a command with

```text
lp user Maple permission set minecraft.command.time true
lp group trusted permission set sethomemod.command.home true
```

The permission is `minecraft.command.<name>`, or `<mod id>.command.<name>` for a mod. `/lp` suggests all that exist. While nobody has set it, the command stays with whoever could use it before. True gives it to a player without making them an operator, and false takes it away from operators too. `config/luckperms/commands.properties` can switch this off, limit it to some commands or use other names.

Mods that ask Forge's permission API, the Fabric Permissions API, the one of Legacy Fabric API or LuckPerms itself get their answers from SugarPerms. The [matrix](docs/compatibility.md#forge-legacy-fabric-ornithe-and-quilt) lists what was tried.

**Up to 1.2.5**, on Ornithe and Quilt, commands are a part of the game, and only operators see what they answer. Commands of mods get permissions if they use RetroCommands or RetroAPI, as `retrocommands.command.<name>`. GriefPrevention3D follows denied `griefprevention.*` nodes. Commands of other mods stay as they are.

This mod stays off on servers that also run Bukkit plugins.

**Before 1.7** the game only knows players by their names. Someone who can sign in under another name gets the permissions that belong to it, just like operator rights there.

## Bukkit since 1.7.10

Choose the Bukkit jar for Sugarcane and for Paper since 1.8.8. Paper 1.7.10 needs Bukkit-Legacy. Both also run on Java 8, unlike those of LuckPerms. The [matrix](docs/compatibility.md#bukkit-servers-since-1710) lists the versions that were tried. The plugin keeps the LuckPerms name, API, service registrations and data path. Back up your configuration and database, stop the server, and install one provider. Neither is the one for [Beta](#poseidon-uberbukkit-and-craftbukkit).

## Build

Use JDK 25 and a full checkout including the upstream v5.5 tag.

```sh
./gradlew --configure-on-demand :common:test :standalone:test :legacy:test :babric:test sugarPermsDistribution
```

Separate jars go to `build/sugarperms/`. [CI](https://github.com/castledking/SugarPerms/actions/workflows/sugarperms.yml) builds each push and pull request, and starts [servers with old mod loaders](legacy-mods/lab/README.md) with the result. The labs for [Babric](babric/lab/README.md) and [Beta Bukkit](bukkit-beta/lab/README.md) need jars that can't be downloaded, so they run by hand.

* **LuckPerms updates**: every Monday, [a workflow](.github/workflows/upstream.yml) merges the current LuckPerms into the branch `upstream-merge`, tests it and opens an issue with the result. A maintainer decides when it goes to `main`. If files conflict, the workflow fails and names them. `.github/merge-upstream.sh` does the same merge locally.
* **Releases**: a tag with the version of the commit, such as `sugarperms-5.5.114`, tests and builds that commit and makes a draft release with checksums. A maintainer publishes it.
