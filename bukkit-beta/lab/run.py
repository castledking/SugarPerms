"""Run the Bukkit Beta build on real servers, with real protocol 14 connections. See README.md."""
import argparse
import hashlib
import os
import queue
import re
import shutil
import socket
import subprocess
import tempfile
import threading
import time
import uuid
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
DENY = re.compile(r"do not have permission|don't have permission|lack permission|I'm sorry, Dave", re.I)
CODE = re.compile("§(.)")
OP, DEOP = "Op+ing Maple", "De-op+ing Maple"


def identity(name):
    """What Java's UUID.nameUUIDFromBytes makes of the exact name."""
    return str(uuid.UUID(bytes=hashlib.md5(f"SugarPerms:beta:{name}".encode()).digest(), version=3))


class Process:
    def __init__(self, folder, name, args):
        self.name, self.lines, self.queue = name, [], queue.Queue()
        self.file = open(folder / f"{name}.log", "a")
        self.p = subprocess.Popen(args, cwd=folder, text=True, encoding="utf-8", errors="replace", stdin=subprocess.PIPE,
                                  stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        for line in self.p.stdout:
            line = re.sub("\x1b\\[[0-9;]*m", "", line)
            self.file.write(line)
            self.file.flush()
            self.lines.append(line)
            self.queue.put(line)
        self.queue.put(None)

    def drain(self):
        while not self.queue.empty():
            self.queue.get()

    def wait(self, expected, timeout=10, never=None):
        """Wait for a line. Expected and never are regular expressions."""
        end = time.monotonic() + timeout
        while True:
            try:
                line = self.queue.get(timeout=max(0, end - time.monotonic()))
            except queue.Empty:
                raise AssertionError(f"{self.name} never printed {expected!r}, last was {self.lines[-1:]}") from None
            if line is None:
                raise AssertionError(f"{self.name} exited before printing {expected!r}")
            text = CODE.sub("", line)
            if never and re.search(never, text):
                raise AssertionError(f"{self.name} printed {line!r}")
            if re.search(expected, text):
                return text

    def send(self, line, expected=None, never=None):
        self.drain()
        self.file.write(f"> {line}\n")
        self.p.stdin.write(line + "\n")
        self.p.stdin.flush()
        if expected is not None:
            return self.wait(expected, never=never)

    def denied(self, line):
        self.send(line, DENY.pattern, never="LAB ran|LAB now|blocks left")

    def permission(self, node, has, is_set=None):
        """Ask the lab plugin until the answer is right, because changes apply in the background."""
        expected = f"{node}={str(has).lower()}/" + ("" if is_set is None else str(is_set).lower())
        end = time.monotonic() + 6
        while True:
            answer = self.send(f"/check {node}", "LAB .*op=")
            if expected in answer:
                return answer
            if time.monotonic() > end:
                raise AssertionError(f"wanted {expected}, got {answer}")
            time.sleep(0.2)


class Lab:
    def __init__(self, options, checks, name, java, server):
        self.name, self.java, self.options, self.checks = name, str(Path(java) / "bin/java"), options, checks
        self.java8 = 'JAVA_VERSION="1.8' in (Path(java) / "release").read_text()
        self.folder = Path(tempfile.mkdtemp(prefix=f"sugarperms-{name}-", dir=options.work))
        shutil.copy(server, self.folder / "server.jar")
        plugins = self.folder / "plugins"
        (plugins / "LuckPerms").mkdir(parents=True)
        shutil.copy(options.plugin, plugins)
        for extra in (options.gp3d, options.sugartab):
            if extra:
                shutil.copy(extra, plugins)
        classes = self.folder / "lab"
        subprocess.run([options.javac, "--release", "8", "-nowarn", "-Xlint:-options", "-proc:none", "-cp", server, "-d", classes, HERE / "Lab.java"],
                       check=True, capture_output=True)
        with zipfile.ZipFile(plugins / "Lab.jar", "w") as jar:
            jar.write(HERE / "plugin.yml", "plugin.yml")
            for file in classes.iterdir():
                jar.write(file, file.name)
        if options.sugartab:
            (plugins / "SugarTabBeta").mkdir()
            (plugins / "SugarTabBeta/commands.txt").write_text("auto\nstsync SugarTabBeta *\nopen Lab *\n")
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            self.port = str(s.getsockname()[1])
        (self.folder / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={self.port}\nonline-mode=false\nallow-nether=true\n"
            "spawn-animals=false\nspawn-monsters=false\nview-distance=3\nspawn-protection=0\n")
        self.server, self.players = None, []

    def commands(self, *lines):
        (self.folder / "plugins/LuckPerms/commands.properties").write_text("synthetic-command-permissions=true\n" + "\n".join(lines) + "\n")

    def start(self, *properties):
        self.server = Process(self.folder, "server", [self.java, "-Xmx640m", "-XX:ActiveProcessorCount=3", *properties, "-jar", "server.jar", "nogui"])

    def join(self, name):
        args = [self.options.java, "-Draw=true", "-Dstdout.encoding=UTF-8", "-Xmx96m", "-XX:ActiveProcessorCount=1", "-XX:+UseSerialGC",
                "-cp", self.options.client, "Player", self.port, name]
        player = Process(self.folder, name, args)
        self.players.append(player)
        return player

    def stop(self):
        for player in self.players:
            if player.p.poll() is None:
                player.p.stdin.close()
                player.p.wait(5)
        self.players = []
        if self.server.p.poll() is None:
            self.server.send("stop")
            try:
                self.server.p.wait(30)
            except subprocess.TimeoutExpired:
                self.server.p.kill()
                raise AssertionError("the server didn't stop") from None

    def step(self, text):
        print(f"[{self.name}] {text}", flush=True)

    def lp(self, command, expected):
        self.server.send("lp " + command, expected)

    def old_java(self):
        """The server has to say why the plugin doesn't work, and keep running."""
        self.start()
        self.server.wait("needs Java 11 or newer", 90)
        self.server.wait(r"Done \(", 90)
        self.stop()
        self.step("clear message on Java 8")

    def first(self):
        self.commands("command.open=auto", "command.guarded=auto", "command.nothere=auto")
        self.start()
        self.server.wait("doesn't verify logins", 90)
        self.server.wait(r"Done \(", 90)
        log = "".join(self.server.lines)
        a, b = self.join("Maple"), self.join("Birch")
        a.wait("SPAWN", 30)
        b.wait("SPAWN", 30)
        self.step("two players joined")

        log = "".join(self.server.lines)
        for text in ("Added permissions to 1 commands", "keep the permission of their plugin: guarded (lab.guarded)",
                     "no plugin registered them: nothere", "LAB login Maple lab.guarded=false/"):
            assert text in log, text

        if "LAB prelogin Maple" in log:
            self.join("Thorn").wait("LAB no thorns", 20, never="SPAWN")
            self.step("another plugin can still refuse a login")
        else:
            self.step("this server has no pre-login event in offline mode, data was loaded during the login")

        a.permission("lab.member", True)
        a.permission("lab.nothing", False, False)
        a.denied("/guarded")
        a.send("/open", "LAB ran open")
        self.lp("user Maple permission set lab.guarded true", "Set lab.guarded to true")
        a.permission("lab.guarded", True, True)
        a.send("/guarded", "LAB ran guarded")
        b.permission("lab.guarded", False)
        b.denied("/guarded")
        self.lp("user Maple permission set lab.member false", "Set lab.member to false")
        a.permission("lab.member", False, True)
        b.permission("lab.member", True)
        self.lp("user Maple permission set lab.parent true", "Set lab.parent to true")
        a.permission("lab.child", True)
        self.step("grants, denials, defaults and child permissions")

        if self.options.sugartab:
            self.live_list(a, b)

        a.drain()
        b.send("/shout lab.member one", "LAB heard one")
        self.lp("user Maple permission unset lab.member", "Unset lab.member")
        a.permission("lab.member", True)
        assert not any("heard one" in x for x in a.lines), "a player without the permission got the broadcast"
        a.drain()
        b.send("/shout lab.member two", "LAB heard two")
        a.wait("LAB heard two")
        self.step("broadcasts reach the players with the permission")

        self.lp("user Maple permission set lab.command.open false", "Set lab.command.open to false")
        a.permission("lab.command.open", False, True)
        for command in ("/open", "/o"):
            a.denied(command)
        b.send("/open", "LAB ran open")
        b.send("/o", "LAB ran open")
        self.server.send("op Maple", OP)
        a.permission("lab.nothing", True, False)  # as on any Bukkit server
        assert "op=true" in a.permission("lab.command.open", False, True)
        for command in ("/open", "/o"):
            a.denied(command)
        self.step("a command without a permission can be denied, also for an operator")

        self.lp("user Maple permission unset lab.guarded", "Unset lab.guarded")
        time.sleep(1)
        a.permission("lab.guarded", True)
        output = len(a.lines)
        a.send("/lp user Maple info", "UUID: " + identity("Maple"))
        a.wait("Active Contexts|Contextual Data|Prefix", 5)
        for line in a.lines[output:]:
            assert set(CODE.findall(line)) <= set("0123456789abcdef"), line
            assert len(line.strip()) <= 125, line
        self.server.send("deop Maple", DEOP)
        a.permission("lab.guarded", False)
        time.sleep(1)  # /lp ignores players who repeat it too fast
        a.send("/lp user Maple permission set lab.guarded true", DENY.pattern + "|Running SugarPerms|Running LuckPerms", never="Set lab.guarded")
        a.permission("lab.guarded", False)
        self.step("operators keep their usual permissions, others can't use /lp")

        self.lp("creategroup visitors", "visitors was successfully created")
        self.lp("group visitors permission set lab.wild.* true", r"Set lab.wild.\* to true")
        self.lp("user Birch parent add visitors", "now inherits permissions from visitors")
        b.permission("lab.wild.card", True)
        a.permission("lab.wild.card", False)
        self.lp("user Birch permission set lab.wild.card false", "Set lab.wild.card to false")
        b.permission("lab.wild.card", False)
        b.permission("lab.wild.other", True)
        self.lp("group visitors permission set lab.nether true world=world_nether", "Set lab.nether to true")
        b.permission("lab.nether", False)
        b.send("/travel", "LAB now in world_nether")
        b.permission("lab.nether", True)
        b.send("/travel", "LAB now in world$")
        b.permission("lab.nether", False)
        self.lp("user Birch permission settemp lab.brief true 3s", "Set lab.brief to true")
        b.permission("lab.brief", True)
        b.permission("lab.brief", False)
        self.step("groups, wildcards, worlds and temporary permissions")

        a.send("/attach lab.attached")
        a.permission("lab.attached", True)
        a.send("/attach")
        a.permission("lab.attached", False)
        self.step("permissions attached by other plugins")

        if self.options.gp3d:
            b.send("/claimslist", "blocks left")
            self.lp("user Maple permission set griefprevention.claimslist false", "Set griefprevention.claimslist to false")
            a.permission("griefprevention.claimslist", False, True)
            a.denied("/claimslist")
            a.denied("/listclaims")
            b.send("/claimslist", "blocks left")
            self.step("GriefPrevention3D follows its nodes")

        self.server.send("op Maple", OP)
        a.permission("lab.guarded", True)
        self.stop()

    def second(self):
        config = self.folder / "plugins/LuckPerms/config.yml"
        text = config.read_text(encoding="utf-8")
        assert "enable-ops: true" in text and "legacy-identity: auto" in text
        config.write_text(text.replace("enable-ops: true", "enable-ops: false"), encoding="utf-8")
        self.commands("command.*=auto")
        self.start()
        self.server.wait(r"Done \(", 90)
        a, b = self.join("Maple"), self.join("Birch")
        a.wait("SPAWN", 30)
        b.wait("SPAWN", 30)
        assert "op=false" in a.permission("lab.command.open", False, True)
        a.denied("/open")
        a.permission("lab.child", True)
        b.permission("lab.wild.other", True)
        b.send("/open", "LAB ran open")
        self.step("everything is still there after a restart")

        self.server.send("op Maple", "(?i)op.*disabled")
        assert "op=false" in a.permission("lab.guarded", False)
        self.step("operators can be turned off")

        self.lp("user Birch permission set lab.command.* false", r"Set lab.command.\* to false")
        end = time.monotonic() + 6
        while not DENY.search(b.send("/open", DENY.pattern + "|LAB ran open")):
            assert time.monotonic() < end, "the wildcard didn't deny the command"
            time.sleep(0.2)
        b.denied("/check lab.member")
        a.permission("lab.member", True)
        self.step("all commands of a plugin can be denied at once")

        self.lp("user Birch permission unset lab.command.*", r"Unset lab.command.\*")
        self.server.send("reload")
        time.sleep(3)
        b.permission("lab.wild.other", True)
        a.permission("lab.child", True)
        a.denied("/open")
        b.send("/open", "LAB ran open")
        self.step("a reload with players online")
        self.stop()

    def no_database(self):
        """Without their data players must not get in, or they would get in without their denials."""
        self.start("-Dluckperms.storage-method=mariadb", "-Dluckperms.data.address=127.0.0.1:1")
        self.server.wait(r"Done \(", 90)
        maple = self.join("Maple")
        maple.wait(r"(?i)IOException: .*(permissions|database).*\.\.\.", 40, never="SPAWN")
        self.step("nobody gets in without a database")
        self.stop()

    def listed(self, player, command="/stsync 1"):
        """The commands SugarTab gets, or its next update without a command."""
        if command:
            time.sleep(2.1)  # the companion takes one request every two seconds
            player.send(command)
        labels = set()
        while True:
            line = player.wait("SugarTab[12]: ").split(": ", 1)[1].strip()
            if line == ".":
                return labels
            labels.update(line.split())

    def live_list(self, a, b):
        assert "guarded" not in self.listed(b) and "open" in self.listed(b)
        labels = self.listed(a, "/stsync 2")
        assert "open" in labels and "guarded" in labels and "check" not in labels, labels
        if self.options.gp3d:
            assert {"claimslist", "listclaims"} <= labels, labels
        b.drain()
        self.lp("user Maple permission set lab.guarded false", "Set lab.guarded to false")
        assert "guarded" not in self.listed(a, None)
        self.lp("user Maple permission set lab.command.open false", "Set lab.command.open to false")
        assert "open" not in self.listed(a, None)
        self.lp("user Maple permission set lab.guarded true", "Set lab.guarded to true")
        assert "guarded" in self.listed(a, None)
        a.send("/travel", "LAB now in world_nether")
        time.sleep(1.5)
        a.drain()
        self.lp("user Maple permission unset lab.command.open", "Unset lab.command.open")
        a.permission("lab.command.open", True)
        time.sleep(1.5)
        for player in (a, b):
            while not player.queue.empty():
                line = player.queue.get()
                assert "SugarTab" not in line, f"{player.name} got an update which the client no longer hides"
        a.send("/travel", "LAB now in world$")
        self.step("SugarTab's live list follows permissions, for the player who asked")

    def run(self):
        start = time.monotonic()
        try:
            if self.java8:
                self.old_java()
            else:
                for check in self.checks:
                    check(self)
            log = (self.folder / "server.log").read_text(errors="replace")
            problems = [x for x in log.splitlines()
                        if re.search(r"^\s+at .*(luckperms|sugarperms)|Exception.*(luckperms|sugarperms)", x) and "UnsupportedOperationException" not in x
                        and "BetaLoaderPlugin.<init>" not in x]
            if Lab.no_database not in self.checks:
                assert not problems, problems[:5]
            self.step(f"PASS in {time.monotonic() - start:.0f}s, {self.folder}")
            return True
        except Exception as e:
            self.step(f"FAIL {type(e).__name__}: {e}, {self.folder}")
            for process in (*self.players, self.server):
                if process:
                    process.p.kill()
            return False


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("servers", nargs="+", help="name=java home=server jar, only checks the refusal on Java 8")
    parser.add_argument("--named", required=True, help="Feather-named Beta server, only for the test client")
    parser.add_argument("--client-java", default=os.environ.get("JAVA_HOME", "/usr"), help="JDK 17 or newer")
    parser.add_argument("--gp3d", help="GriefPrevention3D-Poseidon jar")
    parser.add_argument("--sugartab", help="sugartab-beta-server jar")
    parser.add_argument("--work", help="where to put the disposable folders")
    options = parser.parse_args()
    options.java = str(Path(options.client_java) / "bin/java")
    options.javac = str(Path(options.client_java) / "bin/javac")
    options.plugin = next((ROOT / "bukkit-beta/loader/build/libs").glob("LuckPerms-Bukkit-Beta-*.jar"))
    os.environ.pop("JAVA_TOOL_OPTIONS", None)
    classes = tempfile.mkdtemp(prefix="sugarperms-client-", dir=options.work)
    subprocess.run([options.javac, "--release", "17", "-cp", options.named, "-d", classes, ROOT / "babric/lab/Player.java"], check=True)
    options.client = f"{classes}{os.pathsep}{options.named}"
    labs, results = [], []
    for server in options.servers:
        labs.append(Lab(options, (Lab.first, Lab.second), *server.split("=")))
        if not labs[-1].java8:
            labs.append(Lab(options, (Lab.no_database,), *server.split("=")))
    threads = [threading.Thread(target=lambda lab=lab: results.append(lab.run())) for lab in labs]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    raise SystemExit(0 if len(results) == len(labs) and all(results) else 1)


main()
