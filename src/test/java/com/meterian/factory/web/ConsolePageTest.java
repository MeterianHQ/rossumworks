package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.events.ConsoleLines;
import java.time.Clock;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ConsolePageTest {

    private final ConsoleLines lines = new ConsoleLines();
    private final ConsoleRenderer renderer = new ConsoleRenderer(lines, ZoneOffset.UTC,
            Clock.fixed(PageModelBuilder.NOW, ZoneOffset.UTC));
    private final ConsolePage page = new ConsolePage(ZoneOffset.UTC, renderer);

    @Test
    void thePageHasTheFrameAndTheFirstLines() {
        lines.append("{\"time\":\"2026-11-02T09:59:00Z\",\"type\":\"move\",\"issue\":39,"
                + "\"from\":\"build\",\"to\":\"blocked\",\"stage\":\"blocked\"}");
        String html = page.renderPage(new PageModelBuilder().build());

        assertThat(html).contains("<div id=\"board\" data-source=\"/console/content\"><header class=\"topbar\">")
                .contains("<main class=\"console-page\"><h1>Console</h1><div id=\"console-content\" "
                        + "class=\"console-content\" data-keep>" + renderer.render() + "</div></main>")
                .contains("<ol class=\"console-lines\">")
                .contains(">build → blocked</span>")
                .contains("href=\"/console\" title=\"Console\" aria-label=\"Console\" aria-current=\"page\">");
    }

    @Test
    void theContentHasTheHeaderAndAnEmptyConsoleThatTheUpdatesKeep() {
        String html = page.renderContent(new PageModelBuilder().build());

        assertThat(html).startsWith("<header class=\"topbar\">")
                .endsWith("<main class=\"console-page\"><h1>Console</h1><div id=\"console-content\" "
                        + "class=\"console-content\" data-keep></div></main>");
    }
}
