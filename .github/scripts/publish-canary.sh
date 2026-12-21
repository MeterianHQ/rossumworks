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
