package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.state.FeatureTarget;
import org.junit.jupiter.api.Test;

class PageFrameTest {

    private final PageFrame frame = new PageFrame();

    @Test
    void theFrameHasTheSideBarAndTheContentWithItsAddress() {
        String html = frame.render(new PageModelBuilder().build(), PageName.SETTINGS, "<p>Content</p>");

        assertThat(html).startsWith("<!DOCTYPE html>");
        assertThat(html).contains("<body><div class=\"frame\">" + new SideBar().render(PageName.SETTINGS)
                + "<div id=\"board\" data-source=\"/settings/content\"><p>Content</p></div></div></body>");
    }

    @Test
    void theFrameLinksOnlyItsOwnFiles() {
        String html = frame.render(new PageModelBuilder().build(), PageName.BOARD, "");

        assertThat(html).contains("<link rel=\"stylesheet\" href=\"/page.css\">")
                .contains("<script src=\"/page.js\" defer></script>");
        assertThat(html).doesNotContain("style=").doesNotContain("<style");
    }

    @Test
    void theTitleOfTheTabHasThePageAndTheNumberOfTheFeature() {
        assertThat(frame.render(new PageModelBuilder().build(), PageName.BOARD, ""))
                .contains("<title>Factory</title>");
        assertThat(frame.render(new PageModelBuilder().build(), PageName.CONSOLE, ""))
                .contains("<title>Console, Factory</title>");
        assertThat(frame.render(new PageModelBuilder().feature(new FeatureTarget(41, "feature/41")).build(),
                PageName.SETTINGS, "")).contains("<title>Settings, Factory, feature #41</title>");
    }
}
