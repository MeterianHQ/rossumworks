package com.meterian.factory.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.definition.BuiltInDefinition;
import com.meterian.factory.definition.DefinitionSource;
import com.meterian.factory.definition.DefinitionVersion;
import com.meterian.factory.definition.FactoryDefinition;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.testing.RecordStates;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class FeatureDefinitionSourceTest {

    private static final String FEATURE_BRANCH = "feature/isolation";

    private final FactoryDefinition definition = createDefinitionWithARequiredCheck();
    private final RecordingDefinitionSource source = new RecordingDefinitionSource(definition);
    private final FeatureDefinitionSource featureSource = new FeatureDefinitionSource(source, FEATURE_BRANCH);
    private final IssueRecord record = RecordStates.queued(7);

    @Test
    void replacesOnlyTheTargetBranch() {
        DefinitionVersion current = featureSource.current().orElseThrow();
        FactoryDefinition ofTheRecord = featureSource.definitionOf(record);

        assertThat(current.identifier()).isEqualTo("abc123");
        assertOnlyTheTargetBranchChanged(current.definition());
        assertOnlyTheTargetBranchChanged(ofTheRecord);
    }

    @Test
    void keepsTheFailureOfARecord() {
        IllegalStateException failure = new IllegalStateException("The definition does not load.");
        source.failure = failure;

        assertThatThrownBy(() -> featureSource.definitionOf(record)).isSameAs(failure);
        assertThat(featureSource.warning()).contains("A warning.");
        assertThat(featureSource.findCurrentColumns()).containsExactly("one", "two");
        featureSource.refresh();
        assertThat(source.refreshes).isEqualTo(1);
    }

    private void assertOnlyTheTargetBranchChanged(FactoryDefinition changed) {
        assertThat(changed.mergeTargetBranch()).isEqualTo(FEATURE_BRANCH);
        assertThat(changed.workflow()).isEqualTo(definition.workflow());
        assertThat(changed.build()).isEqualTo(definition.build());
        assertThat(changed.requiredChecks()).containsExactly("verify");
        assertThat(changed).usingRecursiveComparison().ignoringFields("mergeTargetBranch").isEqualTo(definition);
    }

    private static FactoryDefinition createDefinitionWithARequiredCheck() {
        FactoryDefinition builtIn = BuiltInDefinition.load();
        return new FactoryDefinition(builtIn.workflow(), builtIn.build(), builtIn.allowedTools(), "main",
                List.of("verify"), builtIn.repositories(), builtIn.prompts());
    }

    private static final class RecordingDefinitionSource implements DefinitionSource {

        private final FactoryDefinition definition;
        private IllegalStateException failure;
        private int refreshes;

        RecordingDefinitionSource(FactoryDefinition definition) {
            this.definition = definition;
        }

        @Override
        public FactoryDefinition definitionOf(IssueRecord record) {
            if (failure != null) {
                throw failure;
            }
            return definition;
        }

        @Override
        public Optional<DefinitionVersion> current() {
            return Optional.of(new DefinitionVersion("abc123", definition));
        }

        @Override
        public Optional<String> warning() {
            return Optional.of("A warning.");
        }

        @Override
        public List<String> findCurrentColumns() {
            return List.of("one", "two");
        }

        @Override
        public void refresh() {
            refreshes++;
        }
    }
}
