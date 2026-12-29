package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class SideBarTest {

    private final SideBar sideBar = new SideBar();

    @Test
    void theSideBarHasTheLogoWithTheNameOfTheFactory() {
        String html = sideBar.render(PageName.BOARD);

        assertThat(html).startsWith("<nav class=\"side-bar\" aria-label=\"Pages\"><div class=\"logo\" "
                + "title=\"RossumWorks\"><svg role=\"img\" aria-label=\"RossumWorks\"");
        assertThat(html).contains("<title>RossumWorks</title>");
    }

    @Test
    void theSideBarHasOneLinkForEachPageInTheirOrder() {
        String html = sideBar.render(PageName.BOARD);

        assertThat(html).containsSubsequence(
                "<a class=\"side-link\" href=\"/\" title=\"Board\" aria-label=\"Board\"",
                "<a class=\"side-link\" href=\"/console\" title=\"Console\" aria-label=\"Console\"",
                "<a class=\"side-link\" href=\"/settings\" title=\"Settings\" aria-label=\"Settings\"");
    }

    @Test
    void onlyTheLinkOfTheOpenPageIsTheCurrentPage() {
        String html = sideBar.render(PageName.SETTINGS);

        assertThat(html).contains("href=\"/settings\" title=\"Settings\" aria-label=\"Settings\" "
                + "aria-current=\"page\">");
        assertThat(html).containsOnlyOnce("aria-current");
    }

    @Test
    void theIconsAreHiddenFromTheScreenReaders() {
        String html = sideBar.render(PageName.BOARD);

        assertThat(Pattern.compile("aria-hidden=\"true\"").matcher(html).results().count())
                .isEqualTo(PageName.values().length);
        assertThat(html).contains("<svg role=\"img\"");
        assertThat(html).doesNotContain("style=");
    }
}
