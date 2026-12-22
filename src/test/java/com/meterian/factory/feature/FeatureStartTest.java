package com.meterian.factory.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.meterian.factory.Main.StartupException;
import com.meterian.factory.definition.BuiltInDefinition;
import com.meterian.factory.definition.DefinitionVersion;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.testing.FakeGitHubClient;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FeatureStartTest {

    private static final int FEATURE_ISSUE = 170;
    private static final String FEATURE_BRANCH = "feature/isolation";
    private static final FeatureTarget FEATURE = new FeatureTarget(FEATURE_ISSUE, FEATURE_BRANCH);

    private final FakeGitHubClient gitHub = new FakeGitHubClient();
    private final FeatureStart start = new FeatureStart(gitHub, "main");
    private final Optional<DefinitionVersion> version = Optional.of(new DefinitionVersion("abc123",
            BuiltInDefinition.load().withMergeTargetBranch("develop")));

    @BeforeEach
    void addTheFeatureIssueAndTheTargetBranch() {
        gitHub.addIssue(FEATURE_ISSUE, "Isolation", "The feature.");
        gitHub.addBranchHead("develop", "d1");
    }

    @Test
    void createsTheBranchFromTheNormalTargetBranchAndAddsTheLabel() throws Exception {
        start.prepare(FEATURE, version);

        assertThat(gitHub.createdBranches()).containsExactly(entry(FEATURE_BRANCH, "d1"));
        assertThat(gitHub.createdLabels()).contains("factory:feature");
        assertThat(gitHub.labelsOf(FEATURE_ISSUE)).contains("factory:feature");
    }

    @Test
    void aSecondStartDoesNotMoveTheBranch() throws Exception {
        start.prepare(FEATURE, version);
        gitHub.addBranchHead(FEATURE_BRANCH, "f9");

        start.prepare(FEATURE, version);

        assertThat(gitHub.findBranchHead(FEATURE_BRANCH)).contains("f9");
        assertThat(gitHub.createdBranches()).hasSize(1);
    }

    @Test
    void doesNotNeedTheTargetBranchWhenTheFeatureBranchExists() throws Exception {
        FakeGitHubClient gitHubWithoutTarget = new FakeGitHubClient();
        gitHubWithoutTarget.addIssue(FEATURE_ISSUE, "Isolation", "The feature.");
        gitHubWithoutTarget.addBranchHead(FEATURE_BRANCH, "f9");

        new FeatureStart(gitHubWithoutTarget, "main").prepare(FEATURE, version);

        assertThat(gitHubWithoutTarget.createdBranches()).isEmpty();
        assertThat(gitHubWithoutTarget.labelsOf(FEATURE_ISSUE)).contains("factory:feature");
    }

    @Test
    void refusesAMissingIssue() {
        FeatureTarget missing = new FeatureTarget(171, FEATURE_BRANCH);

        assertRefusal(missing, version, "The feature issue #171 does not exist.");
    }

    @Test
    void refusesAClosedIssue() {
        gitHub.closeIssueByAPerson(FEATURE_ISSUE);

        assertRefusal(FEATURE, version,
                "The feature issue #170 is closed. Open it, and start the worker again.");
    }

    @Test
    void refusesAPullRequest() {
        int number = gitHub.createPullRequest("some-branch", "main", "A change", "The change.").number();

        assertRefusal(new FeatureTarget(number, FEATURE_BRANCH), version,
                "#" + number + " is a pull request, not an issue.");
    }

    @Test
    void refusesTheDefaultBranch() {
        assertRefusal(new FeatureTarget(FEATURE_ISSUE, "main"), version,
                "The feature branch main is the default branch. Give another branch.");
    }

    @Test
    void refusesTheNormalTargetBranch() {
        assertRefusal(new FeatureTarget(FEATURE_ISSUE, "develop"), version,
                "The feature branch develop is the target branch of the definition. Give another branch.");
    }

    @Test
    void refusesABranchOfTheIssues() {
        assertRefusal(new FeatureTarget(FEATURE_ISSUE, "factory/x"), version,
                "The feature branch factory/x starts with factory/. These names are for the branches of the issues.");
    }

    @Test
    void refusesAStartWithoutADefinitionVersion() {
        assertRefusal(FEATURE, Optional.empty(),
                "No version of the definition loads, so the worker does not know its target branch.");
    }

    @Test
    void refusesAMissingTargetBranch() {
        Optional<DefinitionVersion> releaseVersion = Optional.of(new DefinitionVersion("abc123",
                BuiltInDefinition.load().withMergeTargetBranch("release")));

        assertRefusal(FEATURE, releaseVersion, "The target branch release does not exist on GitHub.");
    }

    @Test
    void refusesABranchNameThatGitHubRefuses() {
        gitHub.refuseTheBranchCreation();

        assertRefusal(FEATURE, version,
                "GitHub refuses to create the branch feature/isolation. Check its name.");
    }

    private void assertRefusal(FeatureTarget feature, Optional<DefinitionVersion> currentVersion, String message) {
        assertThatThrownBy(() -> start.prepare(feature, currentVersion))
                .isInstanceOf(StartupException.class)
                .hasMessage(message);
        assertThat(gitHub.createdBranches()).isEmpty();
        assertThat(gitHub.createdLabels()).isEmpty();
        assertThat(gitHub.labelsOf(FEATURE_ISSUE)).isEmpty();
    }
}
