package com.meterian.factory.feature;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.github.Issue;
import com.meterian.factory.github.RequestLabels;
import com.meterian.factory.state.FeatureTarget;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FeatureScopeTest {

    private static final int ISSUE = 7;
    private static final int OWN_FEATURE = 170;
    private static final int OTHER_FEATURE = 200;
    private static final int PARENT_WITHOUT_LABEL = 300;
    private static final String CLOSED_FEATURE_WARNING = "The feature issue #170 is closed, or it does not have the"
            + " label factory:feature. The factory starts no action.";

    private final FeatureScope normalFactory = new FeatureScope(Optional.empty());
    private final FeatureScope featureFactory =
            new FeatureScope(Optional.of(new FeatureTarget(OWN_FEATURE, "feature/isolation")));

    @BeforeEach
    void rememberTheTwoFeatures() {
        List<Issue> openFeatures = List.of(createFeature(OWN_FEATURE), createFeature(OTHER_FEATURE));
        normalFactory.rememberOpenFeatures(openFeatures);
        featureFactory.rememberOpenFeatures(openFeatures);
    }

    private static Issue createFeature(int number) {
        return new Issue(number, "A feature", "", Set.of(RequestLabels.FACTORY, RequestLabels.FEATURE));
    }

    private static Issue createIssue(Optional<Integer> parentNumber) {
        return new Issue(ISSUE, "An issue", "", Set.of(RequestLabels.FACTORY), Set.of(), parentNumber);
    }

    private static Issue createSubIssueOf(int parentNumber) {
        return createIssue(Optional.of(parentNumber));
    }

    @Test
    void aNormalFactoryIgnoresAFeatureIssue() {
        assertThat(normalFactory.contains(createFeature(OWN_FEATURE))).isFalse();
    }

    @Test
    void aFeatureFactoryIgnoresItsFeatureIssue() {
        assertThat(featureFactory.contains(createFeature(OWN_FEATURE))).isFalse();
    }

    @Test
    void aFeatureFactoryIgnoresAFeatureIssueBelowItsFeature() {
        Issue featureBelowTheFeature = new Issue(OTHER_FEATURE, "A feature", "", Set.of(RequestLabels.FEATURE),
                Set.of(), Optional.of(OWN_FEATURE));

        assertThat(featureFactory.contains(featureBelowTheFeature)).isFalse();
    }

    @Test
    void aNormalFactoryIgnoresASubIssueOfAnOpenFeature() {
        assertThat(normalFactory.contains(createSubIssueOf(OWN_FEATURE))).isFalse();
        assertThat(normalFactory.contains(createSubIssueOf(OTHER_FEATURE))).isFalse();
    }

    @Test
    void aFeatureFactoryTakesASubIssueOfItsFeature() {
        assertThat(featureFactory.contains(createSubIssueOf(OWN_FEATURE))).isTrue();
    }

    @Test
    void aFeatureFactoryIgnoresASubIssueOfAnotherFeature() {
        assertThat(featureFactory.contains(createSubIssueOf(OTHER_FEATURE))).isFalse();
    }

    @Test
    void aNormalFactoryTakesASubIssueOfAParentWithoutTheLabel() {
        assertThat(normalFactory.contains(createSubIssueOf(PARENT_WITHOUT_LABEL))).isTrue();
    }

    @Test
    void aFeatureFactoryIgnoresASubIssueOfAParentWithoutTheLabel() {
        assertThat(featureFactory.contains(createSubIssueOf(PARENT_WITHOUT_LABEL))).isFalse();
    }

    @Test
    void aNormalFactoryTakesAnIssueWithoutAParent() {
        assertThat(normalFactory.contains(createIssue(Optional.empty()))).isTrue();
    }

    @Test
    void aFeatureFactoryIgnoresAnIssueWithoutAParent() {
        assertThat(featureFactory.contains(createIssue(Optional.empty()))).isFalse();
    }

    @Test
    void theNormalFactoryTakesTheSubIssuesOfAFeatureThatIsNotOpen() {
        List<Issue> openFeatures = List.of(createFeature(OTHER_FEATURE));
        normalFactory.rememberOpenFeatures(openFeatures);
        featureFactory.rememberOpenFeatures(openFeatures);

        assertThat(normalFactory.contains(createSubIssueOf(OWN_FEATURE))).isTrue();
        assertThat(featureFactory.contains(createSubIssueOf(OWN_FEATURE))).isFalse();
    }

    @Test
    void aFeatureFactoryWarnsWhileItsFeatureIsNotOpen() {
        assertThat(featureFactory.findWarning()).isEmpty();

        featureFactory.rememberOpenFeatures(List.of(createFeature(OTHER_FEATURE)));
        assertThat(featureFactory.findWarning()).contains(CLOSED_FEATURE_WARNING);

        featureFactory.rememberOpenFeatures(List.of(createFeature(OWN_FEATURE)));
        assertThat(featureFactory.findWarning()).isEmpty();
    }

    @Test
    void aFeatureFactoryDoesNotWarnBeforeTheFirstPoll() {
        FeatureScope newScope = new FeatureScope(Optional.of(new FeatureTarget(OWN_FEATURE, "feature/isolation")));

        assertThat(newScope.findWarning()).isEmpty();
        assertThat(newScope.contains(createSubIssueOf(OWN_FEATURE))).isFalse();
    }

    @Test
    void aNormalFactoryNeverWarns() {
        normalFactory.rememberOpenFeatures(List.of());

        assertThat(normalFactory.findWarning()).isEmpty();
    }
}
