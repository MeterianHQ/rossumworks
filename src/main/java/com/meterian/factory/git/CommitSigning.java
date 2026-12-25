package com.meterian.factory.git;

import java.util.Optional;

/**
 * The signature of each commit of the factory.
 *
 * @param format  the format of the signature
 * @param key     the value of the git setting user.signingkey, for example the path of an SSH key
 * @param program the program that signs, for example op-ssh-sign; empty for the default program of the format
 */
public record CommitSigning(SigningFormat format, String key, Optional<String> program) {

    /** The default program of the format signs: gpg, ssh-keygen, or gpgsm. */
    public CommitSigning(SigningFormat format, String key) {
        this(format, key, Optional.empty());
    }
}
