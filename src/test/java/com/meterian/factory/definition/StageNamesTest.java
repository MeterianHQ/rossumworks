package com.meterian.factory.definition;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class StageNamesTest {

    @Test
    void writesTheDisplayNameWithACapitalLetterAndSpaces() {
        assertThat(StageNames.displayName("waits-for-you")).isEqualTo("Waits for you");
        assertThat(StageNames.displayName("done")).isEqualTo("Done");
    }

    @Test
    void acceptsOnlySmallLettersDigitsAndHyphens() {
        assertThat(StageNames.isValid("in-review")).isTrue();
        assertThat(StageNames.isValid("stage2")).isTrue();
        assertThat(StageNames.isValid("In Review")).isFalse();
        assertThat(StageNames.isValid("-review")).isFalse();
        assertThat(StageNames.isValid("in--review")).isFalse();
        assertThat(StageNames.isValid("")).isFalse();
    }
}
