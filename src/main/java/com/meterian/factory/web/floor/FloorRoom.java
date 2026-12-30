package com.meterian.factory.web.floor;

import com.meterian.factory.board.IssueCard;
import java.util.List;

/**
 * One room of the factory floor.
 *
 * @param stage the stage of the room, for example in-review
 * @param name  the name on the sign, for example Inspection
 * @param cards the cards in the order of their robots
 */
record FloorRoom(String stage, String name, RoomKind kind, List<IssueCard> cards) {

    FloorRoom {
        cards = List.copyOf(cards);
    }
}
