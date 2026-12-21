# Design: pause the collection of new issues

## Intent

The owner wants the factory to finish the issues on its board and to collect no new issue. Today, only **Stop**
keeps new issues away, and it also stops the work on the board. So the board gets a second control. It pauses the
collection only.

## Goals

1. One click on the board pauses the collection, and one click resumes it.
2. While the collection is paused, the factory works on all the cards of its board as usual.
3. The setting stays after a restart of the worker.
4. The header is easy to read and to use on a phone, on a tablet, and on a very wide screen.

## Non-goals

- No new key in `worker.yaml`, and no new command or label.
- No change to the effect of **Stop** and **Start**.
- No new layout for the columns and the cards.

## Terms

The glossary gets these two terms:

- **collection**: the step where the worker takes a new issue. It assigns the issue to its account, writes the
  status comment, and shows the card in Queued.
- **new issue**: an issue with the label `factory` on which this factory has no record.

## Behavior

While the collection is paused:

| Issue | Effect |
|---|---|
| A new issue without an assignee | The worker does not assign it, writes no comment, and shows no card. Another factory can take it. |
| A new issue that a person assigns to the account of the worker | The worker writes no comment and shows no card. The assignee stays. |
| An issue with a record of another factory only | The same as a new issue: no takeover. If a card already waits for a free slot, it goes away. |
| A card in Queued | It starts when a slot is free. |
| Any other card | It continues. Approve, Block, Enter, Continue, and Start again work as usual. |

**Resume** asks for an early poll. The worker collects the waiting issues in about 2 seconds, if no other factory
took them first. The key `only-assigned-issues` still applies: with `true`, the default, the worker collects only
the issues that are assigned to its account.

With `only-assigned-issues: true`, the worker writes a log line for a new issue without an assignee: "Assign it to
... to start the work." While the collection is paused, the worker does not write this line, because it is not true.

The two controls are independent:

| Factory | Collection | Result |
|---|---|---|
| Running | On | The worker collects new issues and works on the cards. |
| Running | Off | The worker works on the cards only. |
| Stopped | On | Nothing starts. After **Start**, the worker collects new issues. |
| Stopped | Off | Nothing starts. After **Start**, the worker works on the cards only. |

A click in the middle of a poll can leave an issue with the worker as assignee and without a record. The worker
collects this issue after **Resume**. **Stop** has the same limit today.

## Approaches

| Approach | Trade-off |
|---|---|
| A. A separate class `CollectionSwitch` with its own marker file | One small class more. Each switch has one responsibility, and the two settings stay independent. |
| B. A third mode in `FactorySwitch` | Fewer classes. One value cannot hold "stopped and paused", so **Start** loses the pause. |
| C. A pause of the start of the queued cards, as the earlier "Pick up" pause | The issues still get an assignee and a comment. This does not stop the collection. |

This design uses A.

## Components

- `board/CollectionSwitch`: holds the setting. Methods: `isPaused`, `pause`, `resume`. The marker file is
  `<work folder>/collection-paused`. When the file cannot change, the setting does not change.
- `worker/Worker`: one method tells if the worker collects new issues: the factory is not stopped, and the
  collection is not paused. The three checks for a new issue use it: the claim, the takeover, and the intake into
  Queued. The checks that start or continue a card still use only `FactorySwitch`.
- `web/PageActions`: gets `pauseCollection` and `resumeCollection`. Both update the open pages at once.
- `web/SwitchHandler`: the new name of `FactorySwitchHandler`. It gets its paths and their actions, so it also
  serves `POST /collection/pause` and `POST /collection/resume`. The login check, the origin check, and the error
  answers stay the same.
- `web/PageModel` and `web/PageModelSource`: carry the setting to the page.
- `web/BoardPage` and `page.css`: show the control and the notice.
- `Main`: creates the switch, and gives it to the worker and to the page.

## The header

A new group at the right end of the header holds the two controls. The collection control comes first, and the
factory state stays in the top right corner.

| Collection | Text | Button | Color |
|---|---|---|---|
| On | New issues: On | Pause | Neutral |
| Off | New issues: Off | Resume | Yellow |

The text always tells the state, so the color is not the only sign. While the collection is off, this notice shows
below the header: "The collection of new issues is paused. The cards on the board continue." If the factory is
stopping or stopped, the second sentence does not show, because it is not true.

### Narrow and wide screens

- **Wider than 800 px:** the two controls are side by side at the right end. If the header has no space for them,
  the group goes to its own row and stays at the right.
- **800 px or less:** the group has its own row, with the full width. The two controls share the row.
- **When two controls do not fit in one row:** they go one under the other, each with the full width.
- **Touch:** on 800 px or less, each of the two buttons has a height of 44 px or more.
- **Very wide:** the controls keep their natural width and do not stretch.
- At no width does the header cause a horizontal scroll of the page, or cut a text. A long repository name breaks
  into more lines.

800 px is the limit that the page already uses for a phone.

## Errors

If the marker file cannot change, the page shows "The action failed. See the log of the worker." The log gives the
reason. The setting stays as it was.

## Tests

- `CollectionSwitchTest`: the default, pause, resume, a restart, and a marker file that cannot change.
- `WorkerTest`: each row of the behavior table, the four combinations of the two controls, and Resume.
- `WebServerTest`: the two paths, the login, the wrong method, an unknown path, and a failure.
- `BoardPageTest` and `PageModelSourceTest`: the two texts, the buttons, and the notice for each factory state.
- A check in a real browser at the widths 320, 390, 768, 800, 801, 1280, and 2560 px. Each width gets a check with
  the collection on and off, and with a long repository name. It verifies the rules of "Narrow and wide screens".
- `./mvnw verify` passes.

## Documents

- `docs/web-page.md`: a new section "Pause the collection of new issues", the header, and the narrow screen. The
  text about new issues after **Start** gets the condition that the collection is on.
- `docs/glossary.md`: the two new terms.
