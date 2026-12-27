"""Record what the original Permissions 2.7.4 and GroupManager answer for made-up files. See README.md."""
import argparse
import gzip
import itertools
import json
import os
import random
import shutil
import subprocess
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
GROUPS = ["Default", "Guest", "member", "Builder", "Moderator", "Super Admin", "VIP"]
USERS = ["Ash", "birch", "CEDAR", "Elm_1", "0123", "yes", "Fir", "Gum"]
WORLDS = ["world", "world_nether", "creative", "museum"]
PERMISSIONS = [".".join(x) for n in (1, 2, 3) for x in itertools.product("abz", repeat=n)]
INFO = ["prefix", "suffix", "build", "homes", "maxHomes"]


def entry(r, group_manager):
    """One line of a permission list."""
    kind = r.random()
    levels = [r.choice("ab") for _ in range(r.randint(1, 3))]
    if kind < 0.05:
        text = "*"
    elif kind < 0.35:
        text = ".".join([*levels[:2], "*"])
    else:
        text = ".".join(levels)
    if group_manager and r.random() < 0.06:
        text = text.upper()
    if group_manager and r.random() < 0.04:
        text = r.choice(["a.b*", "*.a", "a.*.b"])
    marks = ["-"] * 5 + ["+"] * 3 + [""] * 12 if group_manager else ["-"] * 5 + [""] * 15
    return r.choice(marks) + text


def info(r, chance):
    values = {}
    for key, options in (("prefix", ["", "&e", "[&aA&f] ", "x"]), ("suffix", ["", "?"]), ("build", [True, False]), ("homes", [1, 5, "many"]), ("maxHomes", [2, 7])):
        if r.random() < chance:
            values[key] = r.choice(options)
    return values


def world(r, group_manager):
    names = r.sample(GROUPS, r.randint(2, 6))
    groups = {}
    for i, name in enumerate(names):
        others = names[:i] if r.random() < 0.93 else names
        parents = r.sample(others, min(len(others), r.choice([0, 1, 1, 1, 2, 3])))
        groups[name] = {"default": False, "permissions": [entry(r, group_manager) for _ in range(r.randint(0, 6))],
                        "inheritance": [x.lower() if r.random() < 0.3 else x for x in parents] + (["nowhere"] if r.random() < 0.05 else []),
                        "info": info(r, 0.6)}
        for key in "permissions", "inheritance", "info":
            if not groups[name][key] and r.random() < 0.5:
                groups[name][key] = None
    groups[r.choice(names)]["default"] = True
    users = {}
    for name in r.sample(USERS, r.randint(1, 7)):
        users[name] = {"group": r.choice(names), "permissions": [entry(r, group_manager) for _ in range(r.choice([0, 0, 1, 2, 4]))], "info": info(r, 0.15)}
        if group_manager:
            users[name]["subgroups"] = r.sample(names, r.choice([0, 0, 1, 2]))
        if r.random() < 0.1:
            del users[name]["group"]
    return groups, users


def text(value, depth=0):
    """YAML as these plugins wrote it. They could not read a name like 0123 without quotes."""
    pad = "    " * depth
    if isinstance(value, dict):
        lines = []
        for key, inner in value.items():
            key = scalar(key) if key in ("0123", "yes") else key
            if isinstance(inner, (dict, list)) and inner:
                lines += [f"{pad}{key}:", text(inner, depth + 1)]
            else:
                lines.append(f"{pad}{key}: {scalar(inner)}")
        return "\n".join(lines)
    return "\n".join(f"{pad}- {scalar(x)}" for x in value)


def scalar(value):
    if value is None:
        return ""
    if isinstance(value, bool):
        return str(value).lower()
    return "'" + value.replace("'", "''") + "'" if isinstance(value, str) else str(value)


def spelled(value):
    """Permissions 2 cared about capital letters, so the files had to use those of the plugins."""
    if isinstance(value, dict):
        return {k: [x.replace("b", "Build") for x in v] if k == "permissions" and v else spelled(v) for k, v in value.items()}
    return value


