# Issues and labels

This page tells how you give an issue to the factory, and how you control the work on an issue with the labels.
The buttons of the board add the same labels. See [Web page](web-page.md).

## Give an issue to the factory

1. Assign the issue to the GitHub account of the token of the worker.
2. Add the label `factory` to the issue.

At its next poll, the worker writes the status comment on the issue. Then the issue follows the
[workflow](../README.md).

The worker does not touch a new issue without an assignee. It writes one line about the issue in its output. To let
the factory also take these issues, set `only-assigned-issues: false`. See [Configuration](configuration.md).

While the [collection is paused](web-page.md#pause-the-collection-of-new-issues), the worker takes no new issue and
writes nothing about it.

While a feature issue is open, only its [feature factory](feature-factory.md) takes its direct sub-issues.

The factory needs no GitHub Project. An issue that is assigned to another person gets no work. See
[More than one factory](multiple-factories.md).

## The labels

The worker creates its labels in your repository at its first poll. A feature factory creates the label
`factory:feature` at its start.

| Label | What it tells the factory |
|---|---|
| `factory` | Work on this issue. |
| `factory:approve` | Approve the merge, or accept a new text of the issue. You can add it before the issue waits for you. See the warning below. |
| `factory:block` | Stop the running action at once, and move the issue to the [block state](glossary.md). |
| `factory:enter` | Open the live mode on this issue. See [Live mode](live-mode.md). |
| `factory:continue` | Continue a blocked issue and keep the work, or end the live conversation. See "Continue or start again" below. |
| `factory:start-again` | Discard the earlier work of a blocked issue, and start the issue again from the beginning. |
| `factory:feature` | This issue is a feature issue. No factory takes it. Its direct sub-issues are for a [feature factory](feature-factory.md). |
| `human` | Do not touch this issue. See "The label `human`" below. |
| `factory:is:<stage>` | Only for display: the [stage](glossary.md) of the issue, for example `factory:is:in-review`. For a [stopped card](web-page.md#the-stopped-cards), the board shows a badge in the column where the work stopped, but the label is `factory:is:waits-for-you` or `factory:is:blocked`. |

The worker creates the label of a stage at its first use. The state of the issue is in the status comment. The worker removes the labels `factory:status:<name>` of an
earlier version of the factory.

> **Warning.** The label `factory:approve` also works before the issue waits for you. If you add it during the
> reviews, it approves the merge in advance. This includes a pull request that changes `.factory`. The reviews
> must still approve the change. When a later build passes, the worker removes the label, because the approval was
> for the earlier change.

### Continue or start again

There are two ways to continue a blocked issue:

- **Continue keeps the work.** In the default workflow, the issue continues in the action where it stopped.
  Use the button Continue of the board, or add the label `factory:continue`. With the subscription, you can also
  open a live conversation, and type `/factory:continue` there.
  When the definition of the issue does not load, Continue uses the current definition of the worker. See
  [Continue with the current definition](factory-definition.md#continue-with-the-current-definition).
- **Start again discards the work.** The worker resets the status comment, removes the worktree, resets the
  branch, and starts a new agent. The issue uses the current version of `.factory`. An open pull request stays
  open and gets the new commit. If GitHub merged the pull request, the issue moves to Done, so the change does
  not run again. For an issue that started for another target branch, delete its branch first. See
  [A started issue with a new target branch](feature-factory.md#a-started-issue-with-a-new-target-branch).

### The label `factory:continue`

The label does the same as the button Continue. It is also for an agent that controls the factory and has access to
GitHub only. It works with the subscription and with the API key provider.

- On a blocked issue, the issue continues and keeps its work.
- In a live conversation, the label ends the conversation, as `/factory:continue` does.
- The worker removes the label when it accepts the request. Thus one label gives one continue.
- When no slot is free, or while the factory stops, the label stays and the request waits. The card shows the reason.
- When the issue does not wait for a continue, the worker removes the label, and the label has no effect.
- The labels `factory:block`, `factory:enter`, and `factory:start-again` win. The worker then removes the label
  `factory:continue`.
- The label is never a merge approval. Only the label `factory:approve` approves a merge.

## Who can add a label

The factory does not check who adds a label. It acts on each [request label](glossary.md) that it finds on an issue:
`factory`, `factory:block`, `factory:enter`, `factory:approve`, `factory:continue`, and `factory:start-again`. GitHub
controls who can add a label: usually only an account with triage access or more. Neither `.factory` nor `worker.yaml` has a
list of accounts.

> **Warning.** Two other paths add labels. With them, an account without triage access can give work to the
> factory:
>
> - An issue template or an issue form with `labels:` adds its labels for each author of an issue.
> - A GitHub Actions workflow adds labels with its own token.
>
> Do not put `factory` or a `factory:` label in an issue template, an issue form, or a GitHub Actions workflow.

## The label `human`

An issue with the label `human` is only for a person. The factory does not take the issue, also when it has
the label `factory`. The factory does not assign the issue, writes nothing on it, and shows no card for it.

An action that runs when the label comes continues to its end. Then the factory starts no next action. To stop
the running action at once, add the label `factory:block`. To give the issue back to the factory, remove the
label `human`.

## Use the factory from the GitHub app

You can control the factory from the GitHub app, for example on a phone, without the board. You use the labels
and the comments of the issue.

| To do this | Do this in the GitHub app |
|---|---|
| Give an issue to the factory | Assign the issue to the GitHub account of the token. Then add the label `factory`. |
| Follow the issue | Read the status comment. It shows the state and the newest note. The label `factory:is:<stage>` shows the stage, for example `factory:is:waits-for-you`. |
| Approve the merge | When the issue has the label `factory:is:waits-for-you`, read the pull request. Then add the label `factory:approve`. |
| Accept a new text of the issue | When you change the text, the issue waits for you. Add the label `factory:approve`. |
| Block the issue | Add the label `factory:block`. |
| Continue a blocked issue | Add the label `factory:continue`. This label keeps the work. |
| Start a blocked issue again | Add the label `factory:start-again`. This label discards the work. See "Continue or start again" above. |

### Answer a question and continue, with the subscription

- **Answer a question of the agent.** The worker writes the question and the link of the live conversation in
  comments on the issue. Open the link, and answer the question. Then type `/factory:continue`, or add the label
  `factory:continue`.
- **Talk to the agent of a blocked issue.** Add the label `factory:enter`. The worker writes the link of the live
  conversation in a comment. Open the link, and type `/factory:continue`. The conversation opens only when a
  slot is free.

See [Live mode](live-mode.md), section "A label that you add on GitHub". To continue a blocked issue without a
conversation, add the label `factory:continue`.

### What is not possible with an API key

The API key provider has no live mode. See [Providers](providers.md#no-live-mode).

- The worker refuses the label `factory:enter`.
- A question of the agent blocks the issue with a note.
- The label `factory:start-again` discards the work. The new agent reads only the title and the text of the
  issue. Thus, to give an answer to the agent, write it in the text of the issue first.

### The notifications of the GitHub app

The GitHub app shows the notifications that GitHub sends. See "Notifications" below. When the token belongs
to you, GitHub sends you no notification for a question or for a link. Then look at the issue and its labels.

## Notifications

The comments of the worker mention nobody.

- When the token belongs to you, GitHub sends you no notification for these comments.
- With a separate GitHub account for the worker, you get a notification only for the issues that you watch.
  Assign the issues to the account of the worker.

## The language of the agents

Each `claude` session of an issue gets this extra system prompt:

> When you write to a human, write in Simplified Technical English (ASD-STE100): short sentences, active voice,
> simple tenses, and one word for one thing.

This applies to the questions, the descriptions of the pull requests, and the live conversations. It applies also when your
repository has no such rule in its `CLAUDE.md`.
