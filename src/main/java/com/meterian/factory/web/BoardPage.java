package com.meterian.factory.web;

import com.meterian.factory.web.floor.FactoryFloorContent;
import java.time.ZoneId;

/** Writes the board page: the header, and the content of the selected view. */
public final class BoardPage {

    private final PageHeader header;
    private final PageFrame frame = new PageFrame();
    private final BoardViewContent columnsContent;
    private final BoardViewContent floorContent;

    public BoardPage(ZoneId zone) {
        this.header = new PageHeader(zone);
        this.columnsContent = new ColumnsContent(zone);
        this.floorContent = new FactoryFloorContent(zone);
    }

    public String renderPage(PageModel model) {
        return renderPage(model, BoardViewSelection.DEFAULT);
    }

    String renderPage(PageModel model, BoardViewSelection selection) {
        return frame.render(model, PageName.BOARD, selection.boardContentAddress(), selectContent(selection.shown()),
                renderBoard(model, selection));
    }

    /** The board in the default view, Stages. */
    public String renderBoard(PageModel model) {
        return renderBoard(model, BoardViewSelection.DEFAULT);
    }

    /** The board has the header and the content of the view, so that one fetch of /board updates all the values. */
    String renderBoard(PageModel model, BoardViewSelection selection) {
        return header.render(model) + "<h1 class=\"visually-hidden\">Board</h1>"
                + selectContent(selection.shown()).render(model, selection);
    }

    private BoardViewContent selectContent(BoardView view) {
        return switch (view) {
            case STAGES, CLASSIC -> columnsContent;
            case FACTORY_FLOOR -> floorContent;
        };
    }
}
