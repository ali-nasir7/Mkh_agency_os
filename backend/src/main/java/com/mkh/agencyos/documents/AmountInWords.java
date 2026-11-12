package com.mkh.agencyos.documents;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** "Rupees Seventy-Eight Thousand Six Hundred Thirty Only", as on the reference payslip. */
public final class AmountInWords {

    private static final String[] ONES = {"Zero", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten",
            "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"};
    private static final String[] TENS = {"", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"};
    private static final String[] SCALES = {"", "Thousand", "Million", "Billion", "Trillion"};

    private AmountInWords() { }

    public static String rupees(BigDecimal amount) {
        if (amount.signum() < 0) throw new IllegalArgumentException("Amount cannot be negative");
        BigDecimal rounded = amount.setScale(2, RoundingMode.HALF_UP);
        long whole = rounded.longValue();
        int paisa = rounded.remainder(BigDecimal.ONE).movePointRight(2).intValue();
        StringBuilder sb = new StringBuilder("Rupees ").append(words(whole));
        if (paisa > 0) sb.append(" and ").append(words(paisa)).append(" Paisa");
        return sb.append(" Only").toString();
    }

    static String words(long n) {
        if (n == 0) return ONES[0];
        StringBuilder out = new StringBuilder();
        int scale = 0;
        while (n > 0) {
            int chunk = (int) (n % 1000);
            if (chunk != 0) {
                String part = belowThousand(chunk) + (SCALES[scale].isEmpty() ? "" : " " + SCALES[scale]);
                out.insert(0, out.isEmpty() ? part : part + " ");
            }
            n /= 1000;
            scale++;
        }
        return out.toString();
    }

    private static String belowThousand(int n) {
        StringBuilder sb = new StringBuilder();
        if (n >= 100) {
            sb.append(ONES[n / 100]).append(" Hundred");
            n %= 100;
            if (n > 0) sb.append(' ');
        }
        if (n >= 20) {
            sb.append(TENS[n / 10]);
            if (n % 10 > 0) sb.append('-').append(ONES[n % 10]);
        } else if (n > 0) {
            sb.append(ONES[n]);
        }
        return sb.toString();
    }
}
