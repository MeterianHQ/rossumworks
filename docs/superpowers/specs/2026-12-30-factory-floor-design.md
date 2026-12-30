# Factory floor: design

Issue: #201 "Add the view Factory floor to the board".

## Goal

A person can select a view that shows the factory at work: each issue is a robot on one conveyor belt, and the belt
goes through one room for each stage. The view is for a demo, for a screen on the wall, and for fun.

The view gives the same data and the same buttons as the other views. The default view stays Stages.

## The main rule: the views are separated

The owner decided this rule. A change of one view must not change or break another view.

- Each view has its own renderer in Java, its own styles, and its own script if it needs one.
- A view does not read the HTML, the styles, or the classes of another view.
- The views share only the parts in this table. None of them gives the look of a view.

| Shared part | Why |
|---|---|
| `PageModel` and `BoardView` | The data, and the list of the views. |
| The frame, the side bar, and the header | They are the same on each page. |
| The rules and the forms of the buttons | The server checks these rules again. Two copies could become different. |
| The live update of `page.js` | It puts the new HTML in the page, for each view and for each page. |

Stages and Classic are one layout with two rules for the columns, so they continue to share their renderer.

## Approaches

| Approach | Result |
|---|---|
| A. The browser draws the floor from the cards of Stages | Rejected. A change of the cards of Stages can break the floor. |
| B. The server writes the HTML of the floor, and a script of the floor places and moves the robots | **Selected.** It obeys the main rule. Most of the logic is in Java. |
| C. The server also calculates the positions | Rejected. The server does not know the width of the screen. |

The owner gave the main rule, and left the choice of the approach to the builder.

## 1. The rooms

The rooms are Queued, then the stages of the newest good definition, in their order. The last stage is the last room.

| Stage | Name of the room | Drawing |
|---|---|---|
| `queued` | Loading dock | Boxes |
| `in-progress` | Workshop | A machine |
| `in-review` | Inspection | A window |
| the last stage | Shipping | A truck at the end of the belt |
| any other stage | The display name of the stage | A neutral drawing |

- Each room also shows the display name of its stage and its number of issues, for example "In review, 2".
- A stopped card stays in the room where its work stopped.
- A card with a stage that is not in the newest definition gets an extra room before the last room.

## 2. The robots

A robot shows the number of its issue, and one lamp for each review of its definition. A green lamp is passed, a red
lamp is failed, and a white lamp is no result.

| Issue | Robot | Bubble |
|---|---|---|
| `waiting`, and the button Approve is possible | raises a yellow flag | Please approve! |
| `waiting`, other | raises a yellow flag | I need you! |
| `live` | blue, with a headset | Let us talk! |
| `blocked` | red, and leans over | Blocked! |
| in Queued | sleeps | Zzz… |
| in the last room | holds a parcel | Delivered! |
| in `in-review` | uses a magnifying glass | I check it… |
| other | uses a hammer | I work… |

A condition has priority over the stage. A robot with a sent request is gray, and its bubble is "Message received".

### A room with many issues

- A room shows the robots that fit, with the stopped robots first. The last room shows three robots at most.
- When a room has more issues, a button, for example "+12", takes the last place on the belt of the room.
- The button opens a list of all the issues of the room. A click on an issue of the list opens its details.

Thus each issue and each of its buttons are always available.

## 3. The details

A click on a robot opens a dialog that points to the robot. The dialog shows:

- the number and the title, with a link to the issue
- the state, the condition, and the reason or the newest note
- the live conversation, with its links
- each review with its result, and a link to its review results
- the entries, the risk, the context, the pull request, and the done date
- all the possible buttons

A second click on the robot, a click on the floor, the close button, or Escape closes the dialog. Then the focus goes
back to the robot. The dialog does not stop the use of the other robots.

## 4. The belt and the movement

- On a wide screen, the belt goes around: the first half of the rooms is at the top, and the other half is at the
  bottom. With more than six rooms, the belt goes from side to side, with three rooms in each row.
- On a narrow screen, each room has its own row, and the belt goes from side to side.
- The first room and the last room are narrower than the others. In a row of three rooms, the last room is not
  narrower, because it also needs space for the truck. The width of a room does not change with its issues.
- When an issue changes its room, its robot rides along the belt for 1.3 seconds or less.
- The belt runs when the factory runs. It stops when the factory is stopped.
- With `prefers-reduced-motion`, the belt does not run, and a robot goes to its new place at once.
- The script calculates the points of the belt one time for each layout, from lines and arcs. It does not use the SVG
  functions of the browser, so the calculation is fast and Node can test it.

## 5. The HTML and the script

The server writes the full content of the floor, in its own HTML:

