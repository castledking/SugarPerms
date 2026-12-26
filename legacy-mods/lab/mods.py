"""Check the permission APIs of old mod loaders, and real mods, together with SugarPerms. See README.md."""
import argparse
import hashlib
import os
import re
import subprocess
import tempfile
import time
import urllib.request
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import run
from early import is_early

# what a client has to say it has, if the file of the mod says something else
CLAIMS = {"extracmds": ["assets/extracmds@1.0.0"]}
NEEDS_JAVA_21 = "retro"  # these mods. Uses the java that is in the path
TIME_SET = r"commands\.time\.set"
MODRINTH, CURSE = "https://cdn.modrinth.com/data/", "https://cursemaven.com/curse/maven/"
# name: address, start of its SHA-256
JARS = {
    "alternate-current-1.3.2": (MODRINTH + "r0v8vy1s/versions/tkxzCZc9/alternate-current-mc1.3-1.9.0.jar", "e9cc3d768edce737"),
    "alternate-current-1.4.7": (MODRINTH + "r0v8vy1s/versions/tIPaXPvI/alternate-current-mc1.4-1.9.0.jar", "7eb0a84f29065c33"),
    "alternate-current-1.5.2": (MODRINTH + "r0v8vy1s/versions/2MVDVmEX/alternate-current-mc1.5-1.9.0.jar", "4b08f9a6088408b2"),
    "alternate-current-1.6.4": (MODRINTH + "r0v8vy1s/versions/gr9Q8CGP/alternate-current-mc1.6-1.9.0.jar", "f798a1ab327f6500"),
    "clearlag": (MODRINTH + "zUY503Ar/versions/QPdvv0MI/clearlag-2.1.0.1%2Bmc1.6.4-forge.jar", "11a9cbe95505005f"),
    "extracmds": (MODRINTH + "AijUldTH/versions/3A5xJ4k6/extracmds-1.1.5.jar", "236b3531e454e194"),
    "ftblib": (CURSE + "ftblib-237167/2985811/ftblib-237167-2985811.jar", "623fc574f0227fec"),
    "ftbutilities": (CURSE + "ftbu-237102/3157548/ftbu-237102-3157548.jar", "e458fe39aba9ba28"),
    "lf-api-1.9.4": (MODRINTH + "9CJED7xi/versions/wNgetlGa/legacy-fabric-api-1.9.4.jar", "06d0c56196a126a5"),
    "lf-api-1.10.2": (MODRINTH + "9CJED7xi/versions/GzrEQx4l/legacy-fabric-api-1.10.2.jar", "5a209b9b468ce914"),
    "lf-api-1.11.1": (MODRINTH + "9CJED7xi/versions/HZ3pO0aS/legacy-fabric-api-1.11.1.jar", "606ef4d1c873f781"),
    "lf-api-1.13.3": (MODRINTH + "9CJED7xi/versions/dwTGmOTs/legacy-fabric-api-1.13.3.jar", "835c67f39a48ec83"),
    "lf-api-ornithe": (MODRINTH + "9CJED7xi/versions/mawrqsGF/legacy-fabric-api-1.25.0.jar", "6a6f7a37a52d97ae"),
    "osl": (MODRINTH + "EHGtwpJv/versions/ZiTNH2da/ornithe-standard-libraries-0.27.0.jar", "58e88f84b86421fa"),
    "paradigm": (MODRINTH + "s4i32SJd/versions/kjG1X2WR/paradigm-12.0.7.jar", "c065cd410c610724"),
    "repair-1.12.2": (MODRINTH + "MalxXFS7/versions/t70dXHE4/repair-commands-1.0.3-legacy-fabric-1.12-1.12.2.jar", "c66d274e816d5311"),
    "repair-1.7.10": (MODRINTH + "MalxXFS7/versions/OA8LJ6kI/repair-commands-1.0.3-legacy-fabric-1.7-1.7.10.jar", "12d0eba31f1b8f9f"),
    "retroapi": (MODRINTH + "iFaqJ8QH/versions/5Cw1darw/retroapi-0.5.7.jar", "e14c2c7e9d6d3523"),
    "retrocommands-0.7.5": (MODRINTH + "wIWtkL0s/versions/MwJWQ1yw/retrocommands-0.7.5.jar", "394e99d1b395ce5a"),
    "retrocommands-0.8.0": (MODRINTH + "wIWtkL0s/versions/Ren5B66R/retrocommands-0.8.0.jar", "7be1a4cdd1ea5138"),
    "retrocommands-0.8.4": (MODRINTH + "wIWtkL0s/versions/woz9ZFeI/retrocommands-0.8.4.jar", "32dd4a3ef0cb86d1"),
    "swagwarps": (MODRINTH + "d0bDZhOO/versions/HsBmaUh6/swagwarps-1.7.0.7%2Bmc1.6.4-forge.jar", "8d679460d5ee953a"),
    "tpsethome-1.12.2": (MODRINTH + "t0oILrID/versions/GesIwMLB/tpsethome-forge-1.12.2-1.0.0.jar", "1a44a2afda4f4ece"),
    "tpsethome-1.7.10": (MODRINTH + "t0oILrID/versions/4V2dAQsy/tpsethome-forge-1.7.10-1.0.0.jar", "ef0202a11f1e4e51"),
    "yeths-tpa": (MODRINTH + "2eBnbq9r/versions/yi5RmMZ5/yeths-tpa-legacyfabric-1.7.2-1.13.2.jar", "6795e6078c85d904"),
}


