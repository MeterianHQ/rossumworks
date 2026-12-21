package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CodeTextTest {

    @Test
    void aMentionAndALinkAreCode() {
        assertThat(CodeText.format("fatal: @octocat [click](https://example.com) <b>\n"))
                .isEqualTo("` fatal: @octocat [click](https://example.com) <b> `");
    }

    /** An empty line ends the code in Markdown. */
    @Test
    void allTheLinesBecomeOneLine() {
        assertThat(CodeText.format("first\r\n\n\t@octocat\u0000end")).isEqualTo("` first @octocat end `");
    }

    /** Only a row of the same length ends the code. */
    @Test
    void theBackticksOfTheTextDoNotEndTheCode() {
        assertThat(CodeText.format("a ` b ``` @octocat ``")).isEqualTo("```` a ` b ``` @octocat `` ````");
    }

    @Test
    void aBlankTextGivesNoEmptyCode() {
        assertThat(CodeText.format(" \n")).isEqualTo("(no text)");
    }
}
