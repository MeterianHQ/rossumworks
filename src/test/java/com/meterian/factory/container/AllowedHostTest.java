package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AllowedHostTest {

    @Test
    void thePatternAcceptsOnlyTheTunnelToPort443OfTheHost() {
        Pattern pattern = Pattern.compile(new AllowedHost("repo.example.com").toFilterPattern());

        assertThat("repo.example.com:443").containsPattern(pattern);
        assertThat("repo.example.com:80").doesNotContainPattern(pattern);
        assertThat("repo.example.com:4430").doesNotContainPattern(pattern);
        assertThat("repo-example.com:443").doesNotContainPattern(pattern);
        assertThat("other.repo.example.com:443").doesNotContainPattern(pattern);
        assertThat("http://repo.example.com:443/").doesNotContainPattern(pattern);
    }

    /** Such a text could allow more hosts than the owner sees. */
    @ParameterizedTest
    @ValueSource(strings = {"", ".*", "*.example.com", "example.com:80", "https://example.com", "a.com|b.com",
            "a.com\nb.com", ".example.com", "example.com.", "-example.com"})
    void aTextThatIsNotAFullHostNameIsRefused(String name) {
        assertThatThrownBy(() -> new AllowedHost(name)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is not a full host name");
    }

    /** The proxy would open port 443 of the host, or of a machine of the local network. */
    @ParameterizedTest
    @ValueSource(strings = {"localhost", "nas", "172.17.0.1", "127.0.0.1", "10.0.0.8"})
    void anAddressOrANameWithOnePartIsRefused(String name) {
        assertThatThrownBy(() -> new AllowedHost(name)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"host.docker.internal", "gateway.docker.internal", "printer.local", "app.localhost",
            "APP.LOCALHOST"})
    void aNameOfTheMachineOrOfTheLocalNetworkIsRefused(String name) {
        assertThatThrownBy(() -> new AllowedHost(name)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is a name of this machine or of the local network");
    }

    @ParameterizedTest
    @ValueSource(strings = {"repo.maven.apache.org", "api.anthropic.com", "registry.npmjs.org", "1password.com"})
    void aFullHostNameIsAccepted(String name) {
        assertThat(new AllowedHost(name).name()).isEqualTo(name);
    }
}
