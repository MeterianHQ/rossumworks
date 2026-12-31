# Web page

The worker can show a web page, the **board**. It shows the issues of the factory as cards, and its buttons let
you control the work. This page tells how you set up the board, what it shows, and what its buttons do.

Without a `web` section in `worker.yaml`, the worker shows no board.

## Set up the board

The command `create` writes the `web` section for you. It asks for the address and for a password. See
[Getting started](getting-started.md).

To set the password yourself:

1. Make the hash of a password: `<path of the program> hash-password`. With the jar, the program is
   `java -jar rossumworks-$VERSION.jar`. The command asks for the
   password two times. The password must have 12 characters or more.
2. Copy the output line `password-hash: pbkdf2-sha256:...` into the `web` section of `worker.yaml`:

   ```yaml
   web:
     address: 127.0.0.1    # optional; 0.0.0.0 opens the board to the LAN
     port: 8090            # optional
     password-hash: "pbkdf2-sha256:600000:..."   # optional; without it, the board has no login
   ```

3. Start the worker. It writes the address of the board, for example
   `The web page is at http://127.0.0.1:8090/`. An address that is not a loopback address also gives a warning
   about plain HTTP.

A [feature factory](feature-factory.md) does not use the port of `worker.yaml`. It gets a free port at each start.

`worker.yaml` holds only the hash, never the password. When the port is in use, the worker stops with the exit
code 1.

### No password

To get a board without a password, push Enter at the password question of `create`. `create` then writes the
`web` section without `password-hash`. To remove the password later, remove the line `password-hash`.

At start, the worker then writes `The web page has no password.` On an address that is not a loopback address,
it also writes a warning: every device on the LAN can use the board.

> **Warning.** The board can approve a merge, block an issue, and open a live conversation. Without a password,
> every program and every person that can reach the address can do these actions. Use no password only on a
> loopback address, for example `127.0.0.1`. The board refuses a click (a POST) that a page of another site
> sends, also without a password.

Without a terminal, `create` needs the password in `FACTORY_WEB_PASSWORD`, or `--no-web`.

### Login

With a password, the board asks for it once on each device. A correct password gives a session cookie for 30
days. The board, its cards, and its updates all need the login.

Each [feature factory](feature-factory.md) has its own cookie name. So a login to its board does not end the login of
the board of the normal factory.

After 5 wrong passwords, the worker refuses all logins for 15 minutes, also with the correct password.

## What the board shows

### The side bar

The side bar is on the left of each page. At the top, it shows the logo of RossumWorks. The tooltip of the logo
gives the name. Below the logo, three icons open the pages:

