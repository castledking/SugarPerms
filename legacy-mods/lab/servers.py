"""Install servers for run.py and paper.py. See README.md.

servers.py --java <java 8> <folder> <name>..., where a name is one of
paper-<version>, forge-<version>, ornithe-<version> (first generation of names), ornithe2-<version>, quilt-<version>, lf-<version> and
lf2-<version> (second generation of names, which its installer doesn't offer)
"""
import argparse
import json
import shutil
import subprocess
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

FORGE = {"1.6.4": "1.6.4-9.11.1.1345", "1.7.2": "1.7.2-10.12.2.1161-mc172", "1.7.10": "1.7.10-10.13.4.1614-1.7.10", "1.8.9": "1.8.9-11.15.1.2318-1.8.9", "1.10.2": "1.10.2-12.18.3.2511", "1.12.2": "1.12.2-14.23.5.2859"}
FABRIC_LOADER = "0.20.1"
ORNITHE_INSTALLER = "https://maven.ornithemc.net/releases/net/ornithemc/ornithe-installer/0.16.0/ornithe-installer-0.16.0.jar"
ORNITHE = {"ornithe": ("fabric", "--intermediary-generation=1"), "ornithe2": ("fabric",), "quilt": ("quilt",)}
ORNITHE_META = "https://meta.ornithemc.net/v3/versions/"
QUILT_LOADER = "0.30.2"


def get(address, file=None):
    if file and file.exists():
        return file
    with urllib.request.urlopen(urllib.request.Request(address, headers={"User-Agent": "Mozilla/5.0"}), timeout=90) as answer:
        data = answer.read()
    if not file:
        return json.loads(data)
    file.parent.mkdir(parents=True, exist_ok=True)
    partial = file.with_name(file.name + ".part")
    partial.write_bytes(data)
    return partial.rename(file)


def forge(java, downloads, folder, version):
    build = FORGE[version]
    installer = get(f"https://maven.minecraftforge.net/net/minecraftforge/forge/{build}/forge-{build}-installer.jar", downloads / f"forge-{version}.jar")
    subprocess.run([java, "-jar", installer.resolve(), "--installServer"], cwd=folder, check=True, capture_output=True, timeout=300)


def paper(java, downloads, folder, version):
    """Its file downloads Mojang's server and changes it."""
    build = get(f"https://fill.papermc.io/v3/projects/paper/versions/{version}/builds/latest")["downloads"]["server:default"]
    shutil.copy(get(build["url"], downloads / build["name"]), folder / "paper.jar")
    subprocess.run([java, "-Dpaperclip.patchonly=true", "-jar", "paper.jar"], cwd=folder, check=True, capture_output=True, timeout=300)


def ornithe(java, installer, folder, version, loader, *options):
    subprocess.run([java, "-jar", installer, "install", "server", version, loader, *options, f"--install-dir={folder.resolve()}", "--download-server"], check=True, capture_output=True, timeout=300)


def is_early(version):
    """The client and the server have different names in each version up to 1.2.5."""
    return version.startswith("b") or int(version.split(".")[1]) < 3


def ornithe_profile(folder, version, loader):
    """The first generation for early versions. The installer forgets its names, and Quilt can't read those of the second one."""
    number = QUILT_LOADER if loader == "quilt" else FABRIC_LOADER
    profile = get(f"{ORNITHE_META}gen1/{loader}-loader/{version}/{number}/server/json")
    paths = []
    for library in profile["libraries"]:
        group, artifact, number = library["name"].split(":")[:3]
        path = f"{group.replace('.', '/')}/{artifact}/{number}/{artifact}-{number}.jar"
        get(library["url"].rstrip("/") + "/" + path, folder / "libraries" / path)
        paths.append("libraries/" + path)
    (folder / "launch.json").write_text(json.dumps({"cp": paths, "main": profile["mainClass"]}))


def legacy_fabric(downloads, folder, version, second):
    """What its installer does for a server, without the launcher that it adds: libraries and a command."""
    meta = get(f"https://meta.legacyfabric.net/v2/versions/loader/{version}/{FABRIC_LOADER}")
    libraries = meta["launcherMeta"]["libraries"]
    wanted = [(entry["name"], entry.get("url", "https://maven.fabricmc.net/")) for entry in libraries["common"] + libraries.get("server", [])]
    wanted += [(meta["loader"]["maven"], "https://maven.fabricmc.net/"), (meta["intermediary"]["maven"], "https://maven.legacyfabric.net/")]
    paths = []
    for name, repository in wanted:
        group, artifact, number = name.split(":")[:3]
        path = f"{group.replace('.', '/')}/{artifact}/{number}/{artifact}-{number}.jar"
        get(repository.rstrip("/") + "/" + path, folder / "libraries" / path)
        paths.append("libraries/" + path)
    if second:
        path = f"net/legacyfabric/v2/intermediary/{version}/intermediary-{version}-v2.jar"
        get("https://repo.legacyfabric.net/repository/legacyfabric/" + path, folder / "libraries" / path)
        paths[-1] = "libraries/" + path
    versions = get("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")["versions"]
    game = get(next(entry["url"] for entry in versions if entry["id"] == version))
    get(game["downloads"]["server"]["url"], folder / "server.jar")
    main = meta["launcherMeta"]["mainClass"]
    (folder / "launch.json").write_text(json.dumps({"cp": paths, "main": main["server"] if isinstance(main, dict) else main}))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--java", required=True, type=Path)
    parser.add_argument("folder", type=Path)
    parser.add_argument("names", nargs="+")
    options = parser.parse_args()
    downloads = options.folder / "downloads"
    installer = get(ORNITHE_INSTALLER, downloads / "ornithe-installer.jar")

    def install(name):
        kind, version = name.split("-", 1)
        folder = options.folder / name
        folder.mkdir(parents=True, exist_ok=True)
        if kind == "forge":
            forge(options.java, downloads, folder, version)
        elif kind == "paper":
            paper(options.java, downloads, folder, version)
        elif kind in ("lf", "lf2"):
            legacy_fabric(downloads, folder, version, kind == "lf2")
        else:
            ornithe(options.java, installer, folder, version, *ORNITHE[kind])  # also gets the server itself
            if is_early(version) and kind != "ornithe2":
                ornithe_profile(folder, version, ORNITHE[kind][0])
        return name

    with ThreadPoolExecutor(5) as pool:
        for name in pool.map(install, options.names):
            print(f"{name} is ready", flush=True)


if __name__ == "__main__":
    main()
