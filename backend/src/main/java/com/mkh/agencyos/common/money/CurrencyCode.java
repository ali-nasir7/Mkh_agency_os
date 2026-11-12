package com.mkh.agencyos.common.money;

/** Currencies supported in V1 (C-06). PKR is the base for consolidated reports. */
public enum CurrencyCode {
    PKR, USD, CAD, AED;

    public static final CurrencyCode BASE = PKR;
}
