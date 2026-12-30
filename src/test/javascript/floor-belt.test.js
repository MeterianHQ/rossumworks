"use strict";

const test = require("node:test");
const assert = require("node:assert");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const BELT_SCRIPT = path.join(__dirname, "..", "..", "main", "resources", "web", "floor-belt.js");
const MAXIMUM_POINT_DISTANCE = 7;
const LAYOUTS = [1, 2, 3, 4, 5, 6, 7, 8].flatMap((roomCount) => [
    { roomCount, wide: true }, { roomCount, wide: false }, { roomCount, wide: true, windowShape: 2.6 }]);

function loadFloorBelt() {
    const window = {};
    vm.runInContext(fs.readFileSync(BELT_SCRIPT, "utf8"), vm.createContext({ window }));
    return window.FloorBelt;
}

const FloorBelt = loadFloorBelt();

function describeLayout(layout) {
    return layout.roomCount + " rooms, " + (layout.wide ? "wide" : "narrow")
        + (layout.windowShape ? ", window shape " + layout.windowShape : "");
}

function measure(first, second) {
    return Math.hypot(first.x - second.x, first.y - second.y);
}

test("the rooms are on the belt in their order, and do not overlap", () => {
    LAYOUTS.forEach((layout) => {
        const belt = FloorBelt.create(layout.roomCount, layout.wide, layout.windowShape);
        assert.strictEqual(belt.rooms.length, layout.roomCount);
        let lastEnd = -1;
        belt.rooms.forEach((room) => {
            assert.ok(room.start > lastEnd, describeLayout(layout) + ": a room starts before the end of the last room");
            assert.ok(room.end > room.start, describeLayout(layout) + ": a room has no space for a robot");
            lastEnd = room.end;
        });
        assert.ok(lastEnd <= belt.length, describeLayout(layout) + ": a room is after the end of the belt");
    });
});

test("each place of a room is in the area of the room", () => {
    LAYOUTS.forEach((layout) => {
        const belt = FloorBelt.create(layout.roomCount, layout.wide, layout.windowShape);
        belt.rooms.forEach((room) => {
            [room.start, room.end].forEach((distance) => {
                const point = FloorBelt.findPoint(belt, distance);
                assert.ok(point.x >= room.x && point.x <= room.x + room.width, describeLayout(layout) + ": wrong x");
                assert.ok(point.y >= room.y && point.y <= room.y + room.height, describeLayout(layout) + ": wrong y");
            });
        });
    });
});

test("the rooms fill the floor", () => {
    LAYOUTS.forEach((layout) => {
        const belt = FloorBelt.create(layout.roomCount, layout.wide, layout.windowShape);
        const area = belt.rooms.reduce((sum, room) => sum + room.width * room.height, 0);
        assert.ok(Math.abs(area - belt.width * belt.height) < 1, describeLayout(layout));
    });
});

test("the belt has no hole, also at a corner", () => {
    LAYOUTS.forEach((layout) => {
        const points = FloorBelt.create(layout.roomCount, layout.wide, layout.windowShape).points;
        points.slice(1).forEach((point, index) => {
            assert.ok(measure(point, points[index]) <= MAXIMUM_POINT_DISTANCE, describeLayout(layout));
            assert.ok(point.distance > points[index].distance, describeLayout(layout));
        });
    });
});

test("the belt stays on the floor after its start", () => {
    LAYOUTS.filter((layout) => layout.roomCount > 1).forEach((layout) => {
        const belt = FloorBelt.create(layout.roomCount, layout.wide, layout.windowShape);
        belt.points.filter((point) => point.distance > 50).forEach((point) => {
            assert.ok(point.x > 0 && point.x < belt.width, describeLayout(layout));
            assert.ok(point.y > 0 && point.y < belt.height, describeLayout(layout));
        });
    });
});

test("a wide floor goes around, and a narrow floor has one room in each row", () => {
    const countRows = (belt) => new Set(belt.rooms.map((room) => room.y)).size;
    assert.strictEqual(countRows(FloorBelt.create(4, true)), 2);
    assert.strictEqual(countRows(FloorBelt.create(6, true)), 2);
    assert.strictEqual(countRows(FloorBelt.create(7, true)), 3);
    assert.strictEqual(countRows(FloorBelt.create(4, false)), 4);
});

