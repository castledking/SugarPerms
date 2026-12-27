"""Run the build for old mod loaders on real servers, with real players. See README.md."""
import argparse
import hashlib
import json
import os
import queue
import re
import shutil
import socket
import struct
import subprocess
import tempfile
import threading
import time
import uuid
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

HERE = Path(__file__).resolve().parent
CRASH = "Nobody can join|Encountered an unexpected exception|Uncaught exception in thread|crash report has been saved"
DENIED = "commands.generic.permission"
# the client library knows protocol numbers by these names
CLIENT = {"1.7.2": ["1.7", "4"], "1.7.10": ["1.7"], "1.8.9": ["1.8.8"], "1.8": ["1.8.8"], "26.1.2": ["26.1"]}
# it doesn't know these, so there is another client for them
PROTOCOL = {"b1.7.3": 14, "b1.8": 17, "b1.8.1": 17, "1.0.1": 22, "1.1": 23, "1.2.1": 28, "1.2.4": 29, "1.2.5": 29, "1.3.2": 39, "1.4.2": 47, "1.4.4": 49, "1.4.5": 49, "1.4.6": 51, "1.4.7": 51,
            "1.5": 60, "1.5.1": 60, "1.5.2": 61, "1.6.1": 73, "1.6.2": 74, "1.6.4": 78}
# before 1.6 the server doesn't send the keys of messages but English
ENGLISH = {r"commands.generic.permission": "You do not have permission", "commands.time.set": "Set the time to", "commands.time.usage": "/time <set",
           "commands.weather.?": "Changing to clear weather", "commands.downfall.success": "Toggled downfall", "commands.message(.display)?": "You whisper to",
           "commands.help.header": "Showing help page", "commands.deop.success": "De-opped"}


def offline(name):
    return str(uuid.UUID(bytes=hashlib.md5(f"OfflinePlayer:{name}".encode()).digest(), version=3))


class Lines:
    """Output of a process, line by line."""

    def __init__(self, folder, name, args, env=None):
        self.name, self.all, self.queue = name, [], queue.Queue()
        self.log = open(folder / f"lab-{name}.log", "a", encoding="utf-8") # old games write a server.log themselves
        self.p = subprocess.Popen(args, cwd=folder, text=True, encoding="utf-8", errors="replace", stdin=subprocess.PIPE,
                                  stdout=subprocess.PIPE, stderr=subprocess.STDOUT, env=env)
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        for line in self.p.stdout:
            line = re.sub("\x1b\\[[0-9;]*[mK]|\x1b\\[m", "", line).rstrip("\r\n")
            self.log.write(line + "\n")
            self.log.flush()
            self.all.append(line)
            self.queue.put(line)
        self.queue.put(None)

    def drain(self):
        while not self.queue.empty():
            self.queue.get()

    def write(self, line):
        self.log.write(f"> {line}\n")
        self.log.flush()
        self.p.stdin.write(line + "\n")
        self.p.stdin.flush()

    def wait(self, expected, timeout=10.0, never=None):
        end = time.monotonic() + timeout
        while True:
            try:
                line = self.queue.get(timeout=max(0.0, end - time.monotonic()))
            except queue.Empty:
                raise AssertionError(f"{self.name} never printed {expected!r}, last was {self.all[-2:]}") from None
            if line is None:
                raise AssertionError(f"{self.name} exited before printing {expected!r}, last was {self.all[-3:]}")
            if never and re.search(never, line):
                raise AssertionError(f"{self.name} printed {line!r} instead of {expected!r}")
            if re.search(expected, line, re.I):
                return line


def minor(version):
    """8 for 1.8.9, 0 for Beta and 26 for 26.1.2."""
    if version.startswith("b"):
        return 0
    major, second = map(int, version.split(".")[:2])
    return second if major == 1 else major