| Icon | Page | Address |
|---|---|---|
| Board | The columns and the cards. | `/` |
| Console | The newest log events. See [The console page](#the-console-page). | `/console` |
| Settings | The controls and the details of the worker. See [The settings page](#the-settings-page). | `/settings` |

The icon of the open page is highlighted. Each icon is a link, so the pages work also without the script. On a phone,
the side bar is a bar at the top of the page.

### The header

The header is one line at the top of each page. It shows:

- The name of the repository. In a [feature factory](feature-factory.md), it also shows the feature issue and the
  feature branch. The title of the browser tab also shows the number of the feature issue.
- The state of the factory: Running, Polling, Stopping, or Stopped. See [Stop and start the
  factory](#stop-and-start-the-factory). When the collection of new issues is paused, the state also shows "new
  issues paused".
- With the subscription, each usage window with its percent: "5h" and "Week". The tooltip tells the time of the
  value. A phone shows no tooltip.
- With an API key, the cost of today against the daily budget. See [Providers](providers.md).

On a narrow screen, the header does not show the feature. The title of the browser tab shows the feature issue. The
panel Worker of the [settings page](#the-settings-page) shows the feature issue and the feature branch.

The header shows no usage when the worker has no usage window and no budget. A click on the state or on the usage
opens the settings page.

When `.factory` of your default branch does not load, a warning line under the header gives the reason.

In a feature factory, the warning line can also tell that the feature issue is closed, or that it does not have the
label `factory:feature`.

### The settings page

The settings page has five panels:

| Panel | Content |
|---|---|
| Factory | The state of the factory with **Stop** or **Start**, and the switch "Collect new issues". |
| Board view | The view of the board in this browser: Stages, Classic, or Factory floor. See [The board views](#the-board-views). |
| Worker | The [GitHub account](#the-github-account-of-the-factory) of the factory, the time when the worker started, the time of its last poll, and the isolation mode. See [Configuration](configuration.md). |
| Capacity | The number of slots in use and of all the slots, the totals of the [stopped cards](#the-stopped-cards), each usage window, and with an API key the cost of today. |
| About | The version of RossumWorks, a link to its source on GitHub, and one line about the name. |

The totals of the stopped cards are, for example, "2 wait for you, 1 live, 1 blocked".

In a [feature factory](feature-factory.md), the panel Worker also shows the feature issue and the feature branch.

#### The GitHub account of the factory

The panel Worker shows the login and the avatar of the GitHub account of the factory, with a link to the account. It is
the account of the GitHub token of the worker. With `only-assigned-issues: true`, assign an issue to this account to
give the issue to the factory.

The worker downloads the avatar from GitHub one time, at its start. Your browser gets the avatar from the worker, and
does not contact GitHub for it. If the download fails, the panel shows only the login. The worker tries again at its
next start.

### The columns

The board has the column Queued, and then one column for each stage of the workflow, in the order of their first use in
`.factory/factory.yaml`. For the default workflow, the columns are Queued, In progress, In review, and Done.

In the view Stages, a state with a condition, for example `blocked`, has no column. See
[The stopped cards](#the-stopped-cards) and [The board views](#the-board-views).

The board shows the columns of the newest version of `.factory` that loads. A card whose column is not in that
version goes to an extra column at the end. The column of the
state with the action `finish` keeps the 20 newest cards. In the default workflow, it is Done.

On a narrow screen, the columns go one under the other.

### The board views

Each person selects the view of the board on the settings page. A view shows the same issues in another way. The
work of the factory, the labels, and the status comments do not change.

| View | Columns | Stopped cards |
|---|---|---|
| Stages (the default) | Queued and the stages. | In the column of their stage, with a badge. |
| Classic | Queued, the stages, Waits for you, Blocked, and the last stage. | `waiting` and `live` go to Waits for you. `blocked` goes to Blocked. |
| Factory floor | No columns. Each stage is a room, and each issue is a robot. See [The factory floor](#the-factory-floor). | In the room of their stage, with a different figure and speech bubble. |

In Classic, the columns Waits for you and Blocked come before the last stage of the workflow. For the default
workflow, the columns are Queued, In progress, In review, Waits for you, Blocked, and Done. A stopped card keeps its
badge, and it shows the stage where its work stopped, for example "Stopped in: In review".

To select a view:

1. Open the settings page.
2. In the panel Board view, select the view.
3. Click **Apply**.

The browser keeps the view in the cookie `board-view` for one year. Each browser has its own view, so two people can
see two views of the same board at the same time. An open board without `?view=` in its address changes to the new
view at its next update.

To open a view with a link, add `?view=classic`, `?view=stages`, or `?view=factory-floor` to the address of the board, for example
`http://127.0.0.1:8090/?view=classic`. The link does not change the view of the cookie. An unknown value opens Stages.
After a click on a card button, the board keeps the view of its address.

### The factory floor

![The factory floor: robots stand on a conveyor belt that goes through four rooms](images/factory-floor.png)

The factory floor is a board view without columns. A conveyor belt goes through one room for each column of the view
Stages. Each issue is a robot with the number of the issue. When an issue goes to a new stage, its robot rides on the
belt to the new room. With six rooms or less, the floor fills the width of a wide window.

| Room | Column of the default workflow |
|---|---|
| Loading dock | Queued |
| Workshop | In progress |
| Inspection | In review |
| Shipping | Done |

A room of another workflow has the name of its stage. The figure and the speech bubble of a robot show what occurs:

| Speech bubble | Meaning |
|---|---|
| Zzz… | The issue is in Queued. |
| I work… | The issue is in a stage before the reviews. |
| I check it… | The reviews check the change. |
| Please approve! | The merge needs your approval. |
| I need you! | The issue waits for you for another reason. |
| Let us talk! | A live conversation is open. |
| Blocked! | The issue is blocked. |
| Message received | You sent a request. The worker takes it at its next poll. |
| Delivered! | The work on the issue is complete. |

A robot has one light for each review: green for a review that passed, red for a rejected change, and white for no
result.

To see the details of an issue, click its robot. A dialog opens at the robot, with the same facts and buttons as a card.
To close the dialog, click the robot again, click the floor, or press Escape. You can also use only the keyboard: Tab
goes to the next robot, and Enter opens it.

When a room has too many issues, a button, for example "+12", stands on the belt. Click it to see the list of all the
issues of the room. In a full room, only the robots that need you show their speech bubbles. Shipping shows three
robots at most.

When the factory stops, the belt also stops. When your system asks for less motion, nothing moves, and a robot goes to
its new room at once. Without JavaScript, the page shows the rooms one under the other, without the belt.

### The cards

A card shows:

- The issue and its state, and a link to the pull request.
- The result of each review. At the start of a review round, all the results go gray. Each result gets its
  color when its review ends.
  Each review name is a link to its [review results](#the-review-results).
- How many times the issue entered each state with a limit, and the limit. For example, "implement 1/3".
- The result of the risk check, in one line. The reasons are in the status comment.
- How much of its context window the agent uses.
- The newest note of the status comment.
- For a card in Done, the date when the work ended.

### The stopped cards

In the view Stages, when the work on an issue stops, the card stays in the column where the work stopped. It goes
to the top of the column. In the view Classic, the card goes to Waits for you or Blocked. See
[The board views](#the-board-views). The card shows the state where the work stopped, a badge, and the reason. The border of the card has the
color of the badge.

| Badge | Color | Condition of the state |
|---|---|---|
| Waits for you | yellow | `waiting` |
| Live | blue | `live`. The card also shows the Remote Control link. |
| Blocked | red | `blocked` |

The [definition](factory-definition.md#9-the-stages-the-conditions-and-the-labels) gives the condition of each state.

The GitHub label and the status comment do not follow this rule. For example, a card with the badge "Blocked" can be
in the column In review. The issue then has the label `factory:is:blocked`.

When the definition of the issue does not load, the board does not know the column where the work stopped. In the
view Stages, the card then goes to an extra column at the end, for example Blocked. In the view Classic, it goes to
the column of its condition. It keeps its badge, and the totals of the settings
page count it.

### The updates of the board

The board changes when the state of an issue changes. You do not need to load the page again. The board has a
dark theme. A tab of an earlier version reloads itself once after the upgrade.

### The review results

A click on a review name of a card opens the page `/reviews/<issue number>` in a new tab. The page shows the verdict,
the findings, and the review notes of each review, with the newest review round first. It shows the 10 newest rounds.

- You can read a result as soon as its review ends. Load the page again to see a new result.
- A round that stopped early shows only the reviews that ended.
- The file `<work folder>/review-results/issue-<N>.jsonl` has the results of all the rounds. The worker does not
  delete it, also after the issue is done.
- The page has no results of the reviews that ended before this function existed.

> **Warning.** A finding can describe a security problem of your code. Without a password, each device that can reach
> the address of the board can read it.

### The console page

The icon **Console** of the side bar opens the console page. The console shows what the factory does, one line for
each [log event](events.md). For example, a line shows a move of an issue, the result of a build, or the reason of a
block. The newest line is at the end.

- A move has the color of its new [stage](glossary.md): yellow for `waiting` and `live`, and red for `blocked`. A
  block and an error are red. A question and a wait are yellow.
- The page opens at the end of the list. The page shows the newest lines also without the script. When the end of
  the list is in view, the console follows the new lines. When you scroll up, it does not move.
- The console shows the 200 newest lines, also after a restart of the worker. The file `events.jsonl` has all the
  lines.
- The console does not show the cost of each session. With an API key, the header shows the cost of today.

The console only shows data, and it makes no GitHub request.

## The buttons

A button shows only when its action is possible. When you click, the worker checks the rule again.

| Button | Label | What it does |
|---|---|---|
| Terminal, Browser | `factory:enter` | Opens the live mode in the place that you choose. See [Live mode](live-mode.md). |
| Approve | `factory:approve` | Shows in a state with the action `approval`. It approves the merge, or accepts a new text of the issue. |
| Block | `factory:block` | Stops the running action, and moves the issue to the [block state](glossary.md). It asks for a confirmation first. It does not show in a state without an action, or in a state with the action `finish`. |
| Start again | `factory:start-again` | Discards the earlier work of a blocked issue, and starts the issue again. It asks for a confirmation first. See [Issues and labels](issues-and-labels.md). |
| Continue | `factory:continue` | Ends the live mode, as `/factory:continue` does. In a state without an action, for example `blocked`, it sends the event `continue`. |

Start again shows only on a blocked issue without a live conversation.

The buttons add their labels with the token of the worker. A button that adds a label makes one GitHub request.
The button Continue does not add its label: it writes the local marker of the live mode. The label
[`factory:continue`](issues-and-labels.md#the-label-factorycontinue) has the same effect. The board makes
no other GitHub request. It shows the state from the last poll of the worker.

### After a click

- The button shows a turning wheel, and you cannot click it again. When your browser asks for less motion,
  the button shows "…".
- The card shows a blue line, for example "Approval sent. The worker takes it in a few seconds." This line
  replaces the reason of the wait. It goes away when the status comment shows the effect of the request. For
  example, the line of Block stays until the card gets the badge "Blocked".
- Until the worker acts on the request, the card is gray, and all its buttons are disabled.

The same blue line shows for `/factory:continue` in a live conversation. It also shows for a label that you
add on GitHub, when the worker accepts the label at a poll.

A click on a control of the settings page opens the settings page again.

After each click, the board asks the worker for an early poll. The worker polls 2 seconds later, and does not
wait for the poll interval. Thus a button has its effect in a few seconds. The 2 seconds give GitHub the time to
show the new label in the list of issues. If GitHub does not show the label yet, the worker acts at the next
usual poll.

A label that the board did not add hides a button only after the worker finds the label at a poll. A button of
an old page gets "This action is not possible now." when the card changed. Load the page again.

### Terminal and Browser

The buttons Terminal and Browser are side by side in one row. Each one has a tooltip. A phone shows no tooltip, so
the names are clear without it. A card is narrow, so the buttons have no icons. Terminal shows only in a browser on
the machine of the worker. Terminal and Browser are on a row below Approve and Block, so that Approve and Block keep
their place when the Enter buttons come.

After a click on one of them, the card shows only the blue line of the chosen place:

- For Terminal, the line says that a terminal window opens on this machine.
- For Browser, the line says that the new tab goes to the conversation.
- For a label that you add on GitHub, the line says that the link goes to a comment of the issue.

While the conversation is open, the card shows a green box "Live conversation open". The box names the chosen
place. It also has the buttons Terminal and Browser, and the chosen one is blue. Each button opens the
conversation again in its place. For example, Terminal opens a new window after you close the first one.
Terminal in this box makes no GitHub request. Browser opens the Remote Control link in a new tab.

## Stop and start the factory

The header shows the state of the factory. The panel Factory of the settings page shows it too, with the button
**Stop** or **Start**:

| State | Color | Meaning |
|---|---|---|
| Running | Green | The worker starts and moves the issues. At least one issue is in work. |
| Polling | Blue | The factory runs, and no issue is in work. The worker polls GitHub and waits for work. |
| Stopping | Yellow | You clicked **Stop**. At least one issue is still in work. |
| Stopped | Grey | You clicked **Stop**, and no issue is in work. |

**Stop** asks for a confirmation first. After **Stop** or **Start**, the browser shows the settings page.

**Stop** interrupts no action. Each issue in work does these steps:

1. The current action runs to its end, for example the agent session or the build.
2. The worker writes the status comment, so the issue moves to its next state.
3. The work on the issue stops. The card stays in its column.

When the last issue stops, the state changes from Stopping to Stopped. **Start** turns the factory on again.
The worker then continues the stopped issues, and starts the waiting issues, in about 2 seconds.

While the factory is stopping or stopped:

- No issue starts or continues. This includes the stopped issues and Start again.
- The worker does not touch a new issue with the label `factory` and no assignee. It does not assign the
  issue, writes no status comment, and shows no card. Thus another factory can take the issue. After
  **Start**, the worker takes the issue only when a person assigns it to the GitHub account of the token. With
  `only-assigned-issues: false`, the worker takes it at the first poll after **Start**, if no other factory
  took it first. If the collection is paused, the worker takes no new issue after **Start**.
- Block works at once. Enter opens the live conversation.
- An Approve, a `/factory:continue`, and the label `factory:continue` wait until you click **Start**. After a Continue, the card shows "Continue
  sent. The factory stops or is stopped, so the issue continues after you click Start."

A stop stays after a restart of the worker. The marker file is `<work folder>/factory-stopped`. The marker
`pick-up-paused` of an earlier version of the factory also keeps the factory stopped. **Start** removes the two
files.

## Pause the collection of new issues

The switch "Collect new issues" is in the panel Factory of the settings page. It pauses only the collection of new
issues. Use it to let the factory finish the issues on its board.

| Switch | Meaning |
|---|---|
| On | The worker takes the new issues. |
| Off | The worker takes no new issue. The header shows "new issues paused". |

After a click on the switch, the browser shows the settings page.

While the collection is paused:

- The worker does not touch a new issue: it writes no status comment and shows no card. This includes an issue that
  a person assigns to the account of the token, and an issue with a record of another factory only.
- The worker does not assign a new issue to its account, so another factory can take the issue.
- One exception: the worker blocks a new issue that has the label `factory:block` and is assigned to the account of
  the token. It writes the status comment and shows the card with the badge "Blocked", but no agent starts.
- An issue with a status comment of this factory is not new. For example, another account owned the issue for some
  time. When the issue has no assignee again, the worker takes it back.
- A card whose takeover still waits for a free slot goes away, because this factory has no record on the issue.
- All the other cards on the board continue. A card in Queued starts when a slot is free. All the buttons work.

A click on the switch, to On, turns the collection on again. The worker then takes the waiting issues in about 2
seconds. With `only-assigned-issues: true`, it takes only the issues that are assigned to the account of the token.

The two controls are independent. **Start** does not turn the collection on, and the switch does not start the
factory.

A click on the switch, to Off, in the middle of a poll can leave a new issue with the account of the token as
assignee, and without a card. The worker takes this issue after you click the switch, to On.

A pause stays after a restart of the worker. The marker file is `<work folder>/collection-paused`.

## Known limits

- The board uses plain HTTP. On the LAN, another device can read the password and the cookie.
- A restart of the worker asks for the password again. It also removes the cards in Done.
- The lock after 5 wrong passwords is for the whole worker, not for one device.
- A browser sends the cookies of one address to all its ports. Two normal factories at one address, or two feature
  factories with the same feature number, use the same cookie name, so a login to one board ends the login of the other.
- If GitHub does not show a new label at the early poll, a button has its effect after one poll interval at most.
- A browser opens about 6 connections to one address. With many tabs of the board in one browser, the board can
  stop its updates, and the page and the buttons can fail.
