package com.meterian.factory.setup;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import java.math.BigDecimal;
import com.meterian.factory.configuration.ProviderName;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.meterian.factory.configuration.RepositoryName;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CreateOptionsTest {

    @Test
    void givesEmptyOptionsWithoutParameters() throws SetupException {
        CreateOptions options = CreateOptions.parse(List.of());

        assertEquals(Optional.empty(), options.repository());
        assertEquals(Optional.empty(), options.web());
        assertFalse(options.noWeb());
        assertFalse(options.yes());
        assertFalse(options.signCommits());
    }

    @Test
    void readsSignCommits() throws SetupException {
        assertTrue(CreateOptions.parse(List.of("--sign-commits")).signCommits());
    }

    @Test
    void theUsageShowsSignCommits() {
        assertTrue(CreateOptions.USAGE.contains("[--sign-commits]"));
    }

    @Test
    void readsEachParameter() throws SetupException {
        CreateOptions options = CreateOptions.parse(List.of("--repository", "acme/shop", "--work-directory", "/tmp/w",
                "--web", "0.0.0.0:9000", "--terminal-command", "xterm -e", "--build-command", "make test", "--yes"));

        assertEquals(Optional.of(new RepositoryName("acme", "shop")), options.repository());
        assertEquals(Optional.of(Path.of("/tmp/w")), options.workDirectory());
        assertEquals(Optional.of("0.0.0.0:9000"), options.web());
        assertEquals(Optional.of(List.of("xterm", "-e")), options.terminalCommand());
        assertEquals(Optional.of("make test"), options.buildCommand());
        assertTrue(options.yes());
    }

    @Test
    void readsNoWeb() throws SetupException {
        assertTrue(CreateOptions.parse(List.of("--no-web")).noWeb());
    }

    @Test
    void refusesAnUnknownParameter() {
        SetupException exception = assertThrows(SetupException.class, () -> CreateOptions.parse(List.of("--bad")));

        assertTrue(exception.getMessage().contains("--bad"));
        assertTrue(exception.getMessage().contains("Usage"));
    }

    @Test
    void refusesWebWithNoWeb() {
        assertThrows(SetupException.class, () -> CreateOptions.parse(List.of("--web", "a:1", "--no-web")));
    }

    @Test
    void refusesAMissingValue() {
        SetupException exception = assertThrows(SetupException.class,
                () -> CreateOptions.parse(List.of("--repository")));

        assertTrue(exception.getMessage().contains("--repository"));
    }

    @Test
    void refusesABlankBuildCommand() {
        for (String blank : List.of("", "  ")) {
            SetupException exception = assertThrows(SetupException.class,
                    () -> CreateOptions.parse(List.of("--build-command", blank)));

            assertTrue(exception.getMessage().contains("--build-command"));
        }
    }

    @Test
    void readsTheProviderAndTheBudget() throws Exception {
        CreateOptions options = CreateOptions.parse(
                List.of("--provider", "anthropic-api-key", "--daily-budget-usd", "15.5"));

        assertThat(options.provider()).contains(ProviderName.ANTHROPIC_API_KEY);
        assertThat(options.dailyBudgetUsd()).hasValueSatisfying(budget -> assertThat(budget).isEqualByComparingTo("15.5"));
    }

    @Test
    void refusesAnUnknownProvider() {
        assertThatThrownBy(() -> CreateOptions.parse(List.of("--provider", "ollama")))
                .isInstanceOf(SetupException.class)
                .hasMessageStartingWith("The provider must be subscription or anthropic-api-key.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.001", "1e-400", "1000000.01", "1e400"})
    void refusesABudgetOutsideTheRange(String budget) {
        assertThatThrownBy(() -> CreateOptions.parse(List.of("--daily-budget-usd", budget)))
                .isInstanceOf(SetupException.class)
                .hasMessageStartingWith("The daily budget must be a number from 0.01 to 1000000.");
    }

    @Test
    void readsTheDefinitionFolder() throws SetupException {
        CreateOptions options = CreateOptions.parse(List.of("--definition", "my-factory"));

        assertThat(options.definitionFolder()).contains(Path.of("my-factory"));
    }

    @Test
    void needsAValueForTheDefinitionFolder() {
        assertThatThrownBy(() -> CreateOptions.parse(List.of("--definition")))
                .hasMessageStartingWith("The parameter --definition needs a value.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "--yes"})
    void refusesADefinitionFolderThatIsEmptyOrAnOption(String value) {
        assertThatThrownBy(() -> CreateOptions.parse(List.of("--definition", value)))
                .isInstanceOf(SetupException.class)
                .hasMessage("The parameter --definition needs a value.\n" + CreateOptions.USAGE);
    }
}
