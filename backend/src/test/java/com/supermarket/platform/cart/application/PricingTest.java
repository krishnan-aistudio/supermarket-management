package com.supermarket.platform.cart.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.supermarket.platform.cart.application.Pricing.Tax;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class PricingTest {

    private static BigDecimal rupees(String amount) {
        return new BigDecimal(amount);
    }

    @Test
    void findsTheTaxInsideAPrice() {
        assertThat(Pricing.taxInside(rupees("105.00"), rupees("5"), rupees("0")))
                .isEqualTo(new Tax(rupees("100.00"), rupees("5.00"), rupees("0.00")));
        assertThat(Pricing.taxInside(rupees("140.00"), rupees("28"), rupees("12")))
                .isEqualTo(new Tax(rupees("100.00"), rupees("28.00"), rupees("12.00")));
        assertThat(Pricing.taxInside(rupees("60.00"), rupees("0"), rupees("0")).tax()).isEqualByComparingTo("0");
    }

    @Test
    void taxAlwaysHalvesIntoWholePaiseAndAddsUp() {
        for (int paise = 1; paise < 3000; paise++) {
            BigDecimal amount = BigDecimal.valueOf(paise, 2);
            Tax tax = Pricing.taxInside(amount, rupees("18"), rupees("1"));
            assertThat(tax.tax().unscaledValue().testBit(0)).isFalse();
            assertThat(tax.taxable().add(tax.tax()).add(tax.cess())).isEqualByComparingTo(amount);
        }
    }

    @Test
    void sharesADiscountToThePaisa() {
        assertThat(Pricing.share(rupees("10.00"), List.of(rupees("33.33"), rupees("33.33"), rupees("33.34"))))
                .containsExactly(rupees("3.33"), rupees("3.33"), rupees("3.34"));
        assertThat(Pricing.share(rupees("0.00"), List.of(rupees("5.00")))).containsExactly(rupees("0.00"));
    }

    @Test
    void noShareIsLargerThanItsLine() {
        var random = new Random(1);
        for (int run = 0; run < 2000; run++) {
            List<BigDecimal> lines = new ArrayList<>();
            for (int i = 0; i <= random.nextInt(8); i++) {
                lines.add(BigDecimal.valueOf(1 + random.nextInt(500), 2));
            }
            BigDecimal total = lines.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal discount = BigDecimal.valueOf(random.nextLong(total.unscaledValue().longValue() + 1), 2);
            List<BigDecimal> shares = Pricing.share(discount, lines);
            assertThat(shares.stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(discount);
            for (int i = 0; i < lines.size(); i++) {
                assertThat(shares.get(i)).isBetween(BigDecimal.ZERO, lines.get(i));
            }
        }
    }
}
