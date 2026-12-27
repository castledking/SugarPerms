"""The checks of run.py for Minecraft up to 1.2.5, where commands are a part of the server and answer in its log."""
import json
import re
import time

import run

NO = "do not have permission"


def is_early(name):
    version = name.split("-", 1)[1]
    return version.startswith("b") or int(version.split(".")[1]) < 3


class Early(run.Lab):
    def __init__(self, options, name):
        super().__init__(options, name)
        self.beta = self.version.startswith("b")
        self.uses_rcon = not self.beta
        self.by_prefix = self.minor < 2 # "/stopwatch" stops the server

    def allowed(self, name, command, expected):
        self.server.drain()
        self.bot("chat", name, command)
        self.server.wait(f"{name}: {expected}", never=f"{name} tried command")

    def ignored(self, name, command):
        """What the game does without a permission: nothing, apart from a line in the log."""
        self.server.drain()
        self.bot("chat", name, command)
        self.server.wait(re.escape(f"{name} tried command: {command[1:]}"), never=f"{name}: ")

    def denied(self, name, command):
        self.server.drain()
        self.bot("chat", name, command, f"chat .*{NO}")
        assert not any(line.count(f"{name}: ") or "Stopping" in line for line in list(self.server.queue.queue)), "it still ran"

    def first_start(self):
        self.start()
        found = next(l for l in self.server.all + [self.server.wait("Found the permissions of", 20)] if "Found the permissions" in l)
        assert int(re.search(r"of (\d+) commands", found)[1]) >= 21, found
        for name in ("Alice", "Bob"):
            self.join(name)
        self.ok("players join")
        self.console("lp user Alice info", run.offline("Alice"))
        self.ok("accounts keep the id they get in later versions")

        time_set = "Set time to"
        self.ignored("Alice", "/time set 100")
        self.set("Alice", "minecraft.command.time", "true")
        self.allowed("Alice", "/time set 200", time_set)
        self.ignored("Alice", "/save-on")
        self.ignored("Bob", "/time set 300")
        self.ok("a grant gives one command to one player, and no operator rights")

        self.set("Alice", "minecraft.command.time", "false")
        self.denied("Alice", "/time set 100")
        self.unset("Alice", "minecraft.command.time")
        self.ignored("Alice", "/time set 100")
        self.ok("changes apply at once, unset falls back to the game")

        self.console("op Bob", "Opping Bob")
        self.allowed("Bob", "/time set 400", time_set)
        self.set("Bob", "minecraft.command.time", "false")
        self.denied("Bob", "/time set 400")
        self.allowed("Bob", "/save-on", "Enabling level saving")
        self.ok("a denial binds operators, who keep everything else")

        self.set("Bob", "minecraft.command.stop", "false")
        for line in ("/stop", "/STOP", "/Stop now", *(["/stopwatch"] if self.by_prefix else [])):
            self.denied("Bob", line)
        if not self.by_prefix:
            self.server.drain()
            self.bot("chat", "Bob", "/stopwatch")
            self.server.wait("Unknown console command", never="Stopping")
        self.unset("Bob", "minecraft.command.stop")
        self.ok("another spelling doesn't get around a denial")

        self.console("lp group default permission set minecraft.command.tell false", "Set minecraft.command.tell")
        self.console("lp group default permission set minecraft.command.kill false", "Set minecraft.command.kill")
        self.denied("Alice", "/tell Bob hello")
        self.denied("Alice", "/kill")
        self.bot("chat", "Alice", "/me waves", r"chat .*\* Alice waves")
        self.console("lp group default permission unset minecraft.command.tell", "Unset minecraft.command.tell")
        self.console("lp group default permission unset minecraft.command.kill", "Unset minecraft.command.kill")
        self.bots.drain()
        self.bots.write(json.dumps({"do": "chat", "name": "Alice", "text": "/tell Bob hello"}))
        self.wait("Bob", "chat .*Alice whispers hello")
        self.ok("groups, and commands that everyone has")

        self.console("lp creategroup builder", "builder was successfully created")
        self.console("lp group builder permission set minecraft.command.* true", r"Set minecraft\.command\.\*")
        self.console("lp group builder permission set minecraft.command.stop false", r"Set minecraft\.command\.stop")
        self.console("lp user Alice parent add builder", "now inherits permissions from builder")
        self.allowed("Alice", "/time set 600", time_set)
        self.denied("Alice", "/stop")
        self.console("lp user Alice parent remove builder", "no longer inherits permissions from builder")
        self.ignored("Alice", "/time set 600")
        self.ok("wildcards and inheritance")

        self.console("lp user Alice permission settemp minecraft.command.time true 3s", "Set minecraft.command.time to true for Alice")
        self.allowed("Alice", "/time set 700", time_set)
        time.sleep(6.5)
        self.ignored("Alice", "/time set 700")
        self.ok("temporary permissions end")

        self.contexts(time_set)
        self.commands()
        self.identity(time_set)

    def contexts(self, time_set):
        if self.version != "b1.7.3":
            self.set("Alice", "minecraft.command.time", "true", "gamemode=creative")
            self.ignored("Alice", "/time set 800")
            self.console("gamemode Alice 1")
            self.wait("Alice", "mode 1")
            self.allowed("Alice", "/time set 800", time_set)
            self.console("gamemode Alice 0")
            self.wait("Alice", "mode 0")
            self.ignored("Alice", "/time set 800")
            self.unset("Alice", "minecraft.command.time", "gamemode=creative")
            self.ok("game mode contexts")

        self.set("Alice", "minecraft.command.time", "true", "world=the_nether")
        self.ignored("Alice", "/time set 900")
        for attempt in range(6):
            self.console("op Alice", "Opping Alice") # the spawn is always protected
            self.console("give Alice 90 1", "Giving Alice some 90")
            try:
                self.wait("Alice", "slot 36 90", timeout=5)
                self.bot("portal", "Alice")
                time.sleep(0.5)
                self.console("deop Alice", "De-opping Alice")
                self.wait("Alice", "world -1", timeout=8)
                break
            except AssertionError:
                # Beta lets players appear on a beach or in the sea, where the item and the portal get lost. The next life starts somewhere else.
                assert attempt < 5, "Alice never got to the Nether"
                self.bot("chat", "Alice", "/kill", "world 0", timeout=20)
                self.wait("Alice", "position ")
        self.wait("Alice", "position ")
        self.allowed("Alice", "/time set 900", time_set)
        self.unset("Alice", "minecraft.command.time", "world=the_nether")
        self.ok("world contexts, after a real portal")

        self.set("Alice", "minecraft.command.time", "true", "world=overworld")
        self.ignored("Alice", "/time set 950")
        self.bot("chat", "Alice", "/kill", "world 0", timeout=20)
        self.wait("Alice", "position ")
        self.allowed("Alice", "/time set 950", time_set)
        self.unset("Alice", "minecraft.command.time", "world=overworld")
        self.ok("permissions survive a respawn")

    def commands(self):
        def lp(line, expected, never=None):
            time.sleep(0.6) # LuckPerms ignores players who are faster
            self.bot("chat", "Alice", line, f"chat .*{expected}", never=never)
        # it says that it's there, but none of its commands
        lp("/lp info", "Running .*LuckPerms", never="Platform")
        lp("/lp user Alice permission set stolen.rights true", "Running .*LuckPerms", never="Platform|stolen")
        self.console("lp user Alice permission check stolen.rights", "undefined|not have")
        self.set("Alice", "luckperms.user.info", "true")
        lp("/lp user Bob info", run.offline("Bob"))
        lp("/LuckPerms user Bob permission set a.b true", NO)
        self.console("lp user Bob permission check a.b", "undefined|not have")
        self.unset("Alice", "luckperms.user.info")
        self.ok("/lp for players with its own permissions")
        if self.uses_rcon:
            assert "Running LuckPerms" in self.rcon("lp info"), "nothing over RCON"
            self.ok("/lp answers over RCON")
        self.allowed("Bob", "/deop Bob", "De-opping Bob")
        self.ignored("Bob", "/save-on")
        self.unset("Bob", "minecraft.command.time")
        self.ok("operators can still be removed")

    def identity(self, time_set):
        self.set("Alice", "minecraft.command.time", "true")
        self.bots.drain()
        second = self.players("second")
        try:
            second.write(json.dumps({"do": "join", "name": "Alice"}))
            self.wait("Alice", "end ", timeout=35)
            second.wait('"type":"position"', 35)
            time.sleep(0.5)
            self.server.drain()
            second.write(json.dumps({"do": "chat", "name": "Alice", "text": "/time set 1000"}))
            self.server.wait(f"Alice: {time_set}", never="Alice tried command")
        finally:
            second.p.stdin.close()
            second.p.wait(10)
        self.ok("the same account joining twice")

        names = [f"Crowd{i}" for i in range(12)]
        for name in names[::2]:
            self.join(name)  # someone who never joined can't be looked up by name
            self.set(name, "minecraft.command.time", "true")
            self.bot("quit", name, expected="end ")
        self.bots.drain()
        for name in names:
            self.bots.write(json.dumps({"do": "join", "name": name}))
        waiting = set(names)
        while waiting:
            event = json.loads(self.bots.wait('"type":"(position|end|error)"', 40))
            assert event["type"] == "position", event
            waiting.discard(event["name"])
        self.server.drain()
        for name in names:
            self.bots.write(json.dumps({"do": "chat", "name": name, "text": "/time set 1100"}))
        answers = {}
        while len(answers) < len(names):
            line = self.server.wait(f"Crowd\\d+(: {time_set}| tried command)", 15)
            answers[re.search(r"Crowd\d+", line)[0]] = "tried" not in line
        assert answers == {name: i % 2 == 0 for i, name in enumerate(names)}, answers
        self.ok("twelve players at once get their own answers")

    def second_start(self):
        with open(self.folder / "config/luckperms/commands.properties", "a") as file:
            file.write("command.save-on=my.saving\ncommand.nothing=auto\n")
        self.start()
        self.join("Alice")
        self.allowed("Alice", "/time set 1200", "Set time to")
        self.ok("permissions survive a restart")
        assert any("commands.properties" in line and line.endswith(": nothing") for line in self.server.all), "no warning about /nothing"
        self.set("Alice", "minecraft.command.save-on", "true")
        self.ignored("Alice", "/save-on")
        self.set("Alice", "my.saving", "true")
        self.allowed("Alice", "/save-on", "Enabling level saving")
        self.ok("own permissions for commands")

    def time_keeper(self, name):
        self.allowed(name, "/time set 1300", "Set time to")
        self.ignored(name, "/list")