test("a floor that fits in the window gets the shape of a wider window", () => {
    [1, 2, 4, 6].forEach((roomCount) => {
        const belt = FloorBelt.create(roomCount, true, 2.6);
        assert.ok(belt.width / belt.height >= 2.6 && belt.width / belt.height < 2.61, roomCount + " rooms");
    });
});

test("a floor keeps its normal width when it does not fit, or when the window is less wide", () => {
    assert.strictEqual(FloorBelt.create(4, true, 1.2).width, FloorBelt.create(4, true).width);
    assert.strictEqual(FloorBelt.create(7, true, 2.6).width, FloorBelt.create(7, true).width);
    assert.strictEqual(FloorBelt.create(4, false, 2.6).width, FloorBelt.create(4, false).width);
});

test("one robot is in the middle of its room", () => {
    const places = FloorBelt.findPlaces({ start: 100, end: 500 }, 1, 100);
    assert.deepEqual(Array.from(places.distances), [300]);
    assert.strictEqual(places.hiddenCount, 0);
});

test("the robots have the normal space when the room permits it", () => {
    const places = FloorBelt.findPlaces({ start: 0, end: 1000 }, 3, 100);
    assert.deepEqual(Array.from(places.distances), [335, 500, 665]);
});

test("a full room hides the robots that do not fit", () => {
    const places = FloorBelt.findPlaces({ start: 0, end: 700 }, 30, 100);
    const distances = Array.from(places.distances);
    distances.slice(1).forEach((distance, index) => assert.ok(distance - distances[index] >= 90));
    assert.ok(distances[0] >= 0 && distances[distances.length - 1] <= 700);
    assert.strictEqual(distances.length + places.hiddenCount, 30);
});

test("a room shows no more robots than its maximum", () => {
    const places = FloorBelt.findPlaces({ start: 0, end: 1000 }, 8, 3);
    assert.strictEqual(places.distances.length, 3);
    assert.strictEqual(places.hiddenCount, 5);
});

test("the last room shows two robots for two issues, and a robot for more issues, with each number of rooms", () => {
    [true, false].forEach((wide) => {
        for (let roomCount = 1; roomCount <= 14; roomCount++) {
            const lastRoom = FloorBelt.create(roomCount, wide).rooms[roomCount - 1];
            const name = roomCount + " rooms, wide: " + wide;
            assert.strictEqual(FloorBelt.findPlaces(lastRoom, 2, 3).distances.length, 2, name);
            assert.ok(FloorBelt.findPlaces(lastRoom, 20, 3).distances.length >= 1, name);
        }
    });
});

test("the button of the hidden robots has a place of its own after the last robot", () => {
    const full = FloorBelt.findPlaces({ start: 0, end: 700 }, 30, 100);
    const limited = FloorBelt.findPlaces({ start: 0, end: 1000 }, 8, 3);
    [[full, 700], [limited, 1000]].forEach(([places, end]) => {
        assert.ok(places.moreDistance - places.distances[places.distances.length - 1] >= 90);
        assert.ok(places.moreDistance <= end);
    });
    assert.strictEqual(FloorBelt.findPlaces({ start: 0, end: 1000 }, 3, 3).moreDistance, null);
});

test("a room is crowded when its robots are close together", () => {
    assert.strictEqual(FloorBelt.findPlaces({ start: 0, end: 1000 }, 3, 100).isCrowded, false);
    assert.strictEqual(FloorBelt.findPlaces({ start: 0, end: 200 }, 1, 100).isCrowded, false);
    assert.strictEqual(FloorBelt.findPlaces({ start: 0, end: 200 }, 3, 100).isCrowded, true);
});

test("an empty room has no places", () => {
    const places = FloorBelt.findPlaces({ start: 0, end: 1000 }, 0, 3);
    assert.strictEqual(places.distances.length, 0);
    assert.strictEqual(places.hiddenCount, 0);
});
