package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.events.ConsoleLines;
import java.time.Clock;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ConsolePageTest {

    private final ConsoleRenderer renderer = new ConsoleRenderer(new ConsoleLines(), ZoneOffset.UTC,
            Clock.fixed(PageModelBuilder.NOW, ZoneOffset.UTC));
    private final ConsolePage page = new ConsolePage(ZoneOffset.UTC, renderer);

    @Test
    void thePageHasTheFrameAndTheFirstLines() {
        String html = page.renderPage(new PageModelBuilder().build());

        assertThat(html).contains("<div id=\"board\" data-source=\"/console/content\"><header class=\"topbar\">")
                .contains("<main class=\"console-page\"><h1>Console</h1><div id=\"console-content\" "
                        + "class=\"console-content\" data-keep>" + renderer.render() + "</div></main>")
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
