package com.mkh.agencyos.billing.domain;

import com.mkh.agencyos.common.money.CurrencyCode;
import com.mkh.agencyos.common.money.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Calculates quotation and invoice amounts on the server (client-sent totals are ignored).
 *
 * <ol>
 *   <li>Line gross = quantity × unit price, rounded to 2 dp (HALF_UP).</li>
 *   <li>Line discount is subtracted. A document discount is then shared across lines in proportion to
 *       their remaining amounts, using largest-remainder allocation so the shares add up exactly.</li>
 *   <li>Tax is calculated per line on the discounted amount, rounded per line, then summed.</li>
 * </ol>
 */
public final class DocumentCalculator {

    private DocumentCalculator() { }

    public static DocumentTotals calculate(CurrencyCode currency, List<DocumentLine> lines, DocumentDiscount documentDiscount) {
        DocumentDiscount discount = documentDiscount == null ? DocumentDiscount.NONE : documentDiscount;
        int n = lines.size();
        BigDecimal[] gross = new BigDecimal[n];
        BigDecimal[] afterLineDiscount = new BigDecimal[n];
        BigDecimal sumAfterLine = BigDecimal.ZERO;
        BigDecimal grossTotal = BigDecimal.ZERO;
        BigDecimal lineDiscountTotal = BigDecimal.ZERO;

        for (int i = 0; i < n; i++) {
            DocumentLine line = lines.get(i);
            gross[i] = line.quantity().multiply(line.unitPrice()).setScale(Money.SCALE, Money.ROUNDING);
            BigDecimal lineDiscount = line.discountAmount().setScale(Money.SCALE, Money.ROUNDING);
            if (lineDiscount.compareTo(gross[i]) > 0) {
                throw new IllegalArgumentException("Line " + (i + 1) + " discount exceeds its amount");
            }
            afterLineDiscount[i] = gross[i].subtract(lineDiscount);
            sumAfterLine = sumAfterLine.add(afterLineDiscount[i]);
            grossTotal = grossTotal.add(gross[i]);
            lineDiscountTotal = lineDiscountTotal.add(lineDiscount);
        }

        BigDecimal docDiscount = switch (discount.type()) {
            case AMOUNT -> discount.value().setScale(Money.SCALE, Money.ROUNDING);
            case PERCENT -> sumAfterLine.multiply(discount.value()).divide(BigDecimal.valueOf(100), Money.SCALE, Money.ROUNDING);
        };
        if (docDiscount.compareTo(sumAfterLine) > 0) {
            throw new IllegalArgumentException("Document discount exceeds the amount of the lines");
        }
        BigDecimal[] share = allocate(docDiscount, afterLineDiscount, sumAfterLine);

        List<DocumentTotals.LineAmounts> results = new ArrayList<>(n);
        BigDecimal taxTotal = BigDecimal.ZERO;
        for (int i = 0; i < n; i++) {
            BigDecimal net = afterLineDiscount[i].subtract(share[i]);
            BigDecimal tax = net.multiply(lines.get(i).taxRate()).divide(BigDecimal.valueOf(100), Money.SCALE, Money.ROUNDING);
            taxTotal = taxTotal.add(tax);
            results.add(new DocumentTotals.LineAmounts(
                    Money.of(gross[i], currency),
                    Money.of(gross[i].subtract(net), currency),
                    Money.of(net, currency),
                    Money.of(tax, currency),
                    Money.of(net.add(tax), currency)));
        }
        BigDecimal discountTotal = lineDiscountTotal.add(docDiscount);
        return new DocumentTotals(results,
                Money.of(grossTotal, currency),
                Money.of(discountTotal, currency),
                Money.of(taxTotal, currency),
                Money.of(grossTotal.subtract(discountTotal).add(taxTotal), currency));
    }

    /** Largest-remainder allocation of {@code amount} in cents across {@code weights}. */
    static BigDecimal[] allocate(BigDecimal amount, BigDecimal[] weights, BigDecimal weightSum) {
        int n = weights.length;
        BigDecimal[] result = new BigDecimal[n];
        if (amount.signum() == 0 || weightSum.signum() == 0) {
            for (int i = 0; i < n; i++) result[i] = BigDecimal.ZERO.setScale(Money.SCALE);
            return result;
        }
        long cents = amount.movePointRight(Money.SCALE).longValueExact();
        long allocated = 0;
        BigDecimal[] remainders = new BigDecimal[n];
        long[] base = new long[n];
        for (int i = 0; i < n; i++) {
            BigDecimal exact = BigDecimal.valueOf(cents).multiply(weights[i]).divide(weightSum, 10, RoundingMode.DOWN);
            base[i] = exact.setScale(0, RoundingMode.DOWN).longValueExact();
            remainders[i] = exact.subtract(BigDecimal.valueOf(base[i]));
            allocated += base[i];
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < n; i++) order.add(i);
        order.sort(Comparator.comparing((Integer i) -> remainders[i]).reversed().thenComparing(i -> i));
        for (int k = 0; k < cents - allocated; k++) base[order.get(k % n)]++;
        for (int i = 0; i < n; i++) result[i] = BigDecimal.valueOf(base[i]).movePointLeft(Money.SCALE);
        return result;
    }
}
