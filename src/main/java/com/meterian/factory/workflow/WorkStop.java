package com.meterian.factory.workflow;

import com.meterian.factory.definition.Condition;

/**
 * The stop of the work on an issue.
 *
 * @param condition the condition that stopped the work
 * @param state     the state where the work stopped
 * @param stage     the stage of the state where the work stopped, or the stage of the record when the definition does
 *                  not have the state
 */
public record WorkStop(Condition condition, String state, String stage) {
}
