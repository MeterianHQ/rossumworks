# Board views: design

Issue: #185 "Let each person select a view of the board".

## Goal

Each person can select a view of the board. A view is a function from the same data to the columns. The engine, the
labels, the status comment, the events file, and `factory.yaml` do not change.

The first two views are Stages and Classic. A new view later adds one value to an enum and its rule of the columns.

## Decisions

| Subject | Decision | Why |
|---|---|---|
| Place of the selector | The Settings page | The header stays quiet, as #186 wants. No picture of the docs changes. |
| Storage of the selection | A cookie `board-view`, not `localStorage` | The browser sends the cookie with the first request of the page. Thus the server writes the correct view at once, and the cards do not jump from Stages to Classic after the first fetch. |
| Grouping of the cards | On the server | The board is server-rendered. The grouping stays in one place, in Java. |
| Place of the two Classic columns | Before the last stage of the definition | With the built-in definition, the order is the order of version 1, and Done stays at the right edge. |
| Control | A `<select>` and a button **Apply** | A list of buttons does not grow with more views. A submit at each change of the selection would send a request at each arrow key, and WCAG 3.2.2 does not allow it. |

## 1. The views and their columns

### Stages (the default)

The board of now. A stopped card stays in the column of its stage, with a badge. Nothing changes.

### Classic

The columns are:

1. Queued.
2. The stages of the newest good definition, without the last stage.
3. **Waits for you**.
4. **Blocked**.
5. The last stage of the definition.
6. The extra columns: one column for each other stage of a card, by issue number, as now.

With the built-in definition, the columns are Queued, In progress, In review, Waits for you, Blocked, and Done.

The cards go to the columns as follows:

| The card | The column in Classic |
|---|---|
| A stopped card with the condition `waiting` | Waits for you |
| A stopped card with the condition `live` | Waits for you |
| A stopped card with the condition `blocked` | Blocked |
| Any other card | The column of its stage, as in Stages |

A definition that has only one stage gives: Queued, Waits for you, Blocked, and that stage. A definition that does not
load gives no stages: the columns are Queued, Waits for you, Blocked, and the extra columns.

### The same in each view

- Each stopped card shows its badge: "Waits for you", "Live", or "Blocked". A `live` card keeps the Remote Control
  link.
- In Classic, a stopped card also shows the line "Stopped in:" and the display name of the stage where the work
  stopped, for example "Stopped in: In review". Stages does not show this line, because the column gives the stage.
- The header totals do not change.
- No view hides a card.
- The order of the cards in a column does not change: the stopped cards first, then the cards with a done date, the
  newest first, then the other cards by issue number.

### The keys of the columns

A column has a `data-key`, and page.js finds the same column in the next board with it. The two Classic columns have
the keys `view:waits-for-you` and `view:blocked`. A stage name has only small letters, digits, and hyphens, so no
stage of a definition can have these keys. Their classes are `status-waits-for-you` and `status-blocked`, which `page.css` already
has from version 1, so the colors of the columns do not change.

## 2. The view of a request

`BoardViewSelection` reads the view of a request:

1. The address has the parameter `view`, for example `?view=classic`. Its value gives the view. An unknown value gives
   Stages.
2. If the address has no `view`, the cookie `board-view` gives the view. An unknown value gives Stages.
3. If there is no cookie, the view is Stages.

The parameter does not change the cookie. A link or a bookmark opens a view, and the saved choice stays.

The links of the side bar have no parameter. Thus a click on Board goes back to the view of the cookie.

When the address of the board page has the parameter `view`, the attribute `data-source` of the page has the same
parameter, for example `/board?view=classic`. Thus page.js fetches the same view at each live update. page.js does
not change: it already reads the address of its content from `data-source`.

After a click on a card button, the board keeps the view of its address.

## 3. The selector on the Settings page

A new panel **Board view** on the Settings page:

- A label "View of the board".
- A `<select name="view">` with one `<option>` for each value of `BoardView`, in the order of the enum. The option of
  the view of the cookie has `selected`. The parameter `view` of the address does not change the selected option,
  because the panel shows the saved choice.
