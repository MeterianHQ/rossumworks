package com.meterian.factory.web;

import com.meterian.factory.board.IssueCard;
import java.time.Instant;
import java.time.ZoneId;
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
        return renderPage(model, BoardViewSelection.DEFAULT);
    }

    String renderPage(PageModel model, BoardViewSelection selection) {
        return frame.render(model, PageName.BOARD, selection.boardContentAddress(), renderBoard(model, selection));
    }

    /** The board in the default view, Stages. */
    public String renderBoard(PageModel model) {
        return renderBoard(model, BoardViewSelection.DEFAULT);
    }

    /** The board has the header and the columns, so that one fetch of /board updates all the values. */
    String renderBoard(PageModel model, BoardViewSelection selection) {
        BoardColumns columns = new BoardColumns(model, selection.shown());
        StringBuilder html = new StringBuilder(header.render(model))
                .append("<h1 class=\"visually-hidden\">Board</h1><main class=\"columns\">");
        for (String column : columns.columns()) {
            appendColumn(html, column, columns, model, selection);
        }
        return html.append("</main>").toString();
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
