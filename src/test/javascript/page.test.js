"use strict";

const test = require("node:test");
const assert = require("node:assert");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");
const { FakeDocument, ELEMENT_NODE, TEXT_NODE, CARD_HEIGHT, LIST_HEIGHT } = require("./fake-dom.js");

const PAGE_SCRIPT = path.join(__dirname, "..", "..", "main", "resources", "web", "page.js");

/** The factory action is "stop" for a running factory and "start" for a stopped factory. */
function renderHeader(lastCheck, factoryAction) {
    const action = factoryAction || "stop";
    const buttonText = action === "stop" ? "Stop" : "Start";
    return "<header class=\"topbar\"><div class=\"health\"><div class=\"tile\"><span class=\"tile-label\">"
            + "Last GitHub check</span><span class=\"tile-value\">" + lastCheck + "</span></div></div>"
            + "<div class=\"factory-state state-running\"><form method=\"post\" action=\"/factory/" + action
            + "\" data-key=\"factory-" + action + "\"><button>" + buttonText + "</button></form></div></header>";
}

function renderForm(issueNumber, action) {
    return "<form method=\"post\" action=\"/issues/" + issueNumber + "/" + action + "\" data-key=\"" + action + "\">"
            + "<input type=\"hidden\" name=\"fingerprint\" value=\"f" + issueNumber + "\">"
            + "<button>" + action + "</button></form>";
}

/** The parts are the optional children of a card between the title and the buttons. */
function renderCard(issueNumber, title, parts, actions) {
    const forms = (actions || ["approve"]).map((action) => renderForm(issueNumber, action)).join("");
    return "<article class=\"card\" data-key=\"" + issueNumber + "\"><h3>#" + issueNumber + " " + title + "</h3>"
            + (parts || "") + "<div class=\"actions\">" + forms + "</div></article>";
}

function renderColumn(column, cards) {
    const content = cards.length === 0 ? "<p class=\"empty\">No issues</p>" : cards.join("");
    return "<section class=\"column status-" + column + "\" data-key=\"" + column + "\"><h2>"
            + "<span class=\"count\">" + cards.length + "</span></h2><div class=\"cards\">" + content
            + "</div></section>";
}

/** The warnings are the paragraphs between the header and the columns, for example the old check. */
function renderBoard(lastCheck, columns, warnings, factoryAction) {
    return renderHeader(lastCheck, factoryAction) + (warnings || "") + "<main class=\"columns\">" + columns.join("")
            + "</main>";
}

const OLD_CHECK_WARNING = "<p class=\"warning\">The last GitHub check is old.</p>";
const STOPPED_NOTICE = "<p class=\"notice\">The factory is stopped.</p>";
const REASON = "<p class=\"reason\">Waits for an approval.</p>";
const LIVE_BOX = "<div class=\"live-box\"><p class=\"live-title\">Live conversation open</p></div>";
const REVIEWS = "<ul class=\"reviews\"><li class=\"review none\">Code</li></ul>";
const ENTRIES = "<p class=\"entries\">implement 1/3</p>";

function renderCards(issueNumbers, title) {
    return issueNumbers.map((issueNumber) => renderCard(issueNumber, title || "Title"));
}

