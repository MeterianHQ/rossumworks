package com.meterian.factory.web;

import com.meterian.factory.board.IssueCard;
import com.meterian.factory.definition.Condition;
import com.meterian.factory.definition.StageNames;
import com.meterian.factory.workflow.WorkStop;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The columns of a view of the board, and the column of each card. It writes no HTML. */
final class BoardColumns {

    /** The keys of the Classic columns are not stage names, so they do not mix with a stage of the definition. */
    static final String WAITS_FOR_YOU = "view-waits-for-you";
    static final String BLOCKED = "view-blocked";

    private static final Map<String, String> CLASSIC_STYLE_NAMES = Map.of(WAITS_FOR_YOU, "waits-for-you",
            BLOCKED, "blocked");

    private final PageModel model;
    private final BoardView view;

    BoardColumns(PageModel model, BoardView view) {
        this.model = model;
        this.view = view;
    }

    /**
     * The columns of the model, the Classic columns before the last stage, then an extra column for each other column
     * of a card.
     */
    List<String> columns() {
        List<String> columns = new ArrayList<>(model.columns());
        if (view == BoardView.CLASSIC) {
            int place = columns.size() > 1 ? columns.size() - 1 : columns.size();
            columns.addAll(place, List.of(WAITS_FOR_YOU, BLOCKED));
        }
        model.board().cards().stream()
                .sorted(Comparator.comparingInt(IssueCard::issueNumber))
                .map(this::columnOf)
                .filter(column -> !columns.contains(column))
                .forEach(columns::add);
        return columns;
    }

    /**
     * In Stages, a stopped card stays in the column where its work stopped. In Classic, it goes to the column of its
     * condition.
     */
    String columnOf(IssueCard card) {
        Optional<WorkStop> stop = model.findStop(card.issueNumber());
        if (view == BoardView.CLASSIC && stop.isPresent()) {
            return stop.get().condition() == Condition.BLOCKED ? BLOCKED : WAITS_FOR_YOU;
        }
        return stop.map(WorkStop::stage).orElse(card.record().stage());
    }

    /** For example "Waits for you" for the Classic column, and "In review" for in-review. */
    static String displayName(String column) {
        return StageNames.displayName(CLASSIC_STYLE_NAMES.getOrDefault(column, column));
    }

    /** The Classic columns use the colors of the columns of version 1 in page.css. */
    static String styleName(String column) {
        return CLASSIC_STYLE_NAMES.getOrDefault(column, column);
    }
}
