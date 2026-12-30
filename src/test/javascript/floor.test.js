"use strict";

const test = require("node:test");
const assert = require("node:assert");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");
const { FakeDocument } = require("./fake-dom.js");

const RESOURCES = path.join(__dirname, "..", "..", "main", "resources", "web");
const SCRIPTS = ["floor-belt.js", "floor.js"].map((name) => fs.readFileSync(path.join(RESOURCES, name), "utf8"));
const STORAGE_KEY = "factory-floor";
const LONGEST_RIDE_MILLISECONDS = 1300;
const WIDE = 1400;
const NARROW = 600;

function renderRobot(issue) {
    const buttons = (issue.actions || ["block"]).map((action) => "<form data-key=\"" + action + "\"><button>" + action
            + "</button></form>").join("");
    return "<article class=\"floor-robot mood-works\" data-key=\"" + issue.number + "\" data-label=\"#" + issue.number
            + " Title\"><span class=\"floor-bubble\">" + (issue.bubble || "I work") + "</span><svg class=\"robot\"></svg>"
            + "<details class=\"floor-details\"><summary>#" + issue.number
            + " Title</summary><div class=\"floor-facts\"><p>"
            + (issue.note || "Note") + "</p>" + buttons + "</div></details></article>";
}

function renderRoom(stage, issues, maximum) {
    return "<section class=\"floor-room room-" + stage + "\" data-key=\"" + stage + "\""
            + (maximum ? " data-maximum=\"" + maximum + "\"" : "") + "><h2 class=\"floor-sign\">" + stage
            + "<span class=\"floor-count\">" + issues.length + "</span></h2>"
            + "<svg class=\"floor-drawing\" viewBox=\"0 0 220 190\"></svg><div class=\"floor-robots\">"
            + issues.map(renderRobot).join("") + "</div></section>";
}

/** The rooms are queued, work, review, and done, with the given issues. */
function renderRooms(rooms) {
    return renderRoom("queued", rooms.queued || []) + renderRoom("work", rooms.work || [])
            + renderRoom("review", rooms.review || []) + renderRoom("done", rooms.done || [], 3);
}

function renderFloor(rooms) {
    return "<main class=\"floor\" data-view=\"factory-floor\" data-running=\"true\">"
            + "<div class=\"floor-stage\" data-key=\"floor-stage\" data-keep=\"\"></div>" + renderRooms(rooms)
            + "</main>";
}

/** Opens the floor. The test moves the time, starts the observer, and reads the saved values. */
function openFloor(rooms, options = {}) {
    const document = new FakeDocument();
    const board = document.createElement("div");
    board.setAttribute("id", "board");
    board.innerHTML = renderFloor(rooms);
    document.body.appendChild(board);
    const main = board.querySelector("main.floor");
    main.clientWidth = options.width || WIDE;
    main.offsetWidth = main.clientWidth;
    const floor = { document, main, stage: board.querySelector("div.floor-stage"), time: 0, frames: [],
        windowListeners: {}, storage: options.storage || new Map() };
    floor.stage.clientWidth = main.clientWidth;
    const window = {
        addEventListener: (type, listener) => {
            floor.windowListeners[type] = listener;
        },
        matchMedia: () => ({ matches: Boolean(options.reducedMotion) }),
        requestAnimationFrame: (frame) => floor.frames.push(frame),
        performance: { now: () => floor.time },
        get sessionStorage() {
            if (options.brokenStorage) {
                throw new Error("The storage is not available");
            }
            return { getItem: (key) => (floor.storage.has(key) ? floor.storage.get(key) : null),
                setItem: (key, value) => floor.storage.set(key, value) };
        },
    };
    class FakeMutationObserver {
        constructor(listener) {
            floor.signalChange = (target) => listener([{ target }]);
        }

        observe() {}
    }
    if (options.refuseConfirm) {
        document.addEventListener("submit", (event) => event.preventDefault());
    }
    const context = vm.createContext({ document, window, MutationObserver: FakeMutationObserver });
    SCRIPTS.forEach((script) => vm.runInContext(script, context));
    return floor;
}

/** page.js changes the rooms and leaves the stage area. Then the observer signals the change. */
function updateRooms(floor, rooms) {
    floor.main.children.slice(1).forEach((room) => floor.main.removeChild(room));
    floor.main.appendChild(floor.document.parse(renderRooms(rooms)));
    floor.signalChange(floor.main);
}

function passTime(floor, milliseconds) {
    floor.time += milliseconds;
    const frames = floor.frames;
    floor.frames = [];
    frames.forEach((frame) => frame(floor.time));
}

function finishRides(floor) {
    passTime(floor, 0);
    passTime(floor, LONGEST_RIDE_MILLISECONDS);
}

