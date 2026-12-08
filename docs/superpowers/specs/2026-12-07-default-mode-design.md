# Design: run the factory with the default values (issue #111)

## Intent

The owner sometimes needs a quick factory on a repository. The owner does not want to save a configuration for it.
So the owner goes to a clone of the repository and runs `rossumworks run --defaults`. The worker starts with the
default values. It needs no `worker.yaml`, no `factory/setup` pull request, and no `.factory` on the default branch.

The owner also wants to see the configuration that the worker uses. So the worker prints its configuration to
stderr at each start, with or without `--defaults`.

## Goals

1. `run --defaults` starts a worker in a clone of a GitHub repository, with no file that the owner writes.
2. The worker prints its full configuration to stderr at each start, and tells the source of each value.
3. A `.factory` on the default branch has priority over the built-in definition.

## Non-goals

- `run --defaults` does not write a `worker.yaml`. To save a configuration, the owner uses `create`.
- `run --defaults` has no options to change one default value. The owner who needs other values uses `create`.
- This design does not add a lock on the work folder. Two workers on the same work folder are a problem today too.

## Anti-goals

- A `run` without `--defaults` must never start with the default values. A person who runs `run` in the wrong
  folder must get the same error as today.
- A `.factory` that exists but does not load must never cause the use of the built-in definition. The worker takes
  no new issue, as today.
- The printed configuration must never show a secret: no password hash, no API key, no token.

## Approaches

| Approach | Trade-off |
|---|---|
| A. The option `run --defaults` | The owner types one more word. A mistake, for example the wrong folder, does not start a factory. |
| B. An automatic fallback in `run` when no `worker.yaml` exists | The shortest command. A mistake starts a factory that changes the issues and the labels of the wrong repository. |
| C. A new command `rossumworks quick` | The same as A, but a third start command next to `run` and `create`. The documents must explain the difference. |

The owner selected A.

## The default values

The worker makes a `FactoryConfiguration` with these values:

| Key | Default value | Source |
|---|---|---|
| `repository` | The `origin` remote of the current folder | `OriginRemote.readRepository` |
| `work-directory` | `~/.rossumworks/<owner>-<name>` | `WorkerSettings.defaultWorkDirectory` |
| `gatekeeper-directory` | `<work folder>/gatekeeper.git` | the same as `create` |
| `live-directory` | `<work folder>/live` | the same as `ConfigurationLoader` |
| `limits` | `WorkerLimits.createDefaults()` | the same as `ConfigurationLoader` |
| `build.environment` | empty | |
| `isolation.mode` | `same-user` | the same as `ConfigurationLoader` |
| `claude` | provider `subscription`, the default command and tools | the same as `ConfigurationLoader` |
| `web` | `127.0.0.1`, a free port above 1024, no password | the operating system gives the port |
| `live.terminal-command` | `FactoryConfiguration.DEFAULT_TERMINAL_COMMAND` | |

The worker does not try the port 8090. It asks the operating system for a free port, for example with the port
0. The free ports of the operating systems are above 1024. So more than one default-mode worker can run on the same machine. The
worker always prints the address of the board to stderr, with the port that it got. All the messages of `run` go to
stderr, as today.

The provider is always the subscription. The provider `anthropic-api-key` needs a daily budget, and the default
mode has no place for it.

Builder: make one source for each default value. `ConfigurationLoader` and the default mode must read the same
constants, so the two cannot become different.

## The definition in the default mode

At the start, before it makes the `DefinitionSource`, the worker fetches `origin/<default branch>` into its clone.
It then checks the tree of that commit for the folder `.factory`, for example with `git ls-tree`. The check is
new code: today `GitDefinitionVersions` finds a missing `factory.yaml` only at the first poll, and its
`MissingFactoryException` is private.

1. **The folder `.factory` exists.** The worker uses `GitDefinitionVersions`, as today. The `--defaults` option
   changes only the configuration of the machine.
2. **The folder `.factory` does not exist.** The worker detects the build with `BuildFinder` on the files of the
   default branch. It writes `DefaultFactoryFolder.definitionFiles(build, defaultBranch)` to the definition folder
   `<work folder>/default-definition/`. It then uses `FolderDefinitionVersions`, as with `--definition`. The worker
   writes this folder again at each start.
