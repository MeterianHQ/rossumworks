# History: version 1 of the factory definition

> **This page is history.** It is not how the factory works now. For the current format, see
> [Factory definition](factory-definition.md).

| Release of the factory | Version 1 | Version 2 |
|---|---|---|
| 0.1.0 to 0.10.0 | Its own format | Does not load |
| 0.11.0 and later | Converts the file | Its own format |

In version 1, each state had the key `column`, and no state had the
key `stage` or `condition`. The board showed one column for each `column`, also for `waits-for-you` and `blocked`.

The factory can still read an old file. It converts the file to stages and conditions when it loads it. The board then
shows the badges, the same as for version 2.

## The format

| Key | Required | Description |
|-----|----------|-------------|
| `column` | yes, for each state | The name of the column. The rules for the name of a stage also apply to it. |

## How the factory reads an old file

The factory converts an old file with these rules:

- For a state where the factory works, `column` becomes the `stage`.
- For each other state, the action gives the condition. See
  [Factory definition, section 9](factory-definition.md#9-the-stages-the-conditions-and-the-labels).
- The GitHub label of each state is `factory:is:<column>`, also for a state with a condition.

The loader gives these messages for `column`:

- `factory.yaml: the state build has no column`
- `factory.yaml: the state build has the column queued, which the factory keeps for new issues`
- `factory.yaml: the state build has the unknown key stage`

## The default workflow of version 1

```yaml
version: 1
workflow:
  start: prepare
  on-any-state: { block: blocked, enter: live, issue-text-changed: text-changed }
  states:
    prepare:
      column: in-progress
      action: { type: prepare }
      on: { done: implement }
    implement:
      column: in-progress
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
      column: in-progress
      action: { type: build }
      on: { passed: review, failed: implement }
    review:
      column: in-review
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
      column: in-review
      action: { type: risk, prompts: { risk: prompts/risk.md } }
      on: { assessed: merge }
    merge:
      column: in-review
      action: { type: merge-gate, mode: risk }
      on:
        merged: done
        needs-approval: waits-for-approval
        needs-new-reviews: build
        conflict: implement
        factory-changed: factory-change-approval
    waits-for-approval:
      column: waits-for-you
      action: { type: approval }
      on: { approved: merge }
    factory-change-approval:
      column: waits-for-you
      action: { type: approval }
      on: { approved: merge }
    text-changed:
      column: waits-for-you
      action: { type: approval }
      on: { approved: previous }
    live:
      column: waits-for-you
      action: { type: conversation }
      on: { continue: previous, changed: build }
    blocked:
      column: blocked
      on: { continue: previous }
    done:
      column: done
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

## Change a file to version 2

1. Upgrade each factory of the repository. A factory of the release 0.10.0 or earlier does not load version 2.
2. Change `version: 1` to `version: 2`.
3. In each state where the factory works, change the key `column` to `stage`.
4. In each other state, replace the key `column` with its `condition`. See
   [Factory definition, section 9](factory-definition.md#9-the-stages-the-conditions-and-the-labels).

For example, this state of version 1:

```yaml
    live:
      column: waits-for-you
      action: { type: conversation }
      on: { continue: previous, changed: build }
```

becomes this state of version 2:

```yaml
    live:
      condition: live
      action: { type: conversation }
      on: { continue: previous, changed: build }
```

With version 2, the label of a state with the condition `waiting` or `live` is always `factory:is:waits-for-you`. The
label of the condition `blocked` is always `factory:is:blocked`. A column name of your own for these states goes away.