function findRobot(floor, issueNumber) {
    return floor.stage.querySelectorAll("button.floor-robot-button")
            .find((button) => button.getAttribute("data-issue") === String(issueNumber)) || null;
}

function readPlace(floor, issueNumber) {
    const style = findRobot(floor, issueNumber).style;
    return style.left + " " + style.top;
}

function findDialog(floor) {
    return floor.stage.querySelector("div.floor-dialog");
}

function click(floor, target) {
    floor.document.dispatch("click", target);
}

function openRobot(floor, issueNumber) {
    click(floor, findRobot(floor, issueNumber));
}

test("each issue has one robot with its label", () => {
    const floor = openFloor({ queued: [{ number: 13 }], work: [{ number: 9 }, { number: 10 }] });

    assert.strictEqual(floor.stage.querySelectorAll("button.floor-robot-button").length, 3);
    assert.strictEqual(findRobot(floor, 9).getAttribute("aria-label"), "#9 Title");
    assert.strictEqual(findRobot(floor, 9).getAttribute("aria-expanded"), "false");
    assert.ok(findDialog(floor) === null);
});

test("a full room has a button that lists all its issues", () => {
    const issues = [1, 2, 3, 4, 5].map((number) => ({ number, note: "Note of " + number }));
    const floor = openFloor({ done: issues });

    const more = floor.stage.querySelector("button.floor-more");
    assert.strictEqual(more.textContent, "+2");
    click(floor, more);
    const entries = findDialog(floor).querySelectorAll("button.floor-list-entry");
    assert.deepEqual(entries.map((entry) => entry.textContent), issues.map((issue) => "#" + issue.number + " Title"));

    click(floor, entries[4]);
    assert.ok(findDialog(floor).textContent.includes("Note of 5"));
});

test("a dialog that does not fit above its robot is below the robot", () => {
    const floor = openFloor({ review: [{ number: 14 }] });
    openRobot(floor, 14);
    assert.strictEqual(findDialog(floor).className, "floor-dialog above");

    findDialog(floor).offsetHeight = 5000;
    floor.windowListeners.resize();

    assert.strictEqual(findDialog(floor).className, "floor-dialog");
});

test("the robots of a full room have the class crowded", () => {
    const issues = Array.from({ length: 20 }, (unused, index) => ({ number: index + 1 }));
    const floor = openFloor({ queued: issues, work: [{ number: 99 }] });

    assert.strictEqual(findRobot(floor, 1).className, "floor-robot-button mood-works crowded");
    assert.strictEqual(findRobot(floor, 99).className, "floor-robot-button mood-works");
});

test("a room without hidden issues has no list button", () => {
    const floor = openFloor({ done: [{ number: 1 }] });

    assert.ok(floor.stage.querySelector("button.floor-more") === null);
});

test("a click on a robot opens the dialog with the facts and the buttons", () => {
    const floor = openFloor({ work: [{ number: 9, note: "The owner blocked the issue.", actions: ["continue"] }] });

    openRobot(floor, 9);

    const dialog = findDialog(floor);
    assert.strictEqual(dialog.getAttribute("role"), "dialog");
    assert.strictEqual(dialog.getAttribute("aria-label"), "#9 Title");
    assert.ok(dialog.textContent.includes("The owner blocked the issue."));
    assert.strictEqual(dialog.querySelector("form").getAttribute("data-key"), "continue");
    assert.strictEqual(findRobot(floor, 9).getAttribute("aria-expanded"), "true");
    assert.ok(dialog.contains(floor.document.activeElement));
});

test("each way to close the dialog gives the focus back to the robot", () => {
    const ways = {
        "a second click": (floor) => openRobot(floor, 9),
        "a click on the floor": (floor) => click(floor, floor.stage),
        "the close button": (floor) => click(floor, floor.stage.querySelector("button.floor-close")),
        "Escape": (floor) => floor.document.dispatch("keydown", floor.document.body, { key: "Escape" }),
    };
    Object.entries(ways).forEach(([name, close]) => {
        const floor = openFloor({ work: [{ number: 9 }] });
        openRobot(floor, 9);
        close(floor);
        assert.ok(findDialog(floor) === null, name);
        assert.ok(floor.document.activeElement === findRobot(floor, 9), name);
    });
});

test("a click in the dialog or outside the floor does not close it", () => {
    const floor = openFloor({ work: [{ number: 9 }] });
    openRobot(floor, 9);

    click(floor, findDialog(floor).querySelector("p"));
    click(floor, floor.document.body);

    assert.ok(findDialog(floor) !== null);
});

