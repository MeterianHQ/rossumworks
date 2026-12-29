# Design: run the agent of each issue in a container

## Intent

Today the only isolation mode is `same-user`. The `claude` sessions and the build run as the user of the worker, on
the machine of the worker. The tool lists stop a confused agent. They do not stop a hostile agent: the build runs
code that the agent wrote, and this code can read the SSH key of the owner and push to GitHub.

This design adds the mode `container`. The worker stays on the machine of the owner. The `claude` sessions, the
build, and the live conversation of an issue run in one Docker container for this issue.

A RossumWorks factory builds this design. Thus the section "The issues for the factory" divides the work into
issues. Each issue names the sections that its agent must read.

## Goals

1. Code of the agent cannot read the files, the SSH keys, or the GitHub credentials of the owner.
2. Code of the agent cannot run a program on the machine of the owner outside the container.
3. The containers of two issues cannot connect to each other.
4. A container can connect only to the hosts that the owner allows. It cannot connect to a service on the host.
5. The workflow, the labels, the board, and the live mode work as before.
6. The mode `same-user` stays the default, and its behavior does not change. Docker is not necessary for it.
7. The mode `container` works on Linux first, and then on macOS with Docker Desktop. See "macOS".

## Non-goals

- This design does not release a Docker image of the factory. That is issue #80.
- It does not support Podman, Kubernetes, or a remote Docker host.
- It does not support a build that uses Docker itself, for example with Testcontainers.
- It does not make `create` ask for the isolation mode. The owner edits `worker.yaml`.
- `run --defaults` stays in the mode `same-user`.

## Anti-goals

- The worker must never use `same-user` when the owner selected `container`. When the container cannot start, the
  worker or the issue stops with a message.
- The worker must never mount the Docker socket, the home folder, the work folder, or the gatekeeper in a container.
- The worker must never run `git` in a folder that the agent can write. It must never open such a folder directly.
- The worker must never give the GitHub token or an SSH agent to a container.

## The limits that stay

The documents must tell these limits to the owner.

- The container uses the kernel of the machine. A VM is stronger.
- The agent can read the Claude credentials in its container.
- The agent can send the source code to each allowed host.
- The containers of one factory share the folder of `claude`, so an agent can change the sessions of another issue.
- The agent and the reviews of one issue use the same container. A hostile agent can change the home folder that the
  reviews use, and it can make a build pass. The same risk exists today. `merge.required-checks` gives an
  independent build on GitHub.
- All the issues of one factory share the proxy and its 500 connections. One issue can use all of them.
- The disk of Docker has no limit for a container. One issue can fill it.

## Approaches

