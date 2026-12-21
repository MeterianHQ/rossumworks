# Design: the console of the board

## Intent

The board shows where each issue is now. It does not show what changed, when, and why. The worker already writes
this data to `events.jsonl`, but the owner must open a terminal to read it. The owner wants to see the changes of
the factory on the board, as a live list, and only when the owner asks for it.

## Goals

1. A button on the board opens and closes the console. The console is off by default.
2. The console shows the main log events of the factory, one after the other, without a reload of the page.
3. The console shows the history after a restart of the worker.

## Non-goals

- The console has no commands. It only shows data.
- The console has no filter and no search. `events.jsonl` and `jq` do this.
- The console does not show the output of `claude` or of the build.
- There is no key in `worker.yaml` for the console.
- The format of `events.jsonl` does not change.

## What the owner sees

### The button and the panel

- The button **Console** is in the header, to the left of the state of the factory.
- A click opens the panel, and a second click closes it. The panel also has a button to close it.
- The panel is on the right of the board, below the header. It is 25rem wide and has its own scroll. The columns
  use the remaining width, and scroll sideways when the space is short.
- On a screen of 800px or less, the open panel covers the full screen.
- A reload of the same tab keeps the choice. A new tab starts with the console off.
- Without JavaScript, the button does not show, because it cannot work.

### The lines

Each line has the local time, the issue number, and a text. The time is `HH:mm:ss`. A line of an earlier day also
shows the date. The oldest line is at the top, and the newest line is at the end.

| `type` | Text | Color |
|---|---|---|
| `worker` | `Worker started, version 0.8.0`, or `Worker stopped` | Grey |
| `move` | `build → review`, and the event if there is one, for example `passed` | The color of the new column |
| `action-end` | The action, the result, the duration, and the details below | Grey. Red for the results `error` and `blocked` |
| `pr` | `Pull request opened`, or `Pull request merged`, with a link | Green for `merged`, grey for `opened` |
| `blocked` | `Blocked:` and the reason | Red |
| `question` | `Question:` and the first line | Yellow |
| `wait` | `The worker waits:` the reason, and the local time of the end | Yellow |
| `cost` | Does not show. The header shows the cost of today. | |

The details of `action-end` are:

- `build`: the exit code, when it is not 0.
- `reviews`: each review that did not approve, with its number of findings.
- `risk`: the risk.
- `merge-gate`: the reason.

The console skips a line with an unknown type, and a line that it cannot read.

### The scroll

When the end of the list is in view, the panel follows each new line. When the owner scrolls up, the panel does not
move. When the panel opens, it shows the end of the list.

With no lines, the panel shows "No events yet".

## The data flow

1. `WorkerEvents` gives each line to its `EventLines`, as today.
2. A new `EventLines` sends the line to `EventsFile` first, and then to the console lines in memory.
3. The console lines keep the last 200 lines that the console shows. A `cost` line does not count.
4. Each new line calls `BoardState.recordRequestChange`, so the stream `/events` sends the event `board`.
5. `page.js` reads `/board`, as today. When the console is open, it also reads `/console`.

At start, the worker reads the last 200 lines from `events.jsonl`, before it writes a new line. If the read fails,
the log of the worker gets a warning, and the console starts empty. The worker does not stop.

If the write to `events.jsonl` fails, the console still shows the line.

`/console` gives the HTML of all the lines, as `/board` does for the board. A read of 200 short lines is small.

The console makes no GitHub request.

## The code

| Class or file | Change |
|---|---|
| `events/ConsoleLines` (new) | Keeps the last 200 lines in memory, and reads them from the file at start. |
| `events/ConsoleLine`, `events/ConsoleLineType` (new) | One line of the console, and its type. |
| `events/EventLinesFanOut` (new) | Gives one line to more than one `EventLines`. |
| `web/ConsoleRenderer` (new) | Writes the HTML of the lines. |
| `web/ActionEndText` (new) | Writes the text of an ended action. |
| `web/ConsoleHandler` (new) | Serves `GET /console`. |
| `web/WebServer` | Adds the address `/console`. |
| `web/BoardPage` | Adds the button to the header, and the empty panel next to the columns. |
| `Main.SharedState` | Makes `ConsoleLines`, and connects it to `WorkerEvents` and `BoardState`. |
| `page.js` | Opens, closes, updates, and scrolls the panel. |
| `page.css` | The layout and the colors. |

The panel is inside the element `board`, next to the columns, so that it starts below the header and the warnings.
It has the attribute `data-keep`. An update of the board does not change an element with this attribute, so the lines
stay. An update resets the attributes of the button. Thus `page.js` sets the open state on the element `body`, and
sets `aria-expanded` of the button again after each update.

## The security

- `/console` needs the login. Without it, the answer is 401, as for `/board`.
- `/console` accepts only `GET`.
- The answer has the security headers, and the browser keeps no copy.
- The renderer escapes all the text. The reason of a block and the question of an agent are text from outside.
- The renderer makes a link only for an address that starts with `https://`. Otherwise it writes the text only.
- The log events have no secret and no prompt text. See `docs/events.md`.

## Alternatives

| Alternative | Why not |
|---|---|
| A live diagram of the workflow | It shows no history, and the columns already show where each issue is. It can come later. |
| A panel at the bottom | The cards are tall, and the panel takes their height. |
| A second event stream for the lines | A browser opens about 6 connections to one address, and each tab then uses two. |
| A read of `events.jsonl` at each request | The worker does not rotate the file, so each read becomes slower. |

## The tests

- `ConsoleLinesTest`: the limit of 200, no `cost` line, the read at start, a file that does not exist, a file that
  cannot be read, and a bad line.
- `EventLinesFanOutTest`: each destination gets the line, in order.
- `ConsoleRendererTest`: the text and the color of each type, the details of each action, the date of an earlier
  day, a skipped line, the escape of HTML, and an address that is not `https://`.
- `WebServerTest`: `/console` with the login, without the login, and with `POST`.
- `BoardPageTest`: the button and the panel. The panel is closed by default.
- `page.test.js`: open and close, the choice after a reload, no read of `/console` when the console is closed, the
  open state after an update of the board, and the scroll.
- A test that a new log event wakes the stream `/events`.
- A manual check in a browser, on a wide screen and on a narrow screen.

## The documents

- `glossary.md`: the new term "console".
- `web-page.md`: a section about the console.
- `events.md`: a link to the console.
