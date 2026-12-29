package com.meterian.factory.web;

import com.meterian.factory.usage.BudgetStatus;
import com.meterian.factory.usage.DollarAmount;

/** Writes the cost of the day as text. */
final class CostText {

    private CostText() {
    }

    /** For example "$4.12 of $20.00". */
    static String describe(BudgetStatus budget) {
        return DollarAmount.format(budget.costToday()) + " of " + DollarAmount.format(budget.dailyBudget());
    }
}
