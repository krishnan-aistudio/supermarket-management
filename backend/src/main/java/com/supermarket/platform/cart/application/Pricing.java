package com.supermarket.platform.cart.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/** The arithmetic of a bill. Prices include tax, as MRP does in India, so tax is found inside a price and never added to it. */
public final class Pricing {

    public static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal PAISA = new BigDecimal("0.01");

    private Pricing() {
    }

    /** @param tax the GST inside an amount. Always an even number of paise, so that it halves into CGST and SGST */
    public record Tax(BigDecimal taxable, BigDecimal tax, BigDecimal cess) {
    }

    public static BigDecimal times(BigDecimal price, BigDecimal quantity) {
        return price.multiply(quantity).setScale(2, RoundingMode.HALF_UP);
    }

    public static Tax taxInside(BigDecimal amount, BigDecimal gstRate, BigDecimal cessRate) {
        BigDecimal whole = HUNDRED.add(gstRate).add(cessRate);
        BigDecimal half = amount.multiply(gstRate).divide(whole.add(whole), 2, RoundingMode.HALF_UP);
        BigDecimal tax = half.add(half);
        BigDecimal cess = amount.multiply(cessRate).divide(whole, 2, RoundingMode.HALF_UP);
        return new Tax(amount.subtract(tax).subtract(cess), tax, cess);
    }

    /**
     * Shares a discount out over lines in proportion to their size, to the paisa. The shares add up exactly, and none is
     * larger than its line.
     */
    public static List<BigDecimal> share(BigDecimal discount, List<BigDecimal> lines) {
        BigDecimal total = lines.stream().reduce(ZERO, BigDecimal::add);
        if (discount.signum() == 0 || total.signum() == 0) {
            return lines.stream().map(line -> ZERO).toList();
        }
        List<BigDecimal> shares = new ArrayList<>(lines.stream()
                .map(line -> discount.multiply(line).divide(total, 2, RoundingMode.DOWN)).toList());
        BigDecimal left = discount.subtract(shares.stream().reduce(ZERO, BigDecimal::add));
        // Rounding down leaves less than one paisa a line, which goes to the largest lines.
        List<Integer> largestFirst = IntStream.range(0, lines.size()).boxed().sorted(Comparator.comparing(lines::get).reversed()).toList();
        for (int i : largestFirst) {
            if (left.signum() <= 0) {
                break;
            }
            if (shares.get(i).compareTo(lines.get(i)) < 0) {
                shares.set(i, shares.get(i).add(PAISA));
                left = left.subtract(PAISA);
            }
        }
        return shares;
    }
}
