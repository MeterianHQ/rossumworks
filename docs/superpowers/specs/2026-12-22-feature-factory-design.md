# Design: a factory for one feature

## Intent

A large feature needs many issues. These issues must not reach `main` one by one, because the feature is not
complete. The owner wants a factory that works on one feature only. It takes only the sub-issues of the feature
issue, and it merges them into one long-lived branch.

The container isolation is an example. The pull requests of #138 to #142 went to `feature/container-isolation`.

## New terms

Add these terms to `docs/glossary.md` first.

| Term | Meaning |
|---|---|
| feature issue | The GitHub issue that is the parent of the sub-issues of one feature. It has the label `factory:feature`. |
| feature branch | The long-lived branch that receives the changes of one feature. |
| feature factory | A factory that works only on the sub-issues of one feature issue. |
| normal factory | A factory without the option `--feature`. |
| normal target branch | The branch in `merge.target-branch` of the definition, for example `main`. |

## Goals

1. One command starts a feature factory.
2. A feature factory merges only into the feature branch.
3. A normal factory and a feature factory can run at the same time, with the same GitHub account, on the same
   machine.
4. A feature factory never merges a sub-issue into the normal target branch.

## Non-goals

- The factory does not merge the normal target branch into the feature branch. A person does it.
- The factory does not open the last pull request from the feature branch to the normal target branch.
- The factory does not move the work of a started issue to another target branch. The issue starts again.
- One worker does not work on two features.
- `worker.yaml` gets no new key. `create` does not change.
- The factory does not read the "blocked by" relations of GitHub.

## Approaches

| Approach | Advantage | Cost |
|---|---|---|
| **A. One worker for one feature (selected)** | It is a dedicated factory. One command holds the issue and the branch. | One more process for each feature. |
| B. One worker for all the features | One process and one board. | The target branch becomes a property of each issue. The features share the slots. |
| C. Only a filter in `worker.yaml` | The smallest change. | Two settings must agree. The conflict with the normal factory stays. |

The owner selected A, because it is the dedicated factory of the request.

## The command

```
rossumworks run --feature 170 --feature-branch feature/container-isolation
```

- The two options go together. One without the other shows the usage.
- They work with `--config`, `--defaults`, and `--definition`. `.factory/run.sh` already gives its arguments to
  `run`.
- `--feature` is a whole number of 1 or more.

### The checks at start

The worker stops with a clear message in each of these cases:

- The issue does not exist, it is closed, or it is a pull request.
- The feature branch is the default branch or the normal target branch.
- Another worker already uses the work folder of the feature factory.
- No version of the definition loads. The worker then does not know the normal target branch. The message gives the
  reason of the source.
- The name of the feature branch is `factory`, or it starts with `factory/`. These names are for the branches of the
  issues.
- GitHub refuses the name of the feature branch.

The check of the feature issue comes first, before the worker creates the work folder, the gatekeeper, and the clone.
A wrong number thus leaves no folder.

### The actions at start

After the checks, the worker does these steps in this order:

1. It creates the feature branch from the newest commit of the normal target branch, when the branch does not
   exist.
2. It creates the label `factory:feature` in the repository, when the label does not exist.
3. It adds the label to the feature issue.

The branch comes first, because GitHub can refuse its name, and this refusal must leave no label.

Step 1 uses the GitHub API (`POST /git/refs`). The gatekeeper accepts only the branches of the factory, and this
rule does not change. The worker never moves a feature branch that exists.

## The folders and the board

A feature factory reads the same `worker.yaml` as the normal factory. It must not share its folders, so it changes
these values:

| Value | In a feature factory |
|---|---|
| Work folder | `<work-directory>-feature-<n>`, for example `~/.rossumworks/octocat-hello-world-feature-170` |
| Gatekeeper folder | `gatekeeper.git` in this work folder |
| Live folder | `live` in this work folder |
| Port of the board | A free port that the operating system gives. The port of `worker.yaml` belongs to the normal factory. |

- A feature factory locks its work folder before it uses the gatekeeper and the clone. It keeps the lock until its
  worker ends. A normal factory takes no lock.
