# Babric server lab

First build the distribution using the root README. Put JDK 21 on PATH for the lab. Supply your own Beta 1.7.3 dedicated server and a named copy for the protocol client. The named copy uses Ornithe Calamus Gen2 server intermediary followed by Feather Gen2 b1.7.3+build.2. GP3D's historical-fabric build produces both files with its remapBetaNamed task.

```sh
export BETA_SERVER=/absolute/path/to/BetaServer.jar
export BETA_NAMED=/absolute/path/to/BetaNamed.jar
./babric/lab/run.sh
GP3D=/absolute/path/to/GriefPrevention3D-Babric-b1.7.3.jar ./babric/lab/run.sh
```

Run only on a disposable host. Each invocation creates a new loopback-only offline world. The script verifies loader dependencies and the stock server by SHA-256. LuckPerms also downloads its storage libraries on first startup. The protocol clients are headless. They check actual private chat, authorization and restart behavior. The SugarTab test reads protocol messages without launching a graphical Minecraft client. For modern graphical testing see the [SugarTab lab](https://github.com/castledking/SugarTab/blob/main/docs/compatibility.md).
