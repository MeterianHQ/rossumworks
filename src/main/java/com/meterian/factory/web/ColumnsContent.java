package com.meterian.factory.web;

import com.meterian.factory.board.IssueCard;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;

/** Writes the views Stages and Classic: the columns of the cards. */
final class ColumnsContent implements BoardViewContent {

    private final CardRenderer cardRenderer;

    ColumnsContent(ZoneId zone) {
        this.cardRenderer = new CardRenderer(zone);
    }

    @Override
    public String render(PageModel model, BoardViewSelection selection) {
        BoardColumns columns = new BoardColumns(model, selection.shown());
        StringBuilder html = new StringBuilder("<main class=\"columns\" data-view=\"")
                .append(selection.shown().value()).append("\">");
        for (String column : columns.columns()) {
            appendColumn(html, column, columns, model, selection);
        }
        return html.append("</main>").toString();
    }

    @Override
    public List<String> styles() {
        return List.of();
    }

    @Override
    public List<String> scripts() {
        return List.of();
    }

    /** The key lets page.js find the same column in the next board, so that the column keeps its scroll position. */
    private void appendColumn(StringBuilder html, String column, BoardColumns columns, PageModel model,
            BoardViewSelection selection) {
        List<IssueCard> cards = findCardsOfColumn(column, columns, model);
        html.append("<section class=\"column status-").append(Html.escape(BoardColumns.styleName(column)))
                .append("\" data-key=\"").append(Html.escape(column)).append("\"><h2>")
                .append("<span class=\"column-name\">").append(Html.escape(BoardColumns.displayName(column)))
                .append("</span>")
                .append("<span class=\"count\">").append(cards.size()).append("</span></h2>")
                .append("<div class=\"cards\">");
        if (cards.isEmpty()) {
            html.append("<p class=\"empty\">No issues</p>");
        }
        for (IssueCard card : cards) {
            html.append(cardRenderer.render(card, model, selection));
        }
        html.append("</div></section>");
    }

    /** The stopped cards go first, then the cards with a done date, the newest first. The other cards go by issue number. */
    private List<IssueCard> findCardsOfColumn(String column, BoardColumns columns, PageModel model) {
        Comparator<IssueCard> newestDoneFirst = Comparator.comparing(
                (IssueCard card) -> card.doneAt().orElse(Instant.MIN)).reversed();
        Comparator<IssueCard> order = Comparator
                .comparing((IssueCard card) -> model.findStop(card.issueNumber()).isEmpty())
                .thenComparing(card -> card.doneAt().isEmpty())
                .thenComparing(newestDoneFirst)
                .thenComparingInt(IssueCard::issueNumber);
        return model.board().cards().stream()
                .filter(card -> columns.columnOf(card).equals(column))
                .sorted(order)
                .toList();
    }
}
