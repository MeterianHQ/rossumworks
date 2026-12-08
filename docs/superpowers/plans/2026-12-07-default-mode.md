# Default mode Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `rossumworks run --defaults` starts a worker in a clone of a GitHub repository with no `worker.yaml` and no `.factory`, and each start prints the configuration to stderr.

**Architecture:** `RunOptions` gets the flag `--defaults`. In the default mode, `Main` makes the configuration with `DefaultConfiguration` in place of `ConfigurationLoader`. `DefaultDefinitionChooser` checks the default branch for `.factory`. Without it, the chooser writes the built-in definition to `<work folder>/default-definition/`, and the worker uses that folder as a definition folder, through the existing `--definition` path. `ConfigurationReport` and `DefinitionReport` write the configuration to stderr, with all the other messages of `run`.

**Tech Stack:** Java 21, Maven (`./mvnw verify`), JUnit 5, AssertJ.

**Spec:** `docs/superpowers/specs/2026-12-07-default-mode-design.md`

## Global Constraints

- Package root `com.meterian.factory`. No `module-info.java`.
- Clean code rules of `CLAUDE.md`: one responsibility for each class and method, verb names for methods, no truncated names (`context`, not `ctx`; `exception`, not `e`).
- Comments: one line, only for complex code. Javadoc can have more lines.
- All texts, comments, and documents in Simplified Technical English. Use the terms of `docs/glossary.md`.
- The printed configuration never shows a password hash, an API key, a token, or a value of `build.environment`.
- `run` without `--defaults` keeps its current behavior. All messages of `run` go to stderr (the owner decided this on 2026-12-07).
- Do not commit, push, or open a pull request. The owner asks for these.

## Review Focus

1. `run` without `--defaults` and without `worker.yaml`: the same message as today. Test in Task 5.
2. `run --defaults` in a folder that is not a clone of a GitHub repository: the same message as `WorkerFileFinder` gives today. Test in Task 5.
3. `run --defaults` with `ANTHROPIC_API_KEY` in the environment: the worker stops with the message of `StartChecks.verifyCredential`, because the default provider is the subscription. Test in Task 5.
4. A second start after a change of the build, for example `mvnw` removed and `package.json` added: `default-definition/` holds only the new files. Test in Task 4.
5. A `worker.yaml` with a `web.password-hash` and a `build.environment`: the report shows "password" and the variable names only. Test in Task 6.

---

### Task 1: The option `--defaults` of `run`

**Files:**
- Modify: `src/main/java/com/meterian/factory/RunOptions.java`
- Test: `src/test/java/com/meterian/factory/RunOptionsTest.java`, `src/test/java/com/meterian/factory/MainTest.java` (constant `USAGE`)

**Interfaces:**
- Produces: `record RunOptions(Optional<Path> configurationFile, Optional<Path> definitionFolder, boolean defaults)`. `RunOptions.USAGE = "Usage: rossumworks run [--config <file> | --defaults] [--definition <folder>]"`.

