# Glossary

This page gives the meaning of the terms that the documents of the factory use. Each term has one meaning, and
the documents use the same term for the same thing every time. The usual terms of git, GitHub, and software,
for example issue, pull request, worktree, or poll, are not here.

When a new document needs a new term, add the term to this page first.

| Term | Meaning |
|---|---|
| action | What the worker does in a state, for example `coding`, `build`, or `reviews`. An action ends with an event. See [Factory definition](factory-definition.md). |
| agent | The `claude` session that writes the change of an issue. The worker uses the same agent again for each fix of the issue. |
| allowed host | In the isolation mode `container`, a host that a container of the issue can connect to through the proxy, only on port 443. The hosts that `claude` needs are always allowed hosts. |
| avatar | The picture of a GitHub account. The settings page shows the avatar of the GitHub account of the factory. See [Web page](web-page.md#the-github-account-of-the-factory). |
| badge | The colored text at the top of a stopped card: "Waits for you", "Live", or "Blocked". See [Web page](web-page.md#the-stopped-cards). |
| block state | The state where a blocked issue goes. In the default workflow, it is `blocked`. The error messages call it the block target. |
| board | The web page of the worker. It shows each issue as a card. See [Web page](web-page.md). |
| board view | How the board shows the issues: in columns with Stages (the default) or Classic, or as robots with Factory floor. Each browser keeps its own view. See [Web page](web-page.md#the-board-views). |
| build command | The command that compiles and tests each change, in `build.command` of the definition. The exit code 0 means that the build passed. See [Factory definition](factory-definition.md). |
| canary jar | The jar of the newest `main` that passes "Build and test". It is in the GitHub pre-release `canary`. It is not a release. See [Contributing](../CONTRIBUTING.md#the-canary-jar). |
| card | One issue on the board. |
| check run | A result of GitHub on a commit, for example a job of GitHub Actions. The merge gate reads the check runs that `merge.required-checks` names. It is not the line "Last GitHub check" of the settings page, which gives the time of the last poll. See [Factory definition](factory-definition.md). |
| coding agent | An AI program that writes code, for example Claude Code or Codex. Only [How this factory compares to others](comparison.md) uses it. |
| collection | The step where the worker takes a new issue: it assigns the issue to its account, writes the status comment, and shows the card in Queued. You can pause it on the settings page. See [Web page](web-page.md#pause-the-collection-of-new-issues). |
| condition | Why the work of an issue does not continue: `waiting`, `live`, or `blocked`. A state has a stage or a condition. See [Factory definition](factory-definition.md#9-the-stages-the-conditions-and-the-labels). |
| console | The page of the board that shows the newest log events. Open it with the icon Console of the side bar. See [Web page](web-page.md#the-console-page). |
| container of the issue | In the isolation mode `container`, the Docker container where the sessions, the builds, and the live conversations of one issue run. See [Container isolation](container-isolation.md). |
| daily budget | With an API key, the maximum cost of one day, in `limits.daily-budget-usd`. See [Providers](providers.md). |
| decisions comment | The comment that the worker writes on the issue at the end of a live conversation. It contains the decisions of the owner, and it is an owner comment. See [Factory definition](factory-definition.md#71-the-owner-comments). |
| default mode | The mode of `run --defaults`. The worker uses the default values and reads no `worker.yaml`. Without `.factory` on the default branch, it uses the built-in definition. See [Configuration](configuration.md#the-default-mode). |
| definition | The folder `.factory` of your repository, or the definition folder. It holds the workflow, the prompts, the build command, the target branch, and the allowed tools. See [Factory definition](factory-definition.md). |
| definition copy | A copy of one version of the definition folder, in `<work folder>/definitions/<hash>/`. The worker writes it, and an issue reads its definition from it. |
| definition folder | A folder outside the repository that holds the definition. You give it with the option `--definition` of `run` and `create`. |
| Enter | Your request to open a live conversation: the label `factory:enter`, or the button Terminal or Browser. |
| earlier findings | The findings of the last rejected review round. The next review round checks that the change fixes each of them. |
| enter state | The state where an issue goes when you open the live mode. In the default workflow, it is `live`. The error messages call it the enter target. |
| event | The result of an action, for example `passed` or `failed`. The workflow uses the event to select the next state. |
| factory | All the parts together: the worker, the board, the gatekeeper, the definition, and the `claude` sessions. |
| factory floor | The board view that shows a conveyor belt through rooms. See [Web page](web-page.md#the-factory-floor). |
| factory skill | The skill `/factory:how-the-factory-works` that tells the agent the rules of the factory in a live conversation. See [Live mode](live-mode.md#the-factory-skill). |
| feature branch | The long-lived branch that receives the changes of one feature. See [A factory for one feature](feature-factory.md). |
| feature factory | A factory that works only on the sub-issues of one feature issue. See [A factory for one feature](feature-factory.md). |
| feature issue | The GitHub issue that is the parent of the sub-issues of one feature. It has the label `factory:feature`. |
| gate | A check that each change must pass before the merge: the build command, the reviews, the risk check, and the merge gate. See [FAQ](faq.md). |
| gatekeeper | A local git repository. Each push of the worker goes through it, and it forwards the push to GitHub only when the push is safe. See [More than one factory](multiple-factories.md). |
| hidden entry | A file or a folder whose name starts with a dot, for example `.git`. The worker skips the hidden entries of the definition folder. |
| image | In the isolation mode `container`, the Docker image of the containers of the issues, in `isolation.image`. You build it with the tools of your build. See [Container isolation](container-isolation.md#the-image). |
| isolation mode | The rule that tells where the sessions, the builds, and the live conversations run: `isolation.mode` in `worker.yaml`. With `same-user`, they run as the user of the worker. With `container`, they run in the container of the issue. See [Container isolation](container-isolation.md). |
| issue environment | The place where the sessions, the builds, and the live conversations of an issue run. The isolation mode selects it. In the code, it is the interface `IssueEnvironment`. |
| live conversation | A conversation between you and the agent of an issue, through Remote Control. |
| live files | The files of the live mode in the live folder of the machine. In the isolation mode `container`, they are in the container of the issue. See [Live mode](live-mode.md). |
| live mode | The mode where you talk to the agent in a live conversation. Only the subscription has it. See [Live mode](live-mode.md). |
| local version | The version of a definition folder: `local:` and the SHA-256 hash of its content. See [Factory definition](factory-definition.md), section 17. |
| log event | One line of the file `events.jsonl`. See [Events](events.md). |
| merge gate | The action `merge-gate`. It merges the change, or waits for your approval. See [Factory definition](factory-definition.md). |
| native program | The program of the factory for one platform, for example `rossumworks-$VERSION-linux-x64`. GraalVM compiles it from the jar, so it needs no JDK. See [Getting started](getting-started.md). |
| new issue | An issue with the label `factory` on which this factory has no record. |
| normal factory | A factory without the option `--feature`. |
| normal target branch | The branch in `merge.target-branch` of the definition, for example `main`. |
| note | A short text that the worker writes in the status comment. The card shows the newest note. |
| owner comment | A comment on the issue from a user with write access to the repository. A comment that a factory writes is not an owner comment, with the exception of the decisions comment. The agent, the reviews, and the risk check read the owner comments. See [Factory definition](factory-definition.md#71-the-owner-comments). |
| paused entry | An entry into a state whose action started, and that a question of the agent or an Enter stops for a live conversation. The return with `continue` continues it, so the limit of the state does not count it again. See [Factory definition](factory-definition.md), section 8. |
| phase | One run of `claude` in a session. The agent uses one session for all its phases. Each review and each risk check has its own session with one phase. |
| polling | The state of a running factory without an issue in work. The worker polls GitHub and waits for work. See [Web page](web-page.md#the-header). |
| previous | The last state with an action that does not wait for you. See [Factory definition](factory-definition.md). |
| provider | The source of the access to Claude for the `claude` sessions, and of the payment: your Claude subscription, or an Anthropic API key. See [Providers](providers.md). |
| proxy | In the isolation mode `container`, the program that lets a container of the issue connect only to the allowed hosts. |
| quarantine flag | The mark `com.apple.quarantine` that a browser puts on a downloaded file on macOS. macOS blocks a program with this mark and no Apple signature. `xattr -d com.apple.quarantine <program>` removes the mark. See [Getting started](getting-started.md). |
| read-only mount | In the isolation mode `container`, a folder of the machine that each container of an issue can read and not change, in `isolation.read-only-mounts`. |
| record | The data of an issue that the worker keeps in the status comment, for example the state. |
| Remote Control | The function of Claude Code that opens a session on claude.ai. |
| request label | A label that tells the factory what to do: `factory`, `factory:approve`, `factory:block`, `factory:continue`, `factory:enter`, or `factory:start-again`. See [Issues and labels](issues-and-labels.md). |
| result file | A file of the folder `.factory-work` in the worktree, for example `question.md`, `description.md`, or `risk.json`. The agent and the worker use it to give text to each other. |
| retrospective | The answers of the agent about its own work: its hardest decision, the alternatives that it rejected, and what it is least confident about. The action `retrospective` asks for them in the session of the agent, and writes them in the pull request. See [Factory definition](factory-definition.md), section 6.6. |
| review | A `claude` session that checks the change of the agent. Each review is a new session. |
| review note | Information of a review for the owner. It does not block the merge, and it is not a note of the status comment. |
| review result | What one review gives at its end: the verdict, the findings, and the review notes. |
| review round | One run of all the reviews of the workflow. |
| reviews approved tree | The git tree hash of the last review round where all the reviews approved. The next review round reads only the difference after it. It is not the tree that you approve for the merge. See [Factory definition](factory-definition.md), section 7. |
| risk check | A `claude` session that gives the risk of the change (low, medium, or high), and tells if the change is small. |
| robot | One issue on the factory floor. |
| room | The part of the factory floor for one stage, or for Queued. |
| session | A conversation with `claude`. The worker can continue the session of the agent. |
| settings page | The page of the board with the controls of the factory, the details of the worker, the capacity, and the version. See [Web page](web-page.md#the-settings-page). |
| side bar | The vertical bar on the left of the board, with the logo and the icons Board, Console, and Settings. See [Web page](web-page.md#the-side-bar). |
| signed commit | A commit with the signature of a GPG, SSH, or X.509 key. The section `commits` of `worker.yaml` gives the key of the factory. See [Configuration](configuration.md). |
| slot | A place for one card in work. A card in Queued, a card in Done, and a blocked card hold no slot. `limits.parallel-issues` gives the number of slots. See [Configuration](configuration.md). |
| snapshot | A git commit of all the files of a worktree, without the files that git ignores. A transfer uses it. It is not a commit of the branch of the issue. |
| stage | How far the work of an issue is, for example `in-progress`. Several states can have the same stage. The board shows each stage as a column. See [Factory definition](factory-definition.md#9-the-stages-the-conditions-and-the-labels). |
| start network | In the isolation mode `container`, the Docker network of the checks at the start of the worker. The usage session and the login of `claude` also use it. It has the same rules as the network of an issue. |
| start state | The first state of the workflow. In the default workflow, it is `prepare`. |
| state | One step of the workflow. An issue is always in one state. |
| statistics | The time and the cost of each action of each issue. The command `stats` prints them. See [Events](events.md#the-statistics). |
| status comment | The comment that the worker writes on each issue. It holds the state of the issue in the workflow. |
| takeover | The moment when the factory of a new assignee starts its work on an issue. See [More than one factory](multiple-factories.md). |
| target branch | The branch that the pull requests of the factory merge into: `merge.target-branch` in `.factory/factory.yaml`. In a feature factory, it is the feature branch. |
| task | One unit of work that a tool gets, for example an issue, a ticket, a prompt, or a specification. Only [How this factory compares to others](comparison.md) uses it. |
| stopped card | A card of an issue whose state has a condition. The card stays in the column where its work stopped. See [Web page](web-page.md#the-stopped-cards). |
| text-change state | The state where an issue goes when its text changed. In the default workflow, it is `text-changed`. |
| transfer | In the isolation mode `container`, the copy of the files of an issue between the worktree and the container of the issue. |
| transfer marker | A file in the work folder that tells which command changes the files in the container of an issue. The worker deletes it when the files are in the worktree. |
| type of tool | One of four architectures of the tools that give work to AI coding agents: workflow-driven, swarm-driven, backlog-driven, or specification-driven. Only [How this factory compares to others](comparison.md) uses it. |
| usage session | A very short `claude` session at the start of the worker. It reads the usage windows of the subscription. |
| usage window | A period of time, for example one week, with a limit on the use of the subscription. The worker reads the percent that you used. |
| volume of claude | In the isolation mode `container`, the Docker volume with the login and the settings of `claude` for the containers of one repository. Each container has it at `/claude`. |
| work folder | The folder of the worker, in `work-directory` of `worker.yaml`. The default is `~/.rossumworks/<owner>-<name>`. |
| worker | The program that runs on your machine: the jar or the native program. It reads the issues on GitHub and does the work of the factory. |
| workflow | The states of an issue, and the transitions between them. The definition holds it. |
| you | The person who runs the factory. |
