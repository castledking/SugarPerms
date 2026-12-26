#!/usr/bin/env bash
# Merges the current LuckPerms into the branch that is checked out. Prints "merged <commits>" or "nothing new".
# With a conflict it lists the files and leaves the merge open, so that you can finish it.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
upstream=${UPSTREAM:-https://github.com/LuckPerms/LuckPerms.git}

if [[ -n $(git status --porcelain --untracked-files=no) ]]; then
    echo "Commit or stash your changes first." >&2
    exit 1
fi
# The version counts the commits since the latest tag, so a merge needs the tags too.
git fetch --quiet "$upstream" master 'refs/tags/v*:refs/tags/v*'
new=$(git rev-list --count HEAD..FETCH_HEAD)
if ((new == 0)); then
    echo "nothing new"
    exit
fi

git merge --no-ff --no-commit FETCH_HEAD >&2 || git rev-parse --quiet --verify MERGE_HEAD > /dev/null
# Workflows of LuckPerms don't run here, and GitHub doesn't let a workflow push changes to them.
git restore --source=HEAD --staged --worktree .github/workflows
conflicts=$(git diff --name-only --diff-filter=U)
if [[ -n $conflicts ]]; then
    printf 'These files need a decision:\n%s\n' "$conflicts" >&2
    exit 2
fi
git commit --quiet -m "Merge $new new commits from LuckPerms"
echo "merged $new"