test("an update without a change moves nothing and keeps the dialog and the focus", () => {
    const rooms = { work: [{ number: 9 }], review: [{ number: 14 }] };
    const floor = openFloor(rooms);
    openRobot(floor, 9);
    const dialog = findDialog(floor);
    const button = dialog.querySelector("form").querySelector("button");
    button.focus();
    const place = readPlace(floor, 14);

    updateRooms(floor, rooms);

    assert.strictEqual(floor.frames.length, 0);
    assert.strictEqual(readPlace(floor, 14), place);
    assert.ok(findDialog(floor) === dialog);
    assert.ok(floor.document.activeElement === button);
});

test("new facts replace the old facts, and the focus stays on the same button", () => {
    const floor = openFloor({ work: [{ number: 9, actions: ["approve", "block"] }] });
    openRobot(floor, 9);
    findDialog(floor).querySelectorAll("form")[1].querySelector("button").focus();

    updateRooms(floor, { work: [{ number: 9, note: "New note", actions: ["block"] }] });

    assert.ok(findDialog(floor).textContent.includes("New note"));
    assert.ok(floor.document.activeElement === findDialog(floor).querySelector("form").querySelector("button"));
});

test("the focus goes to the close button when the focused button goes away", () => {
    const floor = openFloor({ work: [{ number: 9, actions: ["approve"] }] });
    openRobot(floor, 9);
    findDialog(floor).querySelector("form").querySelector("button").focus();

    updateRooms(floor, { work: [{ number: 9, actions: ["block"] }] });

    assert.ok(floor.document.activeElement === floor.stage.querySelector("button.floor-close"));
});

test("an issue in another room rides to its new place", () => {
    const floor = openFloor({ work: [{ number: 9 }] });
    const oldPlace = readPlace(floor, 9);

    updateRooms(floor, { review: [{ number: 9 }] });
    assert.strictEqual(readPlace(floor, 9), oldPlace);
    passTime(floor, 0);
    passTime(floor, 200);
    const placeInRide = readPlace(floor, 9);
    passTime(floor, LONGEST_RIDE_MILLISECONDS);

    const expected = readPlace(openFloor({ review: [{ number: 9 }] }), 9);
    assert.notStrictEqual(placeInRide, oldPlace);
    assert.notStrictEqual(placeInRide, expected);
    assert.strictEqual(readPlace(floor, 9), expected);
    assert.strictEqual(floor.frames.length, 0);
});

test("a second update in a ride sends the robot to the newest place", () => {
    const floor = openFloor({ work: [{ number: 9 }] });
    updateRooms(floor, { review: [{ number: 9 }] });
    passTime(floor, 0);
    passTime(floor, 200);

    updateRooms(floor, { done: [{ number: 9 }] });
    finishRides(floor);

    assert.strictEqual(readPlace(floor, 9), readPlace(openFloor({ done: [{ number: 9 }] }), 9));
    assert.strictEqual(floor.frames.length, 0);
});

test("with reduced motion, the robot is at its new place at once", () => {
    const floor = openFloor({ work: [{ number: 9 }] }, { reducedMotion: true });

    updateRooms(floor, { review: [{ number: 9 }] });

    assert.strictEqual(readPlace(floor, 9), readPlace(openFloor({ review: [{ number: 9 }] }), 9));
    assert.strictEqual(floor.frames.length, 0);
});

test("the dialog closes when its issue leaves the board", () => {
    const floor = openFloor({ work: [{ number: 9 }, { number: 10 }] });
    openRobot(floor, 9);

    updateRooms(floor, { work: [{ number: 10 }] });
    finishRides(floor);

    assert.ok(findDialog(floor) === null);
    assert.ok(findRobot(floor, 9) === null);
});

test("the dialog and the robots stay when the window becomes narrow", () => {
    const floor = openFloor({ work: [{ number: 9 }] });
    openRobot(floor, 9);

    floor.main.clientWidth = NARROW;
    floor.stage.clientWidth = NARROW;
    floor.windowListeners.resize();

    assert.ok(findDialog(floor).textContent.includes("Note"));
    assert.strictEqual(readPlace(floor, 9), readPlace(openFloor({ work: [{ number: 9 }] }, { width: NARROW }), 9));
});

test("the floor becomes wider with the window, and a scroll bar does not change it", () => {
    const floor = openFloor({ work: [{ number: 9 }] });
    const readWidth = () => floor.stage.querySelector("svg").getAttribute("viewBox").split(" ")[2];
    const normalWidth = readWidth();

    floor.main.offsetWidth = 2 * WIDE;
    floor.main.clientWidth = 2 * WIDE;
    floor.windowListeners.resize();
    const widerWidth = readWidth();
    floor.main.clientWidth = 2 * WIDE - 15;
    floor.windowListeners.resize();

    assert.ok(Number(widerWidth) > Number(normalWidth));
    assert.strictEqual(readWidth(), widerWidth);
});

