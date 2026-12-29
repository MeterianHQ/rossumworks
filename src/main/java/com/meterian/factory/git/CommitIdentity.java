package com.meterian.factory.git;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The author and the committer of each commit of the factory, and its signature.
 *
 * @param signing empty when the factory does not sign its commits
 */
public record CommitIdentity(String name, String email, Optional<CommitSigning> signing) {

    /** The identity when worker.yaml has no section commits. */
    public static final CommitIdentity FACTORY =
            new CommitIdentity("rossumworks", "rossumworks@users.noreply.github.com", Optional.empty());

    /** The author and the key, for the owner. The key is a public value: a path or an identifier, never a secret. */
    public String describe() {
        String author = name + " <" + email + ">";
        return signing.map(signature -> author + ", signed with the " + signature.format().gitValue() + " key "
                + signature.key() + signature.program().map(program -> " and the program " + program).orElse(""))
                .orElse(author + ", not signed");
    }

    /** The -c options that give git this identity, and the signature of each commit and each rebased commit. */
    List<String> gitOptions() {
        List<String> options = new ArrayList<>(List.of("-c", "user.name=" + name, "-c", "user.email=" + email));
        signing.ifPresent(signature -> {
            options.addAll(List.of(
                    "-c", "gpg.format=" + signature.format().gitValue(),
                    "-c", "user.signingkey=" + signature.key(),
                    "-c", "commit.gpgsign=true"));
            signature.program().ifPresent(program ->
                    options.addAll(List.of("-c", signature.format().programSetting() + "=" + program)));
        });
        return options;
    }
}