/** Loads page.js in a page that shows the board, with a fake fetch, event stream, and session storage. */
function openPage(boardHtml, storedValues) {
    const document = new FakeDocument();
    const board = document.createElement("div");
    board.setAttribute("id", "board");
    board.innerHTML = boardHtml;
    document.body.appendChild(board);
    const page = { document, board, serverHtml: boardHtml, consoleHtml: renderConsoleLines([]), eventSources: [],
        requests: [], storedValues: storedValues || new Map() };
    class FakeEventSource {
        constructor() {
            this.listeners = {};
            this.readyState = 1;
            page.eventSources.push(this);
        }

        addEventListener(type, listener) {
            this.listeners[type] = listener;
        }
    }
    FakeEventSource.CLOSED = 2;
    const fetch = (address) => {
        page.requests.push(address);
        return Promise.resolve({
            status: 200,
            ok: true,
            text: () => Promise.resolve(address === "/console" ? page.consoleHtml : page.serverHtml),
        });
    };
    const window = {
        addEventListener() {},
        setTimeout() {},
        confirm: () => true,
        location: { reload() {} },
        sessionStorage: {
            getItem: (name) => page.storedValues.has(name) ? page.storedValues.get(name) : null,
            setItem: (name, value) => page.storedValues.set(name, value),
            removeItem: (name) => page.storedValues.delete(name),
        },
    };
    const context = vm.createContext({ document, window, fetch, EventSource: FakeEventSource,
        Node: { ELEMENT_NODE, TEXT_NODE } });
    vm.runInContext(fs.readFileSync(PAGE_SCRIPT, "utf8"), context);
    return page;
}

function renderConsoleLines(numbers) {
    if (numbers.length === 0) {
        return "<p class=\"empty\">No events yet</p>";
    }
    return "<ol class=\"console-lines\">" + numbers.map((number) => "<li class=\"console-line\" data-key=\"" + number
            + "\">Line " + number + "</li>").join("") + "</ol>";
}

const BOARD_WITH_CONSOLE = "<header class=\"topbar\"><button type=\"button\" id=\"console-button\" "
        + "aria-expanded=\"false\">Console</button></header><div class=\"workspace\"><main class=\"columns\"></main>"
        + "<aside id=\"console\" data-keep=\"\"><button type=\"button\" id=\"console-close\">x</button>"
        + "<div id=\"console-content\"></div></aside></div>";

function waitForAnswers() {
    return new Promise((resolve) => setImmediate(resolve));
}

async function click(page, id) {
    page.document.dispatch("click", page.document.getElementById(id));
    await waitForAnswers();
}

async function openPageWithOpenConsole(numbers) {
    const page = openPage(BOARD_WITH_CONSOLE);
    page.consoleHtml = renderConsoleLines(numbers);
    await click(page, "console-button");
    return page;
}

async function sendConsoleLines(page, numbers) {
    page.consoleHtml = renderConsoleLines(numbers);
    await sendBoardEvent(page, BOARD_WITH_CONSOLE);
}

function isConsoleOpen(page) {
    return page.document.body.classList.contains("console-open");
}

function findConsoleList(page) {
    return page.board.querySelector("ol.console-lines");
}

/** The server sends the event "board", and the page fetches the new board. */
async function sendBoardEvent(page, newBoardHtml) {
    page.serverHtml = newBoardHtml;
    page.eventSources[page.eventSources.length - 1].listeners.board();
    await new Promise((resolve) => setImmediate(resolve));
}

function findColumn(page, column) {
    return page.board.querySelectorAll("section.column").find((section) => section.getAttribute("data-key") === column);
}

function findCardList(page, column) {
    return findColumn(page, column).querySelector("div.cards");
}

function findCard(page, issueNumber) {
    return page.board.querySelectorAll("article.card")
            .find((card) => card.getAttribute("data-key") === String(issueNumber));
}

/** A strictEqual on two nodes writes a diff of the full tree, which takes minutes. This check writes no diff. */
function assertSameNode(actual, expected, description) {
    assert.ok(actual === expected, description + " is not the same node");
}

test("an event without a change touches nothing and keeps the scroll positions", async () => {
    const html = renderBoard("10:00", [renderColumn("queued", renderCards([1, 2, 3, 4, 5])),
        renderColumn("done", renderCards([6, 7, 8, 9]))]);
    const page = openPage(html);
    findCardList(page, "queued").scrollTop = 150;
    findCardList(page, "done").scrollTop = 220;
    page.board.querySelector("main.columns").scrollLeft = 40;
    const changesBefore = page.document.changes;

    await sendBoardEvent(page, html);

    assert.strictEqual(page.document.changes, changesBefore);
    assert.strictEqual(findCardList(page, "queued").scrollTop, 150);
    assert.strictEqual(findCardList(page, "done").scrollTop, 220);
    assert.strictEqual(page.board.querySelector("main.columns").scrollLeft, 40);
});

