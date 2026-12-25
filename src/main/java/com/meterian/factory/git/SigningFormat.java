package com.meterian.factory.git;

import java.util.Arrays;
import java.util.Optional;

/** The formats of a commit signature that git knows, with the value of the git setting gpg.format. */
public enum SigningFormat {
    OPENPGP("openpgp"),
    SSH("ssh"),
    X509("x509");

    private final String gitValue;

    SigningFormat(String gitValue) {
        this.gitValue = gitValue;
    }

    public String gitValue() {
        return gitValue;
    }

    public static Optional<SigningFormat> findByGitValue(String value) {
        return Arrays.stream(values()).filter(format -> format.gitValue.equals(value)).findFirst();
    }
}