- [ ] **Step 1: Write the failing tests** in `RunOptionsTest`:
  - `readsTheOptionDefaults`: `parse({"run", "--defaults"})` gives `defaults() == true`, empty `configurationFile`, empty `definitionFolder`.
  - `readsTheOptionDefaultsWithTheDefinitionFolderInEachOrder`: `{"run", "--defaults", "--definition", "d"}` and `{"run", "--definition", "d", "--defaults"}` give `defaults() == true` and `definitionFolder == Optional.of(Path.of("d"))`.
  - `refusesTheOptionDefaultsWithTheOptionConfig`: `{"run", "--defaults", "--config", "f"}` throws `StartupException` with the message `RunOptions.USAGE`.
  - `refusesTheOptionDefaultsTwoTimes`: `{"run", "--defaults", "--defaults"}` throws `StartupException`.
  - The existing tests get `defaults() == false`.
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=RunOptionsTest`. Expected: compile failure, because `defaults()` does not exist.
- [ ] **Step 3: Implement.** Change the loop of `parse`: `--defaults` takes no value, so the index moves by one for it and by two for the options with a value. Update `USAGE`. Update the constant `USAGE` in `MainTest` to the new first line.
- [ ] **Step 4: Run** `./mvnw -q test -Dtest=RunOptionsTest,MainTest`. Expected: PASS.

### Task 2: The default configuration

**Files:**
- Create: `src/main/java/com/meterian/factory/setup/DefaultConfiguration.java`
- Modify: `src/main/java/com/meterian/factory/configuration/WebSettings.java`, `src/main/java/com/meterian/factory/configuration/FactoryConfiguration.java`, `src/main/java/com/meterian/factory/configuration/ConfigurationLoader.java`, `src/main/java/com/meterian/factory/setup/WorkerSettings.java`
- Test: `src/test/java/com/meterian/factory/setup/DefaultConfigurationTest.java`

**Interfaces:**
- Produces:
  - `WebSettings.FREE_PORT = 0`: the operating system gives a free port.
  - `static Path FactoryConfiguration.defaultLiveDirectory(Path workDirectory)`: `workDirectory.resolve("live")`. `ConfigurationLoader` uses it in place of its own `resolve("live")`.
  - `static Path WorkerSettings.gatekeeperDirectoryIn(Path workDirectory)`: `workDirectory.resolve("gatekeeper.git")`. The instance method `gatekeeperDirectory()` calls it.
  - `static FactoryConfiguration DefaultConfiguration.forRepository(RepositoryName repository, Path home)`.

- [ ] **Step 1: Write the failing tests** in `DefaultConfigurationTest`:
  - `usesTheDefaultWorkFolderOfTheRepository`: for `octocat/hello-world` and home `/home/user`, `workDirectory` is `/home/user/.rossumworks/octocat-hello-world`, `gatekeeperDirectory` is `<work folder>/gatekeeper.git`, `liveDirectory` is `<work folder>/live`.
  - `servesThePageOnAFreePortWithoutPassword`: `web()` is `Optional.of(new WebSettings("127.0.0.1", WebSettings.FREE_PORT, Optional.empty()))`.
  - `hasTheValuesOfAFileWithOnlyTheRequiredKeys`: write a `worker.yaml` with `repository`, `work-directory`, and `gatekeeper-directory` equal to the default values. `ConfigurationLoader.load(file)` must equal `DefaultConfiguration.forRepository(...)` with `web` set to `Optional.empty()`. Compare with `usingRecursiveComparison()`.
  - `usesTheSubscription`: `claude().provider()` is `ProviderName.SUBSCRIPTION`.
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=DefaultConfigurationTest`. Expected: compile failure.
- [ ] **Step 3: Implement** the constants, the two static methods, and `DefaultConfiguration.forRepository`. Use `WorkerSettings.defaultWorkDirectory`, `WorkerLimits.createDefaults()`, `ClaudeSettings.createDefaults()`, `IsolationMode.SAME_USER`, `Map.of()` for the build environment, and `FactoryConfiguration.DEFAULT_TERMINAL_COMMAND`.
- [ ] **Step 4: Run** `./mvnw -q test -Dtest=DefaultConfigurationTest,ConfigurationLoaderTest`. Expected: PASS.

### Task 3: The free port

**Files:**
- Test: `src/test/java/com/meterian/factory/MainTest.java`

**Interfaces:**
- Consumes: `WebSettings.FREE_PORT` (Task 2). `Main.startWebServer(WebServer, WebSettings, PrintStream errors)` does not change.

- [ ] **Step 1:** Add `startsThePageOnAFreePortAboveTheLimit`: a page with `WebSettings.FREE_PORT` gets a port above 1024, and `errorText()` contains its address.
- [ ] **Step 2:** Add `givesTwoFreePortsToTwoPages`.
- [ ] **Step 3: Run** `./mvnw -q test -Dtest=MainTest`. Expected: PASS. The current code already supports the port 0, so no production code changes.

### Task 4: The choice of the definition in the default mode