class Lab:
    uses_rcon = True
    mods = "mods"
    old_files = "config/luckperms/Permissions"
    aliases = "tell", "msg", "w"

    def __init__(self, options, name):
        self.options, self.name = options, name
        self.kind, self.version = name.split("-", 1)
        self.minor = minor(self.version)
        self.weather = ("/toggledownfall", r"commands\.downfall\.success") if self.minor == 3 else ("/weather clear", r"commands\.weather\.")
        base = Path(options.servers) / name
        self.folder = Path(tempfile.mkdtemp(prefix=f"mods-{name}-", dir=options.work))
        shutil.copytree(base, self.folder, copy_function=os.link, dirs_exist_ok=True, ignore=shutil.ignore_patterns("*.log"))
        shutil.copy(options.eula, self.folder / "eula.txt")
        (self.folder / self.mods).mkdir(exist_ok=True)
        for mod in [options.mod, *options.extra]:
            shutil.copy(mod, self.folder / self.mods)
        self.port, self.rcon_port = self.free(), self.free()
        # The native network code of Minecraft 1.8 to 1.10.2 doesn't work with Java 17 and newer, also without this mod.
        old = "1.8." in subprocess.run([options.java, "-version"], capture_output=True, text=True).stderr
        (self.folder / "server.properties").write_text(
            f"use-native-transport={str(old).lower()}\n"
            f"server-ip=127.0.0.1\nserver-port={self.port}\nonline-mode=false\nallow-nether=true\nlevel-type=FLAT\ngenerate-structures=false\n"
            f"spawn-animals=false\nspawn-monsters=false\nspawn-npcs=false\nview-distance=3\nspawn-protection=0\ngamemode=0\n"
            f"enable-rcon=true\nrcon.port={self.rcon_port}\nrcon.password=lab\nmax-tick-time=-1\nenable-command-block=true\nallow-flight=true\n")
        self.server = self.bots = None
        self.spam, self.passed = {}, []

    @staticmethod
    def free():
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            return s.getsockname()[1]

    def launch(self):
        jars = [p.name for p in self.folder.glob("*.jar")]
        java = self.options.java
        memory = ["-Xmx900M", "-Xms256M", "-Dfile.encoding=UTF-8", "-Dfml.queryResult=confirm"]
        if self.kind == "forge":
            return [java, *memory, "-jar", next(j for j in jars if "forge" in j), "nogui"]
        if (self.folder / "launch.json").exists():
            spec = json.loads((self.folder / "launch.json").read_text())
            return [java, *memory, "-Dfabric.gameJarPath=server.jar", "-Dloader.gameJarPath=server.jar", "-cp", os.pathsep.join(spec["cp"]), spec["main"], "nogui"]
        return [java, *memory, "-jar", next(j for j in jars if "launch" in j), "nogui"]

    def start(self):
        env = {k: v for k, v in os.environ.items() if k != "JAVA_TOOL_OPTIONS"}
        for attempt in range(4):
            self.boot(env, never=CRASH)
            if self.uses_rcon and not any("RCON running" in line for line in self.server.all):
                self.server.wait("RCON running", 10)
            time.sleep(0.2)
            with socket.socket() as s:
                if not self.uses_rcon or s.connect_ex(("127.0.0.1", self.rcon_port)) == 0:
                    break
            # The game starts its RCON thread before it says that RCON is on, so the thread sometimes ends at once.
            self.server.write("stop")
            self.server.p.wait(30)
        assert any("Successfully enabled" in line for line in self.server.all), "SugarPerms didn't start"
        self.bots = self.players("bots")

    def players(self, log):
        env = {k: v for k, v in os.environ.items() if k != "JAVA_TOOL_OPTIONS"}
        if self.version in PROTOCOL:
            game = next(self.folder.glob("minecraft_server*.jar"), self.folder / "server.jar")
            return Lines(self.folder, log, ["java", "-Xmx256M", "-cp", str(game), str(HERE / "OldBots.java"), str(game), str(self.port), str(PROTOCOL[self.version]), *(["forge"] if self.kind == "forge" else [])], env)
        env.update(NODE_PATH=self.options.node_modules, FORGE_MODS=",".join(self.forge_mods()))
        return Lines(self.folder, log, ["node", str(HERE / "bots.js"), str(self.port), *CLIENT.get(self.version, [self.version])], env)

    def words(self, pattern):
        for key, english in ENGLISH.items() if pattern and self.minor < 6 else ():
            pattern = re.sub(key, english, pattern.replace("\\.", "."))
        return pattern

    def forge_mods(self):
        """What a client has to claim to be let in."""
        for mod in self.options.extra if self.kind == "forge" else []:
            with zipfile.ZipFile(mod) as z:
                if "mcmod.info" not in z.namelist():
                    found = re.search(rb"modid.{1,3}?([a-z_]{3,}).*?version.{1,3}?([0-9][0-9.]+)", b"".join(z.read(n) for n in z.namelist() if n.endswith(".class")), re.S)
                    if found:
                        yield f"{found[1].decode()}@{found[2].decode()}"
                    continue
                info = json.loads(z.read("mcmod.info").decode("utf-8-sig"), strict=False)
            for entry in info["modList"] if isinstance(info, dict) else info:
                yield f"{entry['modid']}@{entry['version']}"

    def boot(self, env, never=None):
        # Ornithe for 1.7.2 to 1.11.2 has two versions of Log4j. The path of the folder decides which one is used,
        # and with the wrong one it never starts, also without this mod.
        for attempt in range(30):
            self.server = Lines(self.folder, "server", self.launch(), env)
            try:
                self.server.wait(r"Done \(", 150, never=never or "Uncaught exception in thread")
                return
            except AssertionError:
                try:
                    self.server.p.wait(5)
                except subprocess.TimeoutExpired:
                    self.server.p.kill()
                    self.server.p.wait()
                if not any(re.search(r"MinecraftGameProvider\.setupLogHandler|NoSuchMethodError: org\.apache\.logging\.", line) for line in self.server.all):
                    raise
                self.folder = self.folder.rename(tempfile.mktemp(prefix=f"mods-{self.name}-", dir=self.options.work))
        raise AssertionError("Log4j never worked")

    def stop(self):
        self.bots.p.stdin.close()
        self.bots.p.wait(10)
        self.server.write("stop")
        self.server.wait("Goodbye!", 30)
        assert self.server.p.wait(30) == 0, f"exit code {self.server.p.returncode}"

    def kill(self):
        for process in (self.bots, self.server):
            if process and process.p.poll() is None:
                process.p.kill()
                process.p.wait()

    # what a check is made of

    def console(self, line, expected=None):
        self.server.drain()
        self.server.write(line)
        answer = self.server.wait(expected) if expected else None
        if line.startswith("lp group"):
            time.sleep(0.3) # LuckPerms answers just before it updates the players
        return answer

    def bot(self, do, name, text=None, expected=None, never=None, timeout=10.0):
        """Expected is matched against 'name type text'."""
        if do in ("chat", "tab"):
            self.pace(name, 20 if do == "chat" else 1)
        self.bots.drain()
        self.bots.write(json.dumps({"do": do, "name": name, "text": text}))
        if expected is None:
            return None
        return self.wait(name, expected, never, timeout)

    def wait(self, name, expected, never=None, timeout=10.0):
        end = time.monotonic() + timeout
        expected, never = self.words(expected), self.words(never)
        while True:
            event = json.loads(self.bots.wait(f'^{{"name":"{name}"', max(0.0, end - time.monotonic())))
            text = f"{event['type']} {event['text']}"
            if never and re.search(never, text):
                raise AssertionError(f"{name} got {text!r} instead of {expected!r}")
            if re.search(expected, text):
                return text

    def pace(self, name, cost):
        """The game kicks at 200. Each tick takes one off, and it can lag for a second or two."""
        now = time.monotonic()
        level, since = self.spam.get(name, (0, now))
        level = max(0, level - (now - since) * 18)
        if level + cost > 140:
            time.sleep((level + cost - 140) / 18)
            now, level = time.monotonic(), 140 - cost
        self.spam[name] = level + cost, now

    def join(self, name, expected="position "):
        # Two things that also happen without this mod: Forge for 1.10.2 and 1.12.2 drops up to half of the clients
        # without Forge while they join. And Minecraft 1.7 can forget a connection that isn't quite open yet, mostly the first one.
        for attempt in range(15):
            self.spam.pop(name, None)
            seen = len(self.server.all)
            text = self.bot("join", name, expected=expected + "|^end ", timeout=35)
            time.sleep(0.5 if text.startswith("end") else 0)
            log = self.server.all[seen:]
            forgotten = self.minor == 7 and text == "end socketClosed" and not any(name in line for line in log)
            if not (forgotten or text.startswith("end") and any("unregistered packet" in line for line in log)):
                break
        assert re.search(expected, text), f"{name} got {text!r} instead of {expected!r}"
        return text

    def allowed(self, name, command, expected):
        self.bot("chat", name, command, "chat .*" + expected, never=DENIED)

    def denied(self, name, command):
        self.bot("chat", name, command, "chat .*" + DENIED, never="commands.time.set|commands.weather|commands.downfall.success|commands.message")

    def tab(self, name, text):
        return self.bot("tab", name, text, "^tab ").split()[1:]

    def help(self, name):
        """The first page, which is all there is for a player with a few commands."""
        self.bot("chat", name, "/help 1", "chat .*commands.help.header")
        time.sleep(0.5)
        lines = [json.loads(line) for line in list(self.bots.queue.queue) if line.startswith("{")]
        return " ".join(line["text"] for line in lines if line["name"] == name)

    def set(self, name, node, value, *context):
        self.console(f"lp user {name} permission set {node} {value} {' '.join(context)}".strip(), f"Set {re.escape(node)} to {value} for {name}")

    def unset(self, name, node, *context):
        self.console(f"lp user {name} permission unset {node} {' '.join(context)}".strip(), f"Unset {re.escape(node)}")

    def rcon(self, line):
        for attempt in range(5):
            try:
                return self.rcon_once(line)
            except ConnectionError: # now and then the game doesn't take a connection, also without this mod
                time.sleep(0.5)
        return self.rcon_once(line)

    def rcon_once(self, line):
        with socket.create_connection(("127.0.0.1", self.rcon_port), 10) as s:
            def send(kind, text):
                body = struct.pack("<ii", 7, kind) + text.encode() + b"\0\0"
                s.sendall(struct.pack("<i", len(body)) + body)
                size = struct.unpack("<i", s.recv(4))[0]
                data = b""
                while len(data) < size:
                    data += s.recv(size - len(data))
                return data[8:-2].decode("utf-8", "replace")
            send(3, "lab")
            return send(2, line)

    def ok(self, what):
        self.passed.append(what)

    # the checks

    def run(self):
        self.first_start()
        self.stop()
        self.second_start()
        self.imported()
        self.stop()
        self.broken_start()
        for line in self.server.all:
            assert not re.search(r"(NoSuchMethod|NoClassDef|AbstractMethod|Verify)Error", line), line

    def first_start(self):
        self.start()
        time_set = r"commands\.time\.set"
        self.finds_commands()
        for name in ("Alice", "Bob"):
            self.join(name)
        self.ok("players join")

        self.console(f"lp user Alice info", offline("Alice"))
        self.ok("accounts keep the id the game gives them")

        self.denied("Alice", "/time set 100")
        self.set("Alice", "minecraft.command.time", "true")
        self.allowed("Alice", "/time set 200", time_set)
        self.denied("Alice", self.weather[0])
        self.denied("Bob", "/time set 300")
        self.ok("a grant gives one command to one player, and no operator rights")

        self.set("Alice", "minecraft.command.time", "false")
        self.denied("Alice", "/time set 100")
        self.unset("Alice", "minecraft.command.time")
        self.denied("Alice", "/time set 100")
        self.ok("changes apply at once, unset falls back to the game")

        self.console("op Bob", r"commands\.op\.success|Opped Bob")
        self.allowed("Bob", "/time set 400", time_set)
        self.set("Bob", "minecraft.command.time", "false")
        self.denied("Bob", "/time set 400")
        self.allowed("Bob", *self.weather)
        self.ok("a denial binds operators, who keep everything else")
        if self.minor >= 8:
            self.denied("Bob", "/execute Bob ~ ~ ~ time set 500")
            self.allowed("Bob", "/execute Bob ~ ~ ~ weather clear", self.weather[1])
            self.ok("/execute doesn't get around a denial")

        self.console("lp group default permission set minecraft.command.tell false", "Set minecraft.command.tell")
        for alias in self.aliases:
            self.denied("Alice", f"/{alias} Bob hello")
        self.console("lp group default permission unset minecraft.command.tell", "Unset minecraft.command.tell")
        self.allowed("Alice", f"/{alias} Bob hello", r"commands\.message\.display")
        self.ok("aliases and groups")

        self.console("lp creategroup builder", "builder was successfully created")
        self.console("lp group builder permission set minecraft.command.* true", r"Set minecraft\.command\.\*")
        self.console("lp group builder permission set minecraft.command.stop false", r"Set minecraft\.command\.stop")
        self.console("lp user Alice parent add builder", "now inherits permissions from builder")
        self.allowed("Alice", "/time set 600", time_set)
        self.denied("Alice", "/stop")
        self.console("lp user Alice parent remove builder", "no longer inherits permissions from builder")
        self.denied("Alice", "/time set 600")
        self.ok("wildcards and inheritance")

        assert "/time" not in self.tab("Alice", "/ti") and "/time" not in self.tab("Bob", "/ti")
        self.set("Alice", "minecraft.command.time", "true")
        assert "/time" in self.tab("Alice", "/ti")
        usage = self.words("commands.time.usage")
        assert usage in self.help("Alice")
        self.unset("Alice", "minecraft.command.time")
        assert usage not in self.help("Alice")
        self.ok("tab completion and /help only show what a player may use")

        self.console("lp user Alice permission settemp minecraft.command.time true 3s", "Set minecraft.command.time to true for Alice")
        self.allowed("Alice", "/time set 700", time_set)
        time.sleep(6.5)
        self.denied("Alice", "/time set 700")
        self.ok("temporary permissions end")

        self.contexts(time_set)
        self.commands()
        self.identity(time_set)

    def finds_commands(self):
        found = next(l for l in self.server.all + [self.server.wait("Found the permissions of", 20)] if "Found the permissions" in l)
        assert int(re.search(r"of (\d+) commands", found)[1]) >= (40 if self.minor > 6 else 25), found

    def contexts(self, time_set):
        self.set("Alice", "minecraft.command.time", "true", "gamemode=creative")
        self.denied("Alice", "/time set 800")
        self.console("gamemode creative Alice")
        self.wait("Alice", "mode 1")
        self.allowed("Alice", "/time set 800", time_set)
        self.unset("Alice", "minecraft.command.time", "gamemode=creative")
        self.set("Alice", "minecraft.command.time", "true", "world=the_nether")
        self.denied("Alice", "/time set 900")
        # Creative players don't have to stand in a portal for long.
        x, y, z = self.join("Carol").split()[1:]
        self.bot("quit", "Carol", expected="end ")
        height = int(y) + 5
        if self.minor < 7: # has to stand on the ground, and 1.3 always protects the spawn
            x, height = int(x) + 40, 4
        self.console(f"tp Alice {x} {height} {z}")
        x, y, z = self.wait("Alice", f"position {x} {height} {z}").split()[1:]
        if self.minor < 7:
            self.bot("portal", "Alice")
        else:
            self.console(f"setblock {x} {y} {z} portal")
        self.wait("Alice", "world -1", timeout=30)
        self.wait("Alice", "position ")
        self.allowed("Alice", "/time set 900", time_set)
        self.unset("Alice", "minecraft.command.time", "world=the_nether")
        self.ok("world and game mode contexts, after a real portal")

        self.set("Alice", "minecraft.command.time", "true", "world=overworld")
        self.denied("Alice", "/time set 950")
        self.console("gamemode survival Alice")
        self.wait("Alice", "mode 0")
        if self.minor < 7:
            self.set("Alice", "minecraft.command.kill", "true")
            self.bot("chat", "Alice", "/kill")
        else:
            self.console("kill Alice" if self.minor > 7 else "effect Alice 7 1 20")
        self.wait("Alice", "world 0", timeout=20)
        self.wait("Alice", "position ")
        self.allowed("Alice", "/time set 950", time_set)
        self.unset("Alice", "minecraft.command.time", "world=overworld")
        self.ok("permissions survive a respawn")

    def clicks(self):
        """Since 1.7, there are texts to click."""
        if self.minor >= 7:
            self.set("Alice", "luckperms.user.permission.info", "true")
            time.sleep(0.6)
            self.bot("chat", "Alice", "/lp user Alice permission info", "click /lp user alice permission unset ")
            self.unset("Alice", "luckperms.user.permission.info")
            self.ok("texts to click")

    def commands(self):
        self.bot("chat", "Alice", "/lp info", f"chat .*({DENIED})", never="LuckPerms v")
        self.bot("chat", "Alice", "/lp user Alice permission set stolen.rights true", f"chat .*({DENIED})")
        self.console("lp user Alice permission check stolen.rights", "undefined|not have")
        assert "/lp" not in self.tab("Alice", "/l")
        self.set("Alice", "luckperms.user.info", "true")
        self.bot("chat", "Alice", "/lp user Bob info", "chat .*" + offline("Bob"))
        assert "info" in self.tab("Alice", "/lp user Bob i")
        time.sleep(0.6) # LuckPerms ignores players who are faster
        self.bot("chat", "Alice", "/lp user Bob permission set a.b true", "chat .*do not have permission")
        self.unset("Alice", "luckperms.user.info")
        self.ok("/lp for players with its own permissions")
        self.clicks()
        assert "Running LuckPerms" in self.rcon("lp info"), "nothing over RCON"
        self.ok("/lp answers over RCON")
        # A command block has the rights of an operator, but it isn't the console.
        self.bot("chat", "Bob", "/deop Bob", r"chat .*commands\.deop\.success")
        self.denied("Bob", self.weather[0])
        self.unset("Bob", "minecraft.command.time")
        self.ok("operators can still be removed")

    def identity(self, time_set):
        self.set("Alice", "minecraft.command.time", "true")
        # the same account again, while the first is still there
        self.bots.drain()
        second = self.players("second")
        try:
            second.write(json.dumps({"do": "join", "name": "Alice"}))
            self.wait("Alice", "end ", timeout=35)
            second.wait('"type":"position"', 35)
            time.sleep(0.5)
            second.drain()
            second.write(json.dumps({"do": "chat", "name": "Alice", "text": "/time set 1000"}))
            second.wait(self.words(time_set), never=self.words(DENIED))
        finally:
            second.p.stdin.close()
            second.p.wait(10)
        self.ok("the same account joining twice")

        names = [f"Crowd{i}" for i in range(12)]
        for name in names[::2]:
            self.console(f"lp user {name} permission set minecraft.command.time true")
        self.bots.drain()
        waiting = set(names)
        if self.kind == "forge":
            # Forge mixes up its own handshakes if players join in the same moment. It drops them, and
            # sometimes the server crashes, also without this mod. The other loaders have no such trouble.
            for name in names:
                self.join(name)
            waiting.clear()
        for name in waiting:
            self.bots.write(json.dumps({"do": "join", "name": name}))
        while waiting:
            event = json.loads(self.bots.wait('"type":"(position|end|error)"', 40))
            assert event["type"] == "position", event
            waiting.discard(event["name"])
        self.bots.drain()
        for name in names:
            self.bots.write(json.dumps({"do": "chat", "name": name, "text": "/time set 1100"}))
        answers = {}
        while len(answers) < len(names):
            event = json.loads(self.bots.wait(self.words('"type":"chat".*(commands.time.set|commands.generic.permission)'), 15))
            # operators also see what others did, but nobody here is one
            answers.setdefault(event["name"], bool(re.search(self.words(time_set), event["text"])))
        # someone without a saved id can't be looked up by name before the first join
        assert not any(answers[n] for n in names[1::2]), answers
        self.ok("twelve players at once get their own answers")

    def second_start(self):
        with open(self.folder / "config/luckperms/commands.properties", "a") as file:
            weather = self.weather[0].split()[0][1:]
            file.write(f"command.{weather}=my.weather\ncommand.nothing=auto\n")
        self.start()
        self.join("Alice")
        self.allowed("Alice", "/time set 1200", r"commands\.time\.set")
        self.ok("permissions survive a restart")
        # commands.properties, as changed before this start
        assert any("commands.properties" in line and line.endswith(": nothing") for line in self.server.all), "no warning about /nothing"
        self.set("Alice", f"minecraft.command.{weather}", "true")
        self.denied("Alice", self.weather[0])
        self.set("Alice", "my.weather", "true")
        self.allowed("Alice", *self.weather)
        self.ok("own permissions for commands")

    def node(self, text):
        return text

    def imported(self):
        """Files of the Permissions plugin for Beta, with someone who has never been here."""
        folder = self.folder / self.old_files
        folder.mkdir()
        (folder / "world.yml").write_text(self.node("""groups:
  Default: {default: true}
  Time Keepers: {permissions: [minecraft.command.time], info: {build: true}}
users:
  Dave: {group: time keepers}
"""))
        self.console("lp import Permissions", "Importing the groups and 1 players")
        self.server.wait("COMPLETED", 15)
        self.join("Dave")
        self.time_keeper("Dave")
        self.ok("someone from the files of an old plugin")

    def time_keeper(self, name):
        self.allowed(name, "/time set 1300", r"commands\.time\.set")
        self.denied(name, self.weather[0])

    def broken_start(self):
        """Without permissions, nobody may come in."""
        config = self.folder / "config/luckperms/luckperms.conf"
        text = config.read_text()
        config.write_text("server = {{{ broken\n")
        try:
            self.boot({k: v for k, v in os.environ.items() if k != "JAVA_TOOL_OPTIONS"})
            assert any("Nobody can join" in line for line in self.server.all)
            self.bots = self.players("bots")
            self.join("Alice", expected="end .*permissions of this server")
            self.server.write("stop")
            assert self.server.p.wait(30) == 0
        finally:
            config.write_text(text)
        self.ok("nobody joins if permissions can't be loaded")


