/**
 * Framework-free money calculation shared by billing and quotations, so a quotation and the invoice made from it
 * always compute the same totals (C-06, A-17, A-18). Exposed on purpose as a named interface of the billing module.
 */
@org.springframework.modulith.NamedInterface("calculation")
package com.mkh.agencyos.billing.domain;
