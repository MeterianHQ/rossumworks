package com.meterian.factory.setup;

import com.meterian.factory.git.CommitIdentity;
import com.meterian.factory.git.CommitSigning;
import com.meterian.factory.git.SigningFormat;
import java.util.Optional;

/** The identity and the signing key that the git settings of the user give, for the commits of the factory. */
public final class UserCommitIdentity {

    /** Reads one git setting of the user, for example user.email. */
    @FunctionalInterface
    public interface GitSettingReader {
        Optional<String> read(String key);
    }

    private UserCommitIdentity() {
    }

    /** Empty when a name, an email, or a signing key is missing: then there is nothing to propose. */
    public static Optional<CommitIdentity> find(GitSettingReader reader) throws SetupException {
        Optional<String> name = reader.read("user.name");
        Optional<String> email = reader.read("user.email");
        Optional<String> signingKey = reader.read("user.signingkey");
        if (name.isEmpty() || email.isEmpty() || signingKey.isEmpty()) {
            return Optional.empty();
        }
        SigningFormat format = readSigningFormat(reader);
        return Optional.of(new CommitIdentity(name.get(), email.get(),
                Optional.of(new CommitSigning(format, signingKey.get()))));
    }

    /** Without gpg.format, the format is openpgp, the default of git. */
    private static SigningFormat readSigningFormat(GitSettingReader reader) throws SetupException {
        Optional<String> text = reader.read("gpg.format");
        if (text.isEmpty()) {
            return SigningFormat.OPENPGP;
        }
        Optional<SigningFormat> format = SigningFormat.findByGitValue(text.get());
        if (format.isEmpty()) {
            throw new SetupException("The git setting gpg.format is " + text.get()
                    + ". The factory knows only openpgp, ssh, and x509.");
        }
        return format.get();
    }
}
