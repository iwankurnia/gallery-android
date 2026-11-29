#!/bin/zsh
# Cuts a release. GitHub builds it: this script only bumps the build number, commits, tags and
# pushes; .github/workflows/release.yml then runs the tests, builds the APK and publishes GitHub release v<version>
# with the APK attached.
#
#   tools/release.sh
#
# For a local APK that never leaves this machine, use tools/build-apk.sh instead.

set -euo pipefail

REPO="$(cd "$(dirname "$0")/.." && pwd)"
cd "$REPO"

say() { printf '\n\033[1m== %s ==\033[0m\n' "$1"; }
die() { printf '\033[31merror:\033[0m %s\n' "$1" >&2; exit 1; }

say "Preflight"
if [[ -n "$(git status --porcelain)" ]]; then
    git status --short
    die "working tree is not clean — commit or stash first, so the release matches a commit"
fi
BRANCH=$(git branch --show-current)
[[ "$BRANCH" == main ]] || die "releases are cut from main (on '$BRANCH')"
gh auth status >/dev/null 2>&1 || die "gh is not signed in — run 'gh auth login'"
git fetch -q --tags origin main
[[ -z "$(git rev-list HEAD..origin/main)" ]] || die "main is behind origin/main — pull first"
echo "main @ $(git log -1 --format='%h %s')"

say "Bump build number"
./gradlew :app:bumpBuildNumber --console=plain -q
CODE=$(sed -n 's/^buildNumber=//p' version.properties)
NAME="$(sed -n 's/^marketingVersion=//p' version.properties).$CODE"
TAG="v$NAME"
if git rev-parse -q --verify "refs/tags/$TAG" >/dev/null; then
    git checkout -q -- version.properties
    die "tag $TAG already exists — check version.properties"
fi

say "Tag $TAG and push"
git add version.properties
git commit -q -m "chore: release $NAME ($CODE)"
git tag -a "$TAG" -m "Gallery $NAME"
git push -q --atomic origin main "$TAG"

say "Done"
echo "GitHub is building $TAG. Follow it with:"
echo "  gh run watch -R iwankurnia/gallery-android \$(gh run list -R iwankurnia/gallery-android -w release -L 1 --json databaseId -q '.[0].databaseId')"
echo "Release page once it finishes: https://github.com/iwankurnia/gallery-android/releases/tag/$TAG"