class ModLab(run.Lab):
    """A server with other mods, on which two players have joined. Bob is an operator."""

    uses_rcon = False
    claims = None

    def forge_mods(self):
        return self.claims or super().forge_mods()

    def begin(self):
        self.start()
        for name in ("Alice", "Bob"):
            self.join(name)
        self.console("op Bob", r"commands\.op\.success|Opped Bob|Opping Bob")

    def ask(self, name, question):
        self.server.drain()
        asking = self.folder / "asking.txt"
        asking.write_text(f"{name} {question}")
        asking.rename(self.folder / "question.txt")
        return self.server.wait(f"PROBE {name} {re.escape(question)} = ").split(" = ", 1)[1].rstrip(".")

    def expect(self, name, question, answer):
        got = self.ask(name, question)
        assert got == answer, f"{question} of {name} is {got}, not {answer}"

    def found(self, *nodes):
        """Whether /lp suggests these permissions."""
        if is_early(self.name):
            return # nothing is suggested there
        self.set("Bob", "luckperms.*", "true")
        time.sleep(0.6) # new permissions are looked at twice a second
        for node in nodes:
            known = self.tab("Bob", f"/lp user Bob permission set {node.rpartition('.')[0]}.")
            assert node in known, f"{node} isn't among {known}"
        self.unset("Bob", "luckperms.*")

    def command(self, command, node, ran, denied=run.DENIED, default=False):
        """A command of a mod that only operators can use, or everyone if default is true."""
        self.found(node)
        for name, before in ("Alice", default), ("Bob", True):
            self.does(name, command, ran, denied, before)
            self.set(name, node, "true")
            self.does(name, command, ran, denied, True)
            self.set(name, node, "false")
            self.does(name, command, ran, denied, False)
            self.unset(name, node)
            self.does(name, command, ran, denied, before)

    def does(self, name, command, ran, denied, expected):
        yes, no = (ran, denied) if expected else (denied, ran)
        self.bot("chat", name, command, f"chat .*({yes})", never=f"chat .*({no})")


def forge_api(lab):
    for name, op in ("Alice", "false"), ("Bob", "true"):
        lab.expect(name, "probe.all", "true")
        lab.expect(name, "probe.op", op)
        lab.expect(name, "probe.none", "false")
        for node, before in ("probe.all", "true"), ("probe.op", op), ("probe.none", "false"):
            for value in "true", "false":
                lab.set(name, node, value)
                lab.expect(name, node, value)
            lab.unset(name, node)
            lab.expect(name, node, before)
    lab.set("Alice", "probe.*", "true")
    lab.expect("Alice", "probe.none", "true")
    lab.expect("Nobody", "probe.none", "false")
    lab.found("probe.all", "probe.op", "probe.none")


