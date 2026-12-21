#!/usr/bin/env bash
# Tests publish-canary.sh with a fake gh that records its arguments.
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/publish-canary.sh"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
commit="abcdef1234567890abcdef1234567890abcdef12"
older_commit="0000000234567890abcdef1234567890abcdef12"
run_url="https://github.com/owner/rossumworks/actions/runs/1"
fail() { echo "FAIL: $1"; exit 1; }

mkdir -p "$work/bin"
cat > "$work/bin/gh" <<'FAKE'
#!/usr/bin/env bash
echo "$*" >> "$FAKE_GH_LOG"
if [ "$1 $2" = "release view" ]; then
    case "$FAKE_RELEASE" in
        exists) exit 0 ;;
        broken) echo "HTTP 500: server error" >&2; exit 1 ;;
        *) echo "release not found" >&2; exit 1 ;;
    esac
elif [ "$1 $2" = "release create" ]; then
    mkdir -p "$FAKE_GH_PUBLISHED"
    for argument in "$@"; do
        if [ -f "$argument" ]; then cp "$argument" "$FAKE_GH_PUBLISHED/"; fi
    done
elif [ "$1 $2" = "api repos/owner/rossumworks/git/ref/tags/canary" ]; then
    case "$FAKE_TAG" in
        # The real gh also writes the error body on stdout when --jq is given.
        absent) echo '{"message":"Not Found","status":"404"}'; echo "gh: Not Found (HTTP 404)" >&2; exit 1 ;;
        broken) echo '{"message":"Server Error","status":"500"}'; echo "gh: Server Error (HTTP 500)" >&2; exit 1 ;;
        *) echo "$FAKE_TAG" ;;
    esac
elif [[ "$1 $2" == "api repos/owner/rossumworks/compare/"* ]]; then
    echo "$FAKE_COMPARISON"
fi
exit 0
FAKE
chmod +x "$work/bin/gh"
export PATH="$work/bin:$PATH" GH_REPO="owner/rossumworks"

# Runs the script in a new case folder.
# Usage: publish <case> <release: exists|absent|broken> <tag: commit|absent|broken> [comparison]
publish() {
    export FAKE_GH_LOG="$work/$1/gh.log" FAKE_GH_PUBLISHED="$work/$1/published"
    export FAKE_RELEASE="$2" FAKE_TAG="$3" FAKE_COMPARISON="${4:-behind}"
    mkdir -p "$work/$1"
    touch "$FAKE_GH_LOG"
    bash "$script" "$work/jars" "$commit" "$run_url" > "$work/$1/output" 2>&1
}
line_of() { grep -n -- "$1" "$2" | head -n1 | cut -d: -f1; }

mkdir -p "$work/jars"
echo "the tested jar" > "$work/jars/rossumworks-0.9.0-SNAPSHOT.jar"

publish replace exists "$older_commit" || fail "the replacement of an old canary fails: $(cat "$work/replace/output")"
log="$work/replace/gh.log"
grep -qx "api repos/owner/rossumworks/compare/$commit...$older_commit --jq .status" "$log" \
    || fail "the script does not compare the two commits"
grep -qx "release delete canary --yes" "$log" || fail "the old release stays"
grep -qx "api --method DELETE repos/owner/rossumworks/git/refs/tags/canary --silent" "$log" || fail "the old tag stays"
create_line="$(grep "^release create" "$log")" || fail "no release is created"
[[ "$create_line" == "release create canary --target $commit --prerelease --latest=false "* ]] \
    || fail "the release is not a pre-release on the commit: $create_line"
[[ "$create_line" == *"--title RossumWorks canary 0.9.0-SNAPSHOT (abcdef1) "* ]] || fail "the title is wrong"
grep -qxF "$create_line" <(grep -F -- "--notes The jar of the commit $commit on main." "$log") \
    || fail "the notes do not give the full commit"
grep -qF "The run $run_url built and tested it" "$log" || fail "the notes do not link the run"
[ "$(line_of "^release delete" "$log")" -lt "$(line_of "method DELETE" "$log")" ] \
    || fail "the tag goes before the release"
[ "$(line_of "method DELETE" "$log")" -lt "$(line_of "^release create" "$log")" ] \
    || fail "the delete does not come before the create"
[ "$(cat "$work/replace/published/rossumworks-canary.jar")" = "the tested jar" ] || fail "the published jar is not the tested jar"
grep -qx "[0-9a-f]\{64\}  rossumworks-canary.jar" "$work/replace/published/rossumworks-canary.jar.sha256" \
    || fail "the checksum file does not name rossumworks-canary.jar"
(cd "$work/replace/published" && sha256sum --check --quiet rossumworks-canary.jar.sha256) || fail "the checksum is wrong"

publish first absent absent || fail "the first canary fails: $(cat "$work/first/output")"
! grep -q "release delete\|--method DELETE\|/compare/" "$work/first/gh.log" || fail "a delete or a compare runs with no old canary"
grep -q "^release create canary" "$work/first/gh.log" || fail "the first canary is not created"

publish leftover absent "$older_commit" || fail "a leftover tag stops the publish"
grep -q -- "--method DELETE" "$work/leftover/gh.log" || fail "a leftover tag stays"

publish same exists "$commit" || fail "a rerun of the same commit fails"
! grep -q "/compare/" "$work/same/gh.log" || fail "a rerun of the same commit compares the commits"
grep -q "^release create canary" "$work/same/gh.log" || fail "a rerun of the same commit publishes nothing"

publish newer exists "$older_commit" ahead || fail "a rerun of an old run fails"
grep -q "The canary has the newer commit $older_commit" "$work/newer/output" || fail "a rerun of an old run does not tell it"
! grep -q "release delete\|--method DELETE\|^release create" "$work/newer/gh.log" || fail "a rerun of an old run moves the canary back"

if publish broken broken absent; then fail "an error of GitHub on the release does not stop the publish"; fi
grep -q "The check of the release canary failed" "$work/broken/output" || fail "the error of the release does not tell the cause"
! grep -q "^release create" "$work/broken/gh.log" || fail "an error of GitHub on the release creates a release"

if publish broken-tag exists broken; then fail "an error of GitHub on the tag does not stop the publish"; fi
grep -q "The check of the tag canary failed" "$work/broken-tag/output" || fail "the error of the tag does not tell the cause"
! grep -q "release delete\|^release create" "$work/broken-tag/gh.log" || fail "an error of GitHub on the tag changes the canary"

echo "the other jar" > "$work/jars/rossumworks-1.0.0-SNAPSHOT.jar"
if publish two exists "$older_commit"; then fail "two jars do not stop the publish"; fi
grep -q "must have exactly one jar" "$work/two/output" || fail "the error does not tell the cause"
[ ! -s "$work/two/gh.log" ] || fail "two jars call gh"

rm "$work/jars/"*
if publish none exists "$older_commit"; then fail "no jar does not stop the publish"; fi
[ ! -s "$work/none/gh.log" ] || fail "no jar calls gh"

echo "PASS: publish-canary.sh"
