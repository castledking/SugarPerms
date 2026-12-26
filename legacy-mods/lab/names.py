"""Write sugarperms-names.properties: what each mod loader calls the classes and members SugarPerms uses.

names.py <folder for downloads> <version>... > ../loader/src/main/resources/sugarperms-names.properties
"""
import json
import re
import sys
import urllib.error
import urllib.request
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

HEADER = """\
# What each loader calls the classes and members SugarPerms uses, for Minecraft {} to {}.
# Written by legacy-mods/lab/names.py. If a name changed between versions, all variants are listed."""
ORNITHE, LEGACY_FABRIC = "https://maven.ornithemc.net/releases/net/ornithemc/", "https://maven.legacyfabric.net/net/legacyfabric/"
LEGACY_FABRIC_2 = "https://repo.legacyfabric.net/repository/legacyfabric/net/legacyfabric/v2/"
FORGE = "https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp/"
# in the names of Ornithe's Feather mappings, which cover every version. The first class that has the members counts.
S = "net/minecraft/server/"
CLASSES = {
    "command": S + "command/Command",
    "commands": S + "command/handler/CommandRegistry",
    "handler": "net/minecraft/command/handler/CommandHandler",
    "entity": ("net/minecraft/entity/Entity", "net/minecraft/entity/mob/player/PlayerEntity"),
    "login": S + "network/handler/ServerLoginNetworkHandler",
    "human": "net/minecraft/entity/mob/player/PlayerEntity",
    "mode": S + "ServerPlayerInteractionManager",
    "play": S + "network/handler/ServerPlayNetworkHandler",
    "player": (S + "entity/living/player/ServerPlayerEntity", S + "entity/mob/player/ServerPlayerEntity"),
    "players": S + "PlayerManager",
    "rcon": S + "Console",
    "serializer": "net/minecraft/text/Text$Serializer",
    "server": S + "MinecraftServer",
    "source": (S + "command/source/CommandSource", "net/minecraft/command/source/CommandSource"),
    "text": "net/minecraft/text/Text",
}
MEMBERS = {
    "command.canUse": "canUse",
    "entity.dimension": "dimension",
    "handler.run": "run",
    "human.name": "name",
    "login.accept": "acceptLogin",
    "login.disconnect": "disconnect",
    "login.name": "playerName",
    "mode.get": "getGameMode",
    "play.command": "runCommand",
    "players.add": "add",
    "players.deop": "removeOp",
    "players.isOp": "isOp",
    "players.op": "addOp",
    "players.remove": "remove",
    "players.respawn": "respawn",
    "server.stop": "shutdown",
    "text.literal": "literal",
    "server.tick": "tick",
}
# before 1.6 chat is plain text, and since 1.7 a player logs in with a profile
OPTIONAL = {"serializer", "text", "text.literal", "login.name"}
# up to 1.2.5 the commands are a part of the server, since 1.3 each is an object
EARLY = {"handler", "handler.run", "human", "human.name", "mode", "mode.get", "play", "play.command", "players.isOp"}
MODERN = {"command", "command.canUse", "commands"}


class Tiny:
    """A file in the Tiny v2 format, which has the names of each namespace in a column."""

    def __init__(self, file):
        lines = zipfile.ZipFile(file).read("mappings/mappings.tiny").decode().split("\n")
        self.namespaces = lines[0].split("\t")[3:]
        self.classes = []  # names, members as (descriptor, names)
        for line in lines[1:]:
            parts = line.split("\t")
            if parts[0] == "c":
                self.classes.append((parts[1:], []))
            elif len(parts) > 3 and not parts[0] and parts[1] in ("m", "f"):
                self.classes[-1][1].append((parts[2], parts[3:]))

    def column(self, *namespaces):
        return next(self.namespaces.index(name) for name in namespaces if name in self.namespaces)

    def descriptor(self, text, column):
        """Descriptors are in the names of the first column."""
        if not hasattr(self, "renamed"):
            self.renamed = {names[0]: names[column] or names[0] for names, members in self.classes}
        return re.sub("L([^;]+);", lambda name: f"L{self.renamed.get(name[1], name[1])};", text)


def feather(file):
    """@return Mojang's names, with descriptors, and the ones of Ornithe's second generation"""
    tiny = Tiny(file)
    mojang, named, ornithe = tiny.column("official", "serverOfficial"), tiny.column("named"), tiny.column("intermediary")
    original, result = {}, {}
    classes = {names[named].replace("__", "$"): (names, {n[named]: (d, n) for d, n in reversed(members)}) for names, members in tiny.classes}
    for key, candidates in CLASSES.items():
        wanted = {member: name for member, name in MEMBERS.items() if member.split(".")[0] == key}
        for candidate in [candidates] if isinstance(candidates, str) else candidates:
            names, members = classes.get(candidate, (None, {}))
            if names and all(name in members or member in OPTIONAL for member, name in wanted.items()):
                original[key], result[key] = names[mojang], names[ornithe]
                for member, name in wanted.items():
                    if name in members:
                        descriptor, found = members[name]
                        original[member] = found[mojang], tiny.descriptor(descriptor, mojang)
                        result[member] = found[ornithe]
                break
    for key in EARLY if "commands" in original else MODERN:
        original.pop(key, None), result.pop(key, None)
    return original, result


