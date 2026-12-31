# A factory for one feature

A **feature factory** works on one feature only. It takes the direct sub-issues of one **feature issue**, and it
merges them into one long-lived **feature branch**. A **normal factory** takes the usual issues, and merges them into
the normal target branch, for example `main`. See the [glossary](glossary.md).

**You can run several factories with the same GitHub account at the same time.** They can work on the same repository,
on the same machine. For example, you run one normal factory and two feature factories. Start each one in its own
terminal, in your clone:

```bash
.factory/run.sh
.factory/run.sh --feature 170 --feature-branch feature/container-isolation
.factory/run.sh --feature 200 --feature-branch feature/reports
```

The three workers read the same `worker.yaml`, and they use the same token. The parent of an issue decides which
factory takes it. Run only one normal factory, and only one factory for each feature issue.

## When to use a feature factory

Use a feature factory for a large feature with many issues, when these issues must not reach `main` one by one.
The feature reaches `main` in one pull request, when it is complete.

A feature factory does not do these things:

- It does not merge the normal target branch into the feature branch.
- It does not open the last pull request from the feature branch to the normal target branch.
- It does not close the feature issue.
- It does not move the work of a started issue to another target branch.

## Start

Do the steps in this order.

1. Upgrade all the factories of the repository, also the factories of other persons. See "Upgrade first" below.
2. Create the feature issue.
3. Create the sub-issues of the feature issue. On GitHub, use "Add sub-issue" on the feature issue. Do not add the
   label `factory` now.
4. Start the worker of the feature factory.
5. Assign the sub-issues to the GitHub account of the token, and add the label `factory` to them.

The order of the steps 4 and 5 is important. A normal factory can take a sub-issue before the feature issue has the
label `factory:feature`.

### Upgrade first

An older version does not know the label `factory:feature`, so it takes the sub-issues. It also cannot read the status
comments of a feature factory. The work of a feature factory does not change the status comments of a normal factory. Thus upgrade all the
factories of the repository first. Do not go back to an older version while sub-issues of a feature are in work.

### The command

```
rossumworks run --feature <issue> --feature-branch <branch>
```

Here, `rossumworks` is your program: the native program, or `java -jar <path of the jar>`. The script
`.factory/run.sh` gives its arguments to `run`.

| Option | Value |
|---|---|
| `--feature` | The number of the feature issue, a whole number of 1 or more. |
| `--feature-branch` | The name of the feature branch. |

The two options go together. They work with `--config`, `--defaults`, and `--definition`.

