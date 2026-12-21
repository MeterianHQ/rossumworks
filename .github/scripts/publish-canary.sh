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
error_file="$(mktemp)"
release_folder="$(mktemp -d)"
trap 'rm -rf "$error_file" "$release_folder"' EXIT

find_tested_jar() {
    local jars=("$jar_folder"/rossumworks-*.jar)
    if [ "${#jars[@]}" -ne 1 ] || [ ! -f "${jars[0]}" ]; then
        echo "::error::The folder $jar_folder must have exactly one jar rossumworks-<version>.jar."
        return 1
    fi
    tested_jar="${jars[0]}"
}

prepare_release_files() {
    cp "$tested_jar" "$release_folder/$CANARY_JAR"
    (cd "$release_folder" && sha256sum "$CANARY_JAR" > "$CANARY_JAR.sha256")
}

# Prints the commit of the tag canary, or nothing when the tag does not exist.
# On an error, gh also writes the error body on stdout, so the script prints the output only on success.
find_canary_commit() {
    local output
    if output="$(gh api "repos/$GH_REPO/git/ref/tags/$TAG" --jq .object.sha 2> "$error_file")"; then
        echo "$output"
    elif ! grep --quiet "HTTP 404" "$error_file"; then
        echo "::error::The check of the tag $TAG failed: $(tr '\n' ' ' < "$error_file")" >&2
        return 1
    fi
}

# A rerun of an old run must not move the canary back to an older commit.
verify_commit_is_not_older() {
    local canary_commit="$1" comparison
    if [ -z "$canary_commit" ] || [ "$canary_commit" = "$commit" ]; then
        return 0
    fi
    comparison="$(gh api "repos/$GH_REPO/compare/$commit...$canary_commit" --jq .status)"
    if [ "$comparison" = "ahead" ]; then
        echo "::notice::The canary has the newer commit $canary_commit. This run publishes nothing."
        exit 0
    fi
}

# A stopped run can leave a release without a tag, or a tag without a release.
delete_old_release() {
    if gh release view "$TAG" --json tagName > /dev/null 2> "$error_file"; then
        gh release delete "$TAG" --yes
    elif ! grep --quiet --ignore-case "release not found" "$error_file"; then
        echo "::error::The check of the release $TAG failed: $(tr '\n' ' ' < "$error_file")"
        return 1
    fi
}

delete_old_tag() {
    if [ -n "$canary_commit" ]; then
        gh api --method DELETE "repos/$GH_REPO/git/refs/tags/$TAG" --silent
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
canary_commit="$(find_canary_commit)"
verify_commit_is_not_older "$canary_commit"
delete_old_release
delete_old_tag
create_release
