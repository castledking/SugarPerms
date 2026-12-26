"""Run the Bukkit builds on Paper 1.7.10 to 1.12.2, with real players. See README.md."""
import argparse
import re
import subprocess
import tempfile
import time
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import run

REFUSED = "you do not have permission to perform this command"
# Paper 1.7.10 still has Bukkit's own commands, with other permissions and texts
BUKKIT = {"commands.generic.permission": f"(?:{REFUSED}|You don't have permission)", "commands.time.set": "Set time to", "commands.weather.?": "Changed weather to",
          "commands.message(.display)?": r"\[Alice->Bob", "commands.deop.success": "De-opped"}
VANILLA = {"commands.generic.permission": f"(?:commands.generic.permission|{REFUSED})"}
WORLDS = {"world=the_nether": "world=world_nether", "world=overworld": "world=world"}


class Paper(run.Lab):
    """The same checks as for the mods, except where the plugin differs. It is the one of LuckPerms, without changes."""

    mods = "plugins"

    def __init__(self, options, name):
        super().__init__(options, name)
        if self.minor in (8, 9): # their commands have no other names
            self.aliases = "tell", "minecraft:tell"
        (self.folder / "bukkit.yml").write_text("settings:\n  connection-throttle: -1\n")

    def launch(self):
        return [self.options.java, "-Xmx900M", "-Xms256M", "-Dfile.encoding=UTF-8", "-jar", "paper.jar", "nogui"]

    def words(self, pattern):
        for key, text in (BUKKIT if self.minor == 7 else VANILLA).items() if pattern else ():
            pattern = re.sub(key, lambda _: text, pattern.replace("\\.", "."))
        return pattern

    def node(self, text):
        for key, world in WORLDS.items():
            text = text.replace(key, world)
        if self.minor == 7:
            text = re.sub(r"minecraft(\\?)\.command\\?\.time", r"bukkit\1.command\1.time\1.\1*", text) # one for setting it, one for adding to it
            text = re.sub(r"minecraft(\\?)\.command", r"bukkit\1.command", text)
        return text

    def console(self, line, expected=None):
        return super().console(self.node(line), expected and self.node(expected))

    def finds_commands(self):
        pass

    def help(self, name):
        text = self.bot("chat", name, "/help time", r"chat .*(Help: /time|No help for time)")
        return "commands.time.usage" if "Help: " in text else ""

    def run(self):
        self.first_start()
        self.plugins()
        self.stop()
        self.start()
        self.join("Alice")
        self.allowed("Alice", "/time set 1200", r"commands\.time\.set")
        self.checks("Alice", "lab.saved", "true/true")
        self.ok("permissions survive a restart")
        self.stop()
        for line in self.server.all:
            assert not re.search(r"(NoSuchMethod|NoClassDef|AbstractMethod|Verify)Error|Could not pass event", line), line

    def commands(self):
        self.bot("chat", "Alice", "/lp info", "chat .*Running .*LuckPerms", never="Storage|Platform")
        time.sleep(0.6) # LuckPerms ignores players who are faster
        self.bot("chat", "Alice", "/lp user Alice permission set stolen.rights true")
        self.console("lp user Alice permission check stolen.rights", "undefined|not have")
        self.set("Alice", "luckperms.user.info", "true")
        time.sleep(0.6)
        self.bot("chat", "Alice", "/lp user Bob info", r"chat [\s\S]*" + run.offline("Bob"))
        assert "info" in self.tab("Alice", "/lp user Bob i")
        time.sleep(0.6)
        self.bot("chat", "Alice", "/lp user Bob permission set a.b true", "chat .*do not have permission")
        self.unset("Alice", "luckperms.user.info")
        self.ok("/lp for players with its own permissions")
        self.clicks()
        self.rcon("lp user Alice permission set lab.rcon true") # it doesn't wait for the answer
        self.checks("Alice", "lab.rcon", "true/true")
        x, y, z = map(int, self.join("Carol").split()[1:])
        self.bot("quit", "Carol", expected="end ")
        self.console(f"setblock {x} {y + 4} {z} command_block 0 replace {{Command:\"lp user Alice permission set lab.block true\"}}")
        self.console(f"setblock {x + 1} {y + 4} {z} redstone_block")
        time.sleep(1.5)
        self.checks("Alice", "lab.block", "true/true")
        assert not any("ProxiedCommandSender" in line for line in self.server.all), "no answer for RCON or command blocks"
        self.ok("/lp works over RCON and in command blocks")
        self.bot("chat", "Bob", "/deop Bob", r"chat .*commands\.deop\.success")
        self.denied("Bob", self.weather[0])
        self.unset("Bob", "minecraft.command.time")
        self.ok("operators can still be removed")

    def checks(self, name, node, answer):
        self.bot("chat", name, f"/check {node}", f"chat PROBE {re.escape(node)}={answer}", never=f"PROBE {re.escape(node)}=(?!{answer})")

    def plugins(self):
        """What other plugins see through Bukkit."""
        self.join("Alice")
        for node, answer in (("lab.open", "true"), ("lab.guarded", "false"), ("lab.never", "false"), ("lab.child", "false")):
            self.checks("Alice", node, answer + "/")
        self.denied("Alice", "/secured")
        self.set("Alice", "lab.guarded", "true")
        self.bot("chat", "Alice", "/secured", "chat PROBE ran guarded")
        self.denied("Bob", "/guarded")
        self.console("op Bob", r"commands\.op\.success|Opped Bob")
        self.bot("chat", "Bob", "/guarded", "chat PROBE ran guarded")
        self.set("Bob", "lab.guarded", "false")
        self.denied("Bob", "/guarded")
        self.checks("Bob", "lab.guarded", "false/true op=true")
        self.set("Bob", "lab.open", "false")
        self.denied("Bob", "/open")
        self.ok("commands of plugins, their defaults, and denials for operators")
        self.set("Alice", "lab.parent", "true")
        self.checks("Alice", "lab.child", "true/")
        self.set("Alice", "lab.child", "false")
        self.checks("Alice", "lab.child", "false/true")
        self.ok("child permissions")
        self.bot("chat", "Alice", "/attach lab.attached true", "chat PROBE attached true")
        self.checks("Alice", "lab.attached", "true/true")
        self.checks("Bob", "lab.attached", "")
        self.bot("chat", "Alice", "/attach", "chat PROBE attached false")
        self.checks("Alice", "lab.attached", "false/false")
        self.ok("permissions that a plugin attaches")
        self.console("lp group default permission set lab.listen true", "Set lab.listen")
        self.set("Bob", "lab.listen", "false")
        self.bot("chat", "Bob", "/shout lab.listen hello")
        self.wait("Alice", "chat PROBE shouts hello")
        self.bot("chat", "Bob", "/check lab.listen", "chat PROBE lab.listen=false", never="PROBE shouts")
        self.ok("messages for everyone with a permission")
        self.console("deop Bob", r"commands\.deop\.success|De-opped Bob")
        self.set("Alice", "lab.saved", "true")


