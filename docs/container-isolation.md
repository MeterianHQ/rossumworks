# Container isolation

In the isolation mode `container`, the sessions, the builds, and the live conversations of each issue run in a
Docker container: the **container of the issue**. The worker stays on your machine. It keeps the worktree of the
issue, and it does all the commits, the merges, and the pushes there. Before each action, it copies the files of the
issue into the container. After the action, it copies them back. The copy is a **transfer**.

The container gets no credential of the worker: no GitHub token, no SSH agent, no `~/.ssh`, and no `~/.claude`. Its
network has no route to the internet, to the local network, to your machine, or to another issue. A **proxy** lets
it connect only to port 443 of the **allowed hosts**.

The default mode `same-user` does not change. In that mode, the agent runs as your user on your machine.

- [What the mode needs](#what-the-mode-needs)
- [The image](#the-image)
- [The configuration](#the-configuration)
- [The login of claude](#the-login-of-claude)
- [The API key](#the-api-key)
- [The checks at start](#the-checks-at-start)
- [What is different from the mode same-user](#what-is-different-from-the-mode-same-user)
- [The limits of a container](#the-limits-of-a-container)
- [The limits that stay](#the-limits-that-stay)
- [The proxy and its updates](#the-proxy-and-its-updates)
- [Remove the Docker objects of the factory](#remove-the-docker-objects-of-the-factory)

## What the mode needs

- Linux. The worker refuses the mode on another system.
- Docker 28 or later, on this machine. The user of the worker must be able to run `docker`.
- Not Docker Desktop, and not the rootless mode of Docker. The check of the network needs the bridge of the network
  on this machine.
- With `isolation.read-only-mounts`: Docker 25 or later, and Linux 5.12 or later.
- On the machine: `git`, `docker`, `setsid`, and `kill`. The worker does not need `claude`, `tmux`, or `jq` on the
  machine in this mode. The image has them.
- An image with the tools of your build. See [The image](#the-image).

## The image

You build the **image** with the tools of your build. The worker never downloads it: it must be on the machine.

The image must have:

- These programs on the `PATH`: `bash`, `sh`, `git`, `claude`, `tmux`, `jq`, `setsid`, `kill`, `sleep`, `id`,
  `env`, `mktemp`, `find`, `grep`, `head`, `tail`, `dirname`, `cp`, `cat`, `rm`, `mv`, `chmod`, and `mkdir`. The
  transfers use many of them.
- `claude` at the place of `claude.command` in `worker.yaml`. In this mode, `claude.command` is the command of
  `claude` in the image, not on your machine. The sessions, the check of the image, the usage session, and the
  login command use it. The default `claude` finds the program on the `PATH` of the image.
- The programs `/bin/mkdir` and `/bin/chmod`, at these paths. Root runs them before the code of the agent.
- A user that is not root. Set it with `USER` in the Dockerfile.
- The folder `/claude`, with the user of the image as its owner. The **volume of claude** goes there.
- No folder `/workspace`, or a folder `/workspace` with root or the user of the image as its owner. The container
  has no capability, so root cannot change a folder of a third user. The worker then cannot create the clone.
- The build tools of your project.
- No credential. Each agent can read all the files of the image.

### An example for Maven

This example uses the Java 21 image of Eclipse Temurin, and installs `claude` with npm.

`Dockerfile`:

```dockerfile
FROM eclipse-temurin:21-jdk
RUN apt-get update \
    && apt-get install --yes --no-install-recommends git jq tmux maven nodejs npm procps util-linux \
    && rm -rf /var/lib/apt/lists/*
RUN npm install --global @anthropic-ai/claude-code
RUN useradd --create-home factory && mkdir /claude && chown factory:factory /claude
COPY --chown=factory:factory settings.xml /home/factory/.m2/settings.xml
USER factory
```

A Java program does not read `HTTPS_PROXY`. Thus Maven needs the proxy in `settings.xml`:

```xml
<settings>
  <proxies>
    <proxy>
      <id>factory</id>
      <active>true</active>
      <protocol>https</protocol>
      <host>factory-proxy</host>
      <port>8888</port>
      <nonProxyHosts>localhost|127.0.0.1</nonProxyHosts>
    </proxy>
  </proxies>
</settings>
```

Build the image, and give it a version in its tag:

```bash
docker image build --tag my-project-factory:1 .
```

When you change the image, give it a new tag, and change `isolation.image`. The worker also replaces a container
when the ID of the image changes. A replaced container loses the files that git ignores, for example `target/`.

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

| Key | Value |
|---|---|
| `isolation.image` | Necessary. The name or the ID of the image. |
| `isolation.memory` | The memory limit of each container: a number and `k`, `m`, or `g`. The default is `6g`. |
| `isolation.allowed-hosts` | The hosts of the build. The worker always adds the hosts of `claude`: `api.anthropic.com` and `platform.claude.com`. |
| `isolation.read-only-mounts` | The folders of this machine that each container can read and not change. |

With `same-user`, each key other than `isolation.mode` is an error. An unknown key is an error.

The rules of `isolation.allowed-hosts`:

- A host is a full name with two parts or more, for example `repo.maven.apache.org`. The proxy compares the full
  name.
- The worker refuses an IP address, and a name that ends with `.localhost`, `.local`, or `.internal`. These are
  names of this machine or of the local network.
- A container can connect only to port 443 of an allowed host.

The rules of `isolation.read-only-mounts`:

- `host` is an absolute path of a folder. The worker checks the real path, after the symbolic links.
- The worker refuses these paths:
  - `/`
  - your home folder or a folder above it
  - `~/.ssh`, `~/.gnupg`, `~/.config/gh`, `~/.docker`, and `~/.claude`
  - the work folder, the gatekeeper folder, and the live folder
  - the sockets of Docker and of the SSH agent

  It also refuses a folder that contains one of these paths.
- `container` is an absolute path in the container. It must not be `/`, `/claude`, `/workspace`, or `/tmp`, and it
  must not contain one of them. The worker uses its clean form, for example `/opt/tools` for `/opt/tools/`.
- A feature factory has its own work folder, gatekeeper folder, and live folder. The worker checks the mounts again
  with these folders.
- Docker makes the folder read-only, with each mount below it. At start, the worker reads the mount table of a
  container, and it refuses a mount with a writable folder below it.

The printed configuration at start shows each key. The settings page shows the mode in the line Isolation.

## The login of claude

All the containers of one repository mount the same Docker volume at `/claude`: the **volume of claude**. Its name
is `rossumworks-<owner>-<name>-claude-<hash>`, in lower case. The hash comes from the full name of the repository.
`CLAUDE_CONFIG_DIR=/claude` tells `claude` to keep its login, its settings, and its sessions there.

With the subscription, you log in one time:

1. Start the worker. The worker runs `claude auth status` in a container with the volume. When `claude` has no
   login, the worker stops with a message. The message gives the answer of `claude auth status`, and the
   `docker run -it` command with the image, the volume, and the network of the proxy.
2. Run this command. `claude` starts in a container.
3. Log in to `claude` with the procedure that it shows. Then close `claude`.
4. Make sure that `claude` is closed. While it is open, its container stays in the start network, and the worker
   stops at the next start. The message then gives the name of the container. The worker does not stop or remove it.
5. Start the worker again.

After the check of the login, the worker runs a **usage session** in a container of the image. It reads the usage
windows. The usage session is in the **start network**, so it uses the proxy as the containers of the issues do.
When the usage session fails, for example at the usage limit, the worker starts with a warning, as in the mode
`same-user`. Only a missing login stops the start.

The login ends after about 29 days. Then the worker stops at the next start, and you log in again.

The containers do not read `~/.claude` of your user. Your skills, your MCP servers, and your settings do not apply.
The folder `.claude` of the repository applies. To set a model for this machine, write `/claude/settings.json` in
the volume. To open a shell in a container with the volume, use the `docker run` command of the login with
`--entrypoint sh` in place of `--entrypoint claude`.

## The API key

With `claude.provider: anthropic-api-key`, the worker writes the two files of the key into the volume at start:
`/claude/credentials/api-key-helper.sh` and `/claude/credentials/api-key-settings.json`. It writes no key file in
the work folder in this mode. With the subscription, it deletes `/claude/credentials` at start. See
[Providers](providers.md).

The agent of each container can read these files. See [The limits that stay](#the-limits-that-stay).

## The checks at start

With `container`, the worker stops at start when one of these checks fails. It never uses `same-user` in place of
`container`. Each message tells you what to do.

1. The system is Linux.
2. `docker version` gives an answer from the server.
3. The image is on the machine.
4. The image has all the programs, and its user is not root. It has `/claude` with the correct owner, and it has
   no `/workspace` of a third user.
5. Each read-only mount has no writable folder below it.
6. The proxy starts in the start network. The bridge of the start network has no IPv4 address on this machine. An
   old Docker accepts the gateway mode `isolated` and does not apply it: then the check fails, and the message
   tells you to update Docker. The worker also finds a bridge without an address, for example on a machine with
   IPv6 off, in `/sys/class/net`.
7. With the subscription, `claude auth status` tells that `claude` has a login.
8. Each worktree of the work folder has the same isolation mode as the configuration.

The worker then removes each container of the work folder that has no worktree.

## What is different from the mode same-user

- **The variables of the build:** the worker ignores `build.environment` of `worker.yaml`, and writes one line about
  this at start. The image sets the variables of its tools. The variables of `.factory` apply.
- **The git attributes:** the agent can write a file `.gitattributes`. In this mode, the worker writes a rule in
  `info/attributes` of its clone: `* -text -eol -working-tree-encoding -filter -ident`. Thus git writes the bytes of
  git in the worktrees of the worker. Git does no conversion of the line ends, no change of the encoding, and no
  filter.
  A transfer then cannot make files that are larger than its size limit. A filter of Git LFS also does not run: the
  worktree has the pointer files.

  In the mode `same-user`, the worker removes this rule at start. The other lines of the file stay.
- **The worktrees:** each worktree keeps the isolation mode of its creation. When you change `isolation.mode`, the
  worker does not start while a worktree has the other mode. The message names the issues. Finish these issues with
  the old mode, or remove their worktrees with `git worktree remove`.
- **The live mode:** `tmux` runs in the container. The terminal window runs `docker exec` to attach. The live
  files, the launch script, and the continue marker are in `/workspace/live` of the container. To attach yourself,
  for example over SSH, run
  `docker exec -it rossumworks-<owner>-<name>-issue-<n> tmux -L rossumworks attach -d -t factory-issue-<n>`. The
  name of the container is in lower case. See [Live mode](live-mode.md#see-a-session-in-tmux).
- **The symbolic links:** a symbolic link of the agent is a small text file in the worktree of the worker. It stays
  a link in git.

## The limits of a container

| Limit | Value |
|---|---|
| Memory | `isolation.memory`. The container gets no swap. |
| Processes | 2048 |
| Log of Docker | 10 MB, with the log driver `local` |
| Rights | No capability, and no new privilege |
| Disk | No limit. The files of the container are on the disk of Docker. A build can fill this disk. |
| Size of a transfer | 500 MB for the bundle from the container. After git expands the files, the files can be 500 MB larger than the files of the snapshot, and not more. |

The proxy has its own limits: 256 MB of memory, 1024 processes, and 500 connections at the same time.

## The limits that stay

The mode `container` makes the factory safer. It does not make it safe against all attacks.

- The container uses the kernel of the machine. A virtual machine gives a stronger isolation.
- The agent can read the Claude credentials in its container: the login, or the API key files.
- The agent can send the source code to each allowed host, and to the hosts of `claude`.
- The containers of one repository share the volume of claude. Thus an agent can change the sessions and the
  settings of another issue.
- The agent and the reviews of one issue use the same container. A hostile agent can change the home folder that
  the reviews use, and it can make a build pass. `merge.required-checks` gives an independent build on GitHub.
- All the issues of one factory share one proxy and its 500 connections. One issue can use all the connections, and
  then the sessions of the other issues cannot connect.
- The disk of Docker has no limit for a container. One issue can fill the disk.

## The proxy and its updates

The worker builds the image of the proxy from a Dockerfile in the jar, with `alpine:3.22` and `tinyproxy`. The name
of the image is `rossumworks-proxy:<version>-<hash>`. The hash comes from the files of the image. The worker builds
the image only when it is not on the machine.

The container of the proxy is `rossumworks-<owner>-<name>-proxy-<hash>`. The hash comes from the path of the work
folder, so two factories of one repository have two proxies. The worker starts the proxy again at each start.

The image of the proxy gets no update by itself. A new version of the worker with other files of the proxy gives a
new image. To get the security updates of Alpine and `tinyproxy` before that, stop all the workers of this machine,
because these commands remove all the proxies. Then run:

```bash
docker image pull alpine:3.22
docker container rm --force $(docker container ls --all --quiet --filter 'name=rossumworks-.*-proxy-[0-9a-f]{12}$')
docker image rm $(docker image ls --quiet rossumworks-proxy)
```

The filter ends with the hash of 12 characters. Thus it does not find the container of an issue of a repository
with `-proxy-` in its name. The next start builds the image again with the new base image. The worker builds
without the cache of Docker, so the build also installs the newest package of `tinyproxy`.

## Remove the Docker objects of the factory

The worker removes the container and the network of an issue when the issue ends. The objects below stay. Stop
the worker before you remove them.

The old images of the proxy, from earlier versions of the worker:

```bash
docker image ls rossumworks-proxy
docker image rm rossumworks-proxy:<old tag>
```

The proxy and the start network of a work folder that you do not use now:

```bash
docker container ls --all --filter name=rossumworks-<owner>-<name>-proxy
docker container rm --force rossumworks-<owner>-<name>-proxy-<hash>
docker network ls --filter name=rossumworks-<owner>-<name>-start
docker network rm rossumworks-<owner>-<name>-start-<hash>
```

The volume of claude, with the login and the sessions of all the factories of the repository:

```bash
docker volume ls --filter name=rossumworks-<owner>-<name>-claude
docker volume rm rossumworks-<owner>-<name>-claude-<hash>
```