3. **The folder `.factory` exists but does not load.** This includes a folder without `factory.yaml`. The worker
   uses `GitDefinitionVersions`, as in case 1. It takes no new issue, and it shows the warning, as today. My call:
   `create` also treats a folder without `factory.yaml` as an error, so the default mode does the same.
4. **No `.factory`, and `BuildFinder` finds no build.** The worker stops. The message tells the owner to run
   `create`, which asks for the build command.
5. **The fetch fails at the start.** The worker stops with the message of git. My call: without the fetch, the
   worker cannot choose between case 1 and case 2.

The worker makes this choice only at the start. If a `.factory` reaches the default branch while the worker runs,
the worker keeps the generated definition until the next start. My call: this is simple, and the printed
configuration shows the source of the definition.

`run --defaults --definition <folder>` uses the definition folder, as `run --definition` does today.
`run --defaults --config <file>` stops with the usage message: the two options contradict each other.

When the default mode uses the generated definition, each record gets a local version. If the owner later adds a
`.factory` and starts the worker again, the records with a local version do not load, and their cards block. This
is the same behavior as a change from `--definition` to `.factory` today. The owner uses `factory:start-again`.

## A `worker.yaml` in the default work folder

If `worker.yaml` exists in the default work folder, `run --defaults` does not read it. The worker prints one line:
"The worker ignores the file <path>, because of the option --defaults."

This is my call: the option is explicit, so the owner wants the default values.

## The printed configuration

At each start, before the first poll, the worker prints its configuration to stderr. Each line gives a key, its
value, and its source: `worker.yaml`, `default`, `.factory`, `built-in`, or `definition folder`. For example:

```
The configuration of the worker:
  repository:            MeterianHQ/sample            (origin remote)
  work-directory:        /home/user/.rossumworks/MeterianHQ-sample   (default)
  gatekeeper-directory:  /home/user/.rossumworks/MeterianHQ-sample/gatekeeper.git   (default)
  provider:              subscription                 (default)
  parallel-issues:       2                            (default)
  poll-interval:         60s                          (default)
  usage-threshold:       0.90                         (default)
  web page:              http://127.0.0.1:41873/, no password   (default, free port)
The definition:
  source:                built-in, written to /home/user/.rossumworks/MeterianHQ-sample/default-definition
  build command:         ./mvnw verify                (detected: mvnw)
  target branch:         main
```

- The worker prints the configuration also without `--defaults`. Then the source of a value is `worker.yaml` or
  `default`.
- For the web page, the worker prints only "password" or "no password", never the hash.
- The worker prints the value of the daily budget.
- For `build.environment`, the worker prints only the names of the variables, not the values. A value can hold a
  secret.
- The definition part comes after the first read of the definition, because `GitDefinitionVersions` reads it at the
  first poll.

## Documents

- `docs/glossary.md`: add the term "default mode" first, as `CLAUDE.md` requires.
- `README.md`: add a section "Quick factory without configuration", as the memory note
  "Document features in README and memory" requires.
- `docs/configuration.md`: add the table of the default values and the printed configuration.
- `docs/getting-started.md`: add `run --defaults` next to `create`.

## Tests

- `RunOptions` parses `--defaults`, alone and with `--definition`, and refuses it with `--config`.
- The default configuration has the values of the table. Except for `web`, it has the same values as a
  `ConfigurationLoader` file with only the three required keys.
- The default mode gets a free port above 1024, and prints the address with that port.
- Two default-mode workers on the same machine get two different ports.
- Each of the five cases of "The definition in the default mode".
- A `run` without `--defaults` and without `worker.yaml` stops with the same message as today.
- The printed configuration has no password hash, no token, and no value of `build.environment`.

## What is left to the builder

- The names of the classes and the place of the code that makes the default configuration.
- The exact text and the alignment of the printed configuration.
- How the worker reads the files of the default branch for `BuildFinder`: from the clone after the fetch, or with
  `git ls-tree`.
