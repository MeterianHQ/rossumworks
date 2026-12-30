package com.meterian.factory.web.floor;

import java.util.Locale;

/** The kind of a room gives its drawing. */
enum RoomKind {
    DOCK, WORKSHOP, INSPECTION, SHIPPING, OTHER;

    /** For example "room-dock". */
    String styleClass() {
        return "room-" + name().toLowerCase(Locale.ROOT);
    }
}
