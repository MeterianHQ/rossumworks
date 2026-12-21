package com.meterian.factory.environment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SameUserLiveConversationsTest {

    private final LiveConversations conversations = new SameUserLiveConversations(
            Map.of("HOME", "/home/u", "GH_TOKEN", "secret", "ANTHROPIC_API_KEY", "secret", "CLAUDECODE", "1"));

    @Test
    void theSessionGetsNoCredentialAndNoVariableOfAParentSession() {
        assertThat(conversations.sessionVariables()).containsExactly(Map.entry("HOME", "/home/u"));
    }

    @Test
    void theTmuxCommandRunsDirectlyOnTheMachine() {
        assertThat(conversations.createTmuxProcess(7, List.of("tmux", "-V")).command())
                .containsExactly("tmux", "-V");
    }

    @Test
    void theAttachCommandNamesTheServerAndTheSession() {
        assertThat(conversations.createAttachCommand(7, "rossumworks", "factory-issue-7"))
                .containsExactly("tmux", "-L", "rossumworks", "attach", "-t", "factory-issue-7");
    }
}