- The session cookie of a feature factory is `factory_session_feature_<n>`. A normal factory keeps `factory_session`.
  A browser sends the cookies of one host to all its ports, so one name for all the boards gives only one login.
- The worker writes the address of the board at start, as in the default mode.
- Without the key `web`, the feature factory has no board, as today.
- The board shows the feature issue and the feature branch next to the name of the repository. The title of the
  browser tab shows the number of the feature issue.
- The printed configuration shows the feature issue, the feature branch, and the changed values. Their source is
  `--feature`.
- The limits apply to each worker. Two workers with `parallel-issues: 2` can run four issues. With an API key, each
  worker has its own daily budget. The documents must tell this.

## Which factory takes which issue

At each poll, each factory reads the labeled issues. Then it reads the open issues with the label
`factory:feature`. This second read is one request, and it uses the conditional read that exists. The order
matters: the list of the features is then the newer list.

The parent of an issue comes from `parent_issue_url`, which GitHub already sends in the list of issues. The worker
compares the repository and the number.

| The issue | Normal factory | Feature factory of #170 |
|---|---|---|
| Has the label `factory:feature` | Ignores it | Ignores it |
| Is a direct sub-issue of #170 | Ignores it | Takes it |
| Is a direct sub-issue of another open feature issue | Ignores it | Ignores it |
| Each other issue, also a sub-issue of a sub-issue | Takes it | Ignores it |

- "Ignores" has the same behavior as the label `human`: no assignment, no comment, and no card. A running action
  ends, and then no next action starts.
- A normal factory writes one log line for each issue with the label `factory` that it ignores because of its parent.
  It writes the line again only when the situation changes. A feature factory writes no such line.
- "Takes" keeps all the rules of today: the label `factory`, the assignee, `human`, the slots, and the pause.
- When the read of the features fails, the poll fails. The worker then takes no issue in this poll.
- The check before each action reads the parent of the issue again. It uses the list of features of the last poll.

### The end of a feature

A feature is open while its issue is open and has the label `factory:feature`.

- When the feature is not open, the feature factory starts no action. The top of the board gives the reason, and
  the log has one line. The worker continues to poll.
- The normal factory can then take the sub-issues that remain and have the label `factory`.
- The feature factory adds the label only at start. Thus a person can remove it.

## The target branch

The feature factory replaces `merge.target-branch` of each definition version with the feature branch. The rest of
the definition does not change. The worker reads `.factory` from the same source as today. Thus a change of
`.factory` on the feature branch has no effect before it reaches the default branch.

The best place for this is one class around `DefinitionSource`. Then the worktree, the prompts, the reviews, the
pull request, and the merge all get the feature branch without a change.

The check runs of `required-checks` must also run for the pull requests to the feature branch. A workflow of GitHub
that runs only for `main` gives no check run, and the issue goes to the block state. The documents must tell this.

## The protection against a merge into the wrong branch

An issue can move between a normal factory and a feature factory while it has a status comment and a pull request.
The two factories can use the same account, so the ownership rules do not see this move.

1. **The record.** The status comment keeps the feature issue and the feature branch. A record without them belongs
   to a normal factory, and its comment has no key for the feature. An old record has none, so it stays valid.
2. **The check of the record.** When the record and the worker do not agree, the worker blocks the issue. This also
   applies to a takeover from another account. Continue on this card gives the same block. The worker removes the
   label `factory:enter` and opens no conversation. A record in the finish state, or whose pull request is merged,
   gets no block.
3. **The note of the block.** The note says: "This issue started for another target branch. To start it again for
   `<branch>`, delete the branch `factory/issue-<n>` on GitHub, and then add the label `factory:start-again`."
4. **Start again.** The new record gets the feature issue and the feature branch of the current worker. While the
   branch `factory/issue-<n>` of another target exists on GitHub, the worker refuses Start again. It removes the label
   `factory:start-again`, and the issue is in Blocked with the note of step 3.
