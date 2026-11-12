package com.mkh.agencyos.documents;

import com.mkh.agencyos.common.money.Money;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Text formats used on generated documents, matching the reference PDFs. */
public final class MoneyText {

    private static final DateTimeFormatter DOC_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private MoneyText() { }

    /** "PKR 65,000" for whole amounts, "USD 1,450.50" with cents. */
    public static String format(Money money) {
        return money.currency() + " " + amount(money.amount());
    }

    /** "50,000" (payslip amount columns). */
    public static String amount(BigDecimal value) {
        boolean whole = value.remainder(BigDecimal.ONE).signum() == 0;
        DecimalFormat f = new DecimalFormat(whole ? "#,##0" : "#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
        return f.format(value);
    }

    /** 19-10-2026, as on the reference invoice. */
    public static String date(LocalDate date) {
        return date.format(DOC_DATE);
    }
}
