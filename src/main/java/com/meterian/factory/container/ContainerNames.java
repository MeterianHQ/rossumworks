package com.meterian.factory.container;

import com.meterian.factory.configuration.RepositoryName;
import java.util.Locale;

/** Names the Docker objects of one factory. */
final class ContainerNames {

    private final String prefix;

    ContainerNames(RepositoryName repository) {
        this.prefix = ("rossumworks-" + repository.owner() + "-" + repository.name()).toLowerCase(Locale.ROOT);
    }

    /** The network of the issue has the same name. */
    String nameIssueContainer(int issueNumber) {
        return prefix + "-issue-" + issueNumber;
    }

    String nameProxyContainer() {
        return prefix + "-proxy";
    }

    String nameClaudeVolume() {
        return prefix + "-claude";
    }
}
