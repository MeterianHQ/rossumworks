package com.meterian.factory.statistics;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;

/**
 * The runs of one action, or of several actions together.
 *
 * @param costUsd empty when no session of the action reported a cost
 */
public record ActionStatistics(int runs, Duration time, Optional<BigDecimal> costUsd) {

    public static final ActionStatistics EMPTY = new ActionStatistics(0, Duration.ZERO, Optional.empty());

    ActionStatistics withRun(Duration duration) {
        return new ActionStatistics(runs + 1, time.plus(duration), costUsd);
    }

    ActionStatistics withCost(BigDecimal cost) {
        return new ActionStatistics(runs, time, Optional.of(costUsd.orElse(BigDecimal.ZERO).add(cost)));
    }

    ActionStatistics plus(ActionStatistics other) {
        ActionStatistics sum = new ActionStatistics(runs + other.runs, time.plus(other.time), costUsd);
        return other.costUsd.map(sum::withCost).orElse(sum);
    }
}