- one section for each room, with its name, its drawing, and its robots
- for each robot, its drawing, its bubble, and its details
- an empty element, the **stage area**, with `data-keep` and a `data-key`

`floor.js` draws the belt, the rooms, and the robots in the stage area. It copies the drawings and the details from the
sections, so it knows no stage name and no button.

- **Live update:** `page.js` changes the sections and does not touch the stage area. `floor.js` sees the change with a
  `MutationObserver`, and then updates the stage area. The robots and the open dialog stay.
- **Focus:** when the details in an open dialog change, the focus stays on the same button if the button is still there.
- **Hidden sections:** a rule in `floor.css` hides the sections when the stage area has content. No script changes an
  attribute of a section, because `page.js` removes such a change.
- **Without the script:** the person sees the sections, with the robots in rows and the details in `<details>`
  elements. All the buttons work.
- **After a button:** a button sends a form, and the browser loads the page again. `floor.js` keeps the places of the
  robots and the open issue in `sessionStorage`. Thus the dialog opens again and gets the focus. After any other load,
  the dialog stays closed.

### The change of the view in an open tab

An open tab gets another view at its next live update when the person applies one on the settings page. The new view can
need other styles and another script. Thus the content has the attribute `data-view`. When the value of the new content
is different, `page.js` loads the page again. This rule is general, and `page.js` does not know the floor.

### The security policy

The policy does not change. The drawings are inline SVG with classes, and the script sets the positions with the style
object of an element. There is no external font: the titles use a strong system font, so they look a little different
from the mockup.

## 6. The code

| Unit | What it does |
|---|---|
| `BoardViewContent` (new interface) | Writes the content of one view, and tells the styles and the scripts that the view needs. |
| `BoardPage` | Writes the header, and asks the `BoardViewContent` of the selected view for the content. It has no layout. |
| `ColumnsContent` (new) | The code of the columns that is in `BoardPage` now, for Stages and Classic. Its HTML does not change, with the exception of `data-view`. |
| `CardActions` (new) | The possible buttons, the forms, and the sent requests, which are in `CardRenderer` now. `CardRenderer` and the floor use it. |
| `BoardView` | Gets `FACTORY_FLOOR`, with the value `factory-floor`. |
| `PageFrame` | Adds the styles and the scripts of the view to the head. |
| `web.floor.FactoryFloorContent` (new) | Writes the sections and the stage area. |
| `web.floor.FloorRooms` (new) | The rooms, and the room of each card. It writes no HTML. |
| `web.floor.RobotMood` (new) | The figure and the bubble of a card. It writes no HTML. |
| `web.floor.RobotDrawing`, `web.floor.RoomDrawing` (new) | The SVG drawings. |
| `web.floor.RobotDetails` (new) | The content of the dialog. |
| `floor.css` (new) | The look of the floor. |
| `floor-belt.js` (new) | The calculation of the belt and of the places of the robots. It does not use the page. |
| `floor.js` (new) | The stage area, the movement, and the dialog. |
| `page.js` | The new load of the page after a change of the view. |
| `WebServer`, `BoardSelfCheck` | The three new files, and `/board?view=factory-floor`. |

The package `web.floor` keeps the floor apart. Only the classes that it needs from `web` become public.

## 7. The tests

- `FloorRoomsTest`: the built-in definition, other stages, one stage, a definition that does not load, an extra room,
  and a stopped card.
- `RobotMoodTest`: each row of the table of the robots, and a sent request.
- `FactoryFloorContentTest`: the lamps, the details, the escape of a title, and the same possible buttons as a card.
- `BoardPageTest`: the HTML of Stages and Classic stays the same.
- `BoardViewSeparationTest`: the package `web.floor` does not use the renderers of the columns, and they do not use it.
- `WebServerTest`: `?view=factory-floor`, and the three files. The page of Stages does not load the files of the floor.
- `floor-belt.test.js`: the points of the belt for 2 to 8 rooms, and a full room.
- `floor.test.js`: the movement, the live update with an open dialog, the focus,
  the ways to close the dialog, and reduced motion.
- `page.test.js`: a different `data-view` loads the page again, and the same `data-view` does not.
- A manual check in Chrome with the demo data, at the widths 1440, 1100, 720, and 400. A click opens the dialog in less
  than 100 ms.

## 8. The docs

- `docs/web-page.md`: the view in the section "The board views", and a section "The factory floor" with a picture.
- `docs/glossary.md`: the terms "factory floor", "room", and "robot". The term "board view" also permits a view without
  columns.
- `README.md`: a short text about the views, with a link.

## Out of scope

- The view Worklist (#200). It can use `BoardViewContent` later.
- Sounds, and a change of the default view.
- A selection of names, colors, or drawings in the configuration.
