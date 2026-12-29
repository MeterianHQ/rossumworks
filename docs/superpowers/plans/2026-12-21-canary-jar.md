# Canary Jar Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** After each push to `main` that passes "Build and test", publish the tested jar as the pre-release
`canary`, and give the owner a local script that runs the newest canary jar.

**Architecture:** The job "Build and test" of `build.yml` keeps the tested jar as an artifact on `main`. A new
job runs `.github/scripts/publish-canary.sh`, which replaces the pre-release `canary` with `gh`. The local script
`~/bin/rossum-canary` reads the commit of the tag `canary`, keeps a cache of 3 jars, and starts the jar.

**Tech Stack:** GitHub Actions, bash, `gh` 2.x, `actionlint` 1.7.12.

The spec is `docs/superpowers/specs/2026-12-21-canary-jar-design.md`.

---

## Files

- Create: `.github/scripts/publish-canary.sh`: makes the release files and replaces the pre-release `canary`.
- Create: `.github/scripts/test-publish-canary.sh`: tests `publish-canary.sh` with a fake `gh`.
- Modify: `.github/workflows/build.yml`: `workflow_dispatch`, the artifact `canary-jar`, the job "Publish the
  canary jar", and the new test in the job "Check the workflow files".
- Modify: `docs/glossary.md`: the term **canary jar**.
- Modify: `CONTRIBUTING.md`: the section "The canary jar".
- Create, outside the repository: `~/bin/rossum-canary`.
- Create, outside the repository: `/tmp/claude-1000/s/247742055380/scratchpad/test-rossum-canary.sh`.

---

### Task 1: The publish script

**Files:**
- Create: `.github/scripts/test-publish-canary.sh`
- Create: `.github/scripts/publish-canary.sh`

- [ ] **Step 1: Write the failing test**

```bash
#!/usr/bin/env bash
# Tests publish-canary.sh with a fake gh that records its arguments.
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/publish-canary.sh"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
commit="abcdef1234567890abcdef1234567890abcdef12"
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
    if [ "$FAKE_TAG" != exists ]; then echo "gh: Not Found (HTTP 404)" >&2; exit 1; fi
fi
exit 0
FAKE
chmod +x "$work/bin/gh"
export PATH="$work/bin:$PATH" GH_REPO="owner/rossumworks"

# Runs the script in a new case folder. Usage: publish <case> <release state> <tag state>
publish() {
    export FAKE_GH_LOG="$work/$1/gh.log" FAKE_GH_PUBLISHED="$work/$1/published" FAKE_RELEASE="$2" FAKE_TAG="$3"
    mkdir -p "$work/$1"
    touch "$FAKE_GH_LOG"
    bash "$script" "$work/jars" "$commit" "$run_url" > "$work/$1/output" 2>&1
}

mkdir -p "$work/jars"
echo "the tested jar" > "$work/jars/rossumworks-0.9.0-SNAPSHOT.jar"

publish replace exists exists || fail "the replacement of an old canary fails: $(cat "$work/replace/output")"
log="$work/replace/gh.log"
grep -qx "release delete canary --yes" "$log" || fail "the old release stays"
grep -qx "api --method DELETE repos/owner/rossumworks/git/refs/tags/canary --silent" "$log" || fail "the old tag stays"
create_line="$(grep "^release create" "$log")" || fail "no release is created"
[[ "$create_line" == "release create canary --target $commit --prerelease --latest=false "* ]] \
    || fail "the release is not a pre-release on the commit: $create_line"
[[ "$create_line" == *"--title RossumWorks canary 0.9.0-SNAPSHOT (abcdef1) "* ]] || fail "the title is wrong"
grep -qF "$run_url" "$log" || fail "the notes do not link the run"
[ "$(sed -n '/^release delete/=' "$log")" -lt "$(sed -n '/^release create/=' "$log")" ] \
    || fail "the delete does not come before the create"
[ "$(cat "$work/replace/published/rossumworks-canary.jar")" = "the tested jar" ] || fail "the published jar is not the tested jar"
(cd "$work/replace/published" && sha256sum --check --quiet rossumworks-canary.jar.sha256) || fail "the checksum file is wrong"

publish first absent absent || fail "the first canary fails: $(cat "$work/first/output")"
! grep -q "release delete\|--method DELETE" "$work/first/gh.log" || fail "a delete runs with no old canary"
grep -q "^release create canary" "$work/first/gh.log" || fail "the first canary is not created"

publish leftover absent exists || fail "a leftover tag stops the publish"
grep -q -- "--method DELETE" "$work/leftover/gh.log" || fail "a leftover tag stays"

if publish broken broken absent; then fail "an error of GitHub does not stop the publish"; fi
grep -q "The check of the release canary failed" "$work/broken/output" || fail "the error does not tell the cause"
! grep -q "^release create" "$work/broken/gh.log" || fail "an error of GitHub creates a release"

echo "the other jar" > "$work/jars/rossumworks-1.0.0-SNAPSHOT.jar"
if publish two exists exists; then fail "two jars do not stop the publish"; fi
grep -q "must have exactly one jar" "$work/two/output" || fail "the error does not tell the cause"
[ ! -s "$work/two/gh.log" ] || fail "two jars call gh"

rm "$work/jars/"*
if publish none exists exists; then fail "no jar does not stop the publish"; fi
[ ! -s "$work/none/gh.log" ] || fail "no jar calls gh"

echo "PASS: publish-canary.sh"
```