Give the same feature branch at each start. With another `--feature-branch`, the feature factory blocks the started
issues of the feature. See [A started issue with a new target branch](#a-started-issue-with-a-new-target-branch).

### The checks at start

The worker stops with a message in each of these cases:

- The feature issue does not exist, it is closed, or it is a pull request.
- Another worker already uses the work folder of this feature factory.
- No version of the definition loads. The worker then does not know the normal target branch. The message or the
  log gives the reason.
- The feature branch is the default branch or the normal target branch.
- The name of the feature branch is `factory`, or it starts with `factory/`. These names are for the branches of the
  issues.
- The feature branch does not exist, and the normal target branch does not exist on GitHub.
- GitHub refuses the name of the feature branch.

The worker checks the feature issue first, before it creates the work folder. Thus a wrong number leaves no folder.

### The actions at start

After the checks, the worker does these steps:

1. When the feature branch does not exist, it creates the branch from the newest commit of the normal target branch.
   It never moves a feature branch that exists.
2. It creates the label `factory:feature` in the repository, when the label does not exist.
3. It adds the label to the feature issue.

## Which factory takes which issue

| The issue | Normal factory | Feature factory of #170 |
|---|---|---|
| Has the label `factory:feature` | Ignores it | Ignores it |
| Is a direct sub-issue of #170 | Ignores it | Takes it |
| Is a direct sub-issue of another open feature issue | Ignores it | Ignores it |
| Each other issue, also a sub-issue of a sub-issue | Takes it | Ignores it |

A feature is **open** while its issue is open and has the label `factory:feature`.

- "Ignores" works as the [label `human`](issues-and-labels.md#the-label-human): no assignment, no comment, and no
  card. A running action ends, and then no next action starts.
- A normal factory writes one log line for each issue with the label `factory` that it ignores because of its parent.
- "Takes" keeps all the usual rules: the label `factory`, the assignee, the label `human`, the slots, and the pause.
  See [More than one factory](multiple-factories.md).

Each factory reads the open feature issues at each poll. When this read fails, the worker takes no issue in that poll.

## The merge of a sub-issue

The feature factory replaces `merge.target-branch` of the definition with the feature branch. The rest of the
[definition](factory-definition.md) does not change. The worker reads `.factory` from the same source as usual. Thus
a change of `.factory` on the feature branch has no effect before it reaches the default branch.

GitHub closes an issue only when the change reaches the default branch. So the feature factory closes the sub-issue
after the merge. The progress of the feature issue on GitHub is then correct. When the feature ends after the merge but
before the close, a normal factory closes the sub-issue.

The factory closes a sub-issue one time only. The status comment then has a note about the close. When you open the
issue again and it has the label `factory`, the factory does not close it again. It writes a note, and it removes the
label. The change is merged already, so create a new issue for more work.

There is one exception. The close can succeed while the write of the note fails. When you then open the issue again
and it has the label `factory`, the factory closes it one more time. This second close writes the note, so the
factory does not close the issue after that.

Before each merge, each factory reads the base of the pull request. When the base is not the target branch, the
worker blocks the issue, and the reason names the two branches. To continue, change the base of the pull request on
GitHub, and then push Continue or add the label `factory:continue`.

## Folders, board, and limits

A feature factory reads the same `worker.yaml` as the normal factory. It changes these values:

| Value | In a feature factory |
|---|---|
| Work folder | `<work-directory>-feature-<n>`, for example `~/.rossumworks/octocat-hello-world-feature-170` |
| Gatekeeper folder | `<work folder>/gatekeeper.git` |
| Live folder | `<work folder>/live` |
| Port of the board | A free port of the operating system. The normal factory uses the port of `worker.yaml`. |

`<n>` is the number of the feature issue. At the first start, the worker clones the repository into its work folder.
The feature factory ignores the keys `gatekeeper-directory` and `live-directory` of `worker.yaml`. It locks its work
folder until its worker ends, so a second start of the same feature factory stops with a message.

- The port changes at each start. The worker writes the address of the board at start.
- Without the key `web`, the feature factory has no board.
- The header of the board shows the feature issue and the feature branch. The title of the browser tab shows the number
  of the feature issue. The panel Worker of the settings page also shows the feature issue and the feature branch. See
  [Web page](web-page.md#the-header).
- Each board has its own settings page, with its own Stop button and its own pause of new issues.
- Each feature factory has its own session cookie. So you can be logged in to the board of the normal factory and to the
  boards of the feature factories at the same time. For the exception, see [Known limits](web-page.md#known-limits).

The limits apply to each worker:

- Each worker has its own slots. Two workers with `parallel-issues: 2` can run four issues.
- With an API key, each worker has its own daily budget. Thus the maximum cost of one day is the sum of the budgets.
- With the subscription, all the workers use the same usage windows.
- All the workers of one token share the request limit of GitHub.

## Required checks

The check runs of [`merge.required-checks`](factory-definition.md#123-merge) must also run for the pull requests to
the feature branch. A workflow of GitHub that runs only for `main` gives no check run. The merge then waits, and after
6 hours the worker blocks the issue.

For GitHub Actions, add the feature branches to the workflow, for example:

```yaml
on:
  pull_request:
    branches: [main, "feature/**"]
```

## Update the feature branch

A person merges the normal target branch into the feature branch. The factory does not do it. For example:

```bash
git fetch origin
git switch feature/container-isolation
git pull
git merge origin/main
git push
```

Do this often, so that the conflicts stay small.

## Move a started issue

An issue is started when it has a status comment. To move it into a feature, out of a feature, or to another feature,
do these steps:

1. Add the label `factory:block`.
2. Wait until the card has the badge "Blocked".
3. Delete the branch `factory/issue-<n>` on GitHub, when it exists. Here, `<n>` is the number of the issue.
4. Change the parent of the issue on GitHub.
5. Add the label `factory:start-again`. It discards the earlier work.

Block the issue first. The block also closes an open live conversation. Two factories on one machine use the same
tmux session name for the same issue number.

You must delete the branch, because each factory has its own [gatekeeper](glossary.md). The gatekeeper of the new
factory does not know the commits on GitHub, so it refuses to replace them. The deletion also closes the old pull
request. The new factory opens a new pull request to its target branch.

To prevent all of this, give an issue its parent before you add the label `factory`. The issue then has no record for
another target branch, and no factory blocks it.

### A started issue with a new target branch

When an issue starts for one target branch and then moves, the new factory blocks it. The note says:

> This issue started for another target branch. To start it again for `<branch>`, delete the branch
> `factory/issue-<n>` on GitHub, and then add the label `factory:start-again`.

The button Continue gives the same block. The labels `factory:enter` and `factory:continue` have no effect: the worker
removes them.
When no version of `.factory` loads, the worker cannot write this note. If the newest note of the issue is not this
note, these two labels stay until a version loads.
While the branch `factory/issue-<n>` exists on GitHub, the worker also refuses Start again. It removes the label
`factory:start-again`, and the issue stays blocked with this note. Delete the branch, and then add the label again.

An issue in a state with the action `finish`, or with a merged pull request,
gets no block.

A running action of the first factory does not stop. Its result can replace the block of the new factory. The new
factory then blocks the issue again. A running merge can also end, and the change is then in the first target branch.

## End

1. Wait until no card of the feature factory is in work.
2. Open the last pull request from the feature branch to the normal target branch.
3. Merge it.
4. Close the feature issue.
5. Stop the worker of the feature factory.
6. If you want, delete the work folder of the feature factory. With an API key, it also holds a file with the key.

A closed feature issue is not open. The same applies to a feature issue without the label `factory:feature`. Then:

- The feature factory starts no action. The top of the board gives the reason, and the log has one line.
- A normal factory can take the open sub-issues that have the label `factory`.
- A normal factory blocks a sub-issue that the feature factory started and did not merge. See
  [A started issue with a new target branch](#a-started-issue-with-a-new-target-branch). Delete its branch, and then
  add the label `factory:start-again`.

The worker adds the label `factory:feature` only at start. Thus you can remove it, but a new start of the feature
factory adds it again.
