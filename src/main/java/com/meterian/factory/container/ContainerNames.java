package com.meterian.factory.container;

import com.meterian.factory.configuration.RepositoryName;
import java.nio.file.Path;
import java.util.Locale;

/** Names the Docker objects of one factory. */
final class ContainerNames {

    private static final int HASH_LENGTH = 12;

    private final String prefix;
    private final String repositoryHash;

    ContainerNames(RepositoryName repository) {
        this.prefix = ("rossumworks-" + repository.owner() + "-" + repository.name()).toLowerCase(Locale.ROOT);
        this.repositoryHash = computeShortHash(repository.fullName().toLowerCase(Locale.ROOT));
    }

    /** The network of the issue has the same name. */
    String nameIssueContainer(int issueNumber) {
        return prefix + "-issue-" + issueNumber;
    }

    /**
     * The proxy stays after the last issue. Without the hash, it blocks a factory of the same repository with another
     * work folder.
     */
    String nameProxyContainer(Path workFolder) {
        return prefix + "-proxy-" + computeShortHash(workFolder.toString());
    }

    /**
     * The network of the checks and of the usage session at start. It has no issue, so the worker never removes it
     * with the issues. The hash separates two factories of the same repository, as for the proxy.
     */
    String nameStartNetwork(Path workFolder) {
        return prefix + "-start-" + computeShortHash(workFolder.toString());
    }

    /** The container of the usage session at start. Its name is fixed, so a container that stays goes away later. */
    String nameUsageContainer(Path workFolder) {
        return prefix + "-usage-" + computeShortHash(workFolder.toString());
    }

    /**
     * The volume has no label of a work folder, because all the factories of the repository share the login. The
     * repositories a-b/c and a/b-c give the same prefix, so the name also has a hash of the full name.
     */
    String nameClaudeVolume() {
        return prefix + "-claude-" + repositoryHash;
    }

    private static String computeShortHash(String text) {
        return Sha256.computeHash(text).substring(0, HASH_LENGTH);
    }
}