def fabric_api(lab):
    lab.expect("Alice", "probe.a", "DEFAULT false true")
    lab.set("Alice", "probe.a", "true")
    lab.expect("Alice", "probe.a", "TRUE true true")
    lab.expect("Bob", "probe.a", "DEFAULT false true")
    lab.set("Alice", "probe.a", "false")
    lab.expect("Alice", "probe.a", "FALSE false false")
    lab.expect("Nobody", "probe.a", "DEFAULT false true")
    lab.expect("Alice", "option:color", "nothing")
    lab.console("lp user Alice meta set color red", "Set meta key")
    lab.expect("Alice", "option:color", "red")
    lab.console("lp user Alice meta setprefix 5 [Hero]", "prefix")
    lab.expect("Alice", "option:prefix", "[Hero]")


def legacy_fabric_api(lab):
    """The command asks for probe.use, and then for probe.more. The API says yes to operators."""
    def runs(name, more):
        lab.server.drain()
        lab.bot("chat", name, "/probe")
        line = lab.server.wait("PROBE someone probe.more", 5)
        assert line.endswith(f"= {more}."), f"{name}: {line}"

    lab.expect("Alice", "api", "sugarperms")
    command = "unknown.command.probe" # nothing tells which mod the proxy in there is from
    lab.found(command)
    lab.denied("Alice", "/probe")
    runs("Bob", "true")
    lab.set("Alice", "probe.use", "true")
    runs("Alice", "false")
    lab.set("Alice", "probe.more", "true")
    runs("Alice", "true")
    lab.set("Alice", command, "false")
    lab.denied("Alice", "/probe")
    lab.unset("Alice", command)
    lab.unset("Alice", "probe.use")
    lab.denied("Alice", "/probe")
    lab.set("Bob", "probe.more", "false")
    runs("Bob", "false")
    lab.set("Bob", "probe.use", "false")
    lab.denied("Bob", "/probe")


def legacy_fabric_api_on_ornithe(lab):
    """There, this version of the API never registers the command, also without SugarPerms."""
    lab.expect("Alice", "api", "sugarperms")


def tpsethome(lab):
    """Commands only for operators, on Forge."""
    lab.command("/sethome a", "sethomemod.command.sethome", "Home 'a'")
    lab.command("/home a", "sethomemod.command.home", "Home 'a'|\\u00e0 'a'")


def extracmds(lab):
    lab.command("/heal", "assets_extracmds.command.heal", "You have been healed|commands.extracmds.heal")


def alternate_current(lab):
    lab.command("/alternatecurrent", "alternate-current.command.alternatecurrent", "Alternate Current is currently")


def clearlag(lab):
    lab.command("/clearlag reload", "clearlag.command.clearlag", "ClearLag configuration reloaded")


def swagwarps(lab):
    lab.command("/setworldspawn", "swagwarps.command.setworldspawn", "commands.setworldspawn.success")


def repair(lab):
    """Works on the item in the hand, and never says anything."""
    lab.found("repair_commands.command.repair")

    def works(name, expected):
        lab.console(f"give {name} minecraft:diamond_sword 1 100", "commands.give.success|Given ")
        time.sleep(0.3)
        lab.bot("chat", name, "/repair")
        time.sleep(0.3)
        line = lab.console(f"clear {name} minecraft:diamond_sword 0", "commands.clear|Cleared|Could not clear")
        assert ("Cleared" in line) == expected, f"{name}: {line}"
        lab.console(f"clear {name}", "Cleared|Could not clear")

    works("Alice", False)
    works("Bob", True)
    lab.set("Alice", "repair_commands.command.repair", "true")
    works("Alice", True)
    lab.set("Bob", "repair_commands.command.repair", "false")
    works("Bob", False)


