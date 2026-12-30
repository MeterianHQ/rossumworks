package com.meterian.factory.web.floor;

import com.meterian.factory.board.IssueCard;
import com.meterian.factory.definition.Condition;
import com.meterian.factory.web.CardActions;
import com.meterian.factory.web.PageAction;
import com.meterian.factory.web.PageModel;
import com.meterian.factory.workflow.WorkStop;
import java.util.Locale;
import java.util.Optional;

/** The mood of a robot gives its figure and its speech bubble. */
enum RobotMood {
    APPROVAL("Please approve!"),
    WAITING("I need you!"),
    LIVE("Let us talk!"),
    BLOCKED("Blocked!"),
    SENT("Message received"),
    SLEEPS("Zzz…"),
    DELIVERED("Delivered!"),
    CHECKS("I check it…"),
    WORKS("I work…");

    private final String bubble;

    RobotMood(String bubble) {
        this.bubble = bubble;
    }

    String bubble() {
        return bubble;
    }

    /** For example "mood-blocked". */
    String styleClass() {
        return "mood-" + name().toLowerCase(Locale.ROOT);
    }

    /** A sent request has priority over the condition, and the condition has priority over the room. */
    static RobotMood of(IssueCard card, FloorRoom room, PageModel model, CardActions actions) {
        if (actions.isSuspended()) {
            return SENT;
        }
        Optional<Condition> condition = model.findStop(card.issueNumber()).map(WorkStop::condition);
        return condition.map(found -> findMoodOfCondition(found, room, actions)).orElseGet(() -> findMoodOfRoom(room));
    }

    private static RobotMood findMoodOfCondition(Condition condition, FloorRoom room, CardActions actions) {
        return switch (condition) {
            case WAITING -> actions.isPossible(PageAction.APPROVE) ? APPROVAL : WAITING;
            case LIVE -> LIVE;
            case BLOCKED -> BLOCKED;
            case WORKING -> findMoodOfRoom(room);
        };
    }

    private static RobotMood findMoodOfRoom(FloorRoom room) {
        return switch (room.kind()) {
            case DOCK -> SLEEPS;
            case INSPECTION -> CHECKS;
            case SHIPPING -> DELIVERED;
            case WORKSHOP, OTHER -> WORKS;
        };
    }
}