| Approach | Trade-off |
|---|---|
| A. The worker outside, one container for each issue | It protects the credentials and separates the issues. It needs a transfer of the files, and an image with the build tools. |
| B. The complete factory in one container (#80) | It needs few code changes. The agent and the credentials of the worker are in the same container. |
| C. A second Linux user, `separate-user` | It needs no image. It needs a `sudo` rule, it does not separate the issues, and it does not filter the network. |

The owner selected A.

## What the tests showed

Tests on 2026-12-16 used Docker 29.10.2, git 2.34.1, and tmux 3.2a on Linux. The design uses these facts:

| Fact | Effect on the design |
|---|---|
| A container starts in about 0.3 seconds. | One container for each issue costs little time. |
| A git setting of the agent ran on the host when the clone was in a mounted folder. | The clone of the agent stays inside the container. |
| A symbolic link in a mounted folder gave a host file to a read on the host. | The worker reads the files of the agent with `docker exec`. |
| A git bundle carried the commits. No hook and no setting of the agent ran on the host. | The transfer uses git bundles. |
| `ProcessGroup.terminate` ended `docker exec`, but the processes in the container continued. | The stop must work inside the container. |
| A container restart ended each process, also one outside the process group. It kept the files. | The restart is the sure stop. |
| `docker exec -it ... tmux attach` showed the session. The old tmux client stayed. | The attach uses `tmux attach -d`. |
| With `core.symlinks=false`, the transfer kept an open merge, the file modes, and the links in git. It made no link on the host disk. | The worktree of the worker uses `core.symlinks=false`. |
| A container on an internal Docker network connected only to the hosts that a proxy allowed. It needed no root rights. | The network filter is a proxy. |
| With the gateway mode `isolated`, an internal network has no address on the host. | The container has no path to a service on the host. |
| `./mvnw verify` of this repository passed in a container with no capabilities. | The limits of the container permit a normal build. |

The manual test of 2026-12-21 passed for these points:

- a `claude` session with a login in a container
- Remote Control through the proxy
- Maven through the proxy

See the result in "The test that a person does before issue 4".

## The parts

```
 machine of the owner                              container of the issue
 +--------------------------------------+          +-------------------------------+
 | worker, board, gatekeeper            |  bundle  | /workspace/issue-<n>          |
 | worktree of the worker  <------------+----------+->  clone of the agent         |
 | (git, rebase, commit, push)          |   exec   | claude, build, tmux           |
 +--------------------------------------+          +---------------+---------------+
                                                                   | internal network
                                                   +---------------v---------------+
                                                   | proxy: the allowed hosts only |
                                                   +-------------------------------+
```

### The two copies of the files

The worktree of the issue stays on the host, as today. Only the worker writes it. The worker does all commits, the
rebases, the merges, and the pushes in this worktree. Thus `Merger`, `ConflictResolution`, `BuildAction`, and the
gatekeeper keep their logic.

The container has its own clone. The agent and the build use only this clone. The worker copies the files to the
container before an action, and back after it.

### The boundary in the code

Add one interface for the place where the sessions, the builds, and the live conversations run. My call for the
name: `IssueEnvironment`, in the new package `com.meterian.factory.environment`. It has these operations:

- recover the files of an interrupted command, before an action
- prepare the environment of an issue before a command
- build the process for a command, with its folder, its environment variables, and its input
- stop the command that runs
- collect the files after an action
- read, write, and delete a result file of the folder `.factory-work`
- tell if `claude` saved a session, and read the end of its session file
- remove the environment of an issue

There are two implementations:

- `SameUserEnvironment` does what the code does today. Recover, prepare, collect, and remove do nothing.
- `ContainerEnvironment` does the work of this design.

These classes use the interface in place of direct access: `ClaudeAgentRunner`, `BuildRunner`, `TmuxCommand`,
`TerminalWindow`, `TmuxLiveSessions`, `LiveFiles`, `LiveContextReader`, `FactoryFolder`, `ReviewResultReader`,
`RiskResultReader`, and `PullRequestDescription`. The builder decides the exact methods, and can divide the
interface when one interface has more than one responsibility.

## The container of an issue

| Property | Value |
|---|---|
| Name | `rossumworks-<owner>-<name>-issue-<n>`, in lower case |
| Label | `rossumworks.work-folder=<absolute path of the work folder>` |
| Image | `isolation.image` |
| User | The user of the image. The worker refuses an image that runs as root. |
| Main process | `sleep infinity`, with `--init` |
| Rights | `--cap-drop ALL`, `--security-opt no-new-privileges` |
| Limits | `--memory <isolation.memory>` with the same `--memory-swap`, so no swap, `--pids-limit 2048`, and `--log-driver local --log-opt max-size=10m`. The disk has no limit. |
| Network | The internal network of the issue. See "The network filter". |
| Mounts | The volume of `claude`, and the read-only folders of `isolation.read-only-mounts` |

The life of the container:

1. The worker creates the container before the first action that needs it.
2. The container stays between the actions, so that the ignored files stay, for example `target/`.
3. The worker restarts the container before each session and before each build. Thus no process of an earlier action
   can change the result of the next action. It does not restart a container with an open live conversation.
4. The worker removes the container and its network in the action `finish`, and when an issue starts again.
5. At start, the worker removes each container with its label that has no worktree on the host.

The owner can change the image, the memory limit, or the mounts in `worker.yaml`. Docker cannot change them in a
container that exists. Thus a label of the container holds a hash of these values and of the image ID. The hash
also contains the version of the container definition in the worker. A new worker with other options of
`docker run` thus also replaces the container.

When the hash is different at the next prepare, the worker replaces the container. The recovery step runs first, so the work of the
agent is not lost. The ignored files are lost, for example `target/`. The worker does not replace a container with an
open live conversation: it does this after the close. `allowed-hosts` applies to the proxy, so the worker starts the
proxy again at each start.

When the container does not exist, the worker creates it again from the worktree of the host. When the container
exists but does not run, the worker starts it.

## The transfer of the files

### From the worker to the container

1. The worker makes a snapshot commit of all files of its worktree, with a temporary git index. The commit contains
   the changes that are not committed, for example the conflict markers of an open merge.
2. The worker makes a git bundle with the snapshot, `HEAD`, the branch `origin/<target branch>`, and the reviews
   approved tree when the record has one. A tree needs a commit in a bundle, so the worker makes one with
   `git commit-tree`.
3. `docker exec -i` writes the bundle into the container.
4. In the container, git sets `HEAD` of the branch to the same commit, and writes the files of the snapshot. Files
   that git ignores stay. Files that are not in the snapshot and that git does not ignore go away.

After this, `git diff origin/main...HEAD` and `git diff <approved tree> <tree>` give the same result in the
container as on the host. The prompts do not change.

### From the container to the worker

1. In the container, git makes a snapshot commit of all files with a temporary index.
2. `docker exec` gives a bundle of this commit to the worker. The worker refuses a bundle that is larger than
   500 MB. My call for the size. The issue goes to the block state. The note gives the `docker exec` command that
   opens a shell in the container. The owner deletes the large files there, and then uses Continue.
3. The worker imports it with `fetch.fsckObjects=true` into `refs/factory/issue-<n>-result` of its clone.
   A small bundle can contain very large files. Thus the worker also refuses a result whose files, after git expands
   them, are more than 500 MB larger than the files of the snapshot. The worker makes this check before the clone
   gets the result. The issue goes to the block state, as in step 2.
4. The worker removes the path `.factory-work` from the snapshot, when the agent added it to git. The work continues,
   and the worker writes a note.
5. The worker writes the snapshot to its worktree with `git read-tree -u --reset` and `core.symlinks=false`.
   `MERGE_HEAD` stays, so an open merge stays open.

The changes of the agent are then not committed in the worktree of the host, as today after a session. A commit that
the agent made in the container also arrives as a change that is not committed.

The worker collects the files after each session, each build, and each closed live conversation. It also does this
when the session failed, stopped, or asked a question. The existing checks then find a build or a review that
changed the files.

### A crash between the two steps

Before it starts a command in the container, the worker writes the file
`<work folder>/transfers/issue-<n>.in-container`. The file holds the type of the command. The worker deletes the file
after the files arrive on the host.

`IssueWorkflow` calls a recovery step of `IssueEnvironment` before it runs an action. The step must come before the
action, because `BuildAction` and `Merger` read the worktree of the host before they start a build. When the file
exists, the step does this:

| Type of the command | What the step does |
|---|---|
| A coding session or a live conversation that is closed | It collects the files. Thus the work of the agent is not lost. |
| A live conversation that is still open | It does nothing. The close of the conversation collects the files. |
| A build, a review, or the risk check | It deletes the marker and discards the files of the container. These commands must not change the files, and the action runs again. |

The step does not run before the actions `prepare` and `finish`. These actions discard the files of the container and
remove it. Thus a transfer that fails each time does not block a start from the beginning or the cleanup.

The prepare of a command also brings the files of a live conversation that ended after the recovery step.

In the mode `same-user`, the step does nothing.

### The git rules on the host

In the mode `container`, each `git` command of the worker in a worktree uses `-c core.symlinks=false`. A symbolic
link of the change is then a small text file on the host, and stays a link in git. `ProcessGit` gets this as a
setting. The mode `same-user` does not use it.

When the owner changes `isolation.mode`, a worktree of the other mode can have wrong links. Thus the worker keeps the
mode `container` of each worktree in the file `rossumworks-isolation-mode` of the git folder of the worktree. A
worktree without this file has the mode `same-user`. The worker refuses to start when a worktree has another mode. The
message names the issues, and tells the owner to finish them or to delete their worktrees. My call.

The agent can write `.gitattributes`. With `working-tree-encoding` or a filter, git writes files in the worktree of
the host that are larger than the bundle. Then the size limit of 500 MB does not limit the disk.

Thus, in the mode `container`, the worker writes `* -text -eol -working-tree-encoding -filter -ident` in
`info/attributes` of its clone. This file wins over each `.gitattributes`, also in the linked worktrees. Each worktree then gets the bytes of
git. In the mode `same-user`, the worker removes this rule at start.

## The result files

The result files are the files of `.factory-work`, for example `question.md`, `description.md`, `risk.json`, and
`review-<name>.json`. In the mode `container`, they exist only in the container.

- The worker reads one file with `docker exec`, by its fixed name. It accepts only a regular file of 1 MB or less.
- A symbolic link counts as a missing file.
- The worker writes `pending-findings.json` to a folder of the work folder on the host, not to the container. Only
  the worker reads it.
- The worker keeps a copy of `question.md` and `description.md` in the same host folder after each session. Thus a
  container that is gone does not lose them.

## The sessions and the builds

### The environment variables

A container gets no variable of the worker. A session gets only `HOME`, `PATH`, `LANG`, `CLAUDE_CONFIG_DIR`, the
proxy variables, and `TERM` for a live conversation. The proxy variables include
`NO_PROXY=localhost,127.0.0.1,::1`, so that a test of the project with a server in its own container does not go
to the proxy. A build gets the same variables, without `CLAUDE_CONFIG_DIR`, and the variables of
`build.environment`. `HOME` and `PATH` come from the image.

`create` writes `JAVA_HOME` of the host into `worker.yaml`. This path is wrong in a container. In the mode
`container`, the worker ignores `build.environment` of `worker.yaml` and writes one line about this at start. The
variables of `.factory` still apply. The image sets the variables of its tools. My call.

### The stop

1. The worker starts each command as the leader of its own process group in the container. The command writes its
   group number to a file in `/tmp`.
2. To stop it, the worker sends `TERM` to the group with `docker exec`, and waits 2 seconds or less. `claude` can
   then save its session.
3. The worker restarts the container with `docker restart --time 0`. This ends each process that is left.

The agent can change the file with the group number. This has no effect on the host, and step 3 ends each process.

When the worker stops, it stops the running actions in the same way. The containers continue to exist. An open live
conversation continues, as today.

### The login of `claude`

The volume `rossumworks-<owner>-<name>-claude-<hash>` is mounted at `/claude` in each container of the factory.
The hash comes from the full name of the repository, because the repositories `a-b/c` and `a/b-c` give the same
prefix.
`CLAUDE_CONFIG_DIR=/claude` tells `claude` to keep its login and its sessions there. Thus the sessions stay when a
container is gone.

- **Subscription:** the owner logs in one time. The document gives the `docker run -it` command with the image and
  the volume. At start, the worker runs `claude auth status` in a container. When `claude` has no login, the worker
  stops and prints the command. Then the worker runs its usage session in a container.
- **API key:** the worker writes the two files of `<work folder>/credentials` into the volume at start, with the
  paths of the container. The commands of a session do not change.

The folder of the session file comes from the path of the clone. Thus each clone has its own path,
`/workspace/issue-<n>`.

The containers do not contain `~/.claude` of the owner. The skills, the MCP servers, and the settings of the owner do
not apply in the mode `container`. The folder `.claude` of the repository applies.

## The live mode

- `tmux` runs in the container. The worker runs each `tmux` command with `docker exec`.
- The terminal window runs `docker exec -it <container> tmux -L rossumworks attach -d -t <session>`, after the
  terminal command of the configuration.
- The live files of the issue are in `/workspace/live` of the container. The worker writes them before each open.
- The worker checks the continue marker with `docker exec` every 2 seconds while a live conversation is open. It
  replaces the watch of the live folder in this mode.
- After the close, the worker collects the files before it decides between `continue` and `changed`.
- The link of Remote Control and its comment do not change.

A commit in a live conversation arrives as a change that is not committed. After a coding action, the issue then
returns to this action, and the action commits the change. Today the issue goes to `build` directly. My call: the
result is the same change, with one more session.

## The network filter

- Each issue has its own Docker network with `--internal` and the option
  `com.docker.network.bridge.gateway_mode_ipv4=isolated`. It has no IPv6. It has no route to the internet, to the
  local network, to the host, or to another issue.
- One proxy container for each factory is connected to these networks and to the normal Docker network. Its name in
  the networks is `factory-proxy`, and its port is 8888. The name of the container is
  `rossumworks-<owner>-<name>-proxy-<hash>`. The hash comes from the path of the work folder, so two factories of
  one repository do not block each other.
- The proxy accepts only a connection to port 443 of an allowed host. It compares the full host name.
- The worker builds the image of the proxy from a Dockerfile in the jar, with `tinyproxy`. It does this one time for
  each version of the worker.
- The worker sets `HTTPS_PROXY`, `HTTP_PROXY`, and their forms in lower case in the container.
- The worker always allows the hosts that `claude` needs. The list is the result of the test in "The test that a
  person does before issue 4".
- `isolation.allowed-hosts` adds the hosts of the build, for example `repo.maven.apache.org`.
- The filter has no option to turn it off.

A Java program does not read `HTTPS_PROXY`. The example image for Maven has a `settings.xml` with the proxy
`factory-proxy:8888`.

When the proxy does not run, the worker starts it again before the next action.

## macOS

Docker Desktop runs Linux containers in a VM. Thus the image and the programs in the container are the same as on
Linux. The worker uses only `docker` commands and git bundles, so most of the design needs no change.

All tests of this design used Linux. Two points are not known on macOS:

1. A container can possibly connect to services of the Mac, for example through the name `host.docker.internal`. It
   is not known if the gateway mode `isolated` blocks this path.
2. The standard macOS machines of GitHub Actions possibly cannot run Docker. Then CI cannot run the integration
   tests on macOS.

Until issue 8, the worker refuses the mode `container` on macOS. A network filter that silently does not work is
worse than no support. This check at start is the only code of issues 1 to 7 that can be only for Linux.

Before issue 8, a person does this test on a Mac with Docker Desktop:

1. Run `./mvnw verify` with `FACTORY_DOCKER_TESTS=required`.
2. Start a service on the Mac that listens on all addresses. Check that a container of an issue cannot connect to it
   through `host.docker.internal`, or through the address of the Mac in the local network.
3. Open the live conversation in a terminal window.

**The result:** not done yet. Write it here. When step 2 fails, change the network filter in this design first.

## The configuration

The keys are in `worker.yaml`, because the image and Docker are facts of the machine. The agent cannot change this
file.

```yaml
isolation:
  mode: container
  image: my-project-factory:1
  memory: 6g                                  # optional, the default is 6g
  allowed-hosts: [repo.maven.apache.org]      # optional, the default is no host
  read-only-mounts:                           # optional, the default is no folder
    - { host: /opt/tools, container: /opt/tools }
```

- `image` is necessary with `container`. With `same-user`, each key other than `mode` is an error.
- The worker refuses these host paths for a mount: `/`, the home folder or a folder above it, each folder in
  `~/.ssh`, `~/.gnupg`, `~/.config/gh`, `~/.docker`, or `~/.claude`, the work folder, the gatekeeper folder, the
  live folder, and a socket. It checks the real path, after symbolic links. It also refuses a folder that contains
  one of these paths.
- The printed configuration shows each key.
- The board shows `container`.

### The requirements of the image

The image must have `bash`, `sh`, `git`, `claude`, `tmux`, `jq`, `setsid`, `kill`, `sleep`, the build tools of the
project, and a user that is not root. The transfers also need `id`, `env`, `mktemp`, `find`, `grep`, `head`, `tail`,
`dirname`, `cp`, `cat`, `rm`, `mv`, `chmod`, `mkdir`, and the absolute paths `/bin/mkdir` and `/bin/chmod`. The user
of the image must own `/claude`.

A folder `/workspace` must not exist, or root or the user of the image must own it.
The container has no capability, so root cannot change the folder of a third user. The image must not contain a
credential. The document gives an example Dockerfile for a Maven project.

### The checks at start

With `container`, the worker stops at start when one of these checks fails. Each message tells the owner what to do.

1. The system is Linux (until issue 8), `docker version` gives an answer from the server, and Docker can create a
   network with the gateway mode `isolated`.
2. The image exists on the machine. The worker does not download it.
3. The image has the necessary programs, its user is not root, its user owns `/claude`, and it has no `/workspace`
   of a third user.
4. The proxy starts.
5. `claude` in the container has a login or the API key, as the provider needs. With the subscription,
   `claude auth status` in a container of the start network checks the login. Only a missing login stops the start.
   A usage session that fails for another reason, for example at the usage limit, gives a warning, as in the mode
   `same-user`.
6. Each read-only mount has no writable folder below it. The worker reads `/proc/self/mountinfo` in a container
   with the mounts. The mounts use `bind-recursive=readonly`, which needs Docker 25 and Linux 5.12.
7. Each worktree has the isolation mode of the configuration.

An old Docker accepts the gateway mode `isolated` and does not apply it. Thus check 1 proves the effect. The
worker starts the proxy in the start network `rossumworks-<owner>-<name>-start-<hash>`. Then it checks that the bridge
`br-<12 characters of the network ID>` has no IPv4 address on this machine. A bridge that the worker cannot find
also stops the start, for example with Docker Desktop or the rootless mode. The usage session and the login of
`claude` also use the start network.

In the mode `container`, `claude.command` of `worker.yaml` is the command of `claude` in the image. The sessions, the
check of the image, the usage session, and the login command use it. The default is `claude`.

The worker does not need `claude`, `tmux`, or `jq` on the host in this mode. It needs `docker` and `setsid`. Without
`setsid`, a Ctrl-C in the terminal of the worker ends `docker exec` before the worker stops the session.

## Failures

| Failure | Result |
|---|---|
| Docker does not answer during an action | The issue goes to the block state with the message of Docker. The next issue does the same. My call: the owner must see that Docker does not run. |
| The container ends during a session, for example because of the memory limit | The session fails, as when `claude` fails today. The note names the memory limit when Docker reports it. |
| A transfer fails | The issue goes to the block state. The marker of the transfer stays, so Continue tries the transfer again. |
| The container is gone, and the marker exists | The worker writes a note that the last work in the container is lost. It continues from the worktree of the host. |

## Tests

- The existing tests run with `SameUserEnvironment` and must pass without a change of their meaning.
- The tests of the docker commands use a fake `docker` program, as the tests of the sessions use a fake `claude`.
- The integration tests use a real Docker. Their small image comes from a Dockerfile in the test resources, with a
  fake `claude`. They must not use the network after the build of the image.
- When Docker is not available, the integration tests are skipped. When the variable
  `FACTORY_DOCKER_TESTS=required` is set, a missing Docker is a failure. The CI job on Linux sets this variable.

The integration tests must prove these points:

1. A hook and a git setting of the agent do not run on the host after a transfer.
2. A result file that is a symbolic link counts as missing.
3. A snapshot with `.factory-work` does not put this folder in the worktree of the host or in a commit.
4. An open merge, a deleted file, a file mode, and a symbolic link are correct after both transfers.
5. A stop ends a process that left its process group.
6. The container has no GitHub token and no variable of the worker.
7. A container cannot connect to the container of another issue, to a service on the host, or to a host that is not
   allowed.
8. The work of the agent arrives on the host when the worker stops during a session and starts again.

## Documents

- `docs/glossary.md`: add these terms first: container of the issue, isolation mode, issue environment, proxy,
  result file, snapshot, and transfer.
- `docs/container-isolation.md`: a new page with the setup, the example Dockerfile, the login, the allowed hosts, and
  "The limits that stay".
- `README.md`: a section about the isolation modes, with a link to the new page.
- `docs/configuration.md`, `factory.example.yaml`, `docs/live-mode.md`, `docs/faq.md`, `docs/providers.md`, and
  `docs/comparison.md`: the statements that the agent always runs as your user are no longer correct.

## The test that a person does before issue 4

A person must do this test, because the factory has no Claude login to give to a container:

1. Log in to `claude` in a container with the volume `/claude` and the network filter.
2. Run one `claude -p` session. Check that it reports the usage windows. Write down each host that the proxy needs.
3. Open one session with `--remote-control`. Check that the link works.
4. Run two sessions in two containers with the same volume. Check that the login stays valid.
5. Run one Maven build through the proxy with an empty Maven repository.

**The result:** the five steps passed on 2026-12-21, on Linux, with `claude` 2.1.353 and a Claude subscription.

1. The login worked through the proxy. `claude auth status` gives the end of the login: about 29 days later. A person
   must then log in again.
2. The session gave its answer and a `rate_limit_event`. The event had only the window `seven_day`. The parser of the
   worker accepts this.
3. The link worked. A message from the browser arrived in the session, and the answer arrived in the browser.
4. Two sessions at the same time passed three times, and both containers stayed logged in. On 2026-12-29, the same
   test ran again after the end of the access token. Both containers renewed the login, and the six sessions passed.
5. The build passed with an empty Maven repository: 1844 tests, 0 failures, 38 skipped. 36 of the skipped tests need
   Docker. The build needed only the host `repo.maven.apache.org`.

**The necessary hosts of `claude`:** `api.anthropic.com` and `platform.claude.com`.

`claude` also requested these hosts. The proxy refused them, and steps 1 to 4 passed without them. Do not add them to
the list:

- `downloads.claude.ai`
- `github.com`
- `http-intake.logs.us5.datadoghq.com`
- `mcp-proxy.anthropic.com`
- `raw.githubusercontent.com`

**A gap of the proxy:** the option `ConnectPort 443` of `tinyproxy` limits only the method `CONNECT`. In the test, a
plain HTTP request to port 80 or 8080 of an allowed host passed. This does not agree with "The network filter". Issue 5
must close this gap.

Issues 1 to 3 do not need the result, so the factory can start them before this test. Do not start
issue 4 before steps 1, 2, and 4 pass. Do not start issue 5 before the list of the hosts is here. Do not start issue 6
before step 3 passes. When a step fails, change this design first.

## The issues for the factory

Give the issues to the factory one at a time, in this order. Add the label `factory` to an issue only after the merge
of the earlier one, because each issue uses the code of the earlier ones.

Until issue 7, `isolation.mode: container` stays an unknown value, and the worker refuses it at start. Thus no
release has a container mode that is not complete. Each issue must keep the behavior of `same-user`.

| # | Title | Sections to read | Ready when |
|---|---|---|---|
| 1 | Put the sessions, the builds, and the result files behind `IssueEnvironment` | The boundary in the code; The result files | Only `SameUserEnvironment` exists. No behavior changes. The glossary has the new terms. |
| 2 | Create, restart, and remove the container of an issue | The container of an issue; Tests | The container has all properties of the table except the proxy. The CI job runs the integration tests. |
| 3 | Transfer the files between the worktree and the container | The transfer of the files; The result files | The integration tests 1 to 4 pass. |
| 4 | Run the sessions and the builds in the container | The sessions and the builds; Failures | The integration tests 5, 6, and 8 pass, with the fake `claude`. |
| 5 | Filter the network of the containers | The network filter | The integration test 7 passes. |
| 6 | Open the live conversation in the container | The live mode | Open, attach, continue, and close work with the fake `claude`. |
| 7 | Add the isolation mode `container` to the configuration | The configuration; Documents; The limits that stay | The worker accepts the mode, makes all checks at start, and the documents are complete. |
| 8 | Support the isolation mode `container` on macOS | macOS; The checks at start | The worker accepts the mode on macOS. The test of a person on a Mac passed. The documents name Docker Desktop and the Docker tests that only a person runs. |

Each issue text has this form:

```
Read docs/superpowers/specs/2026-12-16-container-isolation-design.md first. This issue is number <n> of its section
"The issues for the factory". Do only this issue.

Read these sections with special care: <sections>.

The change is ready when: <ready when>.

The behavior of the mode `same-user` must not change. Follow the section "Anti-goals".
```

Before issue 1:

1. This document must be on the default branch, because the agent reads it in its worktree.
2. The machine of the factory must have Docker. Start the worker with the variable `FACTORY_DOCKER_TESTS=required`.
   The worker gives its variables to the build. Thus a build without the Docker tests fails, and the factory cannot
   merge it.

Do not start issue 8 before the test of the section "macOS" passes.

After issue 7, a person runs one real issue in the mode `container`, from the label `factory` to the merge, before a
release.

On 2026-12-29, a person ran this test on Linux with the commit 2a666e5 of the shared branch. The repository was a
small Maven project. The image came from the Maven example of `docs/container-isolation.md`. The test passed:

- Two issues ran at the same time, each in its own container. Both arrived at the merge.
- The Maven build downloaded its wrapper and its dependencies through the proxy.
- The second merge had a conflict. The agent resolved it in its container, and the issue arrived at the merge again.
- The worker removed the container of each issue after Done.
- The proxy refused only `http-intake.logs.us5.datadoghq.com` and `mcp-proxy.anthropic.com`. `claude` does not
  need these hosts.

The test found two defects in the messages at start. Issue #189 corrects them.

## What is left to the builder

- The exact methods and the division of `IssueEnvironment`.
- The names of the classes in the container package.
- The format of the marker file and of the file with the mode of a worktree.
- The text of the notes and the messages, in Simplified Technical English.
