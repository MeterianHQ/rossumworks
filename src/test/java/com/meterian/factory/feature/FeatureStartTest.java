package com.meterian.factory.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.meterian.factory.Main.StartupException;
import com.meterian.factory.definition.BuiltInDefinition;
import com.meterian.factory.definition.DefinitionSource;
import com.meterian.factory.definition.DefinitionVersion;
import com.meterian.factory.definition.FactoryDefinition;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.state.IssueRecord;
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
    private final DefinitionSource definitions = createDefinitions("develop");

    /** A source that does not change. */
    private record FixedDefinitions(Optional<DefinitionVersion> current, Optional<String> warning)
            implements DefinitionSource {

        @Override
        public FactoryDefinition definitionOf(IssueRecord record) {
            throw new AssertionError("The start reads no record");
        }

        @Override
        public void refresh() {
            throw new AssertionError("The start does not read the source again");
        }
    }

    private static DefinitionSource createDefinitions(String targetBranch) {
        return new FixedDefinitions(Optional.of(new DefinitionVersion("abc123",
                BuiltInDefinition.load().withMergeTargetBranch(targetBranch))), Optional.empty());
    }

    @BeforeEach
    void addTheFeatureIssueAndTheTargetBranch() {
        gitHub.addIssue(FEATURE_ISSUE, "Isolation", "The feature.");
        gitHub.addBranchHead("develop", "d1");
    }

    @Test
    void createsTheBranchFromTheNormalTargetBranchAndAddsTheLabel() throws Exception {
        start.prepare(FEATURE, definitions);

        assertThat(gitHub.createdBranches()).containsExactly(entry(FEATURE_BRANCH, "d1"));
        assertThat(gitHub.createdLabels()).contains("factory:feature");
        assertThat(gitHub.labelsOf(FEATURE_ISSUE)).contains("factory:feature");
    }

    @Test
    void aSecondStartDoesNotMoveTheBranch() throws Exception {
        start.prepare(FEATURE, definitions);
        gitHub.addBranchHead(FEATURE_BRANCH, "f9");

        start.prepare(FEATURE, definitions);

        assertThat(gitHub.findBranchHead(FEATURE_BRANCH)).contains("f9");
        assertThat(gitHub.createdBranches()).hasSize(1);
    }

    @Test
    void doesNotNeedTheTargetBranchWhenTheFeatureBranchExists() throws Exception {
        FakeGitHubClient gitHubWithoutTarget = new FakeGitHubClient();
        gitHubWithoutTarget.addIssue(FEATURE_ISSUE, "Isolation", "The feature.");
        gitHubWithoutTarget.addBranchHead(FEATURE_BRANCH, "f9");

        new FeatureStart(gitHubWithoutTarget, "main").prepare(FEATURE, definitions);

        assertThat(gitHubWithoutTarget.createdBranches()).isEmpty();
        assertThat(gitHubWithoutTarget.labelsOf(FEATURE_ISSUE)).contains("factory:feature");
    }

    @Test
    void refusesAMissingIssue() {
        FeatureTarget missing = new FeatureTarget(171, FEATURE_BRANCH);

        assertRefusal(missing, definitions, "The feature issue #171 does not exist.");
    }

    @Test
    void refusesAClosedIssue() {
        gitHub.closeIssueByAPerson(FEATURE_ISSUE);

        assertRefusal(FEATURE, definitions,
                "The feature issue #170 is closed. Open it, and start the worker again.");
    }

    @Test
    void refusesAPullRequest() {
        int number = gitHub.createPullRequest("some-branch", "main", "A change", "The change.").number();

        assertRefusal(new FeatureTarget(number, FEATURE_BRANCH), definitions,
                "#" + number + " is a pull request, not an issue.");
    }

    @Test
    void refusesTheDefaultBranch() {
        assertRefusal(new FeatureTarget(FEATURE_ISSUE, "main"), definitions,
                "The feature branch main is the default branch. Give another branch.");
    }

    @Test
    void refusesTheNormalTargetBranch() {
        assertRefusal(new FeatureTarget(FEATURE_ISSUE, "develop"), definitions,
                "The feature branch develop is the target branch of the definition. Give another branch.");
    }

    @Test
    void refusesABranchOfTheIssues() {
        assertRefusal(new FeatureTarget(FEATURE_ISSUE, "factory/x"), definitions,
                "The feature branch factory/x starts with factory/. These names are for the branches of the issues.");
    }

    /** Git cannot have the branch factory and the branches factory/issue-<n> at the same time. */
    @Test
    void refusesTheNameThatPreventsTheBranchesOfTheIssues() {
        assertRefusal(new FeatureTarget(FEATURE_ISSUE, "factory"), definitions,
                "The feature branch factory prevents the branches of the issues, for example factory/issue-1."
                        + " Give another branch.");
    }

    @Test
    void refusesAStartWithoutADefinitionVersion() {
        assertRefusal(FEATURE, new FixedDefinitions(Optional.empty(), Optional.empty()),
                "No version of the definition loads, so the worker does not know its target branch.");
    }

    @Test
    void tellsWhyNoDefinitionVersionLoads() {
        assertRefusal(FEATURE, new FixedDefinitions(Optional.empty(), Optional.of("The file factory.yaml is wrong.")),
                "No version of the definition loads, so the worker does not know its target branch."
                        + " The file factory.yaml is wrong.");
    }

    @Test
    void refusesAMissingTargetBranch() {
        assertRefusal(FEATURE, createDefinitions("release"), "The target branch release does not exist on GitHub.");
    }

    @Test
    void refusesABranchNameThatGitHubRefuses() {
        gitHub.refuseTheBranchCreation();

        assertRefusal(FEATURE, definitions,
                "GitHub refuses to create the branch feature/isolation. Check its name.");
    }

    private void assertRefusal(FeatureTarget feature, DefinitionSource source, String message) {
        assertThatThrownBy(() -> start.prepare(feature, source))
                .isInstanceOf(StartupException.class)
                .hasMessage(message);
        assertThat(gitHub.createdBranches()).isEmpty();
        assertThat(gitHub.createdLabels()).isEmpty();
        assertThat(gitHub.labelsOf(FEATURE_ISSUE)).isEmpty();
    }
}