test("a change of only the header keeps the columns and the focus", async () => {
    const columns = [renderColumn("queued", renderCards([1, 2, 3]))];
    const page = openPage(renderBoard("10:00", columns));
    const main = page.board.querySelector("main.columns");
    const queued = findColumn(page, "queued");
    findCardList(page, "queued").scrollTop = 120;
    findCard(page, 2).querySelector("button").focus();

    await sendBoardEvent(page, renderBoard("10:01", columns));

    assert.match(page.board.querySelector("header.topbar").textContent, /10:01/);
    assertSameNode(page.board.querySelector("main.columns"), main, "The columns");
    assertSameNode(findColumn(page, "queued"), queued, "The column");
    assert.strictEqual(findCardList(page, "queued").scrollTop, 120);
    assertSameNode(page.document.activeElement, findCard(page, 2).querySelector("button"), "The focus");
});

test("a warning that goes away keeps the columns and the scroll positions", async () => {
    const columns = [renderColumn("queued", renderCards([1, 2, 3, 4, 5]))];
    const page = openPage(renderBoard("10:00", columns, OLD_CHECK_WARNING + STOPPED_NOTICE));
    const main = page.board.querySelector("main.columns");
    const list = findCardList(page, "queued");
    list.scrollTop = 150;
    main.scrollLeft = 40;
    findCard(page, 3).querySelector("button").focus();

    await sendBoardEvent(page, renderBoard("10:01", columns));

    assertSameNode(page.board.querySelector("p.warning"), null, "The warning");
    assertSameNode(page.board.querySelector("p.notice"), null, "The notice");
    assertSameNode(page.board.querySelector("main.columns"), main, "The columns");
    assertSameNode(findCardList(page, "queued"), list, "The list of cards");
    assert.strictEqual(list.scrollTop, 150);
    assert.strictEqual(main.scrollLeft, 40);
    assertSameNode(page.document.activeElement, findCard(page, 3).querySelector("button"), "The focus");
});

test("a warning that comes keeps the columns and the scroll positions", async () => {
    const columns = [renderColumn("queued", renderCards([1, 2, 3, 4, 5]))];
    const page = openPage(renderBoard("10:00", columns));
    const main = page.board.querySelector("main.columns");
    findCardList(page, "queued").scrollTop = 150;

    await sendBoardEvent(page, renderBoard("10:01", columns, OLD_CHECK_WARNING));

    assert.ok(page.board.querySelector("p.warning") !== null);
    assertSameNode(page.board.querySelector("main.columns"), main, "The columns");
    assert.strictEqual(findCardList(page, "queued").scrollTop, 150);
});

test("an optional part of a card that goes away keeps the buttons and the focus", async () => {
    const page = openPage(renderBoard("10:00", [renderColumn("queued",
            [renderCard(1, "Title", REASON + LIVE_BOX + REVIEWS + ENTRIES)])]));
    const card = findCard(page, 1);
    const actions = card.querySelector("div.actions");
    const button = actions.querySelector("button");
    const reviews = card.querySelector("ul.reviews");
    button.focus();

    await sendBoardEvent(page, renderBoard("10:00", [renderColumn("queued",
            [renderCard(1, "Title", REVIEWS + ENTRIES)])]));

    assertSameNode(card.querySelector("p.reason"), null, "The reason");
    assertSameNode(card.querySelector("div.live-box"), null, "The live box");
    assertSameNode(card.querySelector("ul.reviews"), reviews, "The reviews");
    assertSameNode(card.querySelector("div.actions"), actions, "The actions");
    assertSameNode(actions.querySelector("button"), button, "The button");
    assertSameNode(page.document.activeElement, button, "The focus");
});

