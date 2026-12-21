# Design: the canary jar

## Intent

The owner wants to run the newest `main` before the next release. Today, a change on `main` is only in a jar
that a person builds on their machine. The workflow Build gets a second job. After each push to `main`, it
publishes the jar that it tested as the canary jar.

## Goals

1. After each push to `main` that passes "Build and test", GitHub has a new canary jar.
2. The canary jar is the same file that "Build and test" tested. The workflow does not build it again.
3. The download URL of the canary jar does not change.
4. The canary does not change what `run.sh` and `~/bin/rossum` run. They stay on the latest normal release.
5. A local script starts the newest canary jar with the arguments of `rossum`.

## Non-goals

- No native program for the canary.
- No canary option in `run.sh` or in the `create` command.
- No commit identifier inside the jar. The jar keeps the version of `pom.xml`, for example `0.9.0-SNAPSHOT`.
- No history of canaries on GitHub. Only the newest canary stays.

## Terms

The glossary gets this term:

- **canary jar**: the jar of the newest `main` that passes "Build and test". It is in the GitHub pre-release
  `canary`. It is not a release.

## The workflow

All changes are in `.github/workflows/build.yml`.

1. Build also starts on `workflow_dispatch`, so a person can make a canary by hand.
2. On a push to `main` and on a start by hand on `main`, the job "Build and test" keeps
   `target/rossumworks-<version>.jar` as the artifact `canary-jar` for 1 day. On a pull request, it keeps no
   artifact.
3. A new job, "Publish the canary jar", needs the job "Build and test". It runs only for a push to `main` or
   for a start by hand on `main`. Only this job has `contents: write`.
4. The job gets the artifact. It renames the jar to `rossumworks-canary.jar` and writes
   `rossumworks-canary.jar.sha256`.
5. It deletes the release `canary` and the tag `canary`, if they exist.
6. It makes the pre-release `canary` on the commit of the run, with `--prerelease` and `--latest=false`.
7. The title is "RossumWorks canary `<version>` (`<short commit>`)". The notes give the full commit, the time,
   and a link to the run.

On `main`, the concurrency rule of Build does not stop a run in progress. A new run waits, and a newer waiting run
replaces an older waiting run. Thus no new push stops a publish between the delete and the create. On a pull
request, a new push still stops the old run.

Before the delete, the script compares the commit of the run with the commit of the tag `canary`. If the tag has
a newer commit, the script publishes nothing. Thus a rerun of an old run does not move the canary back.

The tag `canary` does not match `v*`, so the workflow Release does not start. GitHub never gives a
pre-release at `/releases/latest`, so `run.sh` and `~/bin/rossum` do not see the canary.

## The local script

The script is `~/bin/rossum-canary`. It is not in the repository. It uses the style of `~/bin/rossum`.

1. It asks GitHub for the commit of the release `canary` with `gh`. The repository is private, so the request
   needs a token. It uses `FACTORY_GITHUB_TOKEN`, else `gh auth token`, as `~/bin/rossum` does.
2. The cache is `~/.rossumworks/canary`. The jar of a commit is `rossumworks-canary-<short commit>.jar`.
3. If the jar of the commit is not in the cache, it downloads the jar and its `.sha256` file into a temporary
   folder. It checks the checksum, and only then moves the jar into the cache.
4. It keeps the newest 3 jars in the cache and deletes the older ones.
5. If it cannot reach GitHub, it uses the newest jar in the cache and writes a line about this on stderr.
   With no jar in the cache, it stops with an error.
6. It writes the commit of the jar on stderr, then runs `exec java -jar <jar> "$@"`.

## Errors

| Problem | Effect |
|---|---|
| "Build and test" fails | The job "Publish the canary jar" does not run. The old canary stays. |
| The publish fails after the delete | No canary exists until the next push or a rerun. The script uses its cache. |
| A person downloads during a publish | The release is missing for some seconds. The script uses its cache. |
| A person reruns an old run | The canary has a newer commit, so the script publishes nothing. |
| The checksum is not correct | The script deletes the download and stops with an error. |
| No JDK 21 on the machine | `java` fails. The canary is a jar only. |

## Documents

- `CONTRIBUTING.md` gets a section "The canary jar". It tells what the workflow does, and how to get the jar
  with `gh release download canary`.
- `docs/glossary.md` gets the term **canary jar**.

## Tests

- `actionlint` in the job "Check the workflow files" checks `build.yml`.
- The publish step is a script, `.github/scripts/publish-canary.sh`, so that a test can run it with a fake `gh`.
  The job "Check the workflow files" runs this test, as it does for `collect-native-programs.sh`.
- A test of the local script runs it with a fake `gh` and a fake `java`. The test is not in the repository,
  because the script is not in it. It covers a new download, a cached
  jar, a wrong checksum, GitHub not reachable, and the cleanup of the cache.
- After the merge, the owner and Claude check one real run on `main` and run `rossum-canary --help`.
