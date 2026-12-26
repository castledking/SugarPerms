#!/usr/bin/env bash
# usage: draft-release.sh sugarperms-<version> <folder with the jars>
set -euo pipefail
tag=$1 version=${1#sugarperms-}
cd "$2"
jars=(SugarPerms-*.jar)
for jar in "${jars[@]}"; do
    if [[ $jar != *-"$version".jar ]]; then
        echo "$jar isn't version $version. Tag the commit that has this version." >&2
        exit 1
    fi
done
sha256sum "${jars[@]}" > SHA256SUMS.txt

previous=$(git describe --tags --abbrev=0 --match 'sugarperms-*' "$tag^" 2>/dev/null || true)
{
    echo "Get only the jar for your platform. The [README](https://github.com/$GITHUB_REPOSITORY/blob/$tag/README.md#readme) says which one that is, and the [compatibility matrix](https://github.com/$GITHUB_REPOSITORY/blob/$tag/docs/compatibility.md) what has been tried on real servers."
    if [[ ${REAL_SERVERS:-} != true ]]; then
        echo
        echo "The servers with old mod loaders weren't started for this build."
    fi
    if [[ -n $previous ]]; then
        printf '\n## Changes since %s\n\n' "${previous#sugarperms-}"
        git log --first-parent --format='* %s' "$previous..$tag"
    fi
} > ../notes.md
gh release create "$tag" --draft --verify-tag --title "SugarPerms $version" --notes-file ../notes.md "${jars[@]}" SHA256SUMS.txt LICENSE.txt
