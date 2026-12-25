package com.meterian.factory.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.meterian.factory.git.CommitIdentity;
import com.meterian.factory.git.CommitSigning;
import com.meterian.factory.git.SigningFormat;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class UserCommitIdentityTest {

    @Test
    void proposesTheIdentityAndTheSshKeyOfTheUser() throws SetupException {
        Map<String, String> settings = Map.of("user.name", "Ada Lovelace", "user.email", "ada@example.com",
                "user.signingkey", "/home/ada/.ssh/id_ed25519.pub", "gpg.format", "ssh");

        assertThat(UserCommitIdentity.find(key -> Optional.ofNullable(settings.get(key))))
                .contains(new CommitIdentity("Ada Lovelace", "ada@example.com",
                        Optional.of(new CommitSigning(SigningFormat.SSH, "/home/ada/.ssh/id_ed25519.pub"))));
    }

    @Test
    void withoutGpgFormatTheFormatIsOpenpgpAsInGit() throws SetupException {
        Map<String, String> settings = Map.of("user.name", "Ada Lovelace", "user.email", "ada@example.com",
                "user.signingkey", "3AA5C34371567BD2");

        assertThat(UserCommitIdentity.find(key -> Optional.ofNullable(settings.get(key))))
                .map(CommitIdentity::signing)
                .contains(Optional.of(new CommitSigning(SigningFormat.OPENPGP, "3AA5C34371567BD2")));
    }

    @Test
    void proposesTheSshProgramOfTheUser() throws SetupException {
        Map<String, String> settings = Map.of("user.name", "Ada Lovelace", "user.email", "ada@example.com",
                "user.signingkey", "/home/ada/.ssh/id_ed25519.pub", "gpg.format", "ssh",
                "gpg.ssh.program", "/opt/1Password/op-ssh-sign", "gpg.program", "/usr/bin/gpg2");

        assertThat(UserCommitIdentity.find(key -> Optional.ofNullable(settings.get(key))))
                .flatMap(CommitIdentity::signing)
                .flatMap(CommitSigning::program)
                .contains("/opt/1Password/op-ssh-sign");
    }

    @Test
    void theOpenpgpProgramComesFromGpgOpenpgpProgramBeforeGpgProgram() throws SetupException {
        Map<String, String> settings = Map.of("user.name", "Ada Lovelace", "user.email", "ada@example.com",
                "user.signingkey", "3AA5C34371567BD2", "gpg.program", "/usr/bin/gpg2",
                "gpg.openpgp.program", "/usr/local/bin/gpg");

        assertThat(UserCommitIdentity.find(key -> Optional.ofNullable(settings.get(key))))
                .flatMap(CommitIdentity::signing)
                .flatMap(CommitSigning::program)
                .contains("/usr/local/bin/gpg");
    }

    @Test
    void theOpenpgpProgramCanComeFromGpgProgram() throws SetupException {
        Map<String, String> settings = Map.of("user.name", "Ada Lovelace", "user.email", "ada@example.com",
                "user.signingkey", "3AA5C34371567BD2", "gpg.program", "/usr/bin/gpg2");

        assertThat(UserCommitIdentity.find(key -> Optional.ofNullable(settings.get(key))))
                .flatMap(CommitIdentity::signing)
                .flatMap(CommitSigning::program)
                .contains("/usr/bin/gpg2");
    }

    @Test
    void proposesNothingWithoutASigningKey() throws SetupException {
        Map<String, String> settings = Map.of("user.name", "Ada Lovelace", "user.email", "ada@example.com");

        assertThat(UserCommitIdentity.find(key -> Optional.ofNullable(settings.get(key)))).isEmpty();
    }

    @Test
    void proposesNothingWithoutAnEmail() throws SetupException {
        Map<String, String> settings = Map.of("user.name", "Ada Lovelace", "user.signingkey", "3AA5C34371567BD2");

        assertThat(UserCommitIdentity.find(key -> Optional.ofNullable(settings.get(key)))).isEmpty();
    }

    @Test
    void refusesAFormatThatGitDoesNotKnow() {
        Map<String, String> settings = Map.of("user.name", "Ada Lovelace", "user.email", "ada@example.com",
                "user.signingkey", "3AA5C34371567BD2", "gpg.format", "pgp");

        assertThatThrownBy(() -> UserCommitIdentity.find(key -> Optional.ofNullable(settings.get(key))))
                .isInstanceOf(SetupException.class)
                .hasMessage("The git setting gpg.format is pgp. The factory knows only openpgp, ssh, and x509.");
    }
}
