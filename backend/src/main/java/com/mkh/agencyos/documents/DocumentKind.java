package com.mkh.agencyos.documents;

/** Documents printed on the invoice stationery. */
public enum DocumentKind {
    INVOICE("INVOICE", "DUE DATE:"),
    QUOTATION("QUOTATION", "VALID UNTIL:"),
    CREDIT_NOTE("CREDIT NOTE", null);

    private final String title;
    private final String secondDateLabel;

    DocumentKind(String title, String secondDateLabel) {
        this.title = title;
        this.secondDateLabel = secondDateLabel;
    }

    public String title() { return title; }
    public String secondDateLabel() { return secondDateLabel; }
}
