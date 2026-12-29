# Events

The worker writes a log of what it does to the file `<work folder>/events.jsonl`. Each line of this log is a **log
event**. A log event is not the same as the event of an action, which the workflow uses. This page tells how you
read the file, and what each log event contains.

The file is for a program that watches the factory, for example a script or a Claude Code session. It is
separate from the log of the worker.

To see the newest log events as a person, open the console page of the board.
See [Web page](web-page.md#the-console-page).

## The file

- The file uses the JSON Lines format: each line is one complete JSON object for one log event.
- The worker writes each line in one write operation, so a reader never sees half a line.
- The file keeps the lines of the earlier runs, so a reader finds the history after a restart.
- The file has no secret and no prompt text.
- A failure to write the file does not stop the worker. The log of the worker gets a warning.
- The worker does not rotate the file.

To watch the file, use `tail -F` and a filter on the field `type`, for example:

```
tail -F <work folder>/events.jsonl | jq -c 'select(.type == "move" or .type == "blocked")'
```

## The fields

Each line has the fields `time` (UTC, ISO 8601) and `type`. Each line of an issue also has the field `issue`.
The other fields depend on the type:

| `type` | When | Fields |
|---|---|---|
| `worker` | The worker starts or stops. | `event` (`start`, `stop`), `version`, `repository` |
| `move` | An issue moves to a state. | `from`, `event`, `to`, `stage`, `entries` |
| `action-end` | An action ends. | `state`, `action`, `result`, `duration_s`, and the fields of the action |
| `pr` | The factory opens or merges a pull request. | `event` (`opened`, `merged`), `url`, `commit` (for `merged`, when the worker knows it) |
| `blocked` | An issue goes to the [block state](glossary.md). | `reason` |
| `question` | The agent asks you a question. | `first_line` |
| `cost` | A phase of a `claude` session ends with a cost. | `action`, `cost_usd`, `session`, `session_total_usd`, `paid` |
| `wait` | The worker waits for a limit. | `reason` (`github rate limit`, `usage limit`, `daily budget`), `until` (UTC) |

More about some fields:

- **`stage`:** the stage of the new state. The release 0.10.0 and earlier wrote it as `column`, so an old line can have
  that name.
- **`move`:** the worker can move an issue without an event of an action, for example at a limit or at a block. Then
  the line has no field `event`. The field `entries` gives the count and the limit of each state with a limit, for example
  `{"implement": "1/3", "review": "0/10"}`. An entry counts when the action of the state starts.
- **`action-end`, `result`:** the event of the action. It is `blocked` when the action blocks the
  issue. It is `moved` when the action moves the issue without an event. It is `error` when the action fails with
  an exception. An action that waits, for example for the usage limit, writes no line.
- **`action-end`, `duration_s`:** the time of the last run of the action, in seconds. An action that waits for
  you, for example an approval, runs at each poll, so its `duration_s` is near 0. It is not the time of the wait.
- **`cost`, `cost_usd`:** the cost of one phase. From version 2.1.277, `claude` reports the total cost of the session,
  also for its earlier phases. The worker writes this total in `session_total_usd`, and the difference from the
  earlier total in `cost_usd`. An older version reports only the cost of the phase. Then the line has no
  `session_total_usd`. A phase that ends without a result writes no line. When the session continues, the next line can
  include the cost of that phase.
- **`cost`, `paid`:** `true` with an API key. It is `false` with the subscription: then the cost is an estimate at the
  prices of the API, and you do not pay it.
- **`blocked` and `question`:** the field has only the first line of the note or of the question.
- **`worker`:** each `stop` line follows a `start` line. A worker that stops before its first poll writes no line.
  At the stop, the worker waits for the issues in work until a timeout. An issue that does not end in the timeout
  can write a line after the `stop` line.

### The fields of each action

| `action` | Fields of `action-end` |
|---|---|
| `coding` | `prompt` (`implement`, `fix`, `continue`, `resume`), when the action runs an agent session |
| `build` | `exit_code`, when the build command ends by itself |
| `reviews` | `reviews`: one object for each review, for example `{"correctness": {"verdict": "approve", "findings": 0}}` |
| `risk` | `risk`, `small`, `reasons` (the first reason only) |
| `retrospective` | `answers`: `true` when the agent gave answers, else `false` |
| `merge-gate` | `reason`, for the events `needs-approval` and `factory-changed`. See [Factory definition](factory-definition.md). |

## The statistics

The command `stats` adds up the log events, and prints the time and the cost of each action of each issue:

```
rossumworks stats [--config <file> | --defaults]
```

With the jar, write `java -jar rossumworks-<version>.jar` in place of `rossumworks`. The command finds the work folder in the
same way as `run`. It needs no token and no network, and you can use it while the worker runs. An example:

```
Issue   Action        Runs         Time       Cost        Elapsed
#8      coding           2       6m 55s      $1.50              -
#8      build            1          37s          -              -
#8      total            3       7m 32s      $1.50     1h 00m 00s
All     total            3       7m 32s      $1.50              -
```

- **Time** is the sum of `duration_s`. The actions `conversation` and `approval` wait for you, so the table does not
  show them.
- **Cost** is the sum of `cost_usd`. With the subscription, it is an estimate. The table adds the paid costs and the
  estimates together.
- **Elapsed** is the time from the first to the last log event of the issue. It includes the time that the issue
  waits for you.
- The table does not show the cost of a live conversation separately. The cost of the next `coding` phase can
  include it.
- An earlier version of the factory wrote no action in a `cost` line. The table shows this cost as `unknown`.

## Examples

```
{"time":"2026-11-22T17:20:04Z","type":"pr","issue":39,"event":"opened","url":"https://github.com/octocat/hello-world/pull/43"}
{"time":"2026-11-22T17:20:05Z","type":"move","issue":39,"from":"build","event":"passed","to":"review","stage":"in-review","entries":{"implement":"1/3","review":"0/10"}}
{"time":"2026-11-22T17:31:40Z","type":"action-end","issue":39,"state":"review","action":"reviews","result":"rejected","duration_s":612,"reviews":{"correctness":{"verdict":"approve","findings":0},"security":{"verdict":"reject","findings":2}}}
```

## Repeated lines

The worker writes a line when the thing occurs, before it writes the status comment to GitHub. When the write to
GitHub fails, the worker runs the action again, so a line can repeat. To remove the repeats, compare `issue`,
`type`, and the other fields of the lines.