def arguments(parser):
    parser.add_argument("--mod", required=True, help="the build to test")
    parser.add_argument("--servers", required=True, help="where the installed servers are")
    parser.add_argument("--eula", required=True, help="an eula.txt you have accepted")
    parser.add_argument("--node-modules", required=True, help="a folder with minecraft-protocol")
    parser.add_argument("--java", required=True, help="java 8, or a newer one for anything but Forge")
    parser.add_argument("--work", default=tempfile.gettempdir())
    parser.add_argument("--jobs", type=int, default=4)


def attempt(lab, checks):
    """@return what went wrong or None, the seconds it took, and the lab"""
    begin = time.monotonic()
    try:
        checks()
        return None, time.monotonic() - begin, lab
    except Exception as e:
        return e if isinstance(e, AssertionError) else repr(e), time.monotonic() - begin, lab
    finally:
        lab.kill()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    arguments(parser)
    parser.add_argument("names", nargs="+", help="folders of installed servers, such as forge-1.12.2")
    parser.add_argument("--extra", nargs="*", default=[], help="more mods")
    options = parser.parse_args()

    from early import Early, is_early

    def one(name):
        lab = Early(options, name) if is_early(name) else Lab(options, name)
        return attempt(lab, lab.run)

    failed = 0
    with ThreadPoolExecutor(options.jobs) as pool:
        for name, (error, seconds, lab) in zip(options.names, pool.map(one, options.names)):
            done = lab.passed[-1] if lab.passed else "nothing"
            print(f"{'FAIL' if error else 'PASS'} {name}: {len(lab.passed)} checks in {seconds:.0f}s" + (f", after '{done}': {error}\n     {lab.folder}" if error else ""), flush=True)
            failed += bool(error)
    raise SystemExit(failed > 0)


if __name__ == "__main__":
    main()