def build_probe(options, folder):
    game = next(Path(options.servers).glob("paper-1.7.10/cache/patched_*.jar"), None) or next(Path(options.servers).glob("paper-*/cache/patched_*.jar"))
    subprocess.run([Path(options.java).with_name("javac"), "-nowarn", "-cp", game, "-d", folder, run.HERE / "probe/bukkit/BukkitProbe.java"], check=True)
    file = folder / "Probe.jar"
    with zipfile.ZipFile(file, "w") as z:
        z.write(run.HERE / "probe/bukkit/plugin.yml", "plugin.yml")
        z.write(folder / "BukkitProbe.class", "BukkitProbe.class")
    return file


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    run.arguments(parser)
    parser.add_argument("names", nargs="+", help="folders of installed servers, such as paper-1.8.8")
    options = parser.parse_args()

    def one(name):
        lab = Paper(options, name)
        return run.attempt(lab, lab.run)

    failed = 0
    with tempfile.TemporaryDirectory() as folder, ThreadPoolExecutor(options.jobs) as pool:
        options.extra = [build_probe(options, Path(folder))]
        for name, (error, seconds, lab) in zip(options.names, pool.map(one, options.names)):
            done = lab.passed[-1] if lab.passed else "nothing"
            print(f"{'FAIL' if error else 'PASS'} {name}: {len(lab.passed)} checks in {seconds:.0f}s" + (f", after '{done}': {error}\n     {lab.folder}" if error else ""), flush=True)
            failed += bool(error)
    raise SystemExit(failed > 0)


if __name__ == "__main__":
    main()
