"""Run the Bukkit builds on Paper since 1.7.10, with real players. See README.md."""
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
# Since 1.13, a command that a player may not use doesn't exist for them
BRIGADIER = {"commands.generic.permission": f"(?:commands.generic.permission|{REFUSED}|command.unknown.command|Unknown command)"}
WORLDS = {"world=the_nether": "world=world_nether", "world=overworld": "world=world"}


class Paper(run.Lab):
    """The same checks as for the mods, except where the plugin differs. It is the one of LuckPerms, without changes."""

    mods = "plugins"
    old_files = "plugins/Permissions"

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
        self.imported()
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
        self.elsewhere("setblock {} command_block 0 replace {{Command:\"lp user Alice permission set lab.block true\"}}")
        self.bot("chat", "Bob", "/deop Bob", r"chat .*commands\.deop\.success")
        self.denied("Bob", self.weather[0])
        self.unset("Bob", "minecraft.command.time")
        self.ok("operators can still be removed")

    def elsewhere(self, command_block):
        self.rcon("lp user Alice permission set lab.rcon true") # it doesn't wait for the answer
        time.sleep(1)
        self.checks("Alice", "lab.rcon", "true/true")
        if self.minor == 13: # LuckPerms' library for command trees gets in the way there
            self.ok("/lp works over RCON")
            return
        x, y, z = map(int, self.join("Carol").split()[1:])
        self.bot("quit", "Carol", expected="end ")
        self.console(command_block.format(f"{x} {y + 4} {z}"))
        self.console(f"setblock {x + 1} {y + 4} {z} redstone_block")
        time.sleep(1.5)
        self.checks("Alice", "lab.block", "true/true")
        assert not any("ProxiedCommandSender" in line for line in self.server.all), "no answer for RCON or command blocks"
        self.ok("/lp works over RCON and in command blocks")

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
        if self.options.vault:
            self.vault()

    def vault(self):
        """Plugins that ask through Vault."""
        def ask(question, answer, name="Alice"):
            self.bot("chat", name, f"/vaultlab {question}", f"chat VAULT {re.escape(question)}={re.escape(answer)};")

        ask("name", "LuckPerms,LuckPerms,true,true")
        for node, answer in ("lab.guarded", "true"), ("lab.child", "false"), ("lab.open", "true"), ("lab.never", "false"):
            ask("has " + node, ",".join([answer] * 3))
        ask("add lab.vault", "true")
        ask("has lab.vault", "true,true,true")
        ask("has lab.vault", "false,false,false", "Bob")
        ask("remove lab.vault", "true")
        ask("has lab.vault", "false,false,false")
        self.set("Alice", "lab.nether", "true", "world=the_nether")
        ask("nether lab.nether", "true")
        ask("has lab.nether", "false,false,false")
        self.ok("permissions through Vault")
        self.console("lp creategroup crew 20", "crew was successfully created")
        self.console("lp group crew permission set lab.crew true", "Set lab.crew")
        self.console("lp group crew meta setprefix 5 [Crew]", "prefix")
        self.console("lp group crew meta set homes 3", "homes")
        ask("join crew", "true")
        ask("groups crew", "crew,true,2")
        ask("groups crew", "default,false,1", "Bob")
        ask("group crew lab.crew", "true")
        ask("has lab.crew", "true,true,true")
        ask("prefix crew", "[Crew][Crew]")
        ask("setprefix [Alice]", "done")
        ask("prefix crew", "[Alice][Crew]")
        ask("info homes crew", "3,3")
        ask("info homes crew", "-1,3", "Bob")
        self.ok("groups, prefixes and values through Vault")


