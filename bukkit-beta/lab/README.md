# Beta Bukkit server lab

`run.py` starts real Beta 1.7.3 servers with the built plugin, an ordinary Bukkit plugin (`Lab.java`) and two or three headless protocol 14 clients. All servers run at once, each in its own disposable folder on a loopback port.

Supply your own server jars and a Feather-named Beta server for the test client (see the [Babric lab](../../babric/lab/README.md)). Build first, then:

```sh
./gradlew --configure-on-demand :bukkit-beta:loader:shadowJar :bukkit-beta:permissions-bridge:jar
JAVA_HOME=/path/to/jdk-25 python3 bukkit-beta/lab/run.py --named /path/to/BetaNamed.jar \
  --gp3d /path/to/GriefPrevention3D-Poseidon-b1.7.3.jar \
  --sugartab /path/to/sugartab-beta-server.jar \
  poseidon=/path/to/jdk-8=/path/to/poseidon.jar \
  poseidon2=/path/to/jdk-25=/path/to/poseidon-v2.jar
```

`OldLab.java` stands for plugins that ask the old "Permissions" plugin, which the bridge replaces.

`--gp3d` and `--sugartab` are optional. The run fails if the log has an exception from the plugin, even when every check passed. LuckPerms downloads its libraries on the first start of each folder.

Servers in offline mode may look the test names up at Mojang. Use a disposable host.
