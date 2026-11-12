# 06 - PDF Documents (reference-matched)

Version 1.0, 7 November 2026. Implements C-31: generated invoices, quotations, credit notes and payslips look identical to the owner's reference PDFs; only the data changes.

## How exactness is achieved

Instead of redrawing the design, the system reuses the reference PDFs themselves.

1. **Stationery.** `tools/pdf-fidelity/build_stationery.py` takes each reference PDF and removes only the text that changes per document (and the invoice total boxes, whose count varies). Every other element (chevron bars, logo, watermark, stamp, CEO signature, table art, labels, rules, footer) stays exactly as the owner's original file.
2. **Two layers.** In the reference, the large MKH watermark (30% opacity) is painted on top of the text. Each stationery is therefore split into an *under* layer (everything except the watermark) and an *over* layer (watermark only). Rendering order: under → dynamic text and boxes → over. The text sits beneath the watermark exactly as in the original.
3. **Layout specs.** `backend/src/main/resources/documents/layouts/{invoice,payslip}.json` record, for every dynamic field, the font, size, colour, baseline position and alignment measured from the reference (e.g. title Crimson Pro Bold 41.54 pt #A11D20 centred at x 301.2, baseline 138.48).
4. **Fonts.** The reference's own typefaces, from Google Fonts (SIL Open Font License, licence files included): Crimson Pro Regular/Bold, Anton, Inter 18pt Medium/Bold/ExtraBold. Static weights were cut from the official variable fonts to match the reference's embedded names.
5. **Renderer.** The backend `documents` module (Apache PDFBox) loads the under layer, writes text from the spec, draws total boxes, then stamps the over layer. `tools/pdf-fidelity/render.py` is a Python twin of the same rules, used to prove the specs.

## Verification

`tools/pdf-fidelity/verify.sh` rebuilds the stationery, renders the reference documents' own data through the specs, and compares pixels at 110 dpi:

| Document | Differing pixels outside intentional changes | Limit |
|---|---|---|
| Invoice, Python reference renderer | 0.446% | 1.0% |
| Payslip, Python reference renderer | 0.170% | 1.0% |
| Invoice, **Java renderer (production code)** | 0.145% | 1.0% |
| Payslip, **Java renderer (production code)** | 0.172% | 1.0% |

The remaining differences are sub-pixel anti-aliasing from font-file versions. A side-by-side review showed no visible difference. The Java renderer (`DocumentRenderer`, Apache PDFBox) writes its test output to `backend/target/fidelity`, and `verify.sh` compares it with the same thresholds. The reference pages' media box starts at y = 7.83 pt (a Canva export detail); the renderer reads the box from the page instead of assuming 0, which is why it lines up exactly.

## Dynamic behaviour (rules for content the reference did not show)

| Situation | Rule |
|---|---|
| Document type | Title slot prints INVOICE, QUOTATION or CREDIT NOTE; number line prints "{TITLE} NO: {number}". |
| Second date | Quotations print "VALID UNTIL:", invoices "DUE DATE:" in the same font, size and position (X-14). |
| Recipient | Line 1 = client company (or name if no company), line 2 = contact name; uppercase as in the reference. |
| Line items | Same 5 ruled rows as the reference. More than 5 items continue on further pages with identical stationery; totals print on the last page. Quantity above 1 prints as "2 × DESCRIPTION". Over-long text shrinks to 13 pt, then is cut with "…". |
| Totals | The reference's red boxes, same size and 33.67 pt spacing, up to 4: Discount and Tax (only when non-zero), TOTAL, Paid and Balance (only when a payment exists); quotations show TOTAL plus "Monthly" when they contain retainer lines, exactly like the reference. |
| Money format | "PKR 65,000" for whole amounts, "USD 1,450.50" when there are cents. |
| Bank details | From Settings (default account for the document's currency). |
| Footer | "© {year} MKH Digital Solution Pvt-ltd" and "Page 01", "Page 02"… |

## Intentional differences from the references (X-14)

| Reference | Generated | Why |
|---|---|---|
| "THANK YOU FOR YOUR BUSINESSS!" | "THANK YOU FOR YOUR BUSINESS!" | Typo |
| "Thankyou for considering us…" | "Thank you for considering us…" | Typo |
| "Convince Allowance" (payslip) | "Conveyance Allowance" | Typo |
| Signatory "Muhammad Kashan Hamid" | Name from Settings, default "Mohammad Kashan Hamid" | Brand book spelling (BB p.5) |
| "VALID UNTIL" on an invoice | "DUE DATE" on invoices | An invoice has a due date |

Each is a one-line change in the layout spec if the owner prefers the original wording.

## Payslip

The payslip template is filled by Payroll V1 (R-03, module `com.mkh.agencyos.payroll`): the Founder enters the figures, the server adds them up and renders this template. CNIC and IBAN are never stored and print "—". Invoices, quotations and credit notes carry no banking details (R-01).

## Regenerating

```bash
pip install pymupdf pikepdf pillow
tools/pdf-fidelity/verify.sh
```