def yeths_tpa(lab):
    """Open to everyone. On a server it never answers, also without SugarPerms, but a denial shows."""
    lab.found("yeths-tpa.command.tpa")
    lab.bot("chat", "Alice", "/tpa Bob")
    time.sleep(0.5)
    assert not any(run.DENIED in line for line in lab.bots.all)
    lab.set("Alice", "yeths-tpa.command.tpa", "false")
    lab.denied("Alice", "/tpa Bob")


def paradigm(lab):
    """Uses the API of LuckPerms if Forge knows a mod with that name."""
    assert any("Using LuckPerms for permission checks" in line for line in lab.server.all)
    lab.command("/paradigm", "paradigm.command.paradigm", "Usage: /paradigm")
    lab.set("Alice", "paradigm.command.mention", "true")
    success, everyone = "Mentioned everyone", "paradigm.mention.everyone"
    lab.bot("chat", "Alice", "/mention @everyone hey", "chat .*permission", never=success)
    lab.set("Alice", everyone, "true")
    lab.bot("chat", "Alice", "/mention @everyone hey", "chat .*" + success, never="permission")


def ftb_utilities(lab):
    """Brings its own ranks to Forge's permission API, and wraps all commands."""
    lab.found("ftbutilities.homes.cross_dim", "ftbutilities.chat.speak")
    lab.command("/time set 5", "minecraft.command.time", TIME_SET)
    lab.command("/back", "ftbutilities.command.back", "lang.warps.no_dp", default=True)
    speak = "ftbutilities.chat.speak"
    for name in "Alice", "Bob":
        lab.bot("chat", name, "hello", "chat .*hello")
        lab.set(name, speak, "false")
        lab.bot("chat", name, "hello", "chat .*muted", never="hello")
        lab.unset(name, speak)
        lab.bot("chat", name, "hello", "chat .*hello")


def retro_commands(lab):
    """It takes over all commands of Beta 1.7.3."""
    unknown = "Unknown command"
    time_set = "Set the time to"
    own = "retrocommands.command."
    lab.command("/time set 5", own + "time", time_set, unknown)
    lab.command("/whoami", own + "whoami", "Alice|Bob", unknown, default=True)

    def says(name, line, answer):
        lab.server.drain()
        lab.bot("chat", name, "/" + line)
        said = lab.server.wait(f"PROBE {name} ", 5)
        assert said.endswith(f"= {answer}."), f"{said!r}, not {answer!r}"

    # permissions for the commands of the game stay, whatever runs them now
    lab.set("Bob", "minecraft.command.time", "false")
    lab.does("Bob", "/time set 5", time_set, unknown, False)
    lab.set("Bob", own + "time", "true")
    lab.does("Bob", "/time set 5", time_set, unknown, True)
    lab.unset("Bob", own + "time")
    lab.unset("Bob", "minecraft.command.time")

    # other names, with their own permission or that of the command
    whisper = "You whisper to"
    for node, denied in (own + "msg", "msg tell w"), (own + "tell", "tell"), ("minecraft.command.tell", "tell"):
        lab.set("Alice", node, "false")
        for name in "msg", "tell", "w":
            lab.does("Alice", f"/{name} Bob hello", whisper, unknown, name not in denied.split())
        lab.unset("Alice", node)

    # nothing is suggested or explained that a player can't use
    says("Alice", "suggest ti", "")
    says("Bob", "suggest ti", "time")
    lab.set("Alice", own + "time", "true")
    says("Alice", "suggest ti", "time")
    says("Alice", "suggest time_set_da", "day")
    lab.set("Bob", own + "time", "false")
    says("Bob", "suggest ti", "")
    lab.bot("chat", "Bob", "/help time", f"chat .*{unknown}")
    lab.unset("Bob", own + "time")
    lab.unset("Alice", own + "time")

    # a permission stands in for being an operator, and for nothing else
    lab.set("Alice", own + "vault", "true")
    for name in "Alice", "Bob":
        lab.does(name, "/vault", "PROBE", unknown, False)
    says("Alice", "open", "true")
    says("Alice", "vault", "in")
    lab.does("Alice", "/vault empty", "PROBE", "Incorrect argument|" + unknown, False)
    says("Bob", "vault empty", "emptied")
    lab.unset("Alice", own + "vault")
    lab.does("Alice", "/vault", "PROBE", unknown, False)

    says("Alice", "ask probe.a", "DEFAULT true")
    lab.set("Alice", "probe.a", "false")
    says("Alice", "ask probe.a", "FALSE false")

    # our own command, and the console
    lab.bot("chat", "Alice", "/lp info", "chat .*Running .*LuckPerms", never="Platform")
    lab.set("Bob", own + "stop", "false")
    for line in "/stop", "/STOP", "/ stop", "//stop":
        lab.does("Bob", line, "Stopping", unknown, False)
    lab.console("whoami", "CONSOLE")
    assert not any("Stopping" in line for line in lab.server.all)


