package com.spring.aurora.util;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.function.Function;

/**
 * Pesos are BigDecimal, never double: the columns are numeric(10,2), and adding them as doubles
 * gives totals such as 0.30000000000000004 or a balance of 5.55E-17 for a customer who owes nothing.
 */
public final class Money {

    private Money() {
    }

    /** The amount, or zero for a blank one. */
    public static BigDecimal orZero(BigDecimal amount) {
        return amount != null ? amount : BigDecimal.ZERO;
    }

    /** The total of one amount from each item; blank amounts count as zero. */
    public static <T> BigDecimal sum(Collection<T> items, Function<T, BigDecimal> amount) {
        return items.stream().map(item -> orZero(amount.apply(item))).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Whether the amount is zero, whatever its scale (0, 0.0 and 0.00 are all zero). */
    public static boolean isZero(BigDecimal amount) {
        return orZero(amount).signum() == 0;
    }
}