test("an optional part of a card that comes keeps the buttons and the focus", async () => {
    const page = openPage(renderBoard("10:00", [renderColumn("queued", [renderCard(1, "Title", REVIEWS + ENTRIES)])]));
    const card = findCard(page, 1);
    const actions = card.querySelector("div.actions");
    const button = actions.querySelector("button");
    button.focus();

    await sendBoardEvent(page, renderBoard("10:00", [renderColumn("queued",
            [renderCard(1, "Title", REASON + LIVE_BOX + REVIEWS + ENTRIES)])]));

    assert.ok(card.querySelector("div.live-box") !== null);
    assertSameNode(card.querySelector("div.actions"), actions, "The actions");
    assertSameNode(page.document.activeElement, button, "The focus");
});

test("a button that goes away does not move the focus to the button of a different action", async () => {
    const page = openPage(renderBoard("10:00", [renderColumn("queued",
            [renderCard(1, "Title", "", ["approve", "block", "start-again"])])]));
    findCard(page, 1).querySelector("button").focus();

    await sendBoardEvent(page, renderBoard("10:00", [renderColumn("queued",
            [renderCard(1, "Title", "", ["block", "start-again"])])]));

    assertSameNode(page.document.activeElement, page.document.body, "The focus");
});

test("the button of an action that stays keeps the focus when an earlier action goes away", async () => {
    const page = openPage(renderBoard("10:00", [renderColumn("queued",
            [renderCard(1, "Title", "", ["approve", "block", "start-again"])])]));
    const blockForm = findCard(page, 1).querySelectorAll("form")[1];
    const blockButton = blockForm.querySelector("button");
    blockButton.focus();

    await sendBoardEvent(page, renderBoard("10:00", [renderColumn("queued",
            [renderCard(1, "Title", "", ["block", "start-again"])])]));

    assertSameNode(page.document.activeElement, blockButton, "The focus");
    assert.strictEqual(blockForm.getAttribute("action"), "/issues/1/block");
});

test("the Stop button that becomes Start does not keep the focus", async () => {
    const columns = [renderColumn("queued", renderCards([1]))];
    const page = openPage(renderBoard("10:00", columns, "", "stop"));
    page.board.querySelector("header.topbar").querySelector("button").focus();

    await sendBoardEvent(page, renderBoard("10:00", columns, "", "start"));

    assert.match(page.board.querySelector("header.topbar").textContent, /Start/);
    assertSameNode(page.document.activeElement, page.document.body, "The focus");
});