def retro_api(lab):
    """Has the same commands. Players need the mod as well, and the client of this lab can't pretend that it has it."""
    lab.console("lp info", "Running .*LuckPerms")
    lab.console("time set 5", "Set the time to 5")
    for name in "retrocommands.command.whoami", "retrocommands.command.vault":
        lab.console(f"lp group default permission set {name} false", "Set " + name)
    lab.console("whoami", "CONSOLE")
    assert any("Found the permissions of" in line for line in lab.server.all)
    assert not any("unsupported" in line.lower() for line in lab.server.all)


def old_retro_commands(lab):
    """Before 0.8"""
    refused = "do not have permission|not found"
    own = "retrocommands.command."
    lab.command("/time set 5", own + "time", "Set time|Time set", refused)
    lab.command("/whoami", own + "whoami", "Alice|Bob", refused, default=True)
    lab.set("Bob", "minecraft.command.time", "false")
    lab.does("Bob", "/time set 5", "Set time", refused, False)
    lab.unset("Bob", "minecraft.command.time")
    lab.set("Bob", own + "stop", "false")
    for line in "/stop", "/STOP", "//stop":
        lab.does("Bob", line, "Stopping", refused, False)
    assert not any("Stopping" in line for line in lab.server.all)


def claims(lab):
    """GriefPrevention3D doesn't ask for permissions there, and looks up other names of its commands by itself."""
    refused, listed = run.DENIED + "|do not have permission", "Remaining claim blocks|blocks from play"
    node = "griefprevention.claimslist"
    for command in "/claimslist", "/listclaims":
        for name in "Alice", "Bob":
            lab.does(name, command, listed, refused, True)
            lab.set(name, node, "false")
            lab.does(name, command, listed, refused, False)
            lab.set(name, node, "true")
            lab.does(name, command, listed, refused, True)
            lab.unset(name, node)
    lab.set("Alice", "griefprevention.*", "false")
    lab.does("Alice", "/trust Bob", "claim", refused, False)
    lab.does("Bob", "/claimslist", listed, refused, True)
    lab.unset("Alice", "griefprevention.*")
    # staff commands are still only for operators, and can be taken from them
    staff, node = "/adminclaims", "griefprevention.adminclaims"
    lab.set("Alice", node, "true")
    lab.bot("chat", "Alice", staff, "chat .*", never="chat .*[Aa]dmin.*mode")
    lab.set("Bob", node, "false")
    lab.bot("chat", "Bob", staff, f"chat .*({refused})")