5. **The check before the merge.** The merger reads the base of the pull request. When it is not the target branch,
   the worker blocks the issue and names the two branches. The note tells to change the base on GitHub, and then to
   push Continue. This check applies to each factory.

A person must delete the branch, because each factory has its own gatekeeper. The new gatekeeper does not know the
commits on GitHub, so it refuses to replace them. This rule protects the commits, and it does not change. The
deletion also closes the old pull request. The factory then opens a new pull request to the correct branch.

### A move during a running action

The two factories write the same status comment when they use the same account. The first factory does not stop a
running action, so its result can replace the block or the new record of the second factory. The second factory
then finds a record that does not agree, and it blocks the issue again. This is safe, and the person starts the
issue again. A running merge of the normal factory can also end, and its change is then in the normal target branch.

This design adds no signal between the two factories. The documents tell the person to prevent the case:

1. Start the feature factory before you add the label `factory` to the sub-issues.
2. Before you move a started issue, add the label `factory:block`, and wait until the card is in Blocked.

## The end of a sub-issue

`Fixes #n` closes an issue only when the change reaches the default branch. So the action `finish` closes the
issue when its record has a feature. The progress of the feature issue on GitHub is then correct.

- The close comes before the removal of the label `factory`. After a failure, the next poll runs `finish` again
  while the issue is open.
- The factory closes a sub-issue one time only. After the close, the record gets a note, and then the label `factory`
  goes away. When a person opens the issue again, `finish` finds the note. It does not close the issue. It writes that
  the change is merged and that a new issue is necessary for more work, and it removes the label.
- The record decides, not the configuration. Thus a normal factory also closes a sub-issue that the feature factory
  merged before the end of the feature. A normal factory closes no other issue.
- The feature factory never closes the feature issue.

## Upgrade

An older version does not know the label `factory:feature`, so it takes the sub-issues. It also cannot read the status
comments of a feature factory. The status comments of a normal factory do not change. Upgrade all the factories of
the repository before you start a feature factory. The documents must tell this.

## Tests

- The options: each valid combination, and each refusal.
- The start: each check, a normal target branch that is not the default branch, the label, and the
  branch that exists or does not exist.
- The table "Which factory takes which issue", one test for each cell.
- A normal worker and a feature worker on the same fake GitHub, with the same account. Each issue that starts after
  the start of the two workers gets work from one worker only.
- A late result of the first factory replaces the block. The second factory blocks the issue again.
- A feature that closes, or loses its label, during the work.
- The block of a record of another target branch, in the two directions, and Start again after the
  deletion of the branch.
- The refusal of a merge with a wrong base.
- The close of a sub-issue, the retry after a failed close, and a sub-issue that a person opens again.
- Enter on a blocked record of another target branch, and Start again while the old branch exists.
- The log line for a sub-issue that a normal factory ignores.
- The parent in the answer of GitHub: no parent, a parent, and a parent in another repository.
- One person runs a feature factory on a real feature issue with two small sub-issues before the release.

## Documents

- A new page `docs/feature-factory.md`, with a section in `README.md` that links to it.
- `docs/glossary.md`, `docs/issues-and-labels.md`, `docs/multiple-factories.md`, `docs/configuration.md`, and
  `docs/web-page.md`.

## Decisions

The owner accepted these rules with approach A:

1. A sub-issue still needs the label `factory` and the assignee.
2. Only the direct sub-issues count.
3. The worker creates a feature branch that does not exist. The accepted text said "from the default branch". The
   design uses the normal target branch, which is the same branch in most repositories.
4. The worker closes a sub-issue after its merge.
5. A person merges `main`, the normal target branch, into the feature branch, and opens the last pull request.

The author of this design made these choices. The owner can change them:

1. The folders come from `worker.yaml` with the suffix `-feature-<n>`, and the board gets a free port.
2. The label `factory:feature` on the feature issue keeps the normal factory away.
3. A record of another target branch goes to the block state. A person deletes the branch of the issue and uses Start
   again.
4. The two factories exchange no signal when an issue moves during a running action. A second block is possible.

The names of the classes and the split into tasks are for the builder.
