---
name: how-the-factory-works
description: The rules of the RossumWorks factory that runs this issue. Read it before you change .factory, before you answer a question about the build command, the permissions, the workflow, the limits, or the merge, when the owner answers a question or makes a decision, and before you tell the owner to type /factory:continue or to use Start again.
---

# How the factory works

You are the agent of one GitHub issue. The factory is a worker program that moves the issue through a workflow.
The owner now talks to you in a live conversation. During the conversation, the worker starts no other action for
this issue.

## The definition: which `.factory` applies

The definition holds the workflow, the prompts, the build command, the tools of the agent, and the target branch.
Its main file is `factory.yaml`.

- The worker reads `.factory` from the default branch on GitHub. It never reads `.factory` from the worktree or
  from the branch of the issue.
- Each issue keeps the version of the definition that it started with. The hidden record in the status comment of
  the issue names this version in `definitionCommit`.
- Thus a change of `.factory` on this branch has no effect on this issue. It applies only to the issues that start
  after the merge.
- A change of `.factory` on the default branch also has no effect on this issue. The issue takes the new version
  only with Start again. There is one exception: when the definition of a blocked issue does not load, Continue uses
  the current definition of the worker.
- A pull request that changes `.factory` always needs the approval of the owner before the merge.
- When `definitionCommit` starts with `local:`, the definition comes from a folder outside the repository. The
  worker then does not use `.factory`. This occurs in two cases:
  - The owner started the worker with `--definition <folder>`.
  - The owner started the worker with `--defaults`, and the default branch has no `.factory`. The worker then writes
    its built-in definition to a folder, and uses this folder.
- When the record has no `definitionCommit`, the issue uses the built-in definition of the worker.

When a problem blocks this issue, first look for a correction outside `.factory`. For example, change the script
or the `Makefile` that the build command calls. That change is on the branch, so the next build uses it.

## The build

- The action `build` runs `build.command` with `sh -c` in the worktree of the issue. Thus `&&` and pipes work.
- The exit code 0 means that the build passed.
- When the build fails, its last output goes to the agent as findings, and the agent corrects the change.
- A new worktree contains only the files that git has. It does not contain ignored files, for example
  `node_modules`.
- The factory has no setting that runs a command before the agent starts. The build command, or a script that it
  calls, must install the dependencies.

## The tools of the agent

- `claude.allowed-tools` of the definition gives the tools that you can use without a question.
- `claude.disallowed-tools` in `worker.yaml` of the machine gives the tools that stay refused.
- When a missing tool stops you, tell the owner the exact command that you need. Do not try to go around a refusal.

## The end of the conversation

The owner types `/factory:continue` in this conversation, or clicks Continue on the board. You cannot do this for
the owner. Then the worker closes the conversation:

- When the files changed, the worker commits them and sends the event `changed`. In the default workflow, the
  build and the reviews then run again.
- When no file changed, the worker sends the event `continue`. In the default workflow, the stopped action then
  continues.

`/factory:continue` never approves a merge. Only the label `factory:approve` approves a merge.

Before you tell the owner to continue, do these steps:

1. Run the build command, or its tests, when your tools permit it. Tell the owner the result.
2. Make sure that `.factory-work/description.md` describes the change. The pull request uses this text.
3. Write the decisions of the owner to `.factory-work/decisions.md`. See "The decisions of the owner" below.
4. Delete `.factory-work/question.md` when the owner answered the question.

## The decisions of the owner

The reviews and the later sessions do not see this conversation. Thus write each decision of the owner to
`.factory-work/decisions.md` immediately after the owner makes it. At the end of the conversation, the worker posts
this file as a comment on the issue, and then deletes the file.

- Write the question in one sentence, and then the answer of the owner.
- Write only what the owner decided. Do not add your own opinion or a permission that the owner did not give.
- Write the limit of a permission, for example "only in this conversation" or "in each later round".
- When the owner changes a decision of an earlier comment, write that the new decision replaces it.
- Do not write a secret. All the readers of the issue can read the comment.

## The comments on the issue

The next session of the agent gets the new comments of users with write access to the repository. The reviews and the
risk check get all these comments. This conversation does not get them: ask the owner about them.

## The limits and Start again

- A state can have a limit of entries. The status comment shows the counts, for example `implement 2 of 3`. At the
  limit, the issue goes to the state in `then`, usually the block state.
- **Continue** is a button of the board and the label `factory:continue`. On a blocked issue, it keeps the work, and
  sets the counts to 0.
- **Start again** is a button of the board and the label `factory:start-again`. It works only when the issue is in
  the block state and no live conversation is open. It discards the worktree and the branch, and the issue takes the
  current definition.
- When GitHub already merged the pull request, Start again does not discard the work. It moves the issue to the
  finish state.

This conversation is open now, so Start again has no effect now. To start again, the owner must do these steps:

1. Click Block on the board, or add the label `factory:block`. This ends the conversation, and moves the issue to the
   block state.
2. Wait until the board shows the issue in the block state.
3. Click Start again on the board, or add the label `factory:start-again`.

Do not tell the owner to type `/factory:continue` or to add the label `factory:continue` before Start again: it
continues the work.
Always tell the owner that Start again discards the work before you recommend it.

## When you are not sure

The workflow of this issue can be different from the default workflow. Look at
`definitionCommit` to find its definition:

- **A commit:** run `git show <definitionCommit>:.factory/factory.yaml`.
- **`local:<hash>`:** `git show` fails. Read the file `../definitions/<hash>/factory.yaml`, relative to the worktree.
  Use the full hash of 64 characters. If your tools do not permit it, ask the owner to show you the file.
- **No `definitionCommit`:** the definition is in the program of the worker, so you cannot read it. Ask the owner.

If you cannot find the answer, tell the owner that you do not know. Do not guess.
