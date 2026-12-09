package com.meterian.factory.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ActionResultTest {

    @Test
    void theActionFieldsKeepTheirOrder() {
        Map<String, Object> actionFields = new LinkedHashMap<>();
        actionFields.put("risk", "low");
        actionFields.put("small", true);
        actionFields.put("reasons", "one file");
        actionFields.put("exit_code", 0);
        actionFields.put("a_field", "last");

        ActionResult.Event event = createEvent(actionFields);

        assertThat(event.actionFields().keySet()).containsExactly("risk", "small", "reasons", "exit_code", "a_field");
    }

    @Test
    void theActionFieldsDoNotChangeWithTheSourceMap() {
        Map<String, Object> actionFields = new LinkedHashMap<>();
        actionFields.put("exit_code", 1);

        ActionResult.Event event = createEvent(actionFields);
        actionFields.put("prompt", "fix");

        assertThat(event.actionFields()).containsOnlyKeys("exit_code");
        assertThatThrownBy(() -> event.actionFields().put("prompt", "fix"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static ActionResult.Event createEvent(Map<String, Object> actionFields) {
        return new ActionResult.Event(null, "passed", Optional.empty(), List.of(), actionFields);
    }
}