test("a change of one card keeps the other cards, the scroll position, and the focus", async () => {
    const page = openPage(renderBoard("10:00", [renderColumn("queued", renderCards([1, 2, 3, 4]))]));
    const firstCard = findCard(page, 1);
    const changedCard = findCard(page, 2);
    const lastCard = findCard(page, 4);
    const focusedButton = findCard(page, 3).querySelector("button");
    findCardList(page, "queued").scrollTop = 130;
    focusedButton.focus();
    const changedCards = [renderCard(1, "Title"), renderCard(2, "New title"), renderCard(3, "Title"),
        renderCard(4, "Title")];

    await sendBoardEvent(page, renderBoard("10:00", [renderColumn("queued", changedCards)]));

    assertSameNode(findCard(page, 1), firstCard, "The first card");
    assertSameNode(findCard(page, 2), changedCard, "The changed card");
    assertSameNode(findCard(page, 4), lastCard, "The last card");
    assert.match(findCard(page, 2).textContent, /#2 New title/);
    assert.strictEqual(findCardList(page, "queued").scrollTop, 130);
    assertSameNode(page.document.activeElement, focusedButton, "The focus");
});

test("a card that comes above the view keeps the cards in view", async () => {
    const page = openPage(renderBoard("10:00", [renderColumn("queued", renderCards([2, 3, 4, 5, 6]))]));
    findCardList(page, "queued").scrollTop = 250;

    await sendBoardEvent(page, renderBoard("10:00", [renderColumn("queued", renderCards([1, 2, 3, 4, 5, 6]))]));

    assert.strictEqual(findCardList(page, "queued").scrollTop, 250 + CARD_HEIGHT);
    assert.strictEqual(findCard(page, 4).getBoundingClientRect().top, -50);
});

test("a card that goes above the view keeps the cards in view", async () => {
    const page = openPage(renderBoard("10:00", [renderColumn("queued", renderCards([1, 2, 3, 4, 5, 6]))]));
    const cardInView = findCard(page, 3);
    findCardList(page, "queued").scrollTop = 250;

    await sendBoardEvent(page, renderBoard("10:00", [renderColumn("queued", renderCards([2, 3, 4, 5, 6]))]));

    assert.strictEqual(findCardList(page, "queued").scrollTop, 250 - CARD_HEIGHT);
    assertSameNode(findCard(page, 3), cardInView, "The card in view");
    assert.strictEqual(cardInView.getBoundingClientRect().top, -50);
});

test("when the card at the top of the view goes, the next card stays in view", async () => {
    const page = openPage(renderBoard("10:00", [renderColumn("queued", renderCards([1, 2, 3, 4, 5, 6])),
        renderColumn("done", renderCards([]))]));
    const nextCard = findCard(page, 4);
    findCardList(page, "queued").scrollTop = 250;
    assert.strictEqual(nextCard.getBoundingClientRect().top, 50);

    await sendBoardEvent(page, renderBoard("10:00", [renderColumn("queued", renderCards([1, 2, 4, 5, 6])),
        renderColumn("done", renderCards([3]))]));

    assert.strictEqual(findCardList(page, "queued").scrollTop, 250 - CARD_HEIGHT);
    assertSameNode(findCard(page, 4), nextCard, "The next card");
    assert.strictEqual(nextCard.getBoundingClientRect().top, 50);
});

test("a card at the top of a list that the user did not scroll stays visible", async () => {
    const page = openPage(renderBoard("10:00", [renderColumn("queued", renderCards([2, 3]))]));

    await sendBoardEvent(page, renderBoard("10:00", [renderColumn("queued", renderCards([1, 2, 3]))]));

    assert.strictEqual(findCardList(page, "queued").scrollTop, 0);
    assert.strictEqual(findCard(page, 1).getBoundingClientRect().top, 0);
});

test("a card that moves to another column leaves the first column and shows in the other", async () => {
    const page = openPage(renderBoard("10:00", [renderColumn("queued", renderCards([1])),
        renderColumn("done", renderCards([]))]));

    await sendBoardEvent(page, renderBoard("10:00", [renderColumn("queued", renderCards([])),
        renderColumn("done", renderCards([1]))]));

    assertSameNode(findCardList(page, "queued").querySelector("article.card"), null, "The card in Queued");
    assert.match(findCardList(page, "queued").textContent, /No issues/);
    assert.strictEqual(findCardList(page, "done").querySelector("article.card").getAttribute("data-key"), "1");
});

test("a busy button becomes usable after an update", async () => {
    const html = renderBoard("10:00", [renderColumn("queued", renderCards([1]))]);
    const page = openPage(html);
    const form = findCard(page, 1).querySelector("form");
    const button = form.querySelector("button");
    page.document.dispatch("submit", form);
    assert.ok(button.classList.contains("busy") && button.disabled);

    await sendBoardEvent(page, html);

    assertSameNode(form.querySelector("button"), button, "The button");
    assert.ok(!button.classList.contains("busy"));
    assert.ok(!button.disabled);
});

test("the board after the update has the HTML of the server", async () => {
    const page = openPage(renderBoard("10:00", [renderColumn("queued", renderCards([1, 2, 3])),
        renderColumn("done", [renderCard(4, "Title", REASON + LIVE_BOX + ENTRIES)])], OLD_CHECK_WARNING));
    const newHtml = renderBoard("10:05", [renderColumn("in-progress", renderCards([3])),
        renderColumn("queued", renderCards([2, 1], "Other")),
        renderColumn("done", [renderCard(4, "Title", LIVE_BOX + REVIEWS)])], STOPPED_NOTICE);

    await sendBoardEvent(page, newHtml);

    assert.strictEqual(serialize(page.board), serialize(openPage(newHtml).board));
});

test("the console is closed at first, and the page does not read its lines", async () => {
    const page = openPage(BOARD_WITH_CONSOLE);

    await sendBoardEvent(page, BOARD_WITH_CONSOLE);

    assert.ok(!isConsoleOpen(page));
    assert.deepStrictEqual(page.requests, ["/board"]);
});

test("the button opens the console with its lines, and closes it", async () => {
    const page = await openPageWithOpenConsole([1, 2]);
    const button = page.document.getElementById("console-button");

    assert.ok(isConsoleOpen(page));
    assert.strictEqual(button.getAttribute("aria-expanded"), "true");
    assert.match(findConsoleList(page).textContent, /Line 1Line 2/);

    await click(page, "console-button");

    assert.ok(!isConsoleOpen(page));
    assert.strictEqual(button.getAttribute("aria-expanded"), "false");
});

test("the button in the panel closes the console and gives the focus back", async () => {
    const page = await openPageWithOpenConsole([1]);

    await click(page, "console-close");

    assert.ok(!isConsoleOpen(page));
    assertSameNode(page.document.activeElement, page.document.getElementById("console-button"), "The focus");
});

test("a reload of the tab keeps the console open, and a new tab does not", async () => {
    const page = await openPageWithOpenConsole([1]);

    assert.ok(isConsoleOpen(openPage(BOARD_WITH_CONSOLE, page.storedValues)));
    assert.ok(!isConsoleOpen(openPage(BOARD_WITH_CONSOLE)));

    await click(page, "console-button");

    assert.ok(!isConsoleOpen(openPage(BOARD_WITH_CONSOLE, page.storedValues)));
});

test("an update of the board keeps the console open and its lines", async () => {
    const page = await openPageWithOpenConsole([1, 2]);
    const list = findConsoleList(page);

    await sendConsoleLines(page, [1, 2, 3]);

    assert.ok(isConsoleOpen(page));
    assert.strictEqual(page.document.getElementById("console-button").getAttribute("aria-expanded"), "true");
    assertSameNode(findConsoleList(page), list, "The list");
    assert.strictEqual(list.children.length, 3);
});

test("the console follows the new lines when its end is in view", async () => {
    const page = await openPageWithOpenConsole([1, 2, 3, 4, 5]);
    const list = findConsoleList(page);
    list.scrollTop = 5 * CARD_HEIGHT - LIST_HEIGHT;

    await sendConsoleLines(page, [1, 2, 3, 4, 5, 6]);

    assert.strictEqual(list.scrollTop, 6 * CARD_HEIGHT);
});

test("the console does not move when the user reads the older lines", async () => {
    const page = await openPageWithOpenConsole([1, 2, 3, 4, 5, 6]);
    const list = findConsoleList(page);
    list.scrollTop = 150;

    await sendConsoleLines(page, [2, 3, 4, 5, 6, 7]);

    assert.strictEqual(list.scrollTop, 150 - CARD_HEIGHT);
});

function serialize(node) {
    if (node.nodeType === TEXT_NODE) {
        return node.nodeValue;
    }
    const attributes = node.attributes.map((attribute) => " " + attribute.name + "=\"" + attribute.value + "\"");
    return "<" + node.nodeName + attributes.join("") + ">" + node.childNodes.map(serialize).join("") + "</>";
}