def intermediary(file, original):
    tiny = Tiny(file)
    mojang, column = tiny.column("official", "server", "serverOfficial"), tiny.column("intermediary")
    classes = {names[mojang]: (names, members) for names, members in tiny.classes}
    result = {key: classes[original[key]][0][column] for key in CLASSES if original.get(key) in classes}
    for member in original.keys() & MEMBERS.keys():
        name, descriptor = original[member]
        for d, names in classes[original[member.split(".")[0]]][1]:
            if names[mojang] == name and tiny.descriptor(d, mojang) == descriptor:
                result[member] = names[column]
                break
    return result


def forge(file, original):
    lines = [line.split() for line in zipfile.ZipFile(file).read("joined.srg").decode().split("\n") if line.strip()]
    classes = {p[1]: p[2] for p in lines if p[0] == "CL:"}
    fields = {p[1]: p[2] for p in lines if p[0] == "FD:"}
    methods = {(p[1], p[2]): p[3] for p in lines if p[0] == "MD:"}
    result = {key: classes.get(original[key], original[key]) for key in CLASSES if key in original}
    for member in original.keys() & MEMBERS.keys():
        name, descriptor = original[member]
        path = f"{original[member.split('.')[0]]}/{name}"
        found = methods.get((path, descriptor)) if descriptor.startswith("(") else fields.get(path)
        if found:
            result[member] = found.split("/")[-1]
    return result


def main():
    folder, versions = Path(sys.argv[1]), sys.argv[2:]
    folder.mkdir(exist_ok=True)

    def get(name, address):
        file = folder / name
        if not file.exists():
            try:
                with urllib.request.urlopen(urllib.request.Request(address, headers={"User-Agent": "Mozilla/5.0"}), timeout=90) as answer:
                    file.with_suffix(".part").write_bytes(answer.read())
            except urllib.error.HTTPError as e:
                if e.code != 404:
                    raise
                return None  # this loader doesn't have this version
            file.with_suffix(".part").rename(file)
        return file

    builds = get("feather.xml", ORNITHE + "feather-gen2/maven-metadata.xml").read_text()

    def one(version):
        build = max(int(number) for number in re.findall(f"<version>{re.escape(version)}\\+build\\.(\\d+)<", builds))
        original, rows = feather(get(f"feather-{version}.jar", f"{ORNITHE}feather-gen2/{version}+build.{build}/feather-gen2-{version}+build.{build}-mergedv2.jar"))
        gen1 = version if "commands" in original else version + "-server"
        rows = {"ornithe-gen2": rows}
        for namespace, reader, name, address in (
                ("ornithe-gen1", intermediary, f"calamus1-{version}.jar", f"{ORNITHE}calamus-intermediary/{gen1}/calamus-intermediary-{gen1}-v2.jar"),
                ("legacy-fabric", intermediary, f"lf-{version}.jar", f"{LEGACY_FABRIC}intermediary/{version}/intermediary-{version}-v2.jar"),
                ("legacy-fabric-v2", intermediary, f"lf2-{version}.jar", f"{LEGACY_FABRIC_2}intermediary/{version}/intermediary-{version}-v2.jar"),
                ("forge", forge, f"mcp-{version}.zip", f"{FORGE}{version}/mcp-{version}-srg.zip")):
            file = get(name, address)
            if file:
                rows[namespace] = reader(file, original)
        return rows

    table = {}
    with ThreadPoolExecutor(4) as pool:
        for version, rows in zip(versions, pool.map(one, versions)):
            for namespace, row in rows.items():
                other = EARLY if "commands" in row else MODERN
                for key in {**CLASSES, **MEMBERS}:
                    if key not in row and key not in OPTIONAL | other:
                        print(f"{namespace} has no {key} in {version}", file=sys.stderr)
                    elif key in row and row[key] not in table.setdefault(namespace, {}).setdefault(key, []):
                        table[namespace][key].append(row[key])
    ordered = sorted(versions, key=lambda version: (version[0] != "b", [int(part) for part in version.strip("b").split(".")]))
    print(HEADER.format(ordered[0], ordered[-1]))
    for namespace, keys in table.items():
        for key in sorted(keys):
            if key != "server":  # has the same name everywhere
                print(f"{namespace}.{key}={'|'.join(keys[key])}")


if __name__ == "__main__":
    main()
