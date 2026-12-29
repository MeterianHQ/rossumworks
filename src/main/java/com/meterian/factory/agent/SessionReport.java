package com.meterian.factory.agent;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * The result of one claude session. A stopped session did not fail: the worker asked it to end.
 *
 * @param costUsd       the cost in US dollars, as claude reports it: the total of the session, or the cost of the phase
 *                      with an old version. The cost recorder replaces it with the cost of the phase.
 * @param claudeVersion empty when the session did not report a version that the worker can read
 */
public record SessionReport(
        boolean success,
        String resultText,
        Optional<String> apiKeySource,
        Optional<ContextUsage> contextUsage,
        List<UsageWindow> usageWindows,
        boolean stopped,
        Optional<BigDecimal> costUsd,
        Optional<ClaudeVersion> claudeVersion) {

    public SessionReport(boolean success, String resultText, Optional<String> apiKeySource,
            Optional<ContextUsage> contextUsage, List<UsageWindow> usageWindows) {
        this(success, resultText, apiKeySource, contextUsage, usageWindows, false, Optional.empty(),
                Optional.empty());
    }

    public SessionReport(boolean success, String resultText, Optional<String> apiKeySource,
            Optional<ContextUsage> contextUsage, List<UsageWindow> usageWindows, boolean stopped) {
        this(success, resultText, apiKeySource, contextUsage, usageWindows, stopped, Optional.empty(),
                Optional.empty());
    }

    public SessionReport withCost(Optional<BigDecimal> otherCostUsd) {
        return new SessionReport(success, resultText, apiKeySource, contextUsage, usageWindows, stopped, otherCostUsd,
                claudeVersion);
    }
}