**Files:**
- Create: `src/main/java/com/meterian/factory/setup/DefaultDefinitionChooser.java`, `src/main/java/com/meterian/factory/definition/DefinitionChoice.java`
- Test: `src/test/java/com/meterian/factory/setup/DefaultDefinitionChooserTest.java`

**Interfaces:**
- Produces:
  - `record DefinitionChoice(Optional<Path> folder, String description)` in `definition`. `static DefinitionChoice ofDefaultBranch()` gives an empty folder and the description `".factory of the default branch"`. `static DefinitionChoice ofFolder(Path folder)` gives `"definition folder " + folder`.
  - `DefaultDefinitionChooser(Git git)` and `DefinitionChoice choose(Path clone, Path workDirectory) throws StartupException`. The generated folder is `workDirectory.resolve("default-definition")`, with the description `"built-in, with the build command " + build.command() + ", written to " + folder`.
- Consumes: `Git.fetch`, `Git.defaultBranch`, `Git.resolveCommit`, `Git.hasPath`, `BuildFinder.find`, `DefaultFactoryFolder.definitionFiles`.

- [ ] **Step 1: Write the failing tests** with `TemporaryRepository` (a bare repository, a clone, and `commitFile`) and `ProcessGit`:
  - `usesTheFactoryFolderOfTheDefaultBranch`: the default branch has `.factory/factory.yaml`. The choice has an empty folder.
  - `usesTheFactoryFolderThatDoesNotLoad`: the default branch has `.factory/prompts/fix.md` and no `factory.yaml`. The choice has an empty folder.
  - `writesTheBuiltInDefinitionWithTheDetectedBuild`: the default branch has `mvnw` and no `.factory`. The folder is `<work folder>/default-definition`. It holds the files of `DefaultFactoryFolder.definitionFiles(RepositoryBuild.MAVEN, "main")`, and its `factory.yaml` contains `./mvnw verify`.
  - `writesTheFolderAgainAtEachStart`: the first choice uses `mvnw`. Then a commit removes `mvnw` and adds `package.json`, and the test adds a file `old.md` to the folder. The second choice gives a folder whose `factory.yaml` contains `npm test`, and `old.md` does not exist.
  - `stopsWithoutFactoryFolderAndWithoutBuild`: the default branch has only `README.md`. `choose` throws `StartupException` whose message contains `create`.
  - `stopsWhenTheFetchFails`: the clone has an `origin` that does not exist. `choose` throws `StartupException` that contains the message of git.
  - `readsTheNewestCommitOfOrigin`: a commit with `.factory/factory.yaml` reaches the bare repository after the clone. The choice has an empty folder.
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=DefaultDefinitionChooserTest`. Expected: compile failure.
- [ ] **Step 3: Implement.** Fetch `origin/<default branch>`. Convert a `GitException` to a `StartupException`. Check `.factory` with `git.hasPath` on the fetched commit. Find the build with `BuildFinder.find(name -> git.hasPath(clone, commit, name))`. Delete the old folder, then write each file of `DefaultFactoryFolder.definitionFiles(build, defaultBranch)` with its parent folders.
- [ ] **Step 4: Run** `./mvnw -q test -Dtest=DefaultDefinitionChooserTest`. Expected: PASS.

### Task 5: The default mode in `Main`

**Files:**
- Modify: `src/main/java/com/meterian/factory/Main.java`, `src/main/java/com/meterian/factory/setup/WorkerFileFinder.java`
- Test: `src/test/java/com/meterian/factory/MainTest.java`, `src/test/java/com/meterian/factory/setup/WorkerFileFinderTest.java`

**Interfaces:**
- Consumes: `RunOptions.defaults()` (Task 1), `DefaultConfiguration.forRepository` (Task 2), `DefaultDefinitionChooser.choose` and `DefinitionChoice` (Task 4).
- Produces:
  - `RepositoryName WorkerFileFinder.findRepository() throws StartupException`, with the current message "The current folder is not a clone of a GitHub repository. ...". `find()` uses it.
  - `Path WorkerFileFinder.home()`.
  - The last parameter of `WorkerStarter.start` becomes `DefinitionChoice definition`. `createDefinitionSource` uses `definition.folder()`.

- [ ] **Step 1: Write the failing tests** in `MainTest`. Use `new WorkerFileFinder(home, () -> Optional.of(repository))`, and a recording git that answers `fetch`, `defaultBranch` ("main"), `resolveCommit`, and `hasPath` (true for `.factory`):
  - `startsWithTheDefaultConfiguration`: `{"run", "--defaults"}` gives the worker starter `DefaultConfiguration.forRepository(repository, home)`.
  - `givesTheFactoryFolderOfTheDefaultBranchInTheDefaultMode`: the starter gets `DefinitionChoice.ofDefaultBranch()`.
  - `givesTheDefinitionFolderInTheDefaultMode`: `{"run", "--defaults", "--definition", folder}` gives `DefinitionChoice.ofFolder(folder)`, and the test git never gets `hasPath`.
  - `ignoresTheWorkerFileInTheDefaultMode`: a `worker.yaml` exists in the default work folder. `errorText()` contains `"The worker ignores the file " + file + ", because of the option --defaults."`.
  - `stopsTheDefaultModeOutsideAClone`: a finder with an empty repository. The exit code is `EXIT_FAILURE`, and `errorText()` contains "The current folder is not a clone of a GitHub repository."
  - `stopsTheDefaultModeWithAnApiKey`: the environment has `ANTHROPIC_API_KEY`. The exit code is `EXIT_FAILURE`, with the message of the existing test `refusesTheSubscriptionWithAnApiKey`.
  - `keepsTheMessageWithoutWorkerFileAndWithoutDefaults`: `{"run"}` with no `worker.yaml` gives the current message "The file ... does not exist. Run ... create in this folder."
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=MainTest,WorkerFileFinderTest`. Expected: FAIL.
- [ ] **Step 3: Implement** `static FactoryConfiguration Main.readConfiguration(RunOptions options, WorkerFileFinder finder, PrintStream errors) throws StartupException, ConfigurationException`. With `--defaults`, it uses `finder.findRepository()` and `DefaultConfiguration.forRepository`, and it prints the note when `worker.yaml` exists. Without `--defaults`, it works as today. After `cloneRepositoryIfMissing`, `run` makes the `DefinitionChoice`:
  - `--definition` gives `ofFolder`.
  - `--defaults` gives `new DefaultDefinitionChooser(git).choose(...)`.
  - Else, `ofDefaultBranch()`.
