package com.meterian.factory.web;

import com.meterian.factory.board.IssueCard;
import com.meterian.factory.definition.StageNames;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Writes the board page: the header and the columns of the cards. */
public final class BoardPage {

    private final PageHeader header;
    private final PageFrame frame = new PageFrame();
    private final CardRenderer cardRenderer;

    public BoardPage(ZoneId zone) {
        this.header = new PageHeader(zone);
        this.cardRenderer = new CardRenderer(zone);
    }

    public String renderPage(PageModel model) {
        return frame.render(model, PageName.BOARD, renderBoard(model));
    }

    /** The board has the header and the columns, so that one fetch of /board updates all the values. */
    public String renderBoard(PageModel model) {
        StringBuilder html = new StringBuilder(header.render(model))
                .append("<h1 class=\"visually-hidden\">Board</h1><main class=\"columns\">");
        for (String column : findColumnsToShow(model)) {
            appendColumn(html, column, model);
        }
        return html.append("</main>").toString();
    }

    /** The columns of the definition, then an extra column for each other column of a card, by issue number. */
    private List<String> findColumnsToShow(PageModel model) {
        List<String> columns = new ArrayList<>(model.columns());
        model.board().cards().stream()
                .sorted(Comparator.comparingInt(IssueCard::issueNumber))
                .map(model::columnOf)
                .filter(column -> !columns.contains(column))
                .forEach(columns::add);
        return columns;
    }

    /** The key lets page.js find the same column in the next board, so that the column keeps its scroll position. */
    private void appendColumn(StringBuilder html, String column, PageModel model) {
        List<IssueCard> cards = findCardsOfColumn(column, model);
        html.append("<section class=\"column status-").append(Html.escape(column)).append("\" data-key=\"")
                .append(Html.escape(column)).append("\"><h2>")
                .append("<span class=\"column-name\">").append(Html.escape(StageNames.displayName(column)))
                .append("</span>")
                .append("<span class=\"count\">").append(cards.size()).append("</span></h2>")
                .append("<div class=\"cards\">");
        if (cards.isEmpty()) {
            html.append("<p class=\"empty\">No issues</p>");
        }
        for (IssueCard card : cards) {
            html.append(cardRenderer.render(card, model));
        }
        html.append("</div></section>");
    }

    /** The stopped cards go first, then the cards with a done date, the newest first. The other cards go by issue number. */
    private List<IssueCard> findCardsOfColumn(String column, PageModel model) {
        Comparator<IssueCard> newestDoneFirst = Comparator.comparing(
                (IssueCard card) -> card.doneAt().orElse(Instant.MIN)).reversed();
        Comparator<IssueCard> order = Comparator
                .comparing((IssueCard card) -> model.findStop(card.issueNumber()).isEmpty())
                .thenComparing(card -> card.doneAt().isEmpty())
                .thenComparing(newestDoneFirst)
                .thenComparingInt(IssueCard::issueNumber);
        return model.board().cards().stream()
                .filter(card -> model.columnOf(card).equals(column))
                .sorted(order)
                .toList();
    }
}
