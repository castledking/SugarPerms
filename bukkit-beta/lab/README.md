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

One of the checks imports files of that plugin. With `--original /path/to/Permissions.jar` (2.7.4) the same server first runs with the original, to see that it gives the answers which the import has to match. It doesn't start on Poseidon V2.

`--gp3d` and `--sugartab` are optional. The run fails if the log has an exception from the plugin, even when every check passed. LuckPerms downloads its libraries on the first start of each folder.

Servers in offline mode may look the test names up at Mojang. Use a disposable host.

## Answers of the old plugins

`old_answers.py` makes up files for Permissions 2.7.4 and GroupManager, and records what their original classes answer about them, without a server. `OldPluginImportTest` in `standalone` imports the same files and compares. Its own set of answers is `standalone/src/test/resources/old-plugins.json.gz`, and the environment variable `OLD_ANSWERS` names another one.

```sh
python3 bukkit-beta/lab/old_answers.py --java /path/to/jdk-8 --server /path/to/craftbukkit.jar \
  --permissions /path/to/Permissions.jar --groupmanager /path/to/EssentialsGroupManager.jar \
  --cases 500 --seed 5000 /tmp/answers.json.gz
OLD_ANSWERS=/tmp/answers.json.gz ./gradlew :standalone:test --rerun --tests '*OldPluginImportTest'
```