- [ ] **Step 4: Run** `./mvnw -q test -Dtest=MainTest,WorkerFileFinderTest`. Expected: PASS.

### Task 6: The printed configuration

**Files:**
- Create: `src/main/java/com/meterian/factory/configuration/ConfigurationReport.java`, `src/main/java/com/meterian/factory/definition/DefinitionReport.java`
- Modify: `src/main/java/com/meterian/factory/configuration/ConfigurationLoader.java`, `src/main/java/com/meterian/factory/Main.java`
- Test: `src/test/java/com/meterian/factory/configuration/ConfigurationReportTest.java`, `src/test/java/com/meterian/factory/definition/DefinitionReportTest.java`, `src/test/java/com/meterian/factory/configuration/ConfigurationLoaderTest.java`

**Interfaces:**
- Produces:
  - `static Set<String> ConfigurationLoader.listKeyPaths(Path file) throws ConfigurationException`: the dotted paths of all keys in the file, for example `limits.parallel-issues`.
  - `static List<String> ConfigurationReport.describe(FactoryConfiguration configuration, Set<String> keysFromFile)`. The first line is `"The configuration of the worker:"`. Each other line is `"  <key>: <value> (<source>)"`. The source is `worker.yaml` when the key is in `keysFromFile`, else `default`. For `repository`, the source is `origin remote` when the key is not in the set. The keys are, in order: `repository`, `work-directory`, `gatekeeper-directory`, `live-directory`, `claude.provider`, `limits.daily-budget-usd` (only when present), `limits.parallel-issues`, `limits.poll-interval`, `limits.usage-threshold`, `isolation.mode`, `claude.command`, `build.environment` (the names only, or "none"), `web`. The value of `web` is `"<address>, port <port>, password"` or `"... no password"`. With `FREE_PORT`, it is `"<address>, a free port, no password"`. Without a page, the value is `"no web page"`.
  - `static List<String> DefinitionReport.describe(DefinitionChoice choice, DefinitionSource definitions)`. The first line is `"The definition:"`, then `"  source: " + choice.description()`. If `definitions.current()` is present: `"  version: "` with the identifier, `"  build command: "`, and `"  target branch: "`. Else: `"  no version loads: "` with the warning, or with "the worker takes no new issue" when there is no warning.

