package com.meterian.factory.feature;

import com.meterian.factory.definition.DefinitionSource;
import com.meterian.factory.definition.DefinitionVersion;
import com.meterian.factory.definition.FactoryDefinition;
import com.meterian.factory.state.IssueRecord;
import java.util.List;
import java.util.Optional;

/**
 * The definitions of a feature factory: each version of the source, with the feature branch as the target branch.
 */
public final class FeatureDefinitionSource implements DefinitionSource {

    private final DefinitionSource source;
    private final String featureBranch;

    public FeatureDefinitionSource(DefinitionSource source, String featureBranch) {
        this.source = source;
        this.featureBranch = featureBranch;
    }

    @Override
    public FactoryDefinition definitionOf(IssueRecord record) {
        return source.definitionOf(record).withMergeTargetBranch(featureBranch);
    }

    @Override
    public Optional<DefinitionVersion> current() {
        return source.current().map(this::replaceTargetBranch);
    }

    @Override
    public List<String> findCurrentColumns() {
        return source.findCurrentColumns();
    }

    @Override
    public void refresh() {
        source.refresh();
    }

    @Override
    public Optional<String> warning() {
        return source.warning();
    }

    private DefinitionVersion replaceTargetBranch(DefinitionVersion version) {
        return new DefinitionVersion(version.identifier(),
                version.definition().withMergeTargetBranch(featureBranch));
    }
}