# What to do on which servers, with which mods. "probe" is the mod in the folder of that name, "retro-probe" the one inside of it.
CASES = [
    (forge_api, ["forge-1.10.2", "forge-1.12.2"], ["probe"]),
    (fabric_api, ["ornithe-1.7.10", "ornithe2-1.8.9", "quilt-1.12.2", "lf-1.7.2", "lf-1.10.2"], ["probe"]),
    (legacy_fabric_api, ["lf-1.8.9", "lf-1.12.2"], ["probe", "lf-api-1.11.1"]),
    (legacy_fabric_api, ["lf-1.7.10"], ["probe", "lf-api-1.13.3"]),
    (legacy_fabric_api_on_ornithe, ["ornithe2-1.12.2"], ["probe", "lf-api-ornithe", "osl"]),
    (alternate_current, ["ornithe-1.3.2"], ["alternate-current-1.3.2"]),
    (alternate_current, ["ornithe-1.4.7"], ["alternate-current-1.4.7"]),
    (alternate_current, ["ornithe-1.5.2"], ["alternate-current-1.5.2"]),
    (alternate_current, ["ornithe-1.6.4"], ["alternate-current-1.6.4"]),
    (clearlag, ["forge-1.6.4"], ["clearlag"]),
    (swagwarps, ["forge-1.6.4"], ["swagwarps"]),
    (tpsethome, ["forge-1.7.10"], ["tpsethome-1.7.10"]),
    (tpsethome, ["forge-1.12.2"], ["tpsethome-1.12.2"]),
    (extracmds, ["forge-1.12.2"], ["extracmds"]),
    (paradigm, ["forge-1.12.2"], ["paradigm"]),
    (ftb_utilities, ["forge-1.12.2"], ["ftblib", "ftbutilities"]),
    (yeths_tpa, ["lf-1.8.9", "lf-1.12.2"], ["yeths-tpa", "lf-api-1.11.1"]),
    (retro_commands, ["ornithe2-b1.7.3"], ["retro-probe", "retrocommands-0.8.4"]),
    (retro_api, ["ornithe2-b1.7.3"], ["retro-probe", "retroapi"]),
    (retro_commands, ["ornithe2-b1.7.3"], ["retro-probe", "retrocommands-0.8.0"]),
    (claims, ["ornithe-b1.7.3", "quilt-b1.7.3"], ["GriefPrevention3D-OrnitheGen1-b1.7.3"]),
    (claims, ["ornithe2-b1.7.3"], ["GriefPrevention3D-Ornithe-b1.7.3"]),
    (claims, ["ornithe-1.7.10"], ["GriefPrevention3D-OrnitheGen1-1.7.10"]),
    (claims, ["ornithe2-1.7.10", "quilt-1.7.10"], ["GriefPrevention3D-Ornithe-1.7.10"]),
    (claims, ["lf-1.7.10"], ["GriefPrevention3D-LegacyFabric-1.7.10"]),
    (old_retro_commands, ["ornithe2-b1.7.3"], ["retrocommands-0.7.5"]),
    (repair, ["lf-1.7.10"], ["repair-1.7.10", "lf-api-1.13.3"]),
    (repair, ["lf-1.12.2"], ["repair-1.12.2", "lf-api-1.11.1"]),
]
WITHOUT_PLAYERS = [retro_api]


def download(name, folder):
    address, digest = JARS[name]
    file = folder / f"{name}.jar"
    if not file.exists():
        request = urllib.request.Request(address, headers={"User-Agent": "Mozilla/5.0"})
        data = urllib.request.urlopen(request, timeout=60).read()
        partial = file.with_suffix(".part")
        partial.write_bytes(data)
        partial.rename(file)
    assert hashlib.sha256(file.read_bytes()).hexdigest().startswith(digest), f"{file} isn't the file that was tested"
    return file


def build_probe(options, folder):
    """One jar for all loaders. It is compiled against the files that are here anyway."""
    libraries = folder / "libraries"
    libraries.mkdir()
    with zipfile.ZipFile(download("lf-api-1.11.1", options.mods)) as z:
        for name in z.namelist():
            if name.endswith(".jar"):
                (libraries / Path(name).name).write_bytes(z.read(name))
    # The API mentions a type of the game that the probe doesn't use.
    stub = folder / "stub/net/minecraft/class_1061.java"
    stub.parent.mkdir(parents=True)
    stub.write_text("package net.minecraft; public interface class_1061 {}")
    servers = Path(options.servers)
    path = [options.mod, *libraries.iterdir(), *servers.glob("forge-1.12.2/forge-*.jar"), *servers.glob("forge-1.12.2/libraries/com/mojang/authlib/**/*.jar"),
            *servers.glob("lf-1.8.9/libraries/net/fabricmc/fabric-loader/**/*.jar")]
    classes = folder / "classes"
    classes.mkdir()
    javac = Path(options.java).with_name("javac")
    env = {k: v for k, v in os.environ.items() if k != "JAVA_TOOL_OPTIONS"}
    subprocess.run([javac, "-nowarn", "-proc:none", "-implicit:none", "-d", classes, "-cp", os.pathsep.join(map(str, path)), "-sourcepath", folder / "stub",
                    *(run.HERE / "probe").glob("*.java")], check=True, env=env)
    file = folder / "probe.jar"
    with zipfile.ZipFile(file, "w") as z:
        z.write(run.HERE / "probe/fabric.mod.json", "fabric.mod.json")
        for entry in classes.rglob("*.class"):
            z.write(entry, entry.relative_to(classes))
    return file