- [ ] **Step 1: Write the failing tests:**
  - `ConfigurationLoaderTest.listsTheKeyPathsOfTheFile`: a file with `repository` and `limits: {parallel-issues: 3}` gives `{"repository", "work-directory", "gatekeeper-directory", "limits", "limits.parallel-issues"}`.
  - `ConfigurationReportTest.marksEachValueOfTheDefaultModeAsDefault`: `DefaultConfiguration.forRepository(...)` with an empty set. Each line except `repository` ends with `(default)`. `repository` ends with `(origin remote)`, and `web` is `127.0.0.1, a free port, no password (default)`.
  - `ConfigurationReportTest.marksTheValuesOfTheFile`: `limits.parallel-issues` in the set gives `(worker.yaml)` on that line.
  - `ConfigurationReportTest.neverShowsASecret`: a configuration with a password hash and `build.environment` `{JAVA_HOME: /secret/path}`. The text contains `password` and `JAVA_HOME`. It does not contain the hash text or `/secret/path`.
  - `DefinitionReportTest.describesTheCurrentVersion`: a `DefinitionSource` with the built-in definition gives the build command and the target branch of the built-in definition.
  - `DefinitionReportTest.tellsWhenNoVersionLoads`: an empty `current()` and the warning "broken" give `"  no version loads: broken"`.
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=ConfigurationLoaderTest,ConfigurationReportTest,DefinitionReportTest`. Expected: compile failure.
- [ ] **Step 3: Implement** the three methods. In `Main.run`, print the `ConfigurationReport` to `errors` after `readConfiguration`. Use `listKeyPaths` of the file, or an empty set in the default mode. In `runWorker`, call `definitions.refresh()` after `createDefinitionSource`, and print the `DefinitionReport` to `errors`. Add a `MainTest` test, `printsTheConfigurationAtStart`: `run --defaults` writes `"The configuration of the worker:"` to `errors`.
- [ ] **Step 4: Run** `./mvnw -q test -Dtest=ConfigurationLoaderTest,ConfigurationReportTest,DefinitionReportTest,MainTest`. Expected: PASS.

### Task 7: The documents

**Files:**
- Modify: `docs/glossary.md`, `README.md`, `docs/configuration.md`, `docs/getting-started.md`

- [ ] **Step 1:** In `docs/glossary.md`, add the term "default mode" before you write the other documents: "The mode of `run --defaults`. The worker uses the default values and needs no `worker.yaml`. Without `.factory`, it uses the built-in definition. See [Configuration](configuration.md)."
- [ ] **Step 2:** In `README.md`, add the section "Quick factory without configuration" after "Quick start". Give the procedure: go to a clone, run `<program> run --defaults`, read the printed configuration and the address of the board.
- [ ] **Step 3:** In `docs/configuration.md`, add the table of the default values from the spec, the five cases of the definition, and an example of the printed configuration. 
- [ ] **Step 4:** In `docs/getting-started.md`, add `run --defaults` next to `create`, with a link to the new section of `docs/configuration.md`.
- [ ] **Step 5: Run** `./mvnw verify`. Expected: BUILD SUCCESS.
- [ ] **Step 6:** The person who runs this plan adds the memory note of the feature, as the memory note "Document features in README and memory" requires.
