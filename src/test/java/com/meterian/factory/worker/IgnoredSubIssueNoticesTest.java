package com.meterian.factory.worker;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.feature.FeatureScope;
import com.meterian.factory.github.Issue;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class IgnoredSubIssueNoticesTest {

    private static final String LINE = "The issue #171 belongs to the feature #170, so this factory ignores it.";

    private final FeatureScope featureScope = new FeatureScope(Optional.empty());
    private final IgnoredSubIssueNotices notices = new IgnoredSubIssueNotices(featureScope);

    private void openFeatures(int... numbers) {
        featureScope.rememberOpenFeatures(IntStream.of(numbers)
                .mapToObj(number -> new Issue(number, "Feature", "body", Set.of("factory:feature"))).toList());
    }

    private static List<Issue> createSubIssueOf(int feature) {
        return List.of(new Issue(171, "Title", "body", Set.of("factory"), Set.of(), Optional.of(feature)));
    }

    @Test
    void writesTheLineOneTime() {
        openFeatures(170);

        assertThat(notices.findNewLines(createSubIssueOf(170))).containsExactly(LINE);
        assertThat(notices.findNewLines(createSubIssueOf(170))).isEmpty();
    }

    @Test
    void anotherFeatureGivesANewLine() {
        openFeatures(170, 200);
        notices.findNewLines(createSubIssueOf(170));

        assertThat(notices.findNewLines(createSubIssueOf(200))).containsExactly(LINE.replace("#170", "#200"));
    }

    @Test
    void aFeatureThatOpensAgainGivesANewLine() {
        openFeatures(170);
        notices.findNewLines(createSubIssueOf(170));
        openFeatures();
        assertThat(notices.findNewLines(createSubIssueOf(170))).isEmpty();
        openFeatures(170);

        assertThat(notices.findNewLines(createSubIssueOf(170))).containsExactly(LINE);
    }
}
