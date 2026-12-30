# Configuration

This page tells how you configure the worker: the file `worker.yaml` and the system properties of Java. The
workflow, the prompts, the build command, the target branch, and the allowed tools are not here. They are in
the folder `.factory` of your repository. See [Factory definition](factory-definition.md).

## The file `worker.yaml`

`create` writes the configuration file `<work folder>/worker.yaml`. See [Getting started](getting-started.md).
The file [`factory.example.yaml`](../factory.example.yaml) shows all the keys. The worker reads the file at
start, so a change has an effect only after a restart.

The file holds only the facts of the machine of the worker:

| Key | Value |
|---|---|
| `repository` | Necessary. Your repository on GitHub, as `owner/name`. |
| `work-directory` | Necessary. The work folder. At start, the worker clones your repository into `<work folder>/repository` when this folder does not exist. A clone that exists does not change. |
| `gatekeeper-directory` | Necessary. The folder of the gatekeeper. The **gatekeeper** is a local git repository. Each push of the worker goes through it, and it forwards the push to GitHub only when the push is safe. See [More than one factory](multiple-factories.md). |
| `live-directory` | The folder of the live files. The default is `<work folder>/live`. See [Live mode](live-mode.md). |
| `only-assigned-issues` | `true` (the default) or `false`. With `true`, the factory takes a new issue only when the issue is assigned to the GitHub account of its token. With `false`, the factory also takes a new issue without an assignee. See [More than one factory](multiple-factories.md). |
| `limits` | The limits of the worker. See "The limits" below. |
| `build.environment` | The variables of this machine for the build, for example `JAVA_HOME`. A variable here replaces a variable with the same name in `.factory`. |
| `claude.provider` | `subscription` (the default) or `anthropic-api-key`. See [Providers](providers.md). |
| `claude.command` | The `claude` command. The default is `claude`. In the isolation mode `container`, it is the command of `claude` in the image. See [Container isolation](container-isolation.md#the-image). |
| `claude.disallowed-tools` | The tools that the sessions of an issue cannot use. The default list has `git push`, `git remote`, `git config`, `gh`, `ssh`, `scp`, `curl`, and `wget` in Bash, and `WebFetch` and `WebSearch`. |
| `isolation.mode` | How the worker isolates the agent. With `same-user` (the default), the agent runs as your user. With `container`, the agent, the builds, and the live conversations of each issue run in a Docker container, on Linux only. See [Container isolation](container-isolation.md). |
| `isolation.image` | Necessary with `container`. The Docker image of the containers. See [Container isolation](container-isolation.md#the-image). |
| `isolation.memory` | With `container`, the memory limit of each container, for example `6g`. The default is `6g`. |
| `isolation.allowed-hosts` | With `container`, the hosts of the build that a container can connect to on port 443, for example `[repo.maven.apache.org]`. The default is no host. |
| `isolation.read-only-mounts` | With `container`, the folders of this machine that each container can read, for example `- { host: /opt/tools, container: /opt/tools }`. The default is no folder. |
| `live.terminal-command` | The terminal command of the live mode. See [Live mode](live-mode.md). |
| `web` | The address, the port, and the password hash of the board. See [Web page](web-page.md). |
| `commits` | The author of the commits of the factory, and the key that signs them. See "The signed commits" below. |

### The printed configuration

At each start, the worker writes its configuration to stderr. Each line gives a key, its value, and the source of
the value: `worker.yaml`, `default`, or `origin remote`. Then the worker writes its definition: the source, the
version, the build command, and the target branch. For example:

```
The configuration of the worker:
  repository: octocat/hello-world (worker.yaml)
  work-directory: /home/user/.rossumworks/octocat-hello-world (worker.yaml)
  only-assigned-issues: true (default)
  limits.parallel-issues: 2 (default)
  build.environment: JAVA_HOME (worker.yaml)
  web: 127.0.0.1, port 8090, password (worker.yaml)
  commits: rossumworks <rossumworks@users.noreply.github.com>, not signed (default)
The definition:
  source: .factory of the default branch
  version: 4f2a9c1e...
  build command: ./mvnw verify
  target branch: main
```

The worker never writes a secret. For the board, it writes only "password" or "no password". For
`build.environment`, it writes only the names of the variables.

### The options of a feature factory

The command `run` has two options for a [feature factory](feature-factory.md). You give the two options together.

| Option | Value |
|---|---|
| `--feature <issue>` | The number of the feature issue. |
| `--feature-branch <branch>` | The name of the feature branch. |

With these options, the worker changes the work folder, the gatekeeper folder, the live folder, and the port of the
board. See [Folders, board, and limits](feature-factory.md#folders-board-and-limits).

The printed configuration then has the lines `feature` and `feature-branch`. The source of each changed value is
`--feature`. The line `target branch` of the definition shows the feature branch. For example, these are some lines:

```
  repository: octocat/hello-world (worker.yaml)
  feature: #170 (--feature)
  feature-branch: feature/container-isolation (--feature-branch)
  work-directory: /home/user/.rossumworks/octocat-hello-world-feature-170 (--feature)
  gatekeeper-directory: /home/user/.rossumworks/octocat-hello-world-feature-170/gatekeeper.git (--feature)
  live-directory: /home/user/.rossumworks/octocat-hello-world-feature-170/live (--feature)
  web: 127.0.0.1, a free port, password (--feature)
```

### The limits

| Key | Value | Default |
|---|---|---|
| `limits.parallel-issues` | The number of **slots**. A slot is a place for one card in work. See "The slots" below. | `2` |
| `limits.poll-interval` | The time between two polls of GitHub. | `60s` |
| `limits.usage-threshold` | With the subscription, no new agent, review, or risk check starts when a usage window is at this value or more. | `0.90` |
| `limits.daily-budget-usd` | With an API key, the maximum cost of one day, in US dollars. See [Providers](providers.md). | None. It is necessary with an API key. |

### The slots

Each card on the board holds a slot, also a card that waits for you. A card in Queued, a card in Done, and a
blocked card hold no slot.

- The worker takes a card from Queued, or continues a blocked card, only when a slot is free.
- A card that already holds a slot continues when no running action and no live conversation use its slot. An
  example is a card after your approval. Thus the worker does not stop when the board has more cards than slots, for example after you
  make `parallel-issues` smaller.
- When a poll cannot check an issue that is assigned to the account of the worker, the worker takes no new card
  in that poll. For example, GitHub gives an error.
- Two more things need a free slot. One is the label `factory:enter` or `factory:continue` on a blocked card. The
  other is a card that waits for a person, and that comes from the factory of another person. The poll checks all
  the other cards before it decides these two. See [Live mode](live-mode.md) and [More than one factory](multiple-factories.md).
- An issue that left Queued gets a slot before an issue in Queued, also after a restart of the worker.
- The button Stop of the settings page waits for the running actions and the live conversations. It does not wait for a
  card that waits for you.

### The signed commits

A rule of a repository can require a signature on each commit. The factory then must sign its own commits. These
are the commit `factory/setup` of `create`, the commits of the changes of the agent, and the commits of a rebase
or a merge.

Without the section `commits`, the author of each commit is `rossumworks <rossumworks@users.noreply.github.com>`,
and the commit has no signature. With the section, the factory makes each commit with your name and your email,
and signs it with your key:

```yaml
commits:
  name: "Ada Lovelace"
  email: "ada@example.com"
  signing-format: ssh
  signing-key: "/home/ada/.ssh/id_ed25519.pub"
```

| Key | Value |
|---|---|
| `commits.name` | Necessary in the section. The name of the author and of the committer. |
| `commits.email` | Necessary in the section. The email of the author and of the committer. |
| `commits.signing-key` | The key, as in the git setting `user.signingkey`: the path of an SSH key, or the identifier of a GPG key. Without it, the commits have no signature. |
| `commits.signing-format` | `openpgp` (the default, as in git), `ssh`, or `x509`, as in the git setting `gpg.format`. It needs `commits.signing-key`. |
| `commits.signing-program` | The program that signs, as in the git setting `gpg.openpgp.program`, `gpg.ssh.program`, or `gpg.x509.program`. Examples are `op-ssh-sign` of 1Password, and `smimesign` for an X.509 key. Without it, git uses `gpg`, `ssh-keygen`, or `gpgsm` from the `PATH`. It needs `commits.signing-key`. |

`create` proposes these values from your git settings. See [Getting started](getting-started.md).

- GitHub shows a commit as "Verified" only when the email and the key belong to the same GitHub account.
- The worker gives these values to git with `-c` options. It does not read the other settings of your git.
- A key with a passphrase needs an agent: `ssh-agent` for an SSH key, and `gpg-agent` for a GPG key. The agent
  must run before the worker starts, because the worker cannot ask for the passphrase.
- `gpg-agent` forgets a passphrase after a time: by default, 10 minutes after the last use, and 2 hours at most.
  The next commit then needs the passphrase again. It can wait with no limit, or it can fail and block the issue.
  For a worker that runs for a long time, use an SSH key with `ssh-agent`. Alternatively, set long values of
  `default-cache-ttl` and `max-cache-ttl` in `gpg-agent.conf`.
- An `openpgp` or an `x509` signature contains its time, so each rebase of the same commit gives a new commit
  hash. An `ssh` signature has no time. See [Factory definition](factory-definition.md), section 6.7.
- The worker writes the path or the identifier of the key in the printed configuration. The worker itself never
  reads the secret key.

### An old configuration file

An earlier version of the factory had more keys in this file. The worker does not start when the file has one of
these keys: `target`, `merge`, `accounts`, `prompts-directory`, `limits.fix-loops`, or `claude.allowed-tools`.
These settings are now in `.factory`. The message tells you to run `create`, which writes the new
configuration.

## The default mode

The default mode is a quick factory without a configuration file. Go to a clone of your GitHub repository, and run
`<path of the native program> run --defaults`. With the jar, run `java -jar <path of the jar> run --defaults`.
You give `--defaults` or `--config`, not both. You can add `--definition <folder>`.

The worker reads no `worker.yaml`. When the default work folder has a `worker.yaml`, the worker ignores it, and
it tells you so. The default mode writes no `worker.yaml`, no file in your clone, and no commit on GitHub.

### The default values

| Key | Default value |
|---|---|
| `repository` | The `origin` remote of the current folder. |
| `work-directory` | `~/.rossumworks/<owner>-<name>`, the same folder as `create`. |
| `gatekeeper-directory` | `<work folder>/gatekeeper.git` |
| `live-directory` | `<work folder>/live` |
| `only-assigned-issues` | `true` |
| `limits` | The defaults of "The limits". |
| `build.environment` | No variable. |
| `claude.provider` | `subscription`. The API key needs a daily budget, so the default mode cannot use it. |
| `claude.command`, `claude.disallowed-tools` | The defaults. |
| `isolation.mode` | `same-user` |
| `web` | The address `127.0.0.1`, a free port that the operating system gives, and no password. |
| `commits` | The author `rossumworks`, and no signature. |

The worker writes the address of the board with its port, for example
`The web page is at http://127.0.0.1:41873/`. So you can run more than one quick factory on the same machine.

### The definition of the default mode

At start, the worker fetches the default branch, and it looks for the folder `.factory`:

1. **The folder `.factory` exists.** The worker uses it, as without `--defaults`.
2. **The folder `.factory` does not exist.** The worker finds the build of the repository from `mvnw`, `gradlew`,
   `pom.xml`, or `package.json`. It writes the built-in definition with this build to
   `<work folder>/default-definition/`, and it uses this folder as a definition folder. At each start, the worker
   deletes the folder and writes it again. The program of the build command must be on the `PATH` of the worker,
   for example `mvn` or `npm`. The worker does not check this.
3. **The folder `.factory` exists, but it does not load.** For example, it has no `factory.yaml`. The worker takes
   no new issue, and the board shows the reason.
4. **The folder `.factory` does not exist, and the worker finds no build.** The worker stops. Run `create`: it
   asks for the build command.
5. **The fetch fails.** The worker stops, and it writes the message of git.

The worker selects the definition only at start. When a `.factory` arrives on the default branch, restart the
worker.

### After a quick factory, create a real factory

`create` uses the same work folder. It keeps the clone, the gatekeeper, and the state of the board.

The issues that the quick factory started without `.factory` have a local version in their status comment. The
real factory reads only `.factory` of the default branch, so it blocks these issues. For such an issue, you have
two ways:

- Push the button Continue of the card, or add the label `factory:continue`. The factory continues the issue with its current definition, and keeps
  the earlier work. If this machine has no worktree of the issue, the factory makes it from the pushed branch,
  and builds and reviews the change again.
- Add the label `factory:start-again`. The factory deletes the earlier work and starts the issue again.

The issues in Done have no problem. See
[Continue with the current definition](factory-definition.md#continue-with-the-current-definition).

Do not run a quick factory and a real factory for the same repository at the same time. They use the same work
folder.

## The retries

The worker tries again after two types of technical failure. You set the number of tries with a system property
of Java:

| Retry | System property | Default number of tries |
|---|---|---|
| A review session fails, for example `claude` stops. The reviews run again. | `factory.retries.review-session` | `2` |
| After a push, GitHub does not show the commit yet. The next poll checks again. | `factory.retries.forward-check` | `3` |

For example: `java -Dfactory.retries.review-session=4 -jar rossumworks-$VERSION.jar run`.

The value is the number of tries, and the first try counts. Thus the value `2` gives one try and one retry.
After the last try, the issue goes to the [block state](glossary.md) of its workflow.

A value that is not a whole number of 1 or more stops the worker at start, with the exit code 1. The message
names the property.
