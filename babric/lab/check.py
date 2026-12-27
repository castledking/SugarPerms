"""Run in a disposable server directory with two real protocol 14 connections."""
import subprocess
import sys
import threading
import queue
import time
from pathlib import Path

folder, server_cp, client_cp = sys.argv[1:4]
port = next(x.split("=")[1] for x in Path(folder, "server.properties").read_text().splitlines() if x.startswith("server-port="))


class Process:
    def __init__(self, name, *args):
        self.log = queue.Queue()
        self.p = subprocess.Popen(["java", "-Xmx640m", "-XX:ActiveProcessorCount=3", *args],
                                  cwd=folder, text=True, stdin=subprocess.PIPE,
                                  stdout=subprocess.PIPE, stderr=subprocess.STDOUT)

        def read():
            for line in self.p.stdout:
                print(name, line.strip())
                self.log.put(line)
            self.log.put(None)
        threading.Thread(target=read, daemon=True).start()

    def wait(self, *expected, timeout=10):
        end = time.monotonic() + timeout
        while True:
            try:
                line = self.log.get(timeout=max(0, end - time.monotonic()))
            except queue.Empty:
                raise AssertionError(expected)
            if line is None:
                raise RuntimeError(f"Exited awaiting {expected}")
            if any(text in line for text in expected):
                return line

    def labels(self):
        labels = set()
        while True:
            line = self.wait("CHAT SugarTab2: ").split("SugarTab2: ")[1].strip()
            if line == ".":
                return labels
            labels.update(line.split())

    def send(self, command, *expected):
        print(">", command)
        self.p.stdin.write(command + "\n")
        self.p.stdin.flush()
        if expected:
            self.wait(*expected)


def test(restart):
    server = Process("server", "-cp", server_cp, "net.fabricmc.loader.impl.launch.knot.KnotServer", "nogui")
    players = []
    try:
        server.wait("Done (", timeout=90)
        for name in ("Maple", "Birch"):
            player = Process(name, "-cp", client_cp, "Player", port, name)
            players.append(player)
            player.wait("SPAWN", timeout=30)
            server.wait("[SugarPerms] Loaded", timeout=15)
        a, b = players
        if "--gp3d" in sys.argv:
            if not restart:
                server.send("lp user Maple permission unset griefprevention.claimslist")
                time.sleep(1)
                server.send("lp user Maple permission set griefprevention.claimslist false", "Set griefprevention.claimslist to false")
            a.send("/claimslist", "You lack permission")
            a.send("/listclaims", "You lack permission")
            b.send("/claimslist", "Remaining claim blocks", "blocks from play")
            return
        deny = "CHAT Unknown command"
        b.send("/whoami", "CHAT Birch")
        if not restart:
            server.send("lp user Maple permission unset retrocommands.command.time")
            server.send("lp user Maple permission unset retrocommands.command.whoami")
            time.sleep(1)
            a.send("/whoami", "CHAT Maple")
            a.send("/stsync 2")
            labels = a.labels()
            assert "whoami" in labels and "time" not in labels, labels
            server.send("lp user Maple permission set retrocommands.command.whoami false")
            assert "whoami" not in a.labels()
            server.send("lp creategroup visitors")
            time.sleep(1)
            server.send("lp group visitors permission set retrocommands.command.* false world=world", "context world=world")
            server.send("lp user Maple parent add visitors")
            assert "clock" not in a.labels()
            server.send("lp user Maple permission settemp retrocommands.command.clock true 4s world=world")
            assert "clock" in a.labels()
            assert "clock" not in a.labels()
            server.send("lp user Maple parent remove visitors")
            assert "clock" in a.labels()
            time.sleep(1)
        a.send("/whoami", deny)
        b.send("/whoami", "CHAT Birch")
        if not restart:
            server.send("lp user Maple permission unset chat.private")
            time.sleep(1)
            server.send("lp user Maple permission set chat.private false", "Set chat.private to false")
            server.send("lp user Maple permission set retrocommands.command.time true", "to true for maple")
            time.sleep(1)
            # the old Permissions plugin, with someone who joins later. In the nether the files say something else.
            old = Path(folder, "config/sugarperms/Permissions")
            old.mkdir()
            Path(old, "world.yml").write_text("groups:\n  Default: {default: true}\nusers:\n  Cedar: {group: Default, permissions: [-retrocommands.command.whoami]}\n")
            Path(old, "world_nether.yml").write_text("groups:\n  Default: {default: true}\n")
            server.send("lp import Permissions", "Importing the groups and 1 players")
            server.wait("COMPLETED")
        c = Process("Cedar", "-cp", client_cp, "Player", port, "Cedar")
        players.append(c)
        c.wait("SPAWN", timeout=30)
        server.wait("[SugarPerms] Loaded", timeout=15)
        c.send("/whoami", deny)
        b.send("/whoami", "CHAT Birch")
        for alias in ("msg", "tell", "w"):
            a.send("/" + alias + " Birch hidden", deny)
        b.send("/tell Maple allowed", "CHAT You whisper to Maple")
        a.send("/time set day", deny)
    finally:
        for player in players:
            player.p.stdin.close()
            player.p.wait(5)
        if server.p.poll() is None:
            server.send("stop")
            try:
                server.p.wait(20)
            except subprocess.TimeoutExpired:
                server.p.kill()
                raise
        assert server.p.returncode == 0


test(False)
test(True)
print("PASS")
