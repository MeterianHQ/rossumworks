package com.meterian.factory.web.floor;

import com.meterian.factory.board.FactoryState;
import com.meterian.factory.board.IssueCard;
import com.meterian.factory.definition.StageNames;
import com.meterian.factory.web.BoardView;
import com.meterian.factory.web.BoardViewContent;
import com.meterian.factory.web.BoardViewSelection;
import com.meterian.factory.web.CardActions;
import com.meterian.factory.web.Html;
import com.meterian.factory.web.PageModel;
import java.time.ZoneId;
import java.util.List;

/**
 * Writes the view Factory floor: one section for each room, with its robots. floor.js draws the belt in the stage
 * area, and copies the drawings and the details from the sections. Without the script, the sections show.
 */
public final class FactoryFloorContent implements BoardViewContent {

    /** page.js does not change an element with data-keep, so the robots of floor.js stay there. */
    private static final String STAGE_AREA =
            "<div class=\"floor-stage\" data-key=\"floor-stage\" data-keep></div>";

    private static final int MAXIMUM_ROBOTS_IN_SHIPPING = 3;

    private final RobotDetails details;
    private final RobotDrawing robotDrawing = new RobotDrawing();

    public FactoryFloorContent(ZoneId zone) {
        this.details = new RobotDetails(zone);
    }

    @Override
    public String render(PageModel model, BoardViewSelection selection) {
        StringBuilder html = new StringBuilder("<main class=\"floor\" data-view=\"")
                .append(BoardView.FACTORY_FLOOR.value()).append("\" data-running=\"")
                .append(model.factoryState() != FactoryState.STOPPED).append("\">").append(STAGE_AREA);
        FloorRooms.of(model).forEach(room -> appendRoom(html, room, model, selection));
        return html.append("</main>").toString();
    }

    @Override
    public List<String> styles() {
        return List.of("/floor.css");
    }

    @Override
    public List<String> scripts() {
        return List.of("/floor-belt.js", "/floor.js");
    }

    private void appendRoom(StringBuilder html, FloorRoom room, PageModel model, BoardViewSelection selection) {
        html.append("<section class=\"floor-room ").append(room.kind().styleClass()).append("\" data-key=\"")
                .append(Html.escape(room.stage())).append('"')
                .append(createMaximumAttribute(room.kind())).append("><h2 class=\"floor-sign\">")
                .append(Html.escape(room.name())).append(" <span class=\"floor-count\">")
                .append(createCount(room))
                .append("</span></h2>").append(RoomDrawing.render(room.kind())).append("<div class=\"floor-robots\">");
        room.cards().forEach(card -> appendRobot(html, card, room, model, selection));
        html.append("</div></section>");
    }

    /** For example "In review, 2". A room with the name of its stage has only the number. */
    private static String createCount(FloorRoom room) {
        int count = room.cards().size();
        return room.kind() == RoomKind.OTHER ? String.valueOf(count)
                : Html.escape(StageNames.displayName(room.stage())) + ", " + count;
    }

    /** Shipping keeps many finished issues, so floor.js shows only the newest robots there. */
    private static String createMaximumAttribute(RoomKind kind) {
        return kind == RoomKind.SHIPPING ? " data-maximum=\"" + MAXIMUM_ROBOTS_IN_SHIPPING + "\"" : "";
    }

    private void appendRobot(StringBuilder html, IssueCard card, FloorRoom room, PageModel model,
            BoardViewSelection selection) {
        CardActions actions = new CardActions(card, model, selection);
        RobotMood mood = RobotMood.of(card, room, model, actions);
        String title = "#" + card.issueNumber() + " " + card.title();
        html.append("<article class=\"floor-robot ").append(mood.styleClass()).append("\" data-key=\"")
                .append(card.issueNumber()).append("\" data-label=\"")
                .append(Html.escape(title + ". " + StageNames.displayName(room.stage()) + ". " + mood.bubble()))
                .append("\"><span class=\"floor-bubble\">").append(mood.bubble()).append("</span>")
                .append(robotDrawing.render(card, mood, model.reviewNamesOf(card.issueNumber())))
                .append("<details class=\"floor-details\"><summary>").append(Html.escape(title)).append("</summary>")
                .append(details.render(card, model, actions)).append("</details></article>");
    }
}