- A button **Apply**.
- The form has `method="post"`, `action="/board-view"`, and a `data-key`, as the other forms of the Settings page.

A click on **Apply** sends `POST /board-view` with the field `view`. The new `BoardViewHandler`:

1. Accepts only POST. Other methods give 405.
2. Checks the login. Without the login, it gives 401, as the other actions.
3. Checks the same origin with `SameOriginCheck`.
4. Refuses a value that is not a view with 400.
5. Sets the cookie: `board-view=<view>; Max-Age=31536000; Path=/; HttpOnly; SameSite=Strict`. This is the same form
   as the login cookie.
6. Sends the browser to `/settings` with 303.

An open board tab changes at its next live update, because its next fetch of `/board` sends the new cookie. The tab
needs no new load. Two browsers have two cookies, so they show two views of the same board at the same time.

A live update of the Settings page must not undo a selection that the user did not apply yet. A browser keeps the
selection that the user made, also when the server sends the old `selected` option again. A page.js test covers this.

## 4. The code

| Unit | What it does |
|---|---|
| `BoardView` (new enum) | `STAGES` and `CLASSIC`, each with its value for the address and the cookie (`stages`, `classic`) and its display name. `BoardView.find(String)` gives the view of a value, and is empty for an unknown value. The callers use `STAGES` then. |
| `BoardColumns` (new) | For a `PageModel` and a `BoardView`: the list of the columns to show, and the column of each card. It has no HTML. It replaces `BoardPage.findColumnsToShow` and the use of `PageModel.columnOf` in the board. |
| `BoardViewSelection` (new) | Reads the view of a request: the parameter `view`, then the cookie `board-view`. It also reads the view of the cookie alone, for the Settings panel. |
| `BoardViewHandler` (new) | Takes `POST /board-view` and sets the cookie. |
| `BoardPage` | Gets the view. It asks `BoardColumns` for the columns and the cards. It writes `data-source` with the parameter when the address has it. |
| `CardRenderer` | In Classic, writes the line "Stopped in:" on a stopped card. |
| `PageHandler` | Reads the view of the request for `/` and `/board`, and gives it to `BoardPage`. |
| `SettingsPage` | Writes the panel Board view. |
| `WebServer` | Adds the address `/board-view`. |
| `BoardSelfCheck` | Also requests `/board?view=classic`. |

`BoardPage` is the only user of `PageModel.columnOf`, so `columnOf` moves from `PageModel` into `BoardColumns`.

## 5. The tests

- `BoardViewTest`: each value, an unknown value, and no value.
- `BoardColumnsTest`:
  - Stages gives the columns of now.
  - Classic with the built-in stages gives Queued, In progress, In review, Waits for you, Blocked, Done.
  - Classic puts `waiting` and `live` in Waits for you, and `blocked` in Blocked.
  - Classic with a definition of one stage, and with a definition that does not load.
  - The extra column of a stage that is not in the newest definition, in each view.
  - A definition with a stage named `blocked` keeps two columns with two keys.
- `BoardPageTest`: the line "Stopped in:" in Classic only, the badge and the Remote Control
  link in each view, and `data-source` with the parameter.
- `SettingsPageTest`: the panel, the options in the order of the enum, and the selected option of the cookie.
- `WebServerTest`:
  - `?view=` has priority over the cookie, and an unknown value gives Stages.
  - `POST /board-view` sets the cookie, sends 303 to `/settings`, needs the login, checks the same origin, refuses an
    unknown value with 400, and refuses GET with 405.
  - Two requests with two cookies give two boards at the same time.
- `page.test.js`:
  - The fetch uses the address in `data-source`, with `?view=`.
  - A live update of the Settings content keeps a selection that the user did not apply.

## 6. The docs

- `docs/web-page.md`: a section "The board views" with the two views, the rule of the Classic columns, the selector
  on the Settings page, the cookie, and `?view=`. The table of the Settings panels gets the panel Board view.
- `docs/glossary.md`: the term "board view".
- No picture of the docs changes, because the default view is Stages and the committed pictures do not show the
  Settings page.

## Out of scope

- Views on the server for each user.
- More views, for example "My work".
- A selector in the header.
