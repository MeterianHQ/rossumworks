# Design: take only the issues that are assigned to the owner

## Intent

Today, a factory takes each issue that has the label `factory` and no assignee. When more than one person runs a
factory, the first factory that polls takes the issue. The owner wants a factory that takes only the issues that
are assigned to the account of its token.

## Goals

1. By default, the factory takes a new issue only when the issue is assigned to the account of its token.
2. A key in `worker.yaml` gives the earlier behaviour back.
3. The worker tells the owner why it does not take an issue without an assignee.

## Non-goals

- The label `factory` stays necessary. An assigned issue without the label gets no work.
- There is no key for another login. The owner is always the account of the token.
- `run --defaults` has no option for this key. The owner who needs `false` uses a `worker.yaml`.
- The rules for an issue with more than one assignee do not change.

## The key

| Key | Value | Default |
|---|---|---|
| `only-assigned-issues` | `true`: the factory takes a new issue only when it is assigned to the account of the token. `false`: the factory also takes a new issue without an assignee, and assigns it to the account of the token. | `true` |

- The key is at the top level of `worker.yaml`, and it is optional.
- A value that is not `true` or `false` stops the start of the worker. The message is: "Configuration key
  only-assigned-issues must be true or false."
- `run --defaults` uses `true`.
- The printed configuration shows the key, its value, and its source.

## The behaviour

A **new issue** is an issue that is not in work and that has no status comment of this factory.

| The issue has the label `factory` and | `true` | `false` |
|---|---|---|
| The account of the token as the only assignee | The factory takes it. | The factory takes it. |
| No assignee, and it is new | The factory does not touch it. | The factory assigns it to its account, and takes it. |
| No assignee, and it is not new | The factory assigns it to its account again, and continues. | The same. |
| Only another assignee | The factory does no work on it. | The same. |

"Does not touch" means: no assignment, no status comment, and no card. When the owner assigns the issue to the
account of the token, the next poll takes it.

An issue of an earlier factory can lose its assignee. This factory has no status comment on it, so the issue is new
for this factory. With `true`, it waits until a person assigns it.

A stopped factory does not touch a new issue without an assignee, as today. The key has no effect on this rule.

### A broken status comment

Today, the check of a stopped factory reads a broken status comment as no status comment. The document
`multiple-factories.md` says that an issue with a status comment is not new. The new check follows the document: a
broken status comment also counts. The factory then assigns the issue again, and the existing code blocks it with a
note. This change also applies to a stopped factory.

### The log line

With `true`, a factory that is not stopped writes this line for a new issue without an assignee:

```
The issue #12 has the label factory but no assignee. Assign it to <login> to start the work.
```

- The level is `INFO`.
- The worker writes the line one time for each issue, not at each poll.
- The worker writes the line again after a restart. It also writes the line again when the issue leaves this
  condition and then comes back.

## The code

| Class | Change |
|---|---|
| `FactoryConfiguration` | A new component `boolean onlyAssignedIssues`, and the constant for the default value. |
| `ConfigurationSection` | A new method `findBoolean`. |
| `ConfigurationLoader` | Reads the key. |
| `DefaultConfiguration` | Gives the default value. |
| `ConfigurationReport` | Adds the line of the key. |
| `Worker` | `claimIssue` leaves a new issue without an assignee when the factory is stopped or the key is `true`. |
| `UnassignedIssueNotices` (new) | Remembers the issues that have the log line, so that the line comes one time. |

`IssueClaim` does not change. The decision comes before the claim, in the same place as the rule of the stopped
factory.

### The GitHub requests

For each unassigned issue that is not in work, the worker reads the comments at each poll. It must know if the issue
is new. `HttpGitHubClient.comments` sends conditional requests, as for the other issues.

A failed read of the comments keeps the issue out of work for this poll, as today.

## Alternatives

| Alternative | Why not |
|---|---|
| Filter by assignee in the GitHub query | The worker does not see an issue that moves to another person, so it cannot release the issue correctly. |
| A key in `.factory` | All the factories of the repository share `.factory`. This choice belongs to one person. |
| Stop the work when a person removes the assignee | It needs a new release path, and an accidental edit stops the work. The owner has `factory:block`. |

## The tests

- `ConfigurationLoaderTest`: no key gives `true`; `false` and `true` load; a text value gives the error message.
- `ConfigurationReportTest`: the line shows the value with the source `default` and with the source `worker.yaml`.
- The tests of the default mode: the value is `true`.
- `WorkerTest`, with `true`:
  - The worker does not touch a new issue without an assignee: no assignment, no comment, no card.
  - The worker takes the issue at the next poll after the assignment to its account.
  - The worker assigns a started issue again when the issue loses its assignee.
  - The worker assigns an issue with a broken status comment again, and blocks it.
  - The worker does not take an unassigned issue that has only the status comment of another factory.
- `WorkerTest`, with `false`: the worker assigns a new issue without an assignee, and takes it.
- `UnassignedIssueNoticesTest`: one line for each issue, and a new line after the issue comes back.

Existing tests that use an issue without an assignee set the key to `false`, or assign the issue. The plan selects
one for each test class.

## The documents

- `configuration.md` and `factory.example.yaml`: the new key, the default mode, and the printed configuration.
- `issues-and-labels.md`, `README.md`, and `tutorial.md`: assign the issue to yourself, and add the label
  `factory`. The tutorial also has a row about a card that does not come. This row changes.
- `multiple-factories.md`, `faq.md`, and `web-page.md`: how a factory takes an issue, and an issue that loses its
  assignee.
- `getting-started.md`, `comparison.md`, and `cool-parts.md`: a check, and a change where the text is not correct.

## The upgrade

This change is not compatible with the earlier behaviour. After the upgrade, a new issue with only the label waits
for an assignee. Started issues continue. The release notes of 0.8.0 must tell this, and must give the two solutions:
assign the issues, or set `only-assigned-issues: false`.

Two factories of one repository can have different values. A factory with `false` still takes each new issue without
an assignee.
