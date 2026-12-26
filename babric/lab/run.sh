#!/usr/bin/env bash
# Requires Java 21, Python 3, curl, sha256sum and the user's own Beta jars.
set -euo pipefail
cd "$(dirname "$0")"
: "${BETA_SERVER:?supply the official Beta 1.7.3 dedicated server}"
: "${BETA_NAMED:?supply the Feather-named Beta server for the test client}"
server=$(realpath "$BETA_SERVER")
named=$(realpath "$BETA_NAMED")
verify() {
    printf '%s  %s\n' "$1" "$2" | sha256sum --check
}
verify 033a127e4a25a60b038f15369c89305a3d53752242a1cff11ae964954e79ba4d "$server"
work=$(mktemp -d)
echo "Disposable test directory $work"
mkdir -p "$work"/{mods,config/sugarperms,libs,client}
cp ../../build/sugarperms/SugarPerms-Babric-*.jar "$work/mods/"
cp_args=()
while read -r group digest url; do
    file="$work/libs/${url##*/}"
    curl -fsSL --retry 3 "$url" -o "$file"
    verify "$digest" "$file"
    cp_args+=("$file")
done <server-libraries.lock
args=()
if [[ -n "${GP3D:-}" ]]; then
    cp "$GP3D" "$work/mods/"
    args+=(--gp3d)
else
    curl -fsSL --retry 3 https://cdn.modrinth.com/data/wIWtkL0s/versions/uqzfitdL/retrocommands-0.8.4-babric.jar -o "$work/mods/retro.jar"
    verify 78088c4a7b0ffefe6e10b107fd9f1e35ff40b61663acb0a329eccc2f986b43ae "$work/mods/retro.jar"
fi
cat >"$work/config/sugarperms/commands.properties" <<'PROPS'
synthetic-command-permissions=true
command.whoami=auto
command.clock=auto
command.msg=chat.private
command.time=auto
PROPS
port=$(python3 -c 'import socket
with socket.socket() as s:
    s.bind(("127.0.0.1", 0))
    print(s.getsockname()[1])')
printf 'server-ip=127.0.0.1\nserver-port=%s\nonline-mode=false\nallow-nether=false\nspawn-animals=false\nspawn-monsters=false\n' "$port" >"$work/server.properties"
javac --release 17 -cp "$named" -d "$work/client" Player.java
server_cp=$(IFS=:; echo "${cp_args[*]}:$server")
python3 -u check.py "$work" "$server_cp" "$work/client:$named" "${args[@]}"
