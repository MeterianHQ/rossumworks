package com.meterian.factory.definition;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.state.IssueRecord;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DefinitionReportTest {

    private static final FactoryDefinition BUILT_IN = BuiltInDefinition.load();

    private static DefinitionSource sourceWith(Optional<DefinitionVersion> current, Optional<String> warning) {
        return new DefinitionSource() {
            @Override
            public void refresh() {
            }

            @Override
            public Optional<DefinitionVersion> current() {
                return current;
            }

            @Override
            public Optional<String> warning() {
                return warning;
            }

            @Override
            public FactoryDefinition definitionOf(IssueRecord record) {
                return BUILT_IN;
            }

            @Override
            public List<String> findCurrentStages() {
                return BUILT_IN.workflow().workStages();
            }
        };
    }

    @Test
    void describesTheCurrentVersion() {
        DefinitionSource source = sourceWith(Optional.of(new DefinitionVersion("0123456789abcdef", BUILT_IN)),
                Optional.empty());

        List<String> lines = DefinitionReport.describe(DefinitionChoice.ofDefaultBranch(), source);

        assertThat(lines).containsExactly("The definition:",
                "  source: .factory of the default branch",
                "  version: 0123456789abcdef",
                "  build command: " + BUILT_IN.build().command(),
                "  target branch: " + BUILT_IN.mergeTargetBranch());
    }

    @Test
    void tellsWhenNoVersionLoads() {
        List<String> lines = DefinitionReport.describe(DefinitionChoice.ofDefaultBranch(),
                sourceWith(Optional.empty(), Optional.of("broken")));

        assertThat(lines).containsExactly("The definition:",
                "  source: .factory of the default branch",
                "  no version loads: broken");
    }

    @Test
    void tellsWhenNoVersionLoadsWithoutWarning() {
        List<String> lines = DefinitionReport.describe(DefinitionChoice.ofDefaultBranch(),
                sourceWith(Optional.empty(), Optional.empty()));

        assertThat(lines).contains("  no version loads: the worker takes no new issue");
    }
}
