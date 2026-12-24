# Design: the review results on the board

## Intent

The card shows the name of each review in green or red. It does not show why. The findings of a red review are
only in files on the disk, and the worker deletes these files. The review notes are in the pull request, but a
new push removes them until the next review round ends. The owner wants to read each review result from the board,
also after the issue is done.

## Goals

1. A click on the name of a review opens its review result: the verdict, the findings, and the review notes.
2. The owner can read a review result as soon as the review ends, before the end of the round.
3. The results of the earlier rounds stay, also after a restart of the worker and after the issue is done.

## Non-goals

- The page does not show the session of a review, and it does not show the output of the build.
- The worker does not write the findings to GitHub.
- The section "Notes of the reviews" of the pull request does not change.
- There is no key in `worker.yaml` for the review results.
- The worker does not recover the results of the rounds before this change.

## What the owner sees

### The card

Each review name on the card becomes a link. The colors do not change. The link opens the page of the review
results of the issue in a new tab, at the newest result of that review.

A gray name is also a link. Its page shows the results of the earlier rounds.

### The page

The address is `/reviews/<issue number>`. The page shows:

- The issue number, with a link to the issue on GitHub.
- The review rounds, with the newest round first. Each round shows its start time.
- In each round, the reviews in the order in which they ended. Each review shows its name, its verdict, its
  findings, and then its review notes.
- For each finding and each review note, the title and the detail. The line breaks of the detail stay.

A round that stopped early shows only the reviews that ended. The page shows the 10 newest rounds. The file has all
the rounds.

Without a result, the page shows "No review results yet".

The page does not update itself. The owner loads it again to see a new result. It needs no JavaScript.

## The file

The worker writes one file for each issue: `<work folder>/review-results/issue-<N>.jsonl`. It adds one line when
a review ends:

```json
{"time":"2026-12-23T12:03:10Z","round":"2026-12-23T12:00:52Z","review":"quality","verdict":"reject","tree":"eb74eac0","findings":[{"title":"...","detail":"..."}],"notes":[{"title":"...","detail":"..."}]}
```

- `round` is the start time of the round. The lines with the same value are one round.
- `verdict` is the verdict of the worker, not the text of the agent. For example, a result for another tree is a
  reject.
- `findings` includes the reason that the worker adds, for example "the result is for another tree". Thus a red
  review always shows a reason.
- `notes` includes all the review notes of the agent, also for a result for another tree.

The worker does not delete the file, also after the action `finish` or after Start again. A typical result has about
1 KB, so the files stay small.

The file is only for the owner. The worker makes no decision from it. The file `earlier-findings` and its hash do
not change.

## The data flow

1. A review ends, and `ReviewRound` calculates the verdict, as today.
2. `ReviewRound` adds the line to the file. Then it publishes the verdict. Thus the result is ready when the name
   gets its color.
3. The owner clicks the name. The worker reads the file and writes the HTML.

If the write fails, the log of the worker gets a warning, and the round continues. If the read fails, the page shows
"The worker cannot read the review results.", and the log gets a warning. The page skips a line that it cannot parse,
for example a line that the worker did not complete before a crash.

The page makes no GitHub request.

## The code

| Class or file | Change |
|---|---|
| `reviews/RecordedReview` (new) | One line of the file. |
| `reviews/RecordedReviewJson` (new) | Changes a result to one JSON line, and back. |
| `reviews/ReviewResultsStore` (new) | Adds a line for an issue, and reads the lines of an issue. |
| `web/ReviewResultsHandler` (new) | Serves `GET /reviews/<issue number>`. |
| `web/ReviewResultsPage` (new) | Writes the HTML of the page. |
| `web/WebServer` | Adds the address `/reviews/`. |
| `web/CardRenderer` | Makes each review name a link. |
| `workflow/ReviewRound` | Records each result. It adds the prefix "The review <name>: " only to the findings for the agent, not to the recorded findings. |
| `workflow/VersionServices`, `Main` | Connect the file to the reviews and to the web server. |
| `BoardSelfCheck` | Also reads `/reviews/1`, so the check of the native program includes the page. |
| `page.css` | The style of the link and of the page. |

`page.js` does not change.

## The security

- `/reviews/` needs the login. Without it, the page goes to `/login`, as for `/`.
- `/reviews/` accepts only `GET`.
- The issue number must be a positive integer. Any other address gives 404. Thus an address cannot select a file
  outside the folder.
- The renderer escapes all the text. The findings and the review notes are text of an agent. It makes no links
  from this text.
- The answer has the security headers, and the browser keeps no copy.
- A finding can quote code or describe a security problem. On a board without a password, each device that can reach
  the address can read it. `web-page.md` must tell this.

## Alternatives

| Alternative | Why not |
|---|---|
| A window on the board, over the cards | `page.js` replaces the content of the board at each update, so the window needs special code. A page also has an address, and it works without JavaScript. |
| Read `.factory-work/review-<name>.json` directly | The worker deletes these files at the next round and at the end of the issue. |
| Write the findings to the pull request | GitHub then shows the security findings to each person who can read the repository, before the fix. |
| Put the results in `events.jsonl` | The log events have no long text. The worker must also read the full log to show one issue. |
| Put the results in the record | The record is in the status comment on GitHub, and it must stay small. |

## The tests

- `ReviewResultsStoreTest`: add and read, two rounds, no file, a bad line, and two issues.
- `IssueWorkflowTest`: a line for each review that ended, also after the action `finish`, a result for another tree, a
  stopped round, and a failed write that does not stop the round.
- `ReviewResultsPageTest`: the order of the rounds, the limit of 10 rounds, the findings and the review notes, the
  escape of HTML, and the page without results.
- `BoardPageTest`: the link of each review name, also of a gray name.
- `WebServerTest`: `/reviews/12` with the login, without the login, and with `POST`. A bad issue number gives 404.
- A manual check in a browser, on a wide screen and on a narrow screen.

## The documents

- `glossary.md`: the new terms "review note" and "review result".
- `web-page.md`: the links on the card, the page, and the warning about a board without a password.
- `factory-definition.md`: section 6.4 gives the place of the file.