class NewPaper(Paper):
    """Fewer checks, since these versions belong to LuckPerms. Commands and their texts are different."""

    def __init__(self, options, name):
        super().__init__(options, name)
        properties = self.folder / "server.properties"
        # Without this, newer versions don't even ask for the permission if it's an operator. See the docs.
        (self.folder / "commands.yml").write_text("ignore-vanilla-permissions: true\n")
        properties.write_text(properties.read_text().replace("level-type=FLAT", "level-type=flat").replace("gamemode=0", "gamemode=survival"))

    def words(self, pattern):
        for key, text in BRIGADIER.items() if pattern else ():
            pattern = pattern.replace("\\.", ".").replace(key, text)
        return pattern

    def console(self, line, expected=None):
        for old, new in ("Opped Bob", "Made Bob a server operator"), ("De-opped Bob", "Made Bob no longer a server operator"):
            expected = expected and expected.replace(old, new)
        return super().console(line, expected)

    def first_start(self):
        self.start()
        for name in "Alice", "Bob":
            self.join(name)
        self.console("lp user Alice info", run.offline("Alice"))
        self.ok("players join and keep their ids")
        time_set = r"commands\.time\.set"
        self.denied("Alice", "/time set 100")
        self.set("Alice", "minecraft.command.time", "true")
        self.allowed("Alice", "/time set 200", time_set)
        self.denied("Alice", "/weather clear")
        self.denied("Bob", "/time set 300")
        self.set("Alice", "minecraft.command.time", "false")
        self.denied("Alice", "/time set 100")
        self.console("op Bob", "Opped Bob")
        self.allowed("Bob", "/time set 400", time_set)
        self.set("Bob", "minecraft.command.time", "false")
        self.denied("Bob", "/time set 400")
        self.allowed("Bob", "/weather clear", r"commands\.weather\.")
        self.ok("commands of the game, also denied to operators")
        self.set("Alice", "minecraft.command.time", "true")
        self.wait("Alice", "commands .* time ")
        self.set("Alice", "minecraft.command.time", "false")
        self.wait("Alice", "commands (?!.* time )")
        self.ok("clients hear at once which commands they may use")

        self.console("lp creategroup builder", "builder was successfully created")
        self.console("lp group builder permission set lab.wild.* true", "Set lab.wild")
        self.console("lp user Alice parent add builder", "now inherits permissions from builder")
        self.checks("Alice", "lab.wild.card", "true/")
        self.set("Alice", "lab.wild.card", "false")
        self.checks("Alice", "lab.wild.card", "false/true")
        self.checks("Alice", "lab.wild.other", "true/")
        self.set("Alice", "lab.there", "true", "world=the_nether")
        self.checks("Alice", "lab.there", "false/")
        self.console("execute in minecraft:the_nether run tp Alice 0 100 0")
        time.sleep(1)
        self.checks("Alice", "lab.there", "true/")
        self.console("tp Alice Bob")
        self.console("lp user Alice permission settemp lab.brief true 4s", "Set lab.brief")
        self.checks("Alice", "lab.brief", "true/")
        time.sleep(7.5)
        self.checks("Alice", "lab.brief", "false/")
        self.ok("groups, wildcards, worlds and temporary permissions")

        self.bot("chat", "Alice", "/lp info", "chat .*Running .*LuckPerms", never="Storage|Platform")
        self.set("Alice", "luckperms.user.info", "true")
        time.sleep(0.6)
        self.bot("chat", "Alice", "/lp user Bob info", r"chat [\s\S]*" + run.offline("Bob"))
        assert "info" in self.tab("Alice", "/lp user Bob i")
        time.sleep(0.6)
        self.bot("chat", "Alice", "/lp user Bob permission set a.b true", "chat .*do not have permission")
        self.ok("/lp for players with its own permissions")
        self.clicks()
        self.elsewhere("setblock {} command_block{{Command:\"lp user Alice permission set lab.block true\"}}")
        self.console("deop Bob", "De-opped Bob")
        self.denied("Bob", "/weather clear")
        self.ok("operators can still be removed")
        self.console("lp user Alice parent remove builder", "no longer inherits permissions from builder")
        self.set("Alice", "minecraft.command.time", "true")
        self.bot("quit", "Alice", expected="end ")


def build_probe(options, folder, name, description, *classpath):
    game = next(Path(options.servers).glob("paper-1.7.10/cache/patched_*.jar"), None) or next(Path(options.servers).glob("paper-*/cache/patched_*.jar"))
    classes = folder / name
    classes.mkdir()
    subprocess.run([Path(options.java).with_name("javac"), "-nowarn", "-cp", ":".join(map(str, (game, *classpath))), "-d", classes, run.HERE / f"probe/bukkit/{name}.java"], check=True)
    file = folder / f"{name}.jar"
    with zipfile.ZipFile(file, "w") as z:
        z.writestr("plugin.yml", description)
        z.write(classes / f"{name}.class", f"{name}.class")
    return file


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    run.arguments(parser)
    parser.add_argument("--vault", help="Vault.jar, to test plugins that use it")
    parser.add_argument("names", nargs="+", help="folders of installed servers, such as paper-1.8.8")
    options = parser.parse_args()

    def one(name):
        lab = (NewPaper if run.minor(name.split("-")[1]) > 12 else Paper)(options, name)
        return run.attempt(lab, lab.run)

    failed = 0
    with tempfile.TemporaryDirectory() as folder, ThreadPoolExecutor(options.jobs) as pool:
        options.extra = [build_probe(options, Path(folder), "BukkitProbe", (run.HERE / "probe/bukkit/plugin.yml").read_text())]
        if options.vault:
            description = "name: VaultProbe\nversion: 1\nmain: VaultProbe\ndepend: [Vault]\ncommands:\n  vaultlab: {description: Asks Vault}\n"
            options.extra += [options.vault, build_probe(options, Path(folder), "VaultProbe", description, options.vault)]
        for name, (error, seconds, lab) in zip(options.names, pool.map(one, options.names)):
            done = lab.passed[-1] if lab.passed else "nothing"
            print(f"{'FAIL' if error else 'PASS'} {name}: {len(lab.passed)} checks in {seconds:.0f}s" + (f", after '{done}': {error}\n     {lab.folder}" if error else ""), flush=True)
            failed += bool(error)
    raise SystemExit(failed > 0)


if __name__ == "__main__":
    main()
