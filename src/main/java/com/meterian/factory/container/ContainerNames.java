package com.meterian.factory.container;

import com.meterian.factory.configuration.RepositoryName;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/** Names the Docker objects of one factory. */
final class ContainerNames {

    private static final String ALGORITHM = "SHA-256";
    private static final int HASH_LENGTH = 12;

    private final String prefix;

    ContainerNames(RepositoryName repository) {
        this.prefix = ("rossumworks-" + repository.owner() + "-" + repository.name()).toLowerCase(Locale.ROOT);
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

    private static String computeShortHash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance(ALGORITHM).digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, HASH_LENGTH);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The JDK has no " + ALGORITHM + ".", exception);
        }
    }

    String nameClaudeVolume() {
        return prefix + "-claude";
    }
}