- [ ] **Step 2: Run the test and make sure that it fails**

Run: `bash .github/scripts/test-publish-canary.sh`
Expected: `FAIL: the replacement of an old canary fails`, because `publish-canary.sh` does not exist.

- [ ] **Step 3: Write the script**

```bash
#!/usr/bin/env bash
# Replaces the pre-release canary with the tested jar. gh reads GH_TOKEN and GH_REPO.
# Usage: publish-canary.sh <jar folder> <commit> <run url>
# The jar folder has one jar rossumworks-<version>.jar.
set -euo pipefail

readonly TAG="canary"
readonly CANARY_JAR="rossumworks-canary.jar"
jar_folder="$1"
commit="$2"
run_url="$3"

find_tested_jar() {
    local jars=("$jar_folder"/rossumworks-*.jar)
    if [ "${#jars[@]}" -ne 1 ] || [ ! -f "${jars[0]}" ]; then
        echo "::error::The folder $jar_folder must have exactly one jar rossumworks-<version>.jar."
        return 1
    fi
    tested_jar="${jars[0]}"
}

prepare_release_files() {
    release_folder="$(mktemp -d)"
    cp "$tested_jar" "$release_folder/$CANARY_JAR"
    (cd "$release_folder" && sha256sum "$CANARY_JAR" > "$CANARY_JAR.sha256")
}

# A rerun or a stopped run can leave a release without a tag, or a tag without a release.
delete_old_release() {
    local error_file
    error_file="$(mktemp)"
    if gh release view "$TAG" --json tagName > /dev/null 2> "$error_file"; then
        gh release delete "$TAG" --yes
    elif ! grep --quiet --ignore-case "release not found" "$error_file"; then
        echo "::error::The check of the release $TAG failed: $(tr '\n' ' ' < "$error_file")"
        return 1
    fi
}

delete_old_tag() {
    local error_file
    error_file="$(mktemp)"
    if gh api "repos/$GH_REPO/git/ref/tags/$TAG" --silent 2> "$error_file"; then
        gh api --method DELETE "repos/$GH_REPO/git/refs/tags/$TAG" --silent
    elif ! grep --quiet "HTTP 404" "$error_file"; then
        echo "::error::The check of the tag $TAG failed: $(tr '\n' ' ' < "$error_file")"
        return 1
    fi
}

write_notes() {
    printf 'The jar of the commit %s on main.\n\n' "$commit"
    printf 'The run %s built and tested it at %s.\n\n' "$run_url" "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    printf 'This is not a release. The next push to main replaces it.\n'
}

create_release() {
    local version
    version="$(basename "$tested_jar" .jar)"
    version="${version#rossumworks-}"
    gh release create "$TAG" --target "$commit" --prerelease --latest=false \
        --title "RossumWorks canary $version (${commit:0:7})" --notes "$(write_notes)" \
        "$release_folder/$CANARY_JAR" "$release_folder/$CANARY_JAR.sha256"
}

find_tested_jar
prepare_release_files
delete_old_release
delete_old_tag
create_release
```

