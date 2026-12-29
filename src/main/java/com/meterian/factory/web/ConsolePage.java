package com.meterian.factory.web;

import java.time.ZoneId;

/**
 * Writes the Console page. The page has the newest lines, so that it shows them also without page.js. An update of
 * the content does not change the element with data-keep: page.js reads the new lines from /console/lines.
 */
public final class ConsolePage {

    private static final String CONSOLE_START = "<main class=\"console-page\"><h1>Console</h1>"
            + "<div id=\"console-content\" class=\"console-content\" data-keep>";
    private static final String CONSOLE_END = "</div></main>";

    private final PageHeader header;
    private final PageFrame frame = new PageFrame();
    private final ConsoleRenderer renderer;

    public ConsolePage(ZoneId zone, ConsoleRenderer renderer) {
        this.header = new PageHeader(zone);
        this.renderer = renderer;
    }

    public String renderPage(PageModel model) {
        return frame.render(model, PageName.CONSOLE, renderContent(model, renderer.render()));
    }

    public String renderContent(PageModel model) {
        return renderContent(model, "");
    }

    private String renderContent(PageModel model, String lines) {
        return header.render(model) + CONSOLE_START + lines + CONSOLE_END;
    }
}
