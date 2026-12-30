"use strict";

// Draws the factory floor in the stage area: the belt, the rooms, the robots, and the dialog. It copies the drawings
// and the facts from the rooms of the server, so it knows no stage name and no button. page.js updates the rooms.
(function () {
    var WIDE_FLOOR_WIDTH = 900;
    var ROBOT_WIDTH = 122;
    var ROBOT_HEIGHT = 136;
    var BUBBLE_HEIGHT = 44;
    var BUBBLE_SHIFT = 8;
    var DISTANCE_BELOW_ROBOT = 52;
    var DIALOG_MARGIN = 10;
    var TAIL_MARGIN = 28;
    var MAXIMUM_RIDE_MILLISECONDS = 1300;
    var STORAGE_KEY = "factory-floor";
    // In a window with a smaller height, the floor scrolls, so that the robots do not become too small.
    var MINIMUM_FLOOR_HEIGHT = 530;

    var layoutName = "";
    var belt = null;
    // The place of each robot on the belt now, and the place where it goes, by issue number.
    var places = {};
    var targets = {};
    var rides = {};
    // The place of the button "+N" on the belt, by room key.
    var morePlaces = {};
    // The number of the open issue, or the key of the room with the open list. One of them or none is open.
    var openIssue = null;
    var openRoom = null;
    // The issue whose dialog the next load opens again. Only a button of the dialog sets it.
    var issueOfNextLoad = null;

    function findFloor() {
        return document.querySelector("main.floor");
    }

    function findStage() {
        return document.querySelector("div.floor-stage");
    }

    function findDialog() {
        return findStage().querySelector("div.floor-dialog");
    }

    function readRooms() {
        return findFloor().querySelectorAll("section.floor-room");
    }

    function readRobots(room) {
        return Array.from(room.querySelectorAll("article.floor-robot"));
    }

    function readIssue(robot) {
        return robot.getAttribute("data-key");
    }

    function findSourceRobot(issueNumber) {
        return Array.from(findFloor().querySelectorAll("article.floor-robot")).find(function (robot) {
            return readIssue(robot) === issueNumber;
        }) || null;
    }

    function findRobotButton(issueNumber) {
        return Array.from(findStage().querySelectorAll("button.floor-robot-button")).find(function (button) {
            return button.getAttribute("data-issue") === issueNumber;
        }) || null;
    }

    function findMoreButton(roomKey) {
        return Array.from(findStage().querySelectorAll("button.floor-more")).find(function (button) {
            return button.getAttribute("data-room") === roomKey;
        }) || null;
    }

    function createElement(tagName, className) {
        var element = document.createElement(tagName);
        element.className = className;
        return element;
    }

    function createButton(className, text) {
        var button = createElement("button", className);
        button.setAttribute("type", "button");
        button.textContent = text;
        return button;
    }

    function setPosition(element, x, y) {
        element.style.left = x / belt.width * 100 + "%";
        element.style.top = y / belt.height * 100 + "%";
    }

    // Each update draws again only the parts that changed, so the robots and the focus stay.
    function updateFloor() {
        if (findFloor() === null || findStage() === null) {
            return;
        }
        var rooms = Array.from(readRooms());
        drawSceneOfNewLayout(rooms);
        rooms.forEach(updateRoom);
        removeRobotsNotOnTheBoard();
        updateDialog();
        saveState();
    }

    // The scene changes with the rooms and with the shape of the window.
    function drawSceneOfNewLayout(rooms) {
        var wide = findFloor().clientWidth >= WIDE_FLOOR_WIDTH;
        var newBelt = window.FloorBelt.create(rooms.length, wide, measureWindowShape());
        var name = newBelt.width + " " + rooms.map(function (room) {
            return room.getAttribute("data-key");
        }).join(" ");
        if (name === layoutName && findStage().firstChild) {
            return;
        }
        var isFirstLayout = layoutName === "";
        layoutName = name;
        belt = newBelt;
        rides = {};
        places = isFirstLayout ? readSavedPlaces() : {};
        drawScene(rooms);
    }

    // offsetWidth contains the scroll bar, so the floor keeps its shape when a dialog adds a scroll bar.
    function measureWindowShape() {
        return findFloor().offsetWidth / Math.max(MINIMUM_FLOOR_HEIGHT, findFloor().clientHeight);
    }

    function drawScene(rooms) {
        var stage = findStage();
        removeOldScene(stage);
        stage.appendChild(createDrawing("floor-ground", rooms.map(drawGround).join("")));
        var lastRoom = rooms.length - 1;
        rooms.slice(0, lastRoom).forEach(function (room, index) {
            stage.appendChild(copyRoomDrawing(room, belt.rooms[index]));
        });
        stage.appendChild(createDrawing("floor-belt", drawBelt()));
        stage.appendChild(copyRoomDrawing(rooms[lastRoom], belt.rooms[lastRoom]));
        rooms.forEach(function (room, index) {
            var sign = createElement("div", "floor-stage-sign");
            sign.setAttribute("data-room", room.getAttribute("data-key"));
            sign.style.maxWidth = belt.rooms[index].width / belt.width * 100 - 2 + "%";
            setPosition(sign, belt.rooms[index].signX, belt.rooms[index].signY);
            stage.appendChild(sign);
        });
    }

    // The dialog stays in the page, because a removed dialog loses the focus.
    function removeOldScene(stage) {
        var dialog = findDialog();
        Array.from(stage.childNodes).forEach(function (node) {
            if (node !== dialog) {
                stage.removeChild(node);
            }
        });
    }

    function createDrawing(className, shapes) {
        var holder = createElement("div", className);
        holder.innerHTML = "<svg viewBox=\"0 0 " + belt.width + " " + belt.height + "\" aria-hidden=\"true\">" + shapes
            + "</svg>";
        return holder;
    }

    // The class of the room gives the color of its ground.
    function drawGround(room, index) {
        var area = belt.rooms[index];
        return "<rect class=\"floor-area " + room.className.replace("floor-room", "") + "\" x=\"" + area.x + "\" y=\""
            + area.y + "\" width=\"" + area.width + "\" height=\"" + area.height + "\"></rect>";
    }

    function drawBelt() {
        return "<path class=\"belt-side\" transform=\"translate(0 13)\" d=\"" + belt.path + "\"></path>"
            + "<path class=\"belt-side\" d=\"" + belt.path + "\"></path>"
            + "<path class=\"belt-top\" d=\"" + belt.path + "\"></path>"
            + "<path class=\"belt-lines\" d=\"" + belt.path + "\"></path>";
    }

    function copyRoomDrawing(room, area) {
        var drawing = room.querySelector("svg.floor-drawing").cloneNode(true);
        var size = drawing.getAttribute("viewBox").split(" ");
        var width = area.drawing.height * size[2] / size[3];
        var shift = { left: 0, center: width / 2, right: width }[area.drawing.align];
        drawing.style.width = width / belt.width * 100 + "%";
        setPosition(drawing, area.drawing.x - shift, area.drawing.y);
        return drawing;
    }

    function updateRoom(room, index) {
        var robots = readRobots(room);
        var maximum = Number(room.getAttribute("data-maximum")) || robots.length;
        var found = window.FloorBelt.findPlaces(belt.rooms[index], robots.length, maximum);
        updateSign(room);
        updateMoreButton(room, found);
        robots.forEach(function (robot, robotIndex) {
            if (robotIndex < found.distances.length) {
                updateRobot(robot, found.isCrowded);
                moveRobot(readIssue(robot), found.distances[robotIndex]);
            } else {
                removeRobot(readIssue(robot));
            }
        });
    }

    function updateSign(room) {
        var sign = Array.from(findStage().querySelectorAll("div.floor-stage-sign")).find(function (candidate) {
            return candidate.getAttribute("data-room") === room.getAttribute("data-key");
        });
        replaceChangedContent(sign, [room.querySelector("h2.floor-sign")]);
    }

    // Copies the nodes only when they are different, so that an update without a change touches nothing.
    function replaceChangedContent(holder, sources) {
        var source = sources.map(function (node) {
            return node.outerHTML;
        }).join("");
        if (holder.copiedSource === source) {
            return false;
        }
        holder.copiedSource = source;
        while (holder.firstChild) {
            holder.removeChild(holder.firstChild);
        }
        sources.forEach(function (node) {
            holder.appendChild(node.cloneNode(true));
        });
        return true;
    }

    // The button opens the list of all the issues of the room.
    function updateMoreButton(room, found) {
        var roomKey = room.getAttribute("data-key");
        var button = findMoreButton(roomKey);
        if (found.hiddenCount === 0) {
            if (button !== null) {
                findStage().removeChild(button);
            }
            return;
        }
        if (button === null) {
            button = createButton("floor-more", "");
            button.setAttribute("data-room", roomKey);
            findStage().appendChild(button);
        }
        if (morePlaces[roomKey] !== found.moreDistance || !button.style.left) {
            morePlaces[roomKey] = found.moreDistance;
            var point = window.FloorBelt.findPoint(belt, found.moreDistance);
            setPosition(button, point.x, point.y);
        }
        var text = "+" + found.hiddenCount;
        if (button.textContent !== text) {
            button.textContent = text;
            button.setAttribute("aria-label", text + ". Show all the issues of this room");
        }
    }

    function updateRobot(robot, isCrowded) {
        var issueNumber = readIssue(robot);
        var button = findRobotButton(issueNumber);
        if (button === null) {
            button = createButton("floor-robot-button", "");
            button.setAttribute("data-issue", issueNumber);
            button.setAttribute("aria-expanded", "false");
            button.style.width = ROBOT_WIDTH / belt.width * 100 + "%";
            findStage().appendChild(button);
        }
        var className = "floor-robot-button " + robot.className.replace("floor-robot", "").trim()
            + (isCrowded ? " crowded" : "");
        if (button.className !== className) {
            button.className = className;
        }
        if (button.getAttribute("aria-label") !== robot.getAttribute("data-label")) {
            button.setAttribute("aria-label", robot.getAttribute("data-label"));
        }
        replaceChangedContent(button, [robot.querySelector("span.floor-bubble"), robot.querySelector("svg.robot")]);
    }

    function removeRobot(issueNumber) {
        var button = findRobotButton(issueNumber);
        if (button !== null) {
            findStage().removeChild(button);
        }
        delete places[issueNumber];
        delete targets[issueNumber];
        delete rides[issueNumber];
    }

    function removeRobotsNotOnTheBoard() {
        Array.from(findStage().querySelectorAll("button.floor-robot-button")).forEach(function (button) {
            var issueNumber = button.getAttribute("data-issue");
            if (findSourceRobot(issueNumber) === null) {
                removeRobot(issueNumber);
            }
        });
    }

    // A new robot stands at its place at once. A robot with another place rides to the new place.
    function moveRobot(issueNumber, target) {
        var isNewTarget = targets[issueNumber] !== target;
        targets[issueNumber] = target;
        if (places[issueNumber] === undefined || isMotionReduced()) {
            delete rides[issueNumber];
            standAt(issueNumber, target);
        } else if (places[issueNumber] === target && !rides[issueNumber]) {
            standAt(issueNumber, target);
        } else if (isNewTarget || !rides[issueNumber]) {
            startRide(issueNumber, target);
        }
    }

    function isMotionReduced() {
        return window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    }

    function standAt(issueNumber, distance) {
        var button = findRobotButton(issueNumber);
        if (places[issueNumber] === distance && button.style.left) {
            return;
        }
        places[issueNumber] = distance;
        var point = window.FloorBelt.findPoint(belt, distance);
        setPosition(button, point.x, point.y);
        button.style.zIndex = String(Math.round(point.y));
    }

    // A new ride replaces an earlier ride of the same robot. The robot starts slowly and stops slowly.
    function startRide(issueNumber, target) {
        var start = places[issueNumber];
        var duration = Math.min(MAXIMUM_RIDE_MILLISECONDS, 300 + Math.abs(target - start) * 0.8);
        var ride = {};
        var startTime = null;
        rides[issueNumber] = ride;
        standAt(issueNumber, start);
        function moveOneFrame(time) {
            if (rides[issueNumber] !== ride) {
                return;
            }
            startTime = startTime === null ? time : startTime;
            var part = Math.min(1, (time - startTime) / duration);
            standAt(issueNumber, part === 1 ? target : start + (target - start) * part * part * (3 - 2 * part));
            if (openIssue === issueNumber) {
                placeDialog();
            }
            if (part < 1) {
                window.requestAnimationFrame(moveOneFrame);
            } else {
                delete rides[issueNumber];
            }
        }
        window.requestAnimationFrame(moveOneFrame);
    }

    // The dialog shows the facts of one issue, or the list of one room.
    function updateDialog() {
        var content = createDialogContent();
        var dialog = findDialog();
        if (content === null) {
            openIssue = null;
            openRoom = null;
            if (dialog !== null) {
                findStage().removeChild(dialog);
            }
        } else {
            if (dialog === null) {
                dialog = createDialog();
            }
            fillDialog(dialog, content);
            placeDialog();
        }
        markOpenRobot();
    }

    function createDialog() {
        var dialog = createElement("div", "floor-dialog");
        dialog.setAttribute("role", "dialog");
        var closeButton = createButton("floor-close", "×");
        closeButton.setAttribute("aria-label", "Close the details");
        dialog.appendChild(closeButton);
        dialog.appendChild(createElement("div", "floor-dialog-content"));
        findStage().appendChild(dialog);
        return dialog;
    }

    function createDialogContent() {
        if (openIssue !== null) {
            var robot = findSourceRobot(openIssue);
            return robot === null ? null
                : { label: robot.getAttribute("data-label"), node: robot.querySelector("div.floor-facts") };
        }
        var room = Array.from(readRooms()).find(function (candidate) {
            return candidate.getAttribute("data-key") === openRoom;
        });
        return room === undefined ? null : { label: room.querySelector("h2.floor-sign").textContent,
            node: createIssueList(room) };
    }

    function createIssueList(room) {
        var list = createElement("div", "floor-list");
        list.appendChild(room.querySelector("h2.floor-sign").cloneNode(true));
        readRobots(room).forEach(function (robot) {
            var entry = createButton("floor-list-entry", robot.querySelector("summary").textContent);
            entry.setAttribute("data-issue", readIssue(robot));
            list.appendChild(entry);
        });
        return list;
    }

    function fillDialog(dialog, content) {
        if (dialog.getAttribute("aria-label") !== content.label) {
            dialog.setAttribute("aria-label", content.label);
        }
        var focused = document.activeElement;
        var hadFocus = dialog.contains(focused);
        var form = hadFocus ? focused.closest("form") : null;
        var formKey = form === null ? null : form.getAttribute("data-key");
        if (replaceChangedContent(dialog.querySelector("div.floor-dialog-content"), [content.node])
                && hadFocus && !dialog.contains(document.activeElement)) {
            findFocusTarget(dialog, formKey).focus({ preventScroll: true });
        }
    }

    // The same button gets the focus again. If it is not there now, the close button gets it.
    function findFocusTarget(dialog, formKey) {
        var form = Array.from(dialog.querySelectorAll("form")).find(function (candidate) {
            return formKey !== null && candidate.getAttribute("data-key") === formKey;
        });
        return form === undefined ? dialog.querySelector("button.floor-close") : form.querySelector("button");
    }

    function markOpenRobot() {
        Array.from(findStage().querySelectorAll("button.floor-robot-button")).forEach(function (button) {
            var expanded = String(button.getAttribute("data-issue") === openIssue);
            if (button.getAttribute("aria-expanded") !== expanded) {
                button.setAttribute("aria-expanded", expanded);
            }
        });
    }

    // The dialog is below a robot of the upper rows. It is above a robot of the lower rows, if it fits there.
    function placeDialog() {
        var stage = findStage();
        var dialog = findDialog();
        var scale = stage.clientWidth / belt.width;
        var anchor = findAnchor();
        var maximumLeft = stage.clientWidth - dialog.offsetWidth - DIALOG_MARGIN;
        var left = Math.max(DIALOG_MARGIN, Math.min(maximumLeft, anchor.x * scale - dialog.offsetWidth / 2));
        var tail = Math.max(TAIL_MARGIN, Math.min(dialog.offsetWidth - TAIL_MARGIN, anchor.x * scale - left));
        var topAbove = anchor.top * scale - BUBBLE_HEIGHT - dialog.offsetHeight;
        var isAbove = anchor.above && topAbove >= 0;
        var top = isAbove ? topAbove : anchor.bottom * scale + DIALOG_MARGIN;
        dialog.className = isAbove ? "floor-dialog above" : "floor-dialog";
        dialog.style.left = left + "px";
        dialog.style.top = top + "px";
        dialog.style.setProperty("--tail", tail + "px");
    }

    // The dialog points to the robot. For a list and for a hidden robot, it points to the button of the room.
    function findAnchor() {
        var isRobot = openIssue !== null && places[openIssue] !== undefined;
        var distance = isRobot ? places[openIssue]
            : morePlaces[readRooms()[findIndexOfOpenRoom()].getAttribute("data-key")];
        var point = window.FloorBelt.findPoint(belt, distance);
        return { x: isRobot ? point.x - BUBBLE_SHIFT : point.x, top: point.y - (isRobot ? ROBOT_HEIGHT : 0),
            bottom: point.y + DISTANCE_BELOW_ROBOT, above: point.y > belt.height * 0.6 };
    }

    function findIndexOfOpenRoom() {
        return Array.from(readRooms()).findIndex(function (room) {
            return openIssue === null ? room.getAttribute("data-key") === openRoom
                : readRobots(room).some(function (robot) {
                    return readIssue(robot) === openIssue;
                });
        });
    }

    function openDialog(issueNumber, roomKey) {
        openIssue = issueNumber;
        openRoom = roomKey;
        updateDialog();
        saveState();
        findDialog().querySelector("button.floor-close").focus({ preventScroll: true });
        findDialog().scrollIntoView({ block: "nearest" });
    }

    // The focus goes back to the robot, or to the button of the room.
    function closeDialog() {
        var opener = openIssue === null ? findMoreButton(openRoom)
            : findRobotButton(openIssue) || findMoreButton(readRooms()[findIndexOfOpenRoom()].getAttribute("data-key"));
        openIssue = null;
        openRoom = null;
        updateDialog();
        saveState();
        if (opener !== null) {
            opener.focus({ preventScroll: true });
        }
    }

    function handleClick(event) {
        var target = event.target;
        if (target.closest("div.floor-stage") === null) {
            return;
        }
        var robot = target.closest("button.floor-robot-button");
        var moreButton = target.closest("button.floor-more");
        var entry = target.closest("button.floor-list-entry");
        if (robot !== null && robot.getAttribute("data-issue") !== openIssue) {
            openDialog(robot.getAttribute("data-issue"), null);
        } else if (moreButton !== null && moreButton.getAttribute("data-room") !== openRoom) {
            openDialog(null, moreButton.getAttribute("data-room"));
        } else if (entry !== null) {
            openDialog(entry.getAttribute("data-issue"), null);
        } else if (findDialog() !== null
                && (target.closest("div.floor-dialog") === null || target.closest("button.floor-close") !== null)) {
            closeDialog();
        }
    }

    function handleKey(event) {
        if (event.key === "Escape" && findStage() !== null && findDialog() !== null) {
            closeDialog();
        }
    }

    // A button of the dialog loads the page again, but not without the confirm, and not when it opens a new tab.
    function handleSubmit(event) {
        var form = event.target;
        if (!event.defaultPrevented && form.closest("div.floor-dialog") !== null
                && form.getAttribute("target") !== "_blank") {
            issueOfNextLoad = openIssue;
            saveState();
        }
    }

    // The next page starts with these places.
    function saveState() {
        try {
            window.sessionStorage.setItem(STORAGE_KEY,
                JSON.stringify({ layout: layoutName, places: targets, openIssue: issueOfNextLoad }));
        } catch (exception) {
            // Without the storage, the robots start at their places.
        }
    }

    function readSavedState() {
        try {
            return JSON.parse(window.sessionStorage.getItem(STORAGE_KEY)) || {};
        } catch (exception) {
            return {};
        }
    }

    function readSavedPlaces() {
        var state = readSavedState();
        var savedPlaces = {};
        if (state.layout === layoutName && state.places) {
            Object.keys(state.places).forEach(function (issueNumber) {
                var place = state.places[issueNumber];
                if (typeof place === "number" && place >= 0 && place <= belt.length) {
                    savedPlaces[issueNumber] = place;
                }
            });
        }
        return savedPlaces;
    }

    function readSavedIssue() {
        var issueNumber = readSavedState().openIssue;
        return typeof issueNumber === "string" ? issueNumber : null;
    }

    // The robots of the stage area change their style in each frame of a ride. These changes need no update.
    function handleChanges(changes) {
        var stage = findStage();
        var isOutsideStage = Array.from(changes).some(function (change) {
            return stage === null || !stage.contains(change.target);
        });
        if (isOutsideStage) {
            updateFloor();
        }
    }

    // The dialog gets the focus again, so a person with a keyboard continues at the same place.
    function openDialogAgain(issueNumber) {
        if (issueNumber !== null && findStage() !== null && findSourceRobot(issueNumber) !== null) {
            openDialog(issueNumber, null);
        }
    }

    var issueOfLastPage = readSavedIssue();
    updateFloor();
    openDialogAgain(issueOfLastPage);
    document.addEventListener("click", handleClick);
    document.addEventListener("keydown", handleKey);
    // page.js is first in the page, so it asks for the confirm before this listener.
    document.addEventListener("submit", handleSubmit);
    window.addEventListener("resize", updateFloor);
    new MutationObserver(handleChanges).observe(document.getElementById("board"),
        { attributes: true, characterData: true, childList: true, subtree: true });
})();