- [ ] **Step 4: Run the test and make sure that it passes**

Run: `bash .github/scripts/test-publish-canary.sh`
Expected: `PASS: publish-canary.sh`

- [ ] **Step 5: Commit**

```bash
git add .github/scripts/publish-canary.sh .github/scripts/test-publish-canary.sh
git commit -m "Add the script that publishes the canary jar"
```

### Task 2: The workflow

**Files:**
- Modify: `.github/workflows/build.yml`

- [ ] **Step 1: Add `workflow_dispatch`**

```yaml
on:
  pull_request:
  push:
    branches: [main]
  # A start by hand on main also publishes the canary jar.
  workflow_dispatch:
```

- [ ] **Step 2: Keep the tested jar on main**

Add this step after "Build and test" in the job `build`:

```yaml
      # The job canary publishes this jar, so the canary jar is the jar that the tests used.
      - name: Keep the jar for the canary
        if: github.ref == 'refs/heads/main' && github.event_name != 'pull_request'
        uses: actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9 # v7.0.2
        with:
          name: canary-jar
          path: target/rossumworks-*.jar
          retention-days: 1
          if-no-files-found: error
          overwrite: true
```

- [ ] **Step 3: Add the job `canary`**

```yaml
  canary:
    name: Publish the canary jar
    needs: build
    if: github.ref == 'refs/heads/main' && github.event_name != 'pull_request'
    runs-on: ubuntu-latest
    permissions:
      contents: write
    timeout-minutes: 10
    steps:
      - name: Check out the repository
        uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1
        with:
          persist-credentials: false

      - name: Get the tested jar
        uses: actions/download-artifact@3e5f45b2cfb9172054b4087a40e8e0b5a5461e7c # v8.0.1
        with:
          name: canary-jar
          path: ${{ runner.temp }}/canary-jar

      - name: Replace the pre-release canary
        env:
          GH_TOKEN: ${{ github.token }}
          GH_REPO: ${{ github.repository }}
          RUN_URL: ${{ github.server_url }}/${{ github.repository }}/actions/runs/${{ github.run_id }}
        run: bash .github/scripts/publish-canary.sh "$RUNNER_TEMP/canary-jar" "$GITHUB_SHA" "$RUN_URL"
```

- [ ] **Step 4: Run the new test in the job `workflows`**

Add this step after "Test the script of the native programs":

```yaml
      - name: Test the script of the canary jar
        run: bash .github/scripts/test-publish-canary.sh
```

- [ ] **Step 5: Run actionlint**

Run: download actionlint 1.7.12 to the scratchpad with the same script as `build.yml`, then run it on
`.github/workflows/*.yml`.
Expected: no output, exit code 0.

- [ ] **Step 6: Commit**

```bash
git add .github/workflows/build.yml
git commit -m "Publish the canary jar after each build of main"
```

### Task 3: The documents

**Files:**
- Modify: `docs/glossary.md`
- Modify: `CONTRIBUTING.md`

- [ ] **Step 1: Add the term before the row `card`**

```markdown
| canary jar | The jar of the newest `main` that passes "Build and test". It is in the GitHub pre-release `canary`. It is not a release. See [Contributing](../CONTRIBUTING.md#the-canary-jar). |
```

- [ ] **Step 2: Add the section before "## The rules of the code"**

