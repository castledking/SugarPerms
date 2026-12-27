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

# files of Permissions 2.7.4, one for each world
OLD_FILES = {"world.yml": """
plugin:
    permissions:
        system: default
groups:
    Default:
        default: true
        info: {prefix: '&7', suffix: '', build: false}
        inheritance:
        permissions: [foo.help, 'bar.*']
    Builder:
        default: false
        info: {prefix: '&a[B] ', suffix: '', build: true, homes: 3}
        inheritance: [default]
        permissions: [essentials.home, '-bar.secret', lab.guarded]
    Super Admins:
        default: false
        info: {prefix: '&c[A] ', suffix: '!', build: true}
        inheritance: [Builder]
        permissions: ['*', '-lab.member']
users:
    Maple:
        group: Super Admins
        info: {prefix: '&b[M] '}
        permissions: [bar.secret]
    birch:
        group: Builder
        permissions:
    Rowan:
        group: Builder
        permissions: ['-essentials.home']
""", "world_nether.yml": """
plugin:
    permissions:
        system: default
groups:
    Default:
        default: true
        info: {prefix: '', suffix: '', build: false}
        inheritance:
        permissions: [foo.nether]
    Builder:
        default: false
        info: {prefix: '&2[N] ', suffix: '', build: true}
        inheritance: [Default]
        permissions: [bar.nether]
users:
    Maple:
        group: Builder
        permissions:
"""}
# files of GroupManager, where the player's own list wins
GROUP_MANAGER_FILES = {"groups.yml": """
groups:
    Default:
        default: true
        permissions: [foo.help]
        inheritance: []
        info: {prefix: '', suffix: '', build: false}
    Head Builder:
        default: false
        permissions: ['bar.*', '-bar.secret', '-bar.most.*', '+bar.most.one']
        inheritance: [default]
        info: {prefix: '&e', suffix: '', build: true}
""", "users.yml": """
users:
    birch:
        group: Head Builder
        permissions: [bar.secret]
        subgroups: []
"""}
# What Permissions 2.7.4 says about them. Checked with the original too if there is --original.
OLD_ANSWERS = [("Maple", x) for x in """has lab.unknown = true
has lab.member = false
has bar.secret = false
has bar.other = true
getUserPermissionString world Maple prefix = &b[M] 
builds = true/true
getGroup world Maple = Super Admins
getGroupPrefix world super admins = $c[A] 
getGroupSuffix world Super Admins = !
getGroupPermissionInteger world Builder homes = 3
getGroupPermissionInteger world Super Admins homes = -1
getGroup world_nether Maple = Builder
getGroupPrefix world_nether builder = $2[N] 
has world_nether Maple bar.nether = true
has world_nether Maple lab.unknown = false
inSingleGroup world Maple Super Admins = true
canGroupBuild world Super Admins = true
canGroupBuild world Default = false""".split("\n")] + [("Birch", x) for x in """has lab.guarded = true
has essentials.home = true
has bar.other = true
has bar.secret = false
has foo.help = true
has foo.none = false
builds = true/true
getGroup world Birch = Builder
inGroup world Birch default = true
getPermissionString world Birch prefix = &a[B] 
getPermissionInteger world Birch homes = 3
getGroup world_nether Birch = Default
has world_nether Birch foo.nether = true
has world_nether Birch foo.help = false""".split("\n")] + [("Cedar", x) for x in """has foo.help = true
has essentials.home = false
builds = false/false
getGroup world Cedar = Default
getPermissionString world Cedar prefix = &7
inGroup world Cedar Builder = false""".split("\n")]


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
        self.send(line, DENY.pattern, never="LAB ran|LAB now|blocks left|blocks from play")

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
        self.folder = Path(tempfile.mkdtemp(prefix=f"sugarperms-{name}-", dir=options.work))
        shutil.copy(server, self.folder / "server.jar")
        plugins = self.folder / "plugins"
        (plugins / "LuckPerms").mkdir(parents=True)
        if Lab.imported in checks and options.original:
            shutil.copy(options.original, plugins / "Permissions.jar")
        else:
            shutil.copy(options.plugin, plugins)
        for extra in (options.gp3d, options.sugartab):
            if extra:
                shutil.copy(extra, plugins)
        self.compile("Lab", (HERE / "plugin.yml").read_text(), server)
        if Lab.old_plugins in checks or Lab.imported in checks:
            if not (plugins / "Permissions.jar").exists():
                shutil.copy(options.bridge, plugins)
            self.compile("OldLab", "name: OldLab\nmain: OldLab\nversion: '1'\ncommands:\n  old: {description: Ask the old plugin}\n",
                         f"{server}{os.pathsep}{options.bridge}")
        if options.sugartab:
            (plugins / "SugarTabBeta").mkdir()
            (plugins / "SugarTabBeta/commands.txt").write_text("auto\nstsync SugarTabBeta *\nopen Lab *\n")
        (self.folder / "server.properties").write_text(
            f"level-name=world\nserver-ip=127.0.0.1\nserver-port=0\nonline-mode=false\nallow-nether=true\n"
            "spawn-animals=false\nspawn-monsters=false\nview-distance=3\nspawn-protection=0\n")
        self.server, self.players = None, []

    def compile(self, name, description, classpath):
        classes = self.folder / name
        subprocess.run([self.options.javac, "--release", "8", "-nowarn", "-Xlint:-options", "-proc:none", "-cp", classpath, "-d", classes, HERE / f"{name}.java"],
                       check=True, capture_output=True)
        with zipfile.ZipFile(self.folder / f"plugins/{name}.jar", "w") as jar:
            jar.writestr("plugin.yml", description)
            for file in classes.iterdir():
                jar.write(file, file.name)

    def commands(self, *lines):
        (self.folder / "plugins/LuckPerms/commands.properties").write_text("synthetic-command-permissions=true\n" + "\n".join(lines) + "\n")

    def start(self, *properties):
        with socket.socket() as s:  # only now, or another server may have taken it
            s.bind(("127.0.0.1", 0))
            self.port = str(s.getsockname()[1])
        file = self.folder / "server.properties"
        file.write_text(re.sub("server-port=.*", f"server-port={self.port}", file.read_text()))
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
            b.send("/claimslist", "blocks left|blocks from play")
            self.lp("user Maple permission set griefprevention.claimslist false", "Set griefprevention.claimslist to false")
            a.permission("griefprevention.claimslist", False, True)
            a.denied("/claimslist")
            a.denied("/listclaims")
            b.send("/claimslist", "blocks left|blocks from play")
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

    def old(self, player, question, answer):
        """Ask through the old Permissions plugin until the answer is right."""
        end = time.monotonic() + 6
        while True:
            line = player.send(f"/old {question}", "OLD .*;").strip()
            if line.endswith(f" = {answer};"):
                return
            assert time.monotonic() < end, f"wanted {answer!r}, got {line}"
            time.sleep(0.2)

    def old_plugins(self):
        """The bridge for plugins from before Bukkit had permissions."""
        self.start()
        self.server.wait("OLD found 2.7.4 enabled=true static=true", 90)
        self.server.wait(r"Done \(", 90)
        a, b = self.join("Maple"), self.join("Birch")
        a.wait("SPAWN", 30)
        b.wait("SPAWN", 30)

        self.old(a, "has lab.member", "true")
        self.old(a, "has lab.guarded", "false")
        self.old(a, "has lab.unknown", "false")
        self.lp("user Maple permission set lab.guarded true", "Set lab.guarded to true")
        self.old(a, "has lab.guarded", "true")
        self.old(b, "has lab.guarded", "false")
        for user, answer in ("Maple", "true"), ("maple", "true"), ("Birch", "false"), ("Nobody", "false"), ("-", "false"):
            self.old(b, f"has world {user} lab.guarded", answer)
            self.old(b, f"permission - {user} lab.guarded", answer)
        self.lp("user Maple permission set lab.member false", "Set lab.member to false")
        self.server.send("op Maple", OP)
        self.old(a, "has lab.unknown", "true")
        self.old(a, "has lab.member", "false")
        for world in "world", "world_nether":
            self.old(a, f"has {world} Maple lab.unknown", "true")
            self.old(a, f"has {world} Maple lab.member", "false")
        self.server.send("deop Maple", DEOP)
        self.old(a, "has lab.unknown", "false")
        self.old(a, "has world_nether Maple lab.unknown", "false")
        self.step("old plugins get the same answers, operators and denials included")

        self.lp("user Maple permission set lab.nether true world=world_nether", "Set lab.nether to true")
        self.old(b, "has world_nether Maple lab.nether", "true")
        for world in "world", "-", "nowhere":
            self.old(b, f"has {world} Maple lab.nether", "false")
        a.send("/travel", "LAB now in world_nether")
        self.old(a, "has lab.nether", "true")
        self.old(b, "has world Maple lab.nether", "false")
        self.old(b, "has - Maple lab.nether", "true")
        a.send("/travel", "LAB now in world$")
        self.step("in every world")

        self.lp("creategroup visitors 10", "visitors was successfully created")
        self.lp("user Birch parent add visitors", "now inherits permissions from visitors")
        self.old(b, "getGroup world Birch", "visitors")
        self.old(b, "getPrimaryGroup world_nether Birch", "visitors")
        self.old(b, "getGroups Birch", "visitors,default")
        self.old(b, "getGroup Maple", "default")
        self.old(b, "getGroup world Nobody", "null")
        self.old(b, "getGroups world Nobody", "")
        for group, both, single in ("visitors", "true", "true"), ("Default", "true", "false"), ("nobody", "false", "false"), ("-", "false", "false"):
            self.old(b, f"inGroup world Birch {group}", both)
            self.old(b, f"inGroup Birch {group}", both)
            self.old(b, f"inSingleGroup world Birch {group}", single)
        self.lp('group visitors meta setprefix 5 "&a[V&l]"', "set")
        self.lp("group visitors meta setsuffix 5 !", "set")
        self.old(b, "getGroupPrefix world Visitors", "$a[V&l]")
        self.old(b, "getGroupPrefix visitors", "$a[V&l]")
        self.old(b, "getGroupSuffix world visitors", "!")
        self.old(b, "getUserPrefix world Birch", "$a[V&l]")
        self.old(b, "getGroupPrefix default", "")
        self.old(b, "getGroupPrefix nobody", "null")
        self.step("groups and prefixes")

        self.lp("group visitors meta set homes 3", "homes")
        self.old(b, "getGroupPermissionInteger world visitors homes", "3")
        self.old(b, "getPermissionInteger world Birch homes", "3")
        self.old(b, "getUserPermissionInteger world Birch homes", "-1")
        self.old(b, "getPermissionInteger world Maple homes", "-1")
        self.lp("user Birch meta set homes 5", "homes")
        self.old(b, "getUserPermissionInteger world Birch homes", "5")
        self.old(b, "getUserPermissionDouble Birch homes", "5.0")
        self.old(b, "getPermissionString world Birch homes", "5")
        self.old(b, "getGroupPermissionString world visitors prefix", "&a[V&l]")
        self.old(b, "getUserPermissionString world Birch prefix", "")
        self.lp('user Birch meta setprefix 7 "[B]" world=world_nether', "set")
        self.old(b, "getUserPermissionString world_nether Birch prefix", "[B]")
        self.old(b, "getUserPermissionString world Birch prefix", "")
        self.old(b, "getPermissionString world_nether Birch prefix", "[B]")
        self.old(b, "getPermissionBoolean world Birch homes", "false")
        self.old(b, "canGroupBuild world visitors", "true")
        self.old(b, "canUserBuild world Birch", "true")
        self.lp("group visitors meta set build false", "build")
        self.old(b, "canGroupBuild world visitors", "false")
        self.old(b, "canUserBuild world Birch", "false")
        self.old(b, "canGroupBuild world default", "true")
        self.step("values from the old files")

        self.old(b, "addUserPermission world Birch lab.guarded", "null")
        self.server.wait("A plugin called addUserPermission, which does nothing")
        self.old(b, "has lab.guarded", "false")
        for world, answer in ("world", "true"), ("nowhere", "false"), ("-", "false"):
            self.old(b, f"checkWorld {world}", answer)
        self.server.send("reload")
        time.sleep(3)
        self.old(a, "has lab.guarded", "true")
        self.old(a, "has lab.member", "false")
        self.old(b, "getGroup world Birch", "visitors")
        self.step("nothing changes data, and a reload with players online")
        self.stop()

    def ask_all(self, players):
        """What an old plugin hears must not change with the import."""
        for name, line in OLD_ANSWERS:
            question, answer = line.split(" = ")
            self.old(players[name], re.sub("(?i)(super) (admins)", r"\1+\2", question), answer)
        players["Birch"].send("/travel", "LAB now in world_nether")
        self.old(players["Birch"], "builds", "false/false")
        self.old(players["Birch"], "has lab.guarded", "false")
        players["Birch"].send("/travel", "LAB now in world$")

    def everyone(self, *names):
        players = {name: self.join(name) for name in names}
        for player in players.values():
            player.wait("SPAWN", 30)
        return players

    def imported(self):
        """Files of the old Permissions plugin, first with the original if there is one, then with SugarPerms."""
        plugins = self.folder / "plugins"
        (plugins / "Permissions").mkdir()
        for name, text in OLD_FILES.items():
            (plugins / "Permissions" / name).write_text(text)
        self.start()
        self.server.wait(r"Done \(", 90)
        if self.options.original:
            self.ask_all(self.everyone("Maple", "Birch", "Cedar"))
            self.step("the original Permissions gives these answers")
            self.stop()
            (plugins / "Permissions.jar").unlink()
            shutil.copy(self.options.plugin, plugins)
            shutil.copy(self.options.bridge, plugins)
            self.start()
            self.server.wait(r"Done \(", 90)
        else:
            self.everyone("Birch")["Birch"].p.stdin.close()  # the file has another spelling of the name
            time.sleep(2)

        self.server.drain()
        self.lp("import Permissions", "Found 4 groups of Permissions 2, and 3 players with more than the default group. Importing the groups and 3 players")
        self.server.wait("Worlds with their own rules.*: world_nether", 5)
        self.server.wait("COMPLETED", 20)
        log = "".join(self.server.lines)
        for text in ("may not place or break blocks", "Groups with a new name: Super Admins is super_admins", "Have not played here yet.*: .*Rowan"):
            assert re.search(text, log), text
        self.ask_all(self.everyone("Maple", "Birch", "Cedar"))
        self.step("the same answers after an import")

        rowan = self.everyone("Rowan")["Rowan"]
        self.old(rowan, "has essentials.home", "false")
        self.old(rowan, "has lab.guarded", "true")
        self.old(rowan, "getGroup world Rowan", "Builder")
        self.old(rowan, "builds", "true/true")
        self.step("someone who joins later has what the files said")

        self.stop()
        self.start()
        self.server.wait(r"Done \(", 90)
        players = self.everyone("Maple", "Birch", "Cedar")
        self.ask_all(players)
        self.lp("user Cedar permission set permissions.build true", "Set permissions.build to true")
        self.old(players["Cedar"], "builds", "true/true")
        self.lp("user Cedar permission set permissions.build false", "Set permissions.build to false")
        self.old(players["Cedar"], "builds", "false/false")
        self.lp("user Maple permission set -* true", "Set")
        self.old(players["Maple"], "builds", "true/true")
        self.step("and after a restart, and /lp can change them")

        folder = plugins / "GroupManager/worlds/world"
        folder.mkdir(parents=True)
        for name, text in GROUP_MANAGER_FILES.items():
            (folder / name).write_text(text)
        self.lp("import GroupManager --replace", "Found 2 groups of GroupManager, and 1 players with more than the default group. Importing the groups and 1 players")
        self.server.wait("COMPLETED", 20)
        for question, answer in (("has bar.secret", "true"), ("has bar.other", "true"), ("has bar.most.one", "true"), ("has bar.most.two", "false"), ("has foo.help", "true"),
                                 ("getGroup world Birch", "Head Builder"), ("getGroupPrefix world head+builder", "$e"), ("canGroupBuild world Default", "false"), ("builds", "true/true")):
            self.old(players["Birch"], question, answer)
        self.step("and the files of GroupManager")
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
            for check in self.checks:
                check(self)
            log = (self.folder / "server.log").read_text(errors="replace")
            problems = [x for x in log.splitlines()
                        if re.search(r"^\s+at .*(luckperms|sugarperms)|Exception.*(luckperms|sugarperms)", x)]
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
    parser.add_argument("servers", nargs="+", help="name=java home=server jar")
    parser.add_argument("--named", required=True, help="Feather-named Beta server, only for the test client")
    parser.add_argument("--client-java", default=os.environ.get("JAVA_HOME", "/usr"), help="JDK 17 or newer")
    parser.add_argument("--gp3d", help="GriefPrevention3D-Poseidon jar")
    parser.add_argument("--sugartab", help="sugartab-beta-server jar")
    parser.add_argument("--original", help="Permissions 2.7.4, to check what the import has to match")
    parser.add_argument("--jobs", type=int, default=8, help="how many servers run at once")
    parser.add_argument("--work", help="where to put the disposable folders")
    options = parser.parse_args()
    options.java = str(Path(options.client_java) / "bin/java")
    options.javac = str(Path(options.client_java) / "bin/javac")
    options.plugin = max((ROOT / "bukkit-beta/loader/build/libs").glob("LuckPerms-Bukkit-Beta-*.jar"), key=os.path.getmtime)
    options.bridge = max((ROOT / "bukkit-beta/permissions-bridge/build/libs").glob("SugarPerms-PermissionsBridge-Beta-*.jar"), key=os.path.getmtime)
    os.environ.pop("JAVA_TOOL_OPTIONS", None)
    classes = tempfile.mkdtemp(prefix="sugarperms-client-", dir=options.work)
    subprocess.run([options.javac, "--release", "17", "-cp", options.named, "-d", classes, ROOT / "babric/lab/Player.java"], check=True)
    options.client = f"{classes}{os.pathsep}{options.named}"
    labs, results = [], []
    for server in options.servers:
        labs.append(Lab(options, (Lab.first, Lab.second), *server.split("=")))
        labs.append(Lab(options, (Lab.no_database,), *server.split("=")))
        labs.append(Lab(options, (Lab.old_plugins,), *server.split("=")))
        labs.append(Lab(options, (Lab.imported,), *server.split("=")))
    jobs = threading.Semaphore(options.jobs)

    def run(lab):
        with jobs:
            results.append(lab.run())

    threads = [threading.Thread(target=run, args=(lab,)) for lab in labs]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    raise SystemExit(0 if len(results) == len(labs) and all(results) else 1)


if __name__ == "__main__":
    main()