def build_retro_probe(options, folder):
    """Its types come from RetroCommands, which is made for Java 21."""
    path = [options.mod, download("retrocommands-0.8.4", options.mods), *Path(options.servers).glob("ornithe2-b1.7.3/libraries/net/fabricmc/fabric-loader/**/*.jar"),
            *Path(options.servers).glob("**/com/mojang/authlib/**/*.jar")]
    classes = folder / "retro-classes"
    classes.mkdir()
    env = {k: v for k, v in os.environ.items() if k != "JAVA_TOOL_OPTIONS"}
    subprocess.run(["javac", "--release", "21", "-nowarn", "-proc:none", "-implicit:none", "-d", classes, "-cp", os.pathsep.join(map(str, path)),
                    run.HERE / "probe/retro/RetroProbe.java"], check=True, env=env)
    file = folder / "retro-probe.jar"
    with zipfile.ZipFile(file, "w") as z:
        z.write(run.HERE / "probe/retro/fabric.mod.json", "fabric.mod.json")
        for entry in classes.rglob("*.class"):
            z.write(entry, entry.relative_to(classes))
    return file


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    run.arguments(parser)
    parser.add_argument("--mods", required=True, type=Path, help="where to keep the downloaded mods")
    parser.add_argument("--gp3d", type=Path, help="a folder with builds of GriefPrevention3D, which leaves out its checks if it isn't there")
    parser.add_argument("only", nargs="*", help="names of checks, or of servers. Default: everything")
    options = parser.parse_args()
    options.mods.mkdir(exist_ok=True)
    cases = [(check, server, jars) for check, servers, jars in CASES for server in servers
             if not options.only or check.__name__ in options.only or server in options.only]
    if not options.gp3d:
        cases = [case for case in cases if case[0] is not claims]
    assert cases, "nothing has such a name"

    with tempfile.TemporaryDirectory(dir=options.work) as folder:
        files = {name: options.gp3d / f"{name}.jar" if name.startswith("GriefPrevention3D") else download(name, options.mods) for name in {jar for case in cases for jar in case[2]} - {"probe", "retro-probe"}}
        if any("probe" in case[2] for case in cases):
            files["probe"] = build_probe(options, Path(folder))
        if any("retro-probe" in case[2] for case in cases):
            files["retro-probe"] = build_retro_probe(options, Path(folder))

        def one(case):
            check, server, jars = case
            java = "java" if any(jar.startswith(NEEDS_JAVA_21) for jar in jars) else options.java
            lab = ModLab(argparse.Namespace(**{**vars(options), "java": java, "extra": [files[jar] for jar in jars]}), server)
            lab.claims = CLAIMS.get(check.__name__)

            def everything():
                lab.start() if check in WITHOUT_PLAYERS else lab.begin()
                check(lab)
                lab.stop()
            return run.attempt(lab, everything)

        failed = 0
        with ThreadPoolExecutor(options.jobs) as pool:
            for (check, server, jars), (error, seconds, lab) in zip(cases, pool.map(one, cases)):
                print(f"{'FAIL' if error else 'PASS'} {check.__name__} on {server} in {seconds:.0f}s" + (f": {error}\n     {lab.folder}" if error else ""), flush=True)
                failed += bool(error)
    raise SystemExit(failed > 0)


if __name__ == "__main__":
    main()
