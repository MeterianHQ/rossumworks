# The factory definition

This page is the reference of the **definition**: the folder `.factory` of a repository. The definition tells the
worker how to work on the issues of the repository. It holds the workflow, the prompts, the build, the tools of
the agent, and the target branch.

Read this page when you change the definition. The [glossary](glossary.md) explains the terms.

A change of `.factory` has no effect on the issues in work (see section 13). A pull request that changes `.factory`
always needs your approval before the merge.

## 1. The folder

```
.factory/
  factory.yaml          the main file
  prompts/              the prompt files that factory.yaml names
    implement.md
    fix.md
    ...
  run.sh                the script that starts the worker with the latest release
```

The main file is `.factory/factory.yaml`. The paths of the prompt files are relative to the folder `.factory`.
You can put the prompt files in any subfolder of `.factory`. A path cannot leave the folder `.factory`: the
loader refuses a path that starts with `/` or that has the segment `..`.

The jar of the factory contains a complete example:
[`src/main/resources/factory/`](../src/main/resources/factory/). Section 15 shows its `factory.yaml`. To start,
run the command `create` of the factory (see [Getting started](getting-started.md)). It writes this folder as `.factory` with the
build command of your repository, adds `run.sh`, and opens the PR `factory/setup`. The loader does not read
`run.sh`. Then change the files as you need.

## 2. The main file

`factory.yaml` has these sections. The loader refuses a key that it does not know, at each level.

| Key | Required | Description |
|-----|----------|-------------|
| `version` | yes | The version of the format: `2`. It needs the release 0.11.0 or later of the factory. For an old file, see [Version 1](factory-definition-version-1.md). |
| `workflow` | yes | The state machine of the issues. See section 3. |
| `build` | yes | The build command. See section 12. |
| `claude` | yes | The tools that the agent can use. See section 12. |
| `merge` | yes | The target branch. See section 12. |
| `repositories` | no | A list of text. The factory reads it, but does not use it. |

## 3. The workflow

The workflow is a state machine:

- An issue is always in one **state**.
- When the issue enters a state, the worker starts the **action** of that state automatically. A state can
  also have no action. Then the issue waits.
- The action ends with an **event**, for example `passed`.
- The `on` of the state names the next state for each event.

```yaml
workflow:
  start: prepare
  on-any-state: { block: blocked, enter: live, issue-text-changed: text-changed }
  states:
    <state name>:
      stage: <stage name>          # or condition: waiting | live | blocked
      action: { type: <action type>, ... }
      limit: { entries: <N>, then: <state name> }
      on: { <event>: <state name> | previous }
```

| Key | Required | Description |
|-----|----------|-------------|
| `start` | yes | The name of the first state. Its action must be `prepare`. |
| `on-any-state` | yes | The target states of the three moves from any state. See section 5. |
| `states` | yes | The states, by name. You choose the names and the number of states. |

The word `previous` has a special meaning (section 4.2). A state cannot have this name.

## 4. A state

```yaml
    build:
      stage: in-progress
      action: { type: build }
      on: { passed: review, failed: implement }
```

| Key | Required | Description |
|-----|----------|-------------|
| `stage` | yes, for a state that works | The stage of the work, for example `in-progress`. See section 9. |
| `condition` | yes, for each other state | Why the work does not continue: `waiting`, `live`, or `blocked`. See section 9. |
| `action` | no | The action that starts when the issue enters the state. Without an action, the issue waits in the state. See section 6. |
| `limit` | no | The maximum number of entries into the state. See section 8. |
| `on` | yes, except with `finish` | The next state for each event of the action. |

Each action type is in one state at most. The exception is `approval`: it can be in more than one state,
because it only waits for you.

### 4.1 The events and `on`

Each action type has a fixed list of events (section 6). The Java code of the action sends them. The YAML
cannot add an event. It only maps each event to a state.

- `on` must map each event of the action. An event that the action does not have is an error.
- A state with the action `finish` has no event, so it has no `on`.
- A state without an action has one event: `continue`.

An event only moves the issue. The work is in the actions. An event can carry data to the next action. For
example, the event `failed` of `build` carries the errors of the build. The next `coding` action gives them to
the agent as `{{findings}}`.

### 4.2 `previous`

A value of `on` is the name of a state, or the word `previous`.

`previous` is the last state with an action that does not wait for you. So `previous` skips the states without
an action, and the states with the action `approval` or `conversation`.

`previous` is the last state with an action that the issue moved toward, also when its action did not run.
The action does not run in these cases:

- A `limit` refuses the entry.
- The issue text changed.
- You block the issue, or you enter (see section 5), before the action starts.

Example: the reviews reject at the limit of `implement`, so the issue goes to `blocked`. Then
`continue: previous` goes to `implement`, and the agent fixes the findings. The reviews do not run again.

## 5. `on-any-state`

Three things can move an issue from any state. The YAML names their target states once, in `on-any-state`.

| Key | What moves the issue | Required |
|-----|----------------------|----------|
| `block` | The label `factory:block`, an unexpected failure (section 10.3), or a refused merge (section 6.7). | yes |
| `enter` | An Enter: the label `factory:enter`, or the button Terminal or Browser of the board. | yes |
| `issue-text-changed` | The issue text changed after the label `factory` (section 10.5). | yes |

- The target of `block` is the **block state**. The target of `enter` is the **enter state**. The target of
  `issue-text-changed` is the **text-change state**.
- Each target must be a state of the workflow.
- The target of `issue-text-changed` must have the action `approval`.
- The target of `enter` must have the action `conversation`.
- The target of `block` must be a state with no action.
- In the target state itself, the same move does nothing. For example, `factory:block` on a blocked issue has
  no effect.

## 6. The action types

