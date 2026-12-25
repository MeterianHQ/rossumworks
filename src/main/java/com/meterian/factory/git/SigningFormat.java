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

    /** The git setting of the program that signs in this format, for example gpg.ssh.program. */
    public String programSetting() {
        return "gpg." + gitValue + ".program";
    }

    public static Optional<SigningFormat> findByGitValue(String value) {
        return Arrays.stream(values()).filter(format -> format.gitValue.equals(value)).findFirst();
    }
}
