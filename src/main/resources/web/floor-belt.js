"use strict";

// Calculates the conveyor belt of the factory floor and the places of the robots. It does not use the page.
(function () {
    var POINT_DISTANCE = 6;
    var ROBOT_DISTANCE = 165;
    var MINIMUM_ROBOT_DISTANCE = 90;
    // With a smaller distance, the bubbles of two robots cover each other.
    var BUBBLE_DISTANCE = 130;
    var BELT_START = -40;
    var ROOM_MARGIN = 55;
    var END_ROOM_WEIGHT = 1;
    var MIDDLE_ROOM_WEIGHT = 2.2;
    // In a row of this number of rooms, a narrow last room has no space for a robot at the truck.
    var ROOMS_OF_FULL_ROW = 3;
    var MAXIMUM_ROOMS_OF_LOOP = 6;
    var ROOMS_IN_WIDE_ROW = 3;
    // The space of the truck at the end of the belt.
    var TRUCK_WIDTH_ON_ROW = 250;
    var TRUCK_WIDTH_IN_LOOP = 190;
    var BELT_END_BELOW_TRUCK = 120;

    // side is the distance from the edge of the floor to the vertical parts of the belt.
    var WIDE = { width: 1400, side: 90, radius: 80, rowHeight: 330, beltOffset: 245, singleRowHeight: 640 };
    var NARROW = { width: 640, side: 30, radius: 60, rowHeight: 262, beltOffset: 225, singleRowHeight: 600 };
    // With two rows, the space inside the loop is for the dialog.
    var LOOP_ROWS = [{ y: 0, height: 428, beltY: 245 }, { y: 428, height: 397, beltY: 725 }];
    var LOOP_END_Y = 573;

    // windowShape is the width of the visible area divided by its height.
    function create(roomCount, wide, windowShape) {
        var loop = wide && roomCount > 1 && roomCount <= MAXIMUM_ROOMS_OF_LOOP;
        var size = wide ? createWideSize(roomCount, loop, windowShape || 0) : NARROW;
        var rows = createRows(splitRooms(roomCount, wide, loop), size, loop);
        var line = drawLine(rows, size, loop);
        var height = rows[rows.length - 1].y + rows[rows.length - 1].height;
        return {
            width: size.width,
            height: height,
            path: line.path,
            length: line.length,
            points: line.points,
            rooms: rows.reduce(function (rooms, row) {
                return rooms.concat(createRooms(row, rows.length, roomCount, size, loop, height));
            }, [])
        };
    }

    // A floor that fits in the window becomes wider, so that it fills the window.
    function createWideSize(roomCount, loop, windowShape) {
        if (!loop && roomCount > 1) {
            return WIDE;
        }
        var height = loop ? LOOP_ROWS[1].y + LOOP_ROWS[1].height : WIDE.singleRowHeight;
        return { width: Math.max(WIDE.width, Math.ceil(height * windowShape)), side: WIDE.side, radius: WIDE.radius,
            rowHeight: WIDE.rowHeight, beltOffset: WIDE.beltOffset, singleRowHeight: WIDE.singleRowHeight };
    }

    // The number of rooms in each row.
    function splitRooms(roomCount, wide, loop) {
        if (loop) {
            var topCount = Math.ceil(roomCount / 2);
            return [topCount, roomCount - topCount];
        }
        var roomsInRow = wide ? ROOMS_IN_WIDE_ROW : 1;
        var counts = [];
        for (var left = roomCount; left > 0; left -= roomsInRow) {
            counts.push(Math.min(left, roomsInRow));
        }
        return counts;
    }

    // The direction changes at each row: 1 goes to the right, and -1 goes to the left.
    function createRows(counts, size, loop) {
        var firstRoom = 0;
        return counts.map(function (count, index) {
            var row = loop ? LOOP_ROWS[index] : createNormalRow(index, counts.length, size);
            var result = { index: index, y: row.y, height: row.height, beltY: row.beltY, firstRoom: firstRoom,
                roomCount: count, direction: index % 2 === 0 ? 1 : -1 };
            firstRoom += count;
            return result;
        });
    }

    function createNormalRow(index, rowCount, size) {
        var height = rowCount === 1 ? size.singleRowHeight : size.rowHeight;
        return { y: index * height, height: height, beltY: index * height + size.beltOffset };
    }

    // The line has a horizontal part for each row, and two corners between two rows. It also writes the start of
    // each row: a room finds its places with it.
    function drawLine(rows, size, loop) {
        var line = createLine(BELT_START, rows[0].beltY);
        var leftCorner = size.side + size.radius;
        var rightCorner = size.width - leftCorner;
        rows.forEach(function (row, index) {
            row.startX = line.x;
            row.startDistance = line.length;
            var goesRight = row.direction === 1;
            if (index === rows.length - 1) {
                addEnd(line, row, rows.length, size, loop);
                return;
            }
            addStraight(line, goesRight ? rightCorner : leftCorner, line.y);
            addCorner(line, row.direction, 1, size.radius);
            addStraight(line, line.x, rows[index + 1].beltY - size.radius);
            addCorner(line, -row.direction, 1, size.radius);
        });
        return line;
    }

    // In a loop, the last corner goes up to the truck. In a row, the belt goes straight to the truck.
    function addEnd(line, row, rowCount, size, loop) {
        if (loop) {
            addStraight(line, size.side + size.radius, line.y);
            addCorner(line, -1, -1, size.radius);
            addStraight(line, line.x, LOOP_END_Y);
        } else if (rowCount === 1) {
            addStraight(line, size.width - BELT_START, line.y);
        } else {
            addStraight(line, row.direction === 1 ? size.width - BELT_END_BELOW_TRUCK : BELT_END_BELOW_TRUCK, line.y);
        }
    }

    function createLine(x, y) {
        return { path: "M" + x + " " + y, x: x, y: y, length: 0, points: [{ distance: 0, x: x, y: y }] };
    }

    function addStraight(line, x, y) {
        var startX = line.x;
        var startY = line.y;
        var length = Math.abs(x - startX) + Math.abs(y - startY);
        addPoints(line, length, function (part) {
            return { x: startX + (x - startX) * part, y: startY + (y - startY) * part };
        });
        line.path += " L" + x + " " + y;
    }

    // A quarter of a circle. A line that goes sideways goes up or down after it, and the other way round.
    function addCorner(line, horizontal, vertical, radius) {
        var startX = line.x;
        var startY = line.y;
        var startsSideways = isLastPartHorizontal(line);
        addPoints(line, radius * Math.PI / 2, function (part) {
            var angle = part * Math.PI / 2;
            var early = Math.sin(angle) * radius;
            var late = (1 - Math.cos(angle)) * radius;
            return { x: startX + horizontal * (startsSideways ? early : late),
                y: startY + vertical * (startsSideways ? late : early) };
        });
        var clockwise = (horizontal * vertical === 1) === startsSideways;
        line.path += " A" + radius + " " + radius + " 0 0 " + (clockwise ? 1 : 0) + " " + line.x + " " + line.y;
    }

    function isLastPartHorizontal(line) {
        var points = line.points;
        var last = points[points.length - 1];
        var before = points[points.length - 2];
        return Math.abs(last.x - before.x) > Math.abs(last.y - before.y);
    }

    function addPoints(line, length, findPosition) {
        var count = Math.ceil(length / POINT_DISTANCE);
        for (var index = 1; index <= count; index++) {
            var position = findPosition(index / count);
            line.points.push({ distance: line.length + length * index / count, x: position.x, y: position.y });
        }
        line.x = Math.round(position.x);
        line.y = Math.round(position.y);
        line.length += length;
    }

    function createRooms(row, rowCount, allRoomCount, size, loop, floorHeight) {
        var weights = [];
        for (var index = 0; index < row.roomCount; index++) {
            weights.push(isNarrowRoom(row, index, allRoomCount) ? END_ROOM_WEIGHT : MIDDLE_ROOM_WEIGHT);
        }
        var allWeights = weights.reduce(function (sum, weight) {
            return sum + weight;
        }, 0);
        var passedWidth = 0;
        return weights.map(function (weight, index) {
            var width = size.width * weight / allWeights;
            var x = row.direction === 1 ? passedWidth : size.width - passedWidth - width;
            passedWidth += width;
            var isLast = rowCount > 1 && row.firstRoom + index === allRoomCount - 1;
            return createRoom(row, { x: x, width: width, isLast: isLast }, size, loop, floorHeight);
        });
    }

    function isNarrowRoom(row, indexInRow, allRoomCount) {
        var index = row.firstRoom + indexInRow;
        return index === 0 || (index === allRoomCount - 1 && row.roomCount < ROOMS_OF_FULL_ROW);
    }

    function createRoom(row, area, size, loop, floorHeight) {
        var isLowerRowOfLoop = loop && row.index === 1;
        // A vertical part of the belt is at the side where the row starts.
        var beltAtLeft = !loop && row.index > 0 && row.direction === 1 && area.x < 1;
        var beltAtRight = !loop && row.direction === -1 && area.x + area.width > size.width - 1;
        var places = findRange(row, area, size, loop);
        return {
            x: area.x,
            y: row.y,
            width: area.width,
            height: row.height,
            signX: area.x + (beltAtLeft ? size.side + 50 : 20),
            signY: isLowerRowOfLoop ? row.y + row.height - 40 : row.y + 16,
            drawing: findDrawingPlace(row, area, size, loop, beltAtRight),
            start: places.start,
            end: places.end,
            // On the corner below the truck, there is space for the button of the hidden robots.
            spaceForButton: area.isLast && loop ? MINIMUM_ROBOT_DISTANCE : 0,
            above: row.beltY > floorHeight * 0.6
        };
    }

    // In a loop, a drawing is below the upper belt or above the lower belt. In a row, it is in the upper corner.
    // The truck is at the end of the belt.
    function findDrawingPlace(row, area, size, loop, beltAtRight) {
        if (area.isLast) {
            if (loop) {
                return { x: 14, y: LOOP_END_Y - 130, height: 156, align: "left" };
            }
            return row.direction === 1 ? { x: size.width - 6, y: row.beltY - 137, height: 152, align: "right" }
                : { x: 4, y: row.beltY - 137, height: 152, align: "left" };
        }
        if (loop) {
            return { x: area.x + area.width / 2, y: row.index === 0 ? 296 : 434, height: row.index === 0 ? 126 : 116,
                align: "center" };
        }
        return { x: area.x + area.width - (beltAtRight ? size.side + 45 : 18), y: row.y + 10, height: 82,
            align: "right" };
    }

    // The distances on the belt between which the robots of the room stand.
    function findRange(row, area, size, loop) {
        var left = Math.max(area.x + ROOM_MARGIN, row.index === 0 ? 0 : size.side + size.radius);
        var right = Math.min(area.x + area.width - ROOM_MARGIN, size.width - size.side - size.radius);
        if (area.isLast) {
            if (row.direction === 1) {
                right = Math.min(right, size.width - TRUCK_WIDTH_ON_ROW);
            } else {
                left = Math.max(left, loop ? TRUCK_WIDTH_IN_LOOP : TRUCK_WIDTH_ON_ROW);
            }
        }
        var distances = [left, right].map(function (x) {
            return row.startDistance + Math.abs(x - row.startX);
        });
        return { start: Math.min(distances[0], distances[1]), end: Math.max(distances[0], distances[1]) };
    }

    // The robots stand around the middle of the room. The robots that do not fit are hidden. Then the button that
    // lists them takes the last place.
    function findPlaces(room, robotCount, maximum) {
        var hasHiddenRobots = robotCount > Math.min(maximum, countFittingPlaces(room.end - room.start));
        var space = room.end - room.start + (hasHiddenRobots ? room.spaceForButton || 0 : 0);
        var shownCount = hasHiddenRobots ? Math.min(maximum, countFittingPlaces(space) - 1) : robotCount;
        var placeCount = shownCount + (hasHiddenRobots ? 1 : 0);
        var distance = placeCount > 1 ? Math.min(ROBOT_DISTANCE, space / (placeCount - 1)) : 0;
        var first = room.start + (space - distance * (placeCount - 1)) / 2;
        var distances = [];
        for (var index = 0; index < shownCount; index++) {
            distances.push(first + distance * index);
        }
        return { distances: distances, hiddenCount: robotCount - shownCount,
            isCrowded: placeCount > 1 && distance < BUBBLE_DISTANCE,
            moreDistance: hasHiddenRobots ? first + distance * shownCount : null };
    }

    function countFittingPlaces(space) {
        return Math.floor(space / MINIMUM_ROBOT_DISTANCE) + 1;
    }

    // The point of the belt at a distance, with a search in halves.
    function findPoint(belt, distance) {
        var low = 0;
        var high = belt.points.length - 1;
        while (high - low > 1) {
            var middle = Math.floor((low + high) / 2);
            if (belt.points[middle].distance <= distance) {
                low = middle;
            } else {
                high = middle;
            }
        }
        var before = belt.points[low];
        var after = belt.points[high];
        var part = Math.min(1, Math.max(0, (distance - before.distance) / (after.distance - before.distance)));
        return { x: before.x + (after.x - before.x) * part, y: before.y + (after.y - before.y) * part };
    }

    window.FloorBelt = { create: create, findPlaces: findPlaces, findPoint: findPoint };
})();