```markdown
## The canary jar

The workflow [Build](.github/workflows/build.yml) publishes the canary jar after each push to `main`. You can
also start it by hand on `main`. The canary jar lets you run the newest `main` before the next release.

The workflow does these steps:

- The job "Build and test" keeps the jar that it tested. A failed build publishes no canary jar.
- The job "Publish the canary jar" deletes the pre-release `canary` and its tag.
- It makes the pre-release `canary` again on the commit of the run. The files are `rossumworks-canary.jar`
  and `rossumworks-canary.jar.sha256`. The title gives the version and the commit.

GitHub never gives a pre-release as the latest release. Thus `run.sh` does not use the canary jar.

To get the canary jar, do these steps:

1. Run `gh release download canary --repo MeterianHQ/rossumworks --pattern 'rossumworks-canary.jar*'`.
2. Run `sha256sum --check rossumworks-canary.jar.sha256`.
3. Run `java -jar rossumworks-canary.jar run --config <worker.yaml> --definition <folder>`.

The canary jar needs a JDK 21 or later. For some seconds during each publish, no canary jar exists.
```

- [ ] **Step 3: Commit**

```bash
git add docs/glossary.md CONTRIBUTING.md
git commit -m "Describe the canary jar"
```

### Task 4: The local script

**Files:**
- Create: `/tmp/claude-1000/s/247742055380/scratchpad/test-rossum-canary.sh`
- Create: `~/bin/rossum-canary`

- [ ] **Step 1: Write the failing test**

```bash
#!/usr/bin/env bash
# Tests ~/bin/rossum-canary with a fake gh, a fake java, and a temporary HOME.
set -euo pipefail

script="${1:-$HOME/bin/rossum-canary}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
fail() { echo "FAIL: $1"; exit 1; }

mkdir -p "$work/bin" "$work/home"
cat > "$work/bin/gh" <<'FAKE'
#!/usr/bin/env bash
echo "$*" >> "$FAKE_GH_LOG"
if [ "$1" = api ]; then
    if [ "$FAKE_OFFLINE" = yes ]; then echo "error connecting to api.github.com" >&2; exit 1; fi
    echo "$FAKE_COMMIT"
elif [ "$1 $2" = "release download" ]; then
    if [ "$FAKE_DOWNLOAD" = missing ]; then echo "no assets to download" >&2; exit 1; fi
    while [ "$#" -gt 0 ]; do
        if [ "$1" = "--dir" ]; then directory="$2"; fi
        shift
    done
    echo "jar of $FAKE_COMMIT" > "$directory/rossumworks-canary.jar"
    if [ "$FAKE_DOWNLOAD" = corrupt ]; then
        echo "0000  rossumworks-canary.jar" > "$directory/rossumworks-canary.jar.sha256"
    else
        (cd "$directory" && sha256sum rossumworks-canary.jar > rossumworks-canary.jar.sha256)
    fi
fi
FAKE
cat > "$work/bin/java" <<'FAKE'
#!/usr/bin/env bash
echo "java $* | $(cat "$2")"
FAKE
chmod +x "$work/bin/gh" "$work/bin/java"
export PATH="$work/bin:$PATH" HOME="$work/home" FAKE_GH_LOG="$work/gh.log"
unset FACTORY_GITHUB_TOKEN
cache="$work/home/.rossumworks/canary"

# Usage: run_canary <commit> <offline> <download> [arguments]
run_canary() {
    export FAKE_COMMIT="$1" FAKE_OFFLINE="$2" FAKE_DOWNLOAD="$3"
    shift 3
    bash "$script" "$@" > "$work/output" 2>&1
}
downloads() { grep -c "^release download" "$work/gh.log" || true; }

first="aaaaaaa111111111111111111111111111111111"
run_canary "$first" no ok run --config x || fail "a first run fails: $(cat "$work/output")"
grep -qx "java -jar $cache/rossumworks-canary-aaaaaaa.jar run --config x | jar of $first" "$work/output" \
    || fail "the first run does not start the new jar: $(cat "$work/output")"
[ "$(downloads)" = 1 ] || fail "the first run does not download once"

run_canary "$first" no ok --help || fail "a second run fails"
[ "$(downloads)" = 1 ] || fail "a second run of the same commit downloads again"
grep -q "java -jar $cache/rossumworks-canary-aaaaaaa.jar --help" "$work/output" || fail "a second run does not use the cache"

run_canary "$first" yes ok --help || fail "an offline run fails: $(cat "$work/output")"
grep -q "cannot check for a new canary" "$work/output" || fail "an offline run does not tell it"
grep -q "rossumworks-canary-aaaaaaa.jar --help" "$work/output" || fail "an offline run does not use the cache"

second="bbbbbbb222222222222222222222222222222222"
run_canary "$second" no missing --help || fail "a missing asset stops the run: $(cat "$work/output")"
grep -q "rossumworks-canary-aaaaaaa.jar --help" "$work/output" || fail "a missing asset does not use the cache"

if run_canary "$second" no corrupt --help; then fail "a wrong checksum does not stop the run"; fi
grep -q "checksum of rossumworks-canary.jar is not correct" "$work/output" || fail "a wrong checksum does not tell it"
[ ! -e "$cache/rossumworks-canary-bbbbbbb.jar" ] || fail "a wrong checksum keeps the jar"
! ls "$cache" | grep -q "^download" || fail "a wrong checksum keeps the download folder"

for old in 1 2 3; do
    echo "old $old" > "$cache/rossumworks-canary-old000$old.jar"
    touch -d "$((10 - old)) days ago" "$cache/rossumworks-canary-old000$old.jar"
done
touch -d "1 day ago" "$cache/rossumworks-canary-aaaaaaa.jar"
run_canary "$second" no ok --help || fail "a new canary fails"
[ "$(ls "$cache" | sort | tr '\n' ' ')" = "rossumworks-canary-aaaaaaa.jar rossumworks-canary-bbbbbbb.jar rossumworks-canary-old0003.jar " ] \
    || fail "the cache does not keep the newest 3 jars: $(ls "$cache" | tr '\n' ' ')"

rm -rf "$cache"
if run_canary "$first" yes ok --help; then fail "offline with no cache does not stop the run"; fi
grep -q "no canary jar in $cache" "$work/output" || fail "offline with no cache does not tell it"

echo "PASS: rossum-canary"
```