| Type | What the action does | Events | Prompts |
|------|----------------------|--------|---------|
| `prepare` | Creates the branch and the worktree of the issue. | `done` | none |
| `coding` | Runs a `claude` session that changes the code. | `changed`, `no-change`, `question`, `conflict-left`, `failed` | `implement`, `fix`, `continue`, and `resume` (optional) |
| `build` | Runs the build command in the worktree. | `passed`, `failed` | none |
| `reviews` | Runs the reviews of the change. | `approved`, `rejected` | one for each review |
| `risk` | Runs a `claude` session that gives the risk and the size of the change. | `assessed` | `risk` |
| `retrospective` | Asks the agent about its own work, and writes the answers in the pull request. | `done` | `retrospective` |
| `merge-gate` | Merges the change, or asks for your approval. | `merged`, `needs-approval`, `needs-new-reviews`, `conflict`, `factory-changed` | none |
| `approval` | Waits for the label `factory:approve`. | `approved` | none |
| `conversation` | Opens a live conversation with the agent, and waits for `/factory:continue`, the button Continue, or the label `factory:continue`. | `continue`, `changed` | none |
| `finish` | Sets the stage of its state, removes the worktree, and removes the label `factory`. It also closes a sub-issue that a [feature factory](feature-factory.md#the-merge-of-a-sub-issue) started. | none | none |
| no action | The issue waits for the button Continue, the label `factory:continue`, or `/factory:continue`. | `continue` | none |

An action reads its prompts from `action.prompts`, a map from the prompt name to the file:

```yaml
      action:
        type: coding
        prompts: { implement: prompts/implement.md, fix: prompts/fix.md, continue: prompts/continue.md }
```

Only `merge-gate` has the key `action.mode`. The other action types have only `type` and `prompts`.

### 6.1 `prepare`

The action creates the branch and the worktree of the issue. It sends `done`. The start state must have
this action.

When the issue has a new assignee, the factory of the new assignee can continue the pushed branch. See section 10.8.
Then the action makes the worktree from `origin/factory/issue-<n>`. The issue goes to the first state with the
action `build`, in the order of the moves from the start state. In a workflow without a `build` state, the action
sends `done`.

### 6.2 `coding`

The action runs a `claude` session in the worktree. Its events:

- `changed`: the agent made a change. The worker commits it.
- `no-change`: the agent made no change.
- `question`: the agent asks you a question. The worker writes the question on the issue.
- `conflict-left`: conflict markers stay in the files after a merge with the target branch.
- `failed`: the session failed.

The worker chooses the prompt from the event that moves the issue into the `coding` state:

| The issue enters the `coding` state | Prompt | Placeholders |
|-------------------------------------|--------|--------------|
| for the first time | `implement` | `{{issue}}` |
| with an event that has findings: `build` `failed`, `reviews` `rejected`, `merge-gate` `conflict`, `coding` `conflict-left` | `fix` | `{{findings}}` |
| from the enter state or the block state, with `continue` | see below | |
| with each other event | `resume` | `{{findings}}` |

When an issue enters the `coding` state, the worker selects a prompt. It keeps this **pending prompt** and its
findings in the status comment until the prompt ran. After a return with `continue`:

1. From the block state: the pending prompt runs again (`implement`, `fix`, or `resume`, with the same
   findings).
2. From the enter state: the prompt `continue` runs, and then the pending prompt when it is `fix` or
   `resume`.
3. When the session of the agent did not start yet: the prompt is always `implement`.
4. When the findings of a pending `fix` or `resume` are missing: the issue goes to the block state, and the
   pending prompt becomes `implement`. So the next `continue` runs `implement`.

The prompt `resume` tells the agent to continue the work of the issue. Its `{{findings}}` is the result of
the action that sends the issue back. For `risk`, it is the risk, the size, and the reasons. The prompt
`resume` is required only when the workflow has an entry of the last row of the table. The jar has an example
file, `prompts/resume.md`.

### 6.3 `build`

The action runs `build.command` in the worktree. It sends `passed` or `failed`. With `failed`, the errors of
the build go to the next `coding` action as `{{findings}}`. With `passed`, it pushes the branch and opens the
pull request. A workflow with `merge-gate` needs a `build` state.

### 6.4 `reviews`

```yaml
    review:
      stage: in-review
      action:
        type: reviews
        prompts:
          correctness: prompts/review-correctness.md
          security: prompts/review-security.md
```

- Each key of `prompts` is the name of one review. You choose the names and the number of reviews: one review
  or more. A review name has only small letters, digits, and hyphens.
- The event is `approved` when all the reviews approve. It is `rejected` when one review or more has
  findings. The findings of all the reviews go to `{{findings}}` of the next `coding` action.
- The factory has no built-in review. The jar has four review prompts as an example.
- The worker keeps each review result in `<work folder>/review-results/`, and the board shows it. See
  [Web page](web-page.md#the-review-results).

### 6.5 `risk`

The action gives the risk (`low`, `medium`, or `high`), the size (`small` or not small), and the reasons. It
sends `assessed`. The status comment shows all three. The card on the board shows the risk in one line. For example, the status
comment shows:

```
risk: high, not small
- The change edits the authentication filter.
- The change has no test for the expired token.
```

Each new risk result replaces the reasons.

### 6.6 `retrospective`

```yaml
    risk:
      stage: in-review
      action: { type: risk, prompts: { risk: prompts/risk.md } }
      on: { assessed: retrospective }
    retrospective:
      stage: in-review
      action: { type: retrospective, prompts: { retrospective: prompts/retrospective.md } }
      on: { done: merge }
```

The action asks the agent about its own work. The prompt of the jar has three questions:

1. What was the hardest decision you made here?
2. What alternatives did you reject, and why?
3. What are you least confident about?

These questions come from the [Compound Engineering Guide](https://every.to/guides/compound-engineering) by Kieran
Klaassen.

The action continues the session of the agent, so the agent remembers the work. The first prompt of the agent does
not contain these questions, so they do not change how the agent works.

The agent has only the tools that read files: `Read`, `Glob`, and `Grep`. So it cannot change the code, and it cannot
run a command. This rule applies also when `claude.allowed-tools` contains other tools. The answers are the last
message of the agent.

The worker writes the answers in the section "Retrospective" of the pull request. Each new retrospective replaces the
earlier one. The action sends `done`.

The default workflow does not have this action. To use it, put the state between the last check and the `merge-gate`
state, as in the example. The jar has an example of the prompt, `prompts/retrospective.md`. You can write other
questions in your prompt.

- The answers are information for you. The merge gate does not read them. With an automatic merge, you read them after
  the merge.
- When the retrospective fails, or gives no answers, the action also sends `done`. The pull request then has no
  retrospective, and a note tells the reason.
- When GitHub gives an error during the write of the answers, the action also sends `done`, and a note tells the
  reason. The worker does not ask the agent again. After a rate limit of GitHub, the worker asks the agent again.
- The retrospective needs the `claude` session that wrote the change. When that session is not on this machine, the
  worker skips the retrospective. This occurs when the issue had an earlier assignee, and your factory continues the
  pushed branch.
- The retrospective never starts a new review round. A hook of Claude Code in your repository can still change a file
  during the retrospective. The issue then goes to the block state, because the reviews did not read this change.
- The worker cuts the answers after 5,000 characters.
- When the action `build` writes a new description in the pull request, it removes the retrospective. The next
  retrospective adds the section again.

A workflow with `retrospective` needs a `build` state, because only the action `build` opens the pull request.

### 6.7 `merge-gate`

```yaml
    merge:
      stage: in-review
      action: { type: merge-gate, mode: risk }
```

`mode` is `risk` (the default), `auto-merge`, or `always-ask`.

| Mode | Checks | Then |
|------|--------|------|
| `risk` | The five checks below. | An automatic merge when the risk is `low` and the change is small. Else, the event is `needs-approval`. Without a `risk` state, the event is always `needs-approval`. |
| `always-ask` | The five checks below. | The event is `needs-approval`, until you approve. |
| `auto-merge` | Only the checks 1 and 5. | An automatic merge. |

The five checks:

1. No question of the agent is open.
2. Each review approves.
3. The reviews are for the current files.
4. The build is for the current files.
5. The required check runs of the head commit of the pull request passed. This check applies only when
   `merge.required-checks` gives a list (section 12.3).

The checks 2 and 3 apply only when the workflow has a `reviews` state. A workflow with `merge-gate` always has
a `build` state (section 14, rule 2). Only the action `build` pushes the branch and opens the pull request.

A failed check refuses the merge. The issue goes to the block state, with the reason in a note, for
example "the files changed after the reviews".

The merge gate makes the check 5 immediately before the squash merge, with one request to GitHub. It reads the
check runs of the commit that the squash merge takes. Only a check run with a name of the list counts:

- A required check run that does not exist yet, or is not complete, stops the merge. The issue stays in the
  merge state, and the merge gate tries again at the next poll. The newest note of the card is "The merge
  waits for the required check runs:" with the names. The status comment keeps only the newest wait note.
- When the merge waits for more than 6 hours on the same commit, the merge gate refuses the merge. The reason
  names the required check runs that are missing or not complete. 6 hours is the maximum time of a job of
  GitHub Actions. A move of the issue to another state ends the wait.
- A check run that never comes has usual causes. One is a wrong name in the list. Another is a workflow of
  GitHub that does not run on the branches `factory/issue-*`.
- Two check runs of the commit can have the same name, for example from a workflow on push and on
  `pull_request`. A skipped or cancelled check run then does not count next to a check run with another
  result. Each other check run counts, so one failed check run refuses the merge.
- A failed required check run refuses the merge. The reason names each failed check run and its link.
- A check run with the conclusion `success`, `skipped`, or `neutral` passed.
- When all the required check runs passed, the merge continues.
- GitHub gives 100 check runs or less in one answer. A required check run that is not in that answer counts
  as missing, so the merge waits. The limit of 6 hours ends this wait. When the commit has more check runs
  than the answer holds, the wait note and the reason of the block tell it.
- When GitHub refuses the request because of the rate limit, the worker waits for the reset. The issue does not
  go to the block state.
- When GitHub refuses the request with 403 or 404 for another cause, the merge gate refuses the merge. The
  reason names the permission "Checks: read" of the token (section 12.3).

When the target branch moved, the merge gate rebases the branch, builds it, and pushes the new commit. GitHub
creates the check runs of a new commit some time after the push, so this attempt does not read them. The
wait note names all the required check runs. The status comment keeps the new commit. The next attempts read
the check runs of that commit. They do not rebase, build, or push again, while the target branch does not move.

An attempt can end after the push and before the status comment keeps the new commit. Examples are a failure
of GitHub, and a forward of the gatekeeper that does not arrive. The next attempt then rebases the reviewed
commit again. Each rebase of the worker sets the committer date to the author date. So the same commits on the
same target branch give the same commit hash. The new push does not change the branch, and the check runs of
GitHub continue on that commit.

This is not true when the factory signs its commits with an `openpgp` or an `x509` key. These signatures contain
their time, so each rebase gives a new commit hash. The new push then changes the branch, and the check runs of
GitHub start again on the new commit. An `ssh` signature has no time, so the commit hash stays the same. See
[Configuration](configuration.md), "The signed commits".

Each move of the target branch starts a new rebase, a new local build, and a new wait for the check runs. When
the target branch moves more often than the build of GitHub takes, the merge can wait for a long time.

The events:

- `merged`: the worker merged the pull request.
- `needs-approval`: the merge needs approval.
- `needs-new-reviews`: the target branch changed, and the reviews must run again on the merged files.
- `conflict`: the merge with the target branch has a conflict. The agent must solve it.
- `factory-changed`: the pull request changes `.factory`. This event comes in each mode, also with
  `auto-merge`.

### 6.8 `approval`

The action waits for the label `factory:approve`. It sends `approved`. The label does one of two things. The
state decides which one:

1. **The approval of a merge.** This is an approval state whose `approved` goes to the `merge-gate` state. When you
   add the label, the worker writes the approved files in the status comment. The merge gate then accepts both
   `needs-approval` and `factory-changed` for these files, so it does not ask again. A change of the code
   before the merge removes the approval: a fix, a merge with the target branch, or a change in a live
   conversation. The merge gate then asks again for the new files. The label also works when you add it before
   the issue waits. See the warning in [Issues and labels](issues-and-labels.md).
2. **The approval of a new issue text.** This is the text-change state. The approval only accepts
   the new text. The worker then removes the label at once. It does not approve the merge.

The loader does not check the paths to the merge gate. So a workflow can go from `coding` directly to the
merge gate.

### 6.9 `conversation`

When the issue enters the state, the action opens the live conversation: a hidden tmux session with
`claude --resume` and Remote Control, and a comment with the link on the issue. Each event that moves the issue
there opens the conversation: an Enter, `question`, or another event.

The action ends when you type `/factory:continue` in the conversation, click Continue on the board, or add the
label `factory:continue`. It sends
`continue` when the conversation did not change the code. When the conversation changed the code, the action
commits the change, and then it sends `changed`.

The enter state of `on-any-state` must have this action. The action `conversation` is in one state at
most.

### 6.10 `finish`

The action sets the stage of its state, removes the worktree, and removes the label `factory`. It has no
event and no `on`. The workflow must have one state with this action.

The action also closes a sub-issue that a feature factory started. See
[The merge of a sub-issue](feature-factory.md#the-merge-of-a-sub-issue).

### 6.11 A state without an action

The issue waits in the state. The event `continue` comes from one of these:

- The button Continue of the board. The board shows it on each card in a state without an action.
- The label [`factory:continue`](issues-and-labels.md#the-label-factorycontinue).
- `/factory:continue` in a live conversation, when the issue goes through the enter state.

## 7. The prompts

The placeholders of each prompt:

| Prompt | When the worker uses it | Placeholders |
|--------|--------------------------|--------------|
| `implement` | The first session of the agent. | `{{issue}}` |
| `fix` | An entry with findings (section 6.2). | `{{findings}}` |
| `resume` | An entry without findings (section 6.2). | `{{findings}}` |
| `continue` | The session of the agent, after a live conversation with you. | none |
| each review | The reviews. | `{{issue}}`, `{{tree}}`, `{{base}}`, `{{approved-tree}}`, `{{earlier-findings}}` |
| `risk` | The risk check. | `{{issue}}`, `{{base}}` |
| `retrospective` | The session of the agent, after the work (section 6.6). | none |

The values of the placeholders:

- `{{issue}}`: the title and the text of the issue.
- `{{findings}}`: the findings of the build, of the reviews, or of the merge conflict, or the result of the
  action that sends the issue back.
- `{{tree}}`: the git tree hash of the files under review.
- `{{base}}`: `origin/` and the target branch, for example `origin/main`.
- `{{approved-tree}}`: the reviews approved tree, that is, the git tree hash of the last review round where all
  the reviews approved. It is empty when no review round approved. With a value, the review can read only the
  difference after the approval: `git diff {{approved-tree}} {{tree}}`. When the issue text changes, the worker
  removes the reviews approved tree and the earlier findings, so the next review round reads the full change.

  After a fix of a merge conflict, the difference after the approval can contain changes of `{{base}}`. These
  changes are not part of the issue, so the review must not judge them. `git diff {{base}}...HEAD` shows which
  changes are part of the issue.
- `{{earlier-findings}}`: the earlier findings, that is, the findings of the last rejected review round. The
  review checks that the change fixes each of them. It is empty when no review round rejected after the last
  approval. The worker keeps them in `<work folder>/earlier-findings/`, and the status comment keeps only their
  hash.

  When this file is missing or changed, the issue goes to the block state, and the worker removes the hash and
  the reviews approved tree. To leave the block state, click Continue. The next review round then reads the full
  change without earlier findings. A restart of the worker without the worktree also removes the hash and the
  reviews approved tree.

A review prompt without `{{approved-tree}}` and `{{earlier-findings}}` reads the full change in each review
round. The risk check always reads the full change.

An example of the two placeholders, from the review prompts of the jar:

```text
The reviews approved tree is "{{approved-tree}}". When this value is not empty, an earlier review round approved
that tree. Then read only the difference after the approval, with git diff {{approved-tree}} {{tree}}. Read the
other files only to understand this difference. When this value is empty, read the full change.

After a fix of a merge conflict, the difference after the approval can contain changes of {{base}}. These
changes are not part of this issue: do not judge them. Compare with git diff {{base}}...HEAD to find them.

The findings of the last rejected review round follow. There is no text when there are none.
{{earlier-findings}}
Check that the change fixes each of these earlier findings. Reject when the change does not fix one of them.
```

The worker also adds the owner comments to the end of these prompts. See section 7.1.

A prompt can use only the placeholders of its row. The loader refuses another placeholder, for example the
typo `{{isue}}`.

A prompt must keep the contract of its action. For the prompt `retrospective`, the worker reads the last message of
the agent, and no file. For the other prompts, the worker reads these files in the folder `.factory-work` of the
worktree:

| Prompt | The file that the agent must write |
|--------|------------------------------------|
| `implement`, `fix`, `resume`, `continue` | `.factory-work/description.md`: the description of the change for the pull request. For a question: `.factory-work/question.md`, and then the agent stops. |
| each review | `.factory-work/review-<name>.json`: `{"verdict": "approve\|reject", "tree": "{{tree}}", "findings": [...], "notes": [...]}` |
| `risk` | `.factory-work/risk.json`: `{"risk": "low\|medium\|high", "small": true\|false, "reasons": [...]}` |

The prompts of the example folder show the full contract. Start from them.

### 7.1 The owner comments

An **owner comment** is a comment on the issue from a user with write access to the repository. Write one to give the
agent a fix or a decision. The worker adds the owner comments to the end of the prompts, so a prompt needs no
placeholder for them.

- **The agent** gets the comments that it did not read yet, at the start of its next session of a `coding` action. A
  new agent session gets all the owner comments. After a session that stopped or failed, the next session gets the
  same comments again.
- **The decisions comment** keeps your decisions from a live conversation. The live agent writes them to the file
  `.factory-work/decisions.md`. At the end of the conversation, the worker posts the file as a comment.
  Each later session of the agent gets this comment again, and also all the newer owner comments.
- **The reviews and the risk check** get all the owner comments, as a part of the task.

These rules apply:

- A comment does not start a session, and it does not move the issue. For a blocked issue, write the comment first.
  Then click Continue.
- Continue sends a blocked issue back to the state before the block. When this state is the merge gate, no agent and
  no review reads the comment, and the factory can merge the change without it. When you want a change there, open a
  live conversation.
- An issue that waits for a merge approval has no next session of the agent. To change its code, open a live
  conversation. See [Live mode](live-mode.md).
- When two comments do not agree, the newer comment applies.
- The reviews do not see a live conversation. They see only the decisions comment. When it does not contain a decision,
  or when a decision in it is wrong, write a comment with the correct decision.
- A comment can permit the agent to merge the target branch into the branch of the issue. `claude.allowed-tools` must
  also permit the commands, for example `Bash(git merge *)`, `Bash(git add *)`, and `Bash(git commit *)`.
- A new comment also answers an open question of the agent.
- An edit of a comment that the agent read does not give the comment to the agent again. Write a new comment.
- The worker ignores the comments of users without write access, because such a comment can hold a prompt injection.
  GitHub gives the permission of each user.
- The worker ignores the other comments that a factory writes, for example the status comment and the questions of the
  agent.
- A comment does not approve a merge. Only the label `factory:approve` or the button Approve does.

## 8. The limits

```yaml
      limit: { entries: 3, then: blocked }
```

| Key | Required | Description |
|-----|----------|-------------|
| `entries` | yes | The maximum number of entries into the state. A whole number of 1 or more. |
| `then` | yes | The state that the issue goes to at entry `entries + 1`. A state name. The word `previous` is not valid here, because at the limit `previous` is the state itself. |

- `entries` counts each entry of the issue into the state, also the first entry. So `entries: 3` on a
  `coding` state gives the first implementation and two fixes.
- An entry counts only when the action of the state starts. So a return after a text change or a block does
  not count two times.
- A question of the agent, or an Enter, after the start of the action makes a
  [paused entry](glossary.md). The return with `continue` to `previous` continues this entry. It does not
  count again, and the limit does not stop it. An Enter before the start of the action makes no paused entry,
  so the return counts as usual.
- An entry into the state of a `coding` action with the event `conflict` of `merge-gate` does not count.
  A conflict is not a failure of the agent. The limit does not stop this entry, and the card shows the count
  without it. The next entry with `conflict-left` counts as usual, so a loop of conflicts stops at the limit.
- At entry `entries + 1`, the issue does not enter the state. It goes to the `then` state.
- Each limit has its own count. The card of the board shows the count of each limit as "Entries".
- When the issue leaves the block state with the event `continue`, the counts of all the limits go back
  to 0.
- When an Enter (see section 5) moves the issue from the `block`
  target, the counts of all the limits also go back to 0.

## 9. The stages, the conditions, and the labels

Each state has a `stage` or a `condition`, and never both.

- **`stage`** is for a state where the factory works. It tells how far the work is, for example `in-progress`.
  Several states can have the same stage.
- **`condition`** is for a state where the work does not continue. It tells why:

| Condition | State |
|---|---|
| `blocked` | The target of `on-any-state.block`, and only this state |
| `live` | The state with the action `conversation` |
| `waiting` | A state with the action `approval`, and each other state without an action |

The definition does not tell how a page shows the stages and the conditions. The board shows each stage as a column,
and each condition as a badge. See [Web page](web-page.md#the-stopped-cards).

These rules apply to the stages:

- A stage name has only small letters, digits, and hyphens. You choose the names.
- A stage name has 39 characters or less. A GitHub label has 50 characters or less, and the label of a stage
  is `factory:is:` and the stage name.
- The name `queued` is reserved for the new issues: no state can use it.
- Issues can run on different versions of `.factory`. The board shows the stages of the newest version that
  loads. A card whose stage is not in that version goes to an extra column at the end.

These rules apply to the labels:

- The GitHub label of a stage is `factory:is:<stage>`, for example `factory:is:in-review`. The worker
  creates the label on its first use. The label is for display only. The status comment keeps the state.
- The conditions `waiting` and `live` have the label `factory:is:waits-for-you`. The condition `blocked` has the
  label `factory:is:blocked`.
- The labels of the default workflow have fixed colors. Each other label has the color `c5def5`.
- The worker removes the labels `factory:status:<name>` of earlier versions of the factory.

## 10. The behavior at run time

### 10.1 Enter while an action runs

1. You enter (see section 5). The worker sees the label `factory:enter`.
2. The worker stops the running `claude` session or the running build at once, and drops the result of the action. A
   stopped session is not a failed session: the issue does not go to the block state, and a review round
   does not count as failed.
3. The issue moves to the enter state. Its action `conversation` opens the live conversation.
4. `previous` is the state of the stopped action. So `continue: previous` runs that action again from the
   start.

When no action runs, the issue moves to the enter state at once.

### 10.2 `factory:block` while an action runs

1. The worker stops the action at once and drops its result.
2. The issue moves to the block state.
3. `previous` is the state of the stopped action. So `continue: previous` runs that action again from the
   start.

Exception: when the worker already merged the pull request, the worker does not block. The issue continues to the `finish`
state.

### 10.3 An unexpected failure

An unexpected failure has no event, because the action did not end. Examples: git fails in the worktree, the
disk is full, or a defect in the code of the factory.

1. The issue moves to the block state.
2. The note on the issue gives the failure, for example
   "An unexpected failure stopped the issue: ... git worktree add failed".
3. `previous` is the state of the failed action.

The YAML does not write this move.

### 10.4 The retries inside an action

The worker tries again after two types of technical failure. The YAML does not show these retries.
[Configuration](configuration.md) tells how you set them.

- After the last try, the action has an unexpected failure (section 10.3).
- The count of the tries belongs to one run of the action. Each new run of the action starts at 0. So after
  `continue: previous`, the action has all its tries again.

### 10.5 A change of the issue text

1. The worker keeps a hash of the issue text when it takes the issue.
2. Before each action that uses `{{issue}}` (`coding`, `reviews`, and `risk`), the worker compares the hash.
3. When the text changed, the issue moves to the text-change state. The action `approval` of this
   state starts. First it removes an older `factory:approve`, because only an approval after the change
   counts.
4. You add `factory:approve`. The worker accepts the new text. The event `approved` goes to `previous`, so
   the action runs with the new text.

### 10.6 Start again

The button "Start again" of the board and the label `factory:start-again` start the issue again from the
beginning.

1. The button and the label work only when the issue is in the block state and has no live conversation.
   In the other states, the worker removes the label, writes a note, and does nothing.
2. The worker discards the earlier work of the issue. It resets the status comment to the start state, with a new
   agent. The issue takes the current version of `.factory`, so a correction of `.factory` reaches
   it. All the limit counts are 0. When no version of `.factory` loads, Start again has no effect.
3. The action `prepare` makes the worktree and the branch again.
4. Exception: when GitHub already merged the pull request of the issue, the issue goes to the `finish` state.
   So the worker never makes the change two times.
5. Exception: when the issue started for another target branch and its branch exists on GitHub, the issue stays
   blocked. See [A started issue with a new target branch](feature-factory.md#a-started-issue-with-a-new-target-branch).

The YAML does not name this move.

### 10.7 What the worker does on a move

An event only moves the issue. But the worker applies these rules on a move. The YAML does not write them.

1. **The label and the status comment.** Each move changes the label `factory:is:<stage>`, and changes the status
   comment.
2. **`previous`.** Each move toward a state with an action that does not wait for you sets `previous`.
3. **The limit.** At the limit, the issue goes to the `then` state, and not into the state.
4. **The reset of the limits.** See section 8.
5. **The moves of `on-any-state`.** `factory:block`, Enter, and a change of the issue text move the issue from
   any state.
6. **`factory:block` stops the action.** See section 10.2.
7. **An Enter stops the action.** See section 10.1.
8. **The moves without an `on` entry.** A refused merge and an unexpected failure move the issue to the
   block state. The note gives the reason.
9. **A change of the code makes the results old.** A fix, a merge with the target branch, and a change in a live
   conversation change the code. The worker then removes the results of the build, the reviews, and the risk
   check. It also removes the approval of the merge.

### 10.8 A new assignee of the issue

The GitHub assignee of the issue decides which factory works on it. See
[More than one factory](multiple-factories.md). When the assignee changes, the factory of the new assignee writes a
new status comment. The issue is then in the start state of the current version of `.factory`.

1. When the branch `factory/issue-<n>` is on GitHub, the new factory continues that branch, and it keeps the pull
   request. The action `prepare` then goes to the first `build` state (see section 6.1).
2. An earlier status comment in a state without an action goes to the block state.
3. An earlier status comment that waits for the approval of a new issue text goes to the text-change state.
4. An earlier status comment that waits for a merge approval keeps its wait. The `merge-gate` event that caused the
   wait selects the state in the new workflow, for example `waits-for-approval`. This needs the pushed branch. After the approval,
   the issue goes to the start state, so the worker makes the worktree from the branch and builds again.
5. The new factory does not keep a wait in another `approval` state, which no `merge-gate` state enters. It
   continues from the start state.
6. The new factory does not keep a wait in a state with the action `conversation`, because the session stays on
   the earlier machine.

The YAML does not name these moves.

## 11. The status comment

The status comment of the worker on each issue keeps the **record**: the data of the issue. The
record holds the name of the current state, the value of `previous`, and the count of each state with a `limit`. It
also holds the results that the merge gate checks.

### 11.1 Issues of an earlier version

A record of an earlier version of the factory has no commit of `.factory`. It runs with the default workflow of the
jar. The worker converts its old fields, the phase and the wait reason, to a state of the default workflow. For example, the wait
reason `MERGE_NEEDS_APPROVAL` becomes the state `waits-for-approval`.

## 12. The build, the tools, and the target branch

### 12.1 `build`

```yaml
build:
  command: ./mvnw verify
  environment: { LANG: C.UTF-8 }
```

| Key | Required | Description |
|-----|----------|-------------|
| `command` | yes | The command that the action `build` runs in the worktree. |
| `environment` | no | Variables for the build. |

The file `worker.yaml` of each machine can also give `build.environment`, for example `JAVA_HOME`. A value
of the machine replaces a value of `.factory` with the same name.

The build command is the first check of each change. It runs before the reviews. Select a command that obeys these
rules:

- It compiles the program and runs the tests. A command without tests can pass a change that breaks the program.
- It ends with the exit code 0 only when the build and the tests pass. Each other exit code is the event `failed`.
- It ends without the help of a person. The worker gives the command no input. The command has no time limit.
- It does not change the files of the repository, except the files that git ignores. Else, the worker blocks the
  issue.

### 12.2 `claude`

```yaml
claude:
  allowed-tools: [Read, Edit, Write, Glob, Grep, "Bash(git diff*)", "Bash(./mvnw *)"]
```

`allowed-tools` (required, not empty) is the list of tools that the agent can use without a question. The
worker gives the list to `claude` with `--allowedTools`. The format of each item is the format of `claude`,
for example `Bash(./mvnw *)`.

The file `worker.yaml` of each machine gives `claude.disallowed-tools`. These tools stay refused, also
when `allowed-tools` names them.

### 12.3 `merge`

```yaml
merge:
  target-branch: main
  required-checks: ["Build and test"]
```

`target-branch` (required) is the branch that the pull requests of the factory go to. The worker never
pushes to the default branch or to a tag directly. It merges a pull request into the target branch.
A [feature factory](feature-factory.md) replaces this value with its feature branch.

`required-checks` (optional) is a list of check run names, for example the name of a job of GitHub Actions.
Before the merge, these check runs must pass on the head commit of the pull request (section 6.7, check 5). A
check run that is not in the list does not count. Without the key, the merge gate reads no check run.

With `required-checks`, the token of the worker needs the permission "Checks: read". A fine-grained token
does not have it by default. When GitHub refuses the read with 403 or 404, the issue goes to the block state.
The reason names the permission.

## 13. How the worker reads `.factory`

With `--definition`, the worker reads a definition folder in place of `.factory`. See section 17.

- At the start of each poll, the worker fetches the default branch in its clone. It reads `.factory` of the
  newest commit with git, never from the worktree of an issue.
- A new issue gets the newest version that loads. Its status comment keeps the commit of that version.
- Each issue runs with the workflow, the prompts, the build, the tools, and the target branch of its own
  version.

### 13.1 When `.factory` does not load

The worker checks `.factory` at each poll. When the newest version does not load:

- The worker keeps the last version that loads. The issues in work continue with their own version.
- The board shows the reason at the top.
- After a restart, the worker reads up to 20 earlier commits of `.factory`, the newest first. It takes the first
  one that loads.
- When no version loads, the worker takes no new issue.

## 14. The rules of the loader

The loader refuses a definition that breaks one of these rules. Each message starts with `factory.yaml: `.
When the error is in a state or a key, the message names it.

| Rule | Example message |
|------|-----------------|
| 1. `version` is `1` or `2`. No key is unknown, at each level. | `factory.yaml: version 3 is not supported`<br>`factory.yaml: the state build has the unknown key step` |
| 2. `start` exists, and its action is `prepare`. A state with `finish` exists. When a state has `merge-gate` or `retrospective`, a state with `build` exists. | `factory.yaml: the start state build has the action build; it needs the action prepare`<br>`factory.yaml: no state has the action finish`<br>`factory.yaml: the state merge has the action merge-gate, but no state has the action build; the action build pushes the branch and opens the pull request` |
| 3. Each action type is in one state at most, except `approval`. | `factory.yaml: the states build and build-again both have the action build; an action other than approval is in one state at most` |
| 4. Each state has a `stage` or a `condition`. No stage is `queued`. The condition fits the action (section 9). | `factory.yaml: the state build has no stage and no condition`<br>`factory.yaml: the state build has the stage queued, which the factory keeps for new issues`<br>`factory.yaml: the state live needs the condition live` |
| 5. `on-any-state` has `block`, `enter`, and `issue-text-changed`. Each one names a state that exists. The target of `issue-text-changed` has the action `approval`. The target of `enter` has the action `conversation`. The target of `block` is a state with no action. | `factory.yaml: key workflow.on-any-state.enter is missing`<br>`factory.yaml: on-any-state block goes to the state stuck, which does not exist`<br>`factory.yaml: the enter target blocked needs the action conversation`<br>`factory.yaml: the block target build has the action build; the block target must have no action` |
| 6. Each `on` maps each event of the action, and no other event. | `factory.yaml: the state build has no next state for the event failed`<br>`factory.yaml: the state build has the event crashed, but the action build has no such event` |
| 7. Each value of `on` is a state that exists, or `previous`. Each `limit.then` is a state that exists. | `factory.yaml: the state build goes to the state deploy for the event passed, but deploy does not exist`<br>`factory.yaml: the state implement goes to the state stuck at its limit, but stuck does not exist`<br>`factory.yaml: the state implement has the limit then previous; the then of a limit must be a state name` |
| 8. Each state is reachable from `start`, through `on` and `limit.then`. The targets of `on-any-state` count as reachable. | `factory.yaml: no state goes to the state security-scan` |
| 9. From each state, a path goes to the `finish` state. `limit.then` counts as a path. `previous` counts as a path back to each state with an action. | `factory.yaml: the state review has no path to the state done` |
| 10. Each cycle has a state with a `limit`. A cycle through a state that waits for you (a state without an action, or with `approval` or `conversation`) needs no limit. | `factory.yaml: the cycle implement, build has no limit` |
| 11. Each action has exactly the prompts of its type, and each prompt file exists. `resume` is required only when the workflow has an entry without findings into the `coding` state (section 6.2). | `factory.yaml: the state implement needs the prompt fix`<br>`factory.yaml: the state implement: prompt file prompts/fix.md does not exist`<br>`factory.yaml: the state implement needs the prompt resume, because the state risk goes to it with the event assessed` |
| 12. Each prompt uses only the placeholders of its prompt (section 7). | `factory.yaml: the prompt prompts/fix.md of the state implement has the placeholder {{isue}}; the prompt fix knows only {{findings}}` |
| 13. `build.command`, `claude.allowed-tools`, and `merge.target-branch` are present. | `factory.yaml: key build.command is missing` |
| 14. Each limit is in its state. The format has no root key `limits`. | `factory.yaml: unknown key limits` |

The loader also refuses these values:

- A `limit.entries` that is not a whole number of 1 or more:
  `factory.yaml: key workflow.states.implement.limit.entries must be an integer of 1 or more`.
- An unknown `mode` of `merge-gate`: `factory.yaml: the state merge has the unknown mode yolo`.
- A stage name or a review name with characters other than small letters, digits, and hyphens.
- A stage name with more than 39 characters.
- A `merge.required-checks` that is not a list of texts, has an empty name, or has the same name two times:
  `factory.yaml: key merge.required-checks has the name build two times`.
- The state name `previous`: `factory.yaml: the state name previous is reserved`.

## 15. The default workflow

The default workflow is the `factory.yaml` of the jar, in
[`src/main/resources/factory/`](../src/main/resources/factory/). It has four reviews and a risk check. It
merges a small change with a low risk automatically.

```yaml
version: 2
workflow:
  start: prepare
  on-any-state: { block: blocked, enter: live, issue-text-changed: text-changed }
  states:
    prepare:
      stage: in-progress
      action: { type: prepare }
      on: { done: implement }
    implement:
      stage: in-progress
      action:
        type: coding
        prompts: { implement: prompts/implement.md, fix: prompts/fix.md, continue: prompts/continue.md }
      limit: { entries: 3, then: blocked }
      on:
        changed: build
        no-change: blocked
        question: live
        conflict-left: implement
        failed: blocked
    build:
      stage: in-progress
      action: { type: build }
      on: { passed: review, failed: implement }
    review:
      stage: in-review
      action:
        type: reviews
        prompts:
          correctness: prompts/review-correctness.md
          security: prompts/review-security.md
          architecture: prompts/review-architecture.md
          quality: prompts/review-quality.md
      limit: { entries: 10, then: blocked }
      on: { approved: risk, rejected: implement }
    risk:
      stage: in-review
      action: { type: risk, prompts: { risk: prompts/risk.md } }
      on: { assessed: merge }
    merge:
      stage: in-review
      action: { type: merge-gate, mode: risk }
      on:
        merged: done
        needs-approval: waits-for-approval
        needs-new-reviews: build
        conflict: implement
        factory-changed: factory-change-approval
    waits-for-approval:
      condition: waiting
      action: { type: approval }
      on: { approved: merge }
    factory-change-approval:
      condition: waiting
      action: { type: approval }
      on: { approved: merge }
    text-changed:
      condition: waiting
      action: { type: approval }
      on: { approved: previous }
    live:
      condition: live
      action: { type: conversation }
      on: { continue: previous, changed: build }
    blocked:
      condition: blocked
      on: { continue: previous }
    done:
      stage: done
      action: { type: finish }
build:
  command: ./mvnw verify
  environment: { LANG: C.UTF-8 }
claude:
  allowed-tools: [Read, Edit, Write, Glob, Grep, "Bash(git status*)", "Bash(git diff*)", "Bash(git log*)",
                  "Bash(git show*)", "Bash(./mvnw *)", "Bash(mvn *)"]
merge:
  target-branch: main
repositories: []
```

The loader rules accept this workflow:

- The cycles `implement` and `build`, `implement` and `review`, and the cycle of `implement` to itself go
  through `implement`, which has a limit.
- The cycle `merge`, `build`, `review`, `risk` goes through `review`, which has a limit.
- The cycles through `waits-for-approval`, `factory-change-approval`, `text-changed`, `live`, and `blocked`
  wait for you.

## 16. Other workflows

A workflow without reviews and without risk, with an automatic merge. The state `build` has a limit, because
the cycle `build`, `merge` has no other state with a limit (rule 10).

```yaml
version: 2
workflow:
  start: prepare
  on-any-state: { block: blocked, enter: live, issue-text-changed: text-changed }
  states:
    prepare: { stage: doing, action: { type: prepare }, on: { done: code } }
    code:
      stage: doing
      action: { type: coding, prompts: { implement: prompts/implement.md, fix: prompts/fix.md, continue: prompts/continue.md } }
      limit: { entries: 5, then: blocked }
      on: { changed: build, no-change: blocked, question: live, conflict-left: code, failed: blocked }
    build:
      stage: doing
      action: { type: build }
      limit: { entries: 10, then: blocked }
      on: { passed: merge, failed: code }
    merge:
      stage: doing
      action: { type: merge-gate, mode: auto-merge }
      on: { merged: done, needs-approval: approval, needs-new-reviews: build, conflict: code, factory-changed: approval }
    approval: { condition: waiting, action: { type: approval }, on: { approved: merge } }
    text-changed: { condition: waiting, action: { type: approval }, on: { approved: previous } }
    live: { condition: live, action: { type: conversation }, on: { continue: previous, changed: build } }
    blocked: { condition: blocked, on: { continue: previous } }
    done: { stage: done, action: { type: finish } }
build:
  command: ./mvnw verify
claude:
  allowed-tools: [Read, Edit, Write, Glob, Grep, "Bash(./mvnw *)"]
merge:
  target-branch: main
```

A review state that runs up to ten times, with one security review only. Put it between `build` and `merge`
of a workflow:

```yaml
    review:
      stage: review
      action: { type: reviews, prompts: { security: prompts/review-security.md } }
      limit: { entries: 10, then: blocked }
      on: { approved: merge, rejected: code }
```

## 17. A definition outside the repository

You can keep the definition in a definition folder outside the repository. Give the folder with the option
`--definition` of `run`:

```
rossumworks run --definition <folder>
```

With the jar, write `java -jar rossumworks-<version>.jar` in place of `rossumworks`.

The definition folder has the same content as `.factory`: `factory.yaml` and the prompt files. It does not need
git. Without `--definition`, the worker reads `.factory` of the default branch. The worker refuses a value of
`--definition` that is empty or that starts with `--`.

### 17.1 The versions

At the start of each poll, the worker reads the definition folder. When the content changes, the worker makes a
new version: a local version. A local version is `local:` and the 64 characters of the SHA-256 hash of the
content. The board shows a short form, for example `local:8be41d0`.

The worker keeps each version that loads as a definition copy in `<work folder>/definitions/<hash>/`. The
status comment of an issue keeps its version. The issue reads its definition from its copy, never from the
definition folder. So an edit of the folder reaches only the new issues. To give an edit to an issue in the block
state, use Start again (section 10.6).

The worker never deletes a definition copy.

### 17.2 When the definition folder does not load

- The worker keeps the last version that loads, and the board shows the reason at the top.
- After a restart, the worker takes the newest definition copy that loads. The newest copy is the copy with the
  newest modification time. A copy keeps the time of its first write, also when the same content comes back
  later.
- When no version loads, the worker takes no new issue.

A file that is not valid UTF-8 is an error of the definition. The definition then does not load.

A symbolic link below the definition folder is an error. The worker cannot read the folder, so it keeps the
current version. At the start, it then takes the newest definition copy that loads. The worker reads the folder
again at each poll. When you remove the link, the worker loads the folder again.

The worker skips each hidden entry, for example `.git`, at each level. So you can keep the definition folder in a
git repository: a commit does not make a new version, and the copies do not contain `.git`. A prompt file cannot
be a hidden entry.

### 17.3 An edit that is not complete

The worker can read the folder while your edit is not complete. When the content that is not complete loads,
new issues can start with it. To prevent this, give `--definition` a symbolic link that points to the definition
folder. Do these steps for each edit:

1. Copy the definition folder to a new folder.
2. Edit the files in the new folder.
3. Point the link to the new folder, for example with `ln -sfn <new folder> <link>`.

The worker reads the folder of the link. When the worker reads the link at the moment of the change, it cannot
read the folder. It then keeps the current version for one poll.

### 17.4 The checks of the status comment

A person with write access to the repository can edit the status comment. So the worker checks the version of
each record:

| Mode of the worker | Version in the record | What the worker does |
|---|---|---|
| Without `--definition` | A commit | It uses the commit when the commit is on the default branch. |
| Without `--definition` | A `local:` version | It blocks the issue. |
| With `--definition` | A `local:` version | It uses the version when its definition copy exists. |
| With `--definition` | A commit | It blocks the issue. |
| Both | No version | It uses the built-in definition. |

When another person takes over the issue, their factory writes a new record with its own current version. See
[More than one factory](multiple-factories.md). When the same account runs the worker on a machine without the
definition copy, the worker blocks the issue.

#### Continue with the current definition

When the definition of an issue does not load, the worker blocks the issue, and the note tells you what to do.
You have two ways to continue:

- **Continue keeps the work.** Push the button Continue of the card, or add the label `factory:continue`. The worker then uses its current definition
  for the issue, and writes the new version in the record. The state of the issue must exist in the current
  definition. If it does not exist, the issue stays blocked, and the note tells you to use `factory:start-again`.
- **Start again discards the work.** Add the label `factory:start-again`.

Push Continue only when the current definition fits the issue. The worker does not compare the two definitions.
For example, the current definition can have another build command or other reviews.

#### An issue without a worktree on this machine

An issue can come from another machine or another work folder. Then this machine has no worktree for it. When
the issue must run an action after `prepare`, the worker makes the worktree again:

- If GitHub has the branch `factory/issue-<number>`, the worker moves the issue to the start state, and makes the
  worktree from this branch. Then it goes to the first state with `build`, and builds and reviews the change
  again. The build removes an earlier approval, so the merge needs a new approval. A workflow without a `build`
  state continues with the event `done` of the start state.
- An issue that waits for the merge approval stays in its wait, and the worker runs nothing. After your approval,
  the worker moves the issue to the start state, as above.
- If GitHub does not have the branch, the worker blocks the issue. Add the label `factory:start-again`.

With `--definition`, a pull request that changes `.factory` still ends with the event `factory-changed`, and the
merge needs your approval. The worker does not use that `.factory`. A change of the definition folder never gives
`factory-changed`, because the folder is not in the repository.