def case(seed, group_manager):
    r = random.Random(seed)
    worlds = WORLDS[:r.choice([1, 1, 2, 3])]
    data = {name: world(r, group_manager) for name in worlds}
    if len(worlds) > 1 and r.random() < 0.3:  # the same groups everywhere, other players
        for name in worlds[1:]:
            data[name] = (data["world"][0], {k: v for k, v in data["world"][1].items() if r.random() < 0.7})
    permissions = PERMISSIONS
    if not group_manager and r.random() < 0.5:
        data = {k: (spelled(g), spelled(u)) for k, (g, u) in data.items()}
        permissions = [x.replace("b", "Build") for x in permissions]
    files = {"config.yml": text({"settings": {"logging": {"level": "OFF"}}})} if group_manager else {}
    for name, (groups, users) in data.items():
        if group_manager and len(worlds) == 1 and r.random() < 0.3:  # one file for everything, from its first versions
            files["data.yml"] = text({"groups": groups, "users": users})
        elif group_manager:
            files[f"worlds/{name}/groups.yml"] = text({"groups": groups})
            files[f"worlds/{name}/users.yml"] = text({"users": users})
        else:
            files[f"{name}.yml"] = text({"plugin": {"permissions": {"system": "default"}}, "groups": groups, "users": users})
    source = None
    if len(worlds) > 1 and r.random() < 0.4:
        source = r.choice(worlds)
        if group_manager:
            files["config.yml"] = text({"settings": {"permission": {"world": {"mirror": {source: ["museum"]}}}}})
        else:
            files["museum.yml"] = text({"plugin": {"permissions": {"system": "default", "copies": source}}})
    groups = {w: sorted(data[w if w in data else source if w == "museum" and source else "world"][0]) for w in WORLDS}
    return {"plugin": "GroupManager" if group_manager else "Permissions", "files": files, "worlds": WORLDS, "users": [*USERS, "Nobody"],
            "groups": groups, "permissions": permissions, "info": INFO}


def questions(case):
    for w in case["worlds"]:
        for user in case["users"]:
            yield from (("has", w, user, p) for p in case["permissions"])
            yield "group", w, user, ""
            yield "breaks", w, user, ""
            yield from (("info", w, user, k) for k in case["info"])
        for group in case["groups"][w]:
            yield from (("groupInfo", w, group, k) for k in case["info"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java", required=True, help="Java 8 home")
    parser.add_argument("--javac", default="javac", help="of any JDK that can compile for Java 8")
    parser.add_argument("--server", required=True, help="CraftBukkit 1092 or so, only for its classes")
    parser.add_argument("--permissions", required=True, help="Permissions 2.7.4")
    parser.add_argument("--groupmanager", required=True, help="EssentialsGroupManager for Beta")
    parser.add_argument("--cases", type=int, default=100, help="for each plugin")
    parser.add_argument("--seed", type=int, default=0)
    parser.add_argument("--work", help="where to put the disposable folder")
    parser.add_argument("output")
    options = parser.parse_args()
    os.environ.pop("JAVA_TOOL_OPTIONS", None)
    with tempfile.TemporaryDirectory(dir=options.work) as work:
        work = Path(work)
        classpath = os.pathsep.join(os.path.abspath(x) for x in (options.server, options.permissions, options.groupmanager))
        subprocess.run([options.javac, "-source", "8", "-target", "8", "-nowarn", "-Xlint:-options", "-proc:none", "-cp", classpath, "-d", work, HERE / "OldAnswers.java"], check=True)
        (work / "server.properties").write_text("level-name=world\n")
        cases = []
        for i in range(2 * options.cases):
            made = case(options.seed + i, i % 2 == 1)
            for path, content in made["files"].items():
                file = work / str(i) / made["plugin"] / path
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text(content)
            (work / str(i) / "questions.txt").write_text("".join("\t".join(q) + "\n" for q in questions(made)))
            cases.append(made)
        subprocess.run([str(Path(options.java) / "bin/java"), "-cp", f"{work}{os.pathsep}{classpath}", "OldAnswers", *map(str, range(len(cases)))], cwd=work, check=True)
        for i, made in enumerate(cases):
            answers = iter((work / str(i) / "answers.txt").read_text().split("\n"))
            made["answers"] = {}
            for question, w, name, what in questions(made):
                made["answers"].setdefault(f"{question} {w} {name}", []).append(next(answers))
            for key, given in made["answers"].items():
                if key.startswith("has "):
                    made["answers"][key] = "".join({"true": "1", "false": "0"}.get(x, "!") for x in given)
    with gzip.GzipFile(options.output, "wb", mtime=0) as file:
        file.write(json.dumps(cases, separators=(",", ":")).encode())
    print(len(cases), "cases,", sum(1 for x in cases for _ in questions(x)), "questions,", sum(str(x["answers"]).count("!") for x in cases), "without an answer")


if __name__ == "__main__":
    main()