- [ ] **Step 2: Run the test and make sure that it fails**

Run: `bash /tmp/claude-1000/s/247742055380/scratchpad/test-rossum-canary.sh`
Expected: `FAIL: a first run fails`, because `~/bin/rossum-canary` does not exist.

- [ ] **Step 3: Write the script**

```bash
#!/usr/bin/env bash
# Runs the newest RossumWorks canary jar with the arguments of this script, for example: rossum-canary run --definition <folder>
# Downloads the jar from the pre-release canary of MeterianHQ/rossumworks when a newer canary exists.
set -euo pipefail

readonly REPOSITORY="MeterianHQ/rossumworks"
readonly TAG="canary"
readonly CANARY_JAR="rossumworks-canary.jar"
readonly CACHE_DIRECTORY="$HOME/.rossumworks/canary"
readonly KEPT_JARS=3

# The factory uses the same token. Without it, gh uses its own login.
if [[ -n "${FACTORY_GITHUB_TOKEN:-}" ]]; then
    export GH_TOKEN="$FACTORY_GITHUB_TOKEN"
fi

# The release makes the tag canary on the commit, so the tag gives the commit of the jar.
find_canary_commit() {
    gh api "repos/$REPOSITORY/git/ref/tags/$TAG" --jq .object.sha 2> /dev/null
}

jar_of_commit() {
    local commit="$1"
    echo "$CACHE_DIRECTORY/rossumworks-canary-${commit:0:7}.jar"
}

verify_checksum() {
    local file="$1" checksum_file="$2" expected actual
    expected="$(cut -d' ' -f1 "$checksum_file")"
    if command -v sha256sum > /dev/null; then
        actual="$(sha256sum "$file" | cut -d' ' -f1)"
    else
        actual="$(shasum -a 256 "$file" | cut -d' ' -f1)"
    fi
    [[ -n "$expected" && "$expected" == "$actual" ]]
}

# Returns 1 when the canary is not available, and 2 when the checksum is not correct.
download_jar_into() {
    local commit="$1" download_directory="$2"
    echo "rossum-canary: downloading the canary ${commit:0:7}" >&2
    if ! gh release download "$TAG" --repo "$REPOSITORY" --dir "$download_directory" \
            --pattern "$CANARY_JAR" --pattern "$CANARY_JAR.sha256" > /dev/null 2>&1; then
        echo "rossum-canary: the download of the canary failed" >&2
        return 1
    fi
    if ! verify_checksum "$download_directory/$CANARY_JAR" "$download_directory/$CANARY_JAR.sha256"; then
        echo "rossum-canary: the checksum of $CANARY_JAR is not correct" >&2
        return 2
    fi
    # A publish during the download gives the jar of another commit.
    if [[ "$(find_canary_commit)" != "$commit" ]]; then
        echo "rossum-canary: a new canary came during the download" >&2
        return 1
    fi
    mv -f "$download_directory/$CANARY_JAR" "$(jar_of_commit "$commit")"
}

download_jar() {
    local commit="$1" download_directory result=0
    download_directory="$(mktemp -d "$CACHE_DIRECTORY/download.XXXXXX")"
    download_jar_into "$commit" "$download_directory" || result=$?
    rm -rf "$download_directory"
    if [[ "$result" -eq 2 ]]; then
        exit 1
    fi
    return "$result"
}

find_newest_cached_jar() {
    ls -1t "$CACHE_DIRECTORY"/rossumworks-canary-*.jar 2> /dev/null | head -n1
}

use_cached_jar() {
    local jar
    jar="$(find_newest_cached_jar)"
    if [[ -z "$jar" ]]; then
        echo "rossum-canary: no canary jar in $CACHE_DIRECTORY" >&2
        return 1
    fi
    echo "rossum-canary: using the cached $(basename "$jar")" >&2
    echo "$jar"
}

# Prints the path of the jar to run. A used jar gets the current time, so the cleanup keeps it.
select_jar() {
    local commit jar
    if commit="$(find_canary_commit)" && [[ -n "$commit" ]]; then
        jar="$(jar_of_commit "$commit")"
        if [[ -f "$jar" ]] || download_jar "$commit"; then
            touch "$jar"
            echo "$jar"
            return 0
        fi
    else
        echo "rossum-canary: cannot check for a new canary" >&2
    fi
    use_cached_jar
}

remove_old_jars() {
    ls -1t "$CACHE_DIRECTORY"/rossumworks-canary-*.jar 2> /dev/null | tail -n +"$((KEPT_JARS + 1))" | xargs -r rm -f
}

mkdir -p "$CACHE_DIRECTORY"
jar="$(select_jar)"
remove_old_jars
echo "rossum-canary: running $(basename "$jar")" >&2
exec java -jar "$jar" "$@"
```

- [ ] **Step 4: Run the test and make sure that it passes**

Run: `chmod +x ~/bin/rossum-canary && bash /tmp/claude-1000/s/247742055380/scratchpad/test-rossum-canary.sh`
Expected: `PASS: rossum-canary`

### Task 5: The last checks

- [ ] **Step 1: Run all the checks at the same time**

Run in parallel: `./mvnw -B -ntp verify -DforkCount=6`, the two script tests, and actionlint.
Expected: BUILD SUCCESS, two PASS lines, and no actionlint output.

- [ ] **Step 2: Request a code review**

Use superpowers:requesting-code-review on `origin/main..HEAD` and on `~/bin/rossum-canary`.

- [ ] **Step 3: After the merge**

Check the first run of Build on `main`. Run `gh release view canary`, then `rossum-canary --help`.