test("the focus stays on the button of the dialog when the layout changes", () => {
    const changes = {
        "a narrow window": (floor) => {
            floor.main.clientWidth = NARROW;
            floor.windowListeners.resize();
        },
        "a new room": (floor) => {
            floor.main.appendChild(floor.document.parse(renderRoom("old-stage", [{ number: 20 }])));
            floor.signalChange(floor.main);
        },
    };
    Object.entries(changes).forEach(([name, change]) => {
        const floor = openFloor({ work: [{ number: 9, actions: ["approve"] }] });
        openRobot(floor, 9);
        findDialog(floor).querySelector("form").querySelector("button").focus();

        change(floor);

        const button = findDialog(floor).querySelector("form").querySelector("button");
        assert.ok(floor.document.activeElement === button, name);
        assert.ok(floor.stage.contains(button), name);
    });
});

test("the page scrolls to the dialog that a click opens", () => {
    const floor = openFloor({ review: [{ number: 14 }] });

    openRobot(floor, 14);

    assert.ok(floor.document.scrolledTo === findDialog(floor));
});

function submitButton(floor) {
    floor.document.dispatch("submit", findDialog(floor).querySelector("form"));
}

test("the load after a button of the dialog opens the dialog again and gives it the focus", () => {
    const storage = new Map();
    const before = openFloor({ work: [{ number: 9 }] }, { storage });
    openRobot(before, 9);
    submitButton(before);
    updateRooms(before, { work: [{ number: 9, note: "Update before the load" }] });

    const after = openFloor({ work: [{ number: 9 }] }, { storage });

    assert.ok(after.document.activeElement === after.stage.querySelector("button.floor-close"));
    assert.ok(findDialog(openFloor({ work: [{ number: 9 }] }, { storage })) === null);
});

test("a load without a button of the dialog does not open the dialog", () => {
    const storage = new Map();
    openRobot(openFloor({ work: [{ number: 9 }] }, { storage }), 9);

    const after = openFloor({ work: [{ number: 9 }] }, { storage });

    assert.ok(findDialog(after) === null);
    assert.ok(after.document.activeElement === after.document.body);
});

test("a button that the person does not confirm does not open the dialog at the next load", () => {
    const storage = new Map();
    const before = openFloor({ work: [{ number: 9 }] }, { storage, refuseConfirm: true });
    openRobot(before, 9);
    submitButton(before);

    assert.ok(findDialog(openFloor({ work: [{ number: 9 }] }, { storage })) === null);
});

test("a button that opens a new tab does not open the dialog at the next load", () => {
    const storage = new Map();
    const before = openFloor({ work: [{ number: 9 }] }, { storage });
    openRobot(before, 9);
    findDialog(before).querySelector("form").setAttribute("target", "_blank");
    submitButton(before);

    assert.ok(findDialog(openFloor({ work: [{ number: 9 }] }, { storage })) === null);
});

test("the load after a button works when the issue is not on the board now", () => {
    const storage = new Map();
    const before = openFloor({ work: [{ number: 9 }] }, { storage });
    openRobot(before, 9);
    submitButton(before);

    assert.ok(findDialog(openFloor({ work: [{ number: 10 }] }, { storage })) === null);
});

test("after a new load, the robot rides from its last place with its open dialog", () => {
    const storage = new Map();
    const before = openFloor({ work: [{ number: 9 }] }, { storage });
    openRobot(before, 9);
    submitButton(before);

    const after = openFloor({ review: [{ number: 9 }] }, { storage });

    assert.strictEqual(readPlace(after, 9), readPlace(before, 9));
    assert.ok(findDialog(after) !== null);
    finishRides(after);
    assert.strictEqual(readPlace(after, 9), readPlace(openFloor({ review: [{ number: 9 }] }), 9));
});

test("the floor works without the storage, or with a wrong value in it", () => {
    const expected = readPlace(openFloor({ work: [{ number: 9 }] }), 9);
    const wrongValues = ["{", "null", "7", "{\"places\":7}", "{\"places\":{\"9\":\"far\"},\"openIssue\":{}}"];

    assert.strictEqual(readPlace(openFloor({ work: [{ number: 9 }] }, { brokenStorage: true }), 9), expected);
    wrongValues.forEach((value) => {
        const floor = openFloor({ work: [{ number: 9 }] }, { storage: new Map([[STORAGE_KEY, value]]) });
        assert.strictEqual(readPlace(floor, 9), expected, value);
        assert.ok(findDialog(floor) === null, value);
    });
});

test("a change of the stage area itself starts no update", () => {
    const floor = openFloor({ work: [{ number: 9 }] });
    const changes = floor.document.changes;

    floor.signalChange(findRobot(floor, 9));

    assert.strictEqual(floor.document.changes, changes);
});
