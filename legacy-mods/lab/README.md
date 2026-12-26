# Lab for old mod loaders

Real servers for Forge, Legacy Fabric, Ornithe and Quilt, Minecraft Beta 1.7.3 to 1.12.2, and for Paper since 1.7.10, with real protocol clients. Each server runs in its own disposable folder on a loopback port and needs about 1 GB of memory. Use a disposable host.

You need Python 3.10, Node.js with `minecraft-protocol`, a Java 8 JDK, a JDK for Java 21 or newer as `java`, the built jar and an `eula.txt` that you have accepted.

```sh
./gradlew --configure-on-demand :legacy-mods:loader:shadowJar
npm install --prefix lab-node minecraft-protocol@1.68.0
JAVA=/path/to/jdk-8/bin/java
python3 legacy-mods/lab/servers.py --java $JAVA servers forge-1.12.2 ornithe2-1.8.9 lf-1.7.10

OPTIONS="--mod legacy-mods/loader/build/libs/LuckPerms-Legacy-Mods-*.jar --servers servers --eula eula.txt --node-modules lab-node/node_modules --java $JAVA"
python3 legacy-mods/lab/run.py $OPTIONS forge-1.12.2 ornithe2-1.8.9 lf-1.7.10
```

`run.py` checks SugarPerms by itself, in about a minute per server: grants and denials, fallbacks, operators, `/execute`, aliases, groups, wildcards, tab completion and `/help`, temporary permissions, contexts through a real portal, a respawn, `/lp` for players and over RCON, the same account joining twice, twelve players at once, a restart, and that nobody can join without permissions.

`early.py` has the checks for Beta 1.7.3 to 1.2.5, where players see little of what a command does and most of it is read from the log. `run.py` uses it for servers such as `ornithe2-b1.7.3`. For these versions, `servers.py` puts the first generation of names together from Ornithe's profile, as the installer leaves it out.

Minecraft before 1.7 has its own client in `OldBots.java`. Packets of these versions don't say how long they are, so it lets the code in the server's jar read them.

`mods.py` takes the same options and `--mods <folder>`, where it keeps the mods that it downloads. It checks the permission APIs of Forge, Fabric and Legacy Fabric with the small mod in `probe/`, and the commands of real mods. `--gp3d <folder>` adds the builds of GriefPrevention3D for old Fabric versions. Without a name of a check or a server it runs everything, which needs `forge-1.6.4`, `forge-1.7.10`, `forge-1.10.2`, `forge-1.12.2`, `lf-1.7.2`, `lf-1.7.10`, `lf-1.8.9`, `lf-1.10.2`, `lf-1.12.2`, `ornithe-1.3.2`, `ornithe-1.4.7`, `ornithe-1.5.2`, `ornithe-1.6.4`, `ornithe-1.7.10`, `ornithe2-b1.7.3`, `ornithe2-1.8.9`, `ornithe2-1.12.2` and `quilt-1.12.2`. GriefPrevention3D also needs `ornithe-b1.7.3`, `quilt-b1.7.3`, `ornithe2-1.7.10` and `quilt-1.7.10`.

`paper.py` takes the same options, with the Bukkit or the Bukkit-Legacy jar as `--mod`, and runs the checks of `run.py` on `paper-1.7.10`, `paper-1.8.8`, `paper-1.9.4`, `paper-1.10.2`, `paper-1.11.2` and `paper-1.12.2`. For Paper since 1.13 it has fewer checks, and they need the Java version of that server. The plugin in `probe/bukkit/` shows what others see through Bukkit: defaults, child permissions, attachments and broadcasts. With `--vault Vault.jar` another one asks through Vault.

GitHub runs all of this for each push to `main` and once a week, if the owner of the repository accepted the [EULA](https://aka.ms/MinecraftEULA) and set the variable `MINECRAFT_EULA` to `true`. Without it, the job is skipped.

`names.py` writes the table of names that the mod uses to find its way around the game.

## Trouble that isn't from SugarPerms

These also happen on the same servers without it. The scripts retry or avoid them.

* Forge for 1.6.4 only lets clients with Forge in. The client says that it is one.
* Beta 1.8 to 1.1 refuse an address that connects twice within five seconds. The clients use many of the addresses that a computer has for itself.
* Up to 1.2.5, players appear in the air and have to fall. Beta puts them on beaches or into the sea, where items and portals get lost. The check then tries again after a respawn.
* From 1.3.2 to 1.5.2, a list of commands with more than 119 characters disconnects the player who pressed tab. Operators get one with `/`.
* 1.3.2 always protects the spawn, and kicks players who don't touch the ground after 80 packets. `allow-flight=true` stops the latter.
* 1.3.2 only takes players through a portal who send a movement in every tick.
* Forge for 1.7.10 to 1.12.2 drops some players if several join in the same moment, and Forge for 1.8.9 can crash.
* Forge for 1.10.2 and 1.12.2 drops up to half of the clients without Forge while they join, if others are online.
* Minecraft 1.7 can forget the first connection after a start. The client waits for 30 seconds.
* Ornithe has two versions of Log4j up to 1.12.2. The path of the server's folder decides which one is used, and with the wrong one it doesn't start, or a mod with a logger crashes it.
* Minecraft 1.8.9 and 1.10.2 can't read from players on Java 17 and newer, unless `server.properties` has `use-native-transport=false`.
* The RCON listener sometimes ends right after the start.
* Legacy Fabric API 1.12.0 to 1.13.5 stops servers for 1.8.9 to 1.12.2 while they start. 1.10.2 and 1.11.1 work, 1.13.3 works on 1.7.10. For Ornithe, 1.25.0 works with OSL 0.27.0 on 1.12.2, but doesn't register commands. OSL 0.27.0 doesn't start a second time in the same folder there, and OSL 0.28.0 doesn't start at all.
