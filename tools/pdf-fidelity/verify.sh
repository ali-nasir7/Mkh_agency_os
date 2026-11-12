#!/usr/bin/env bash
# Rebuilds the stationery from the reference PDFs, renders the reference data
# through the layout specs and fails if the result differs from the reference
# by more than FIDELITY_MAX_PCT percent of pixels (default 1.0) outside the
# intentional-change masks listed in docs/06.
set -euo pipefail
cd "$(dirname "$0")"
OUT="${TMPDIR:-/tmp}/mkh-fidelity"; mkdir -p "$OUT"
python3 build_stationery.py
python3 render.py invoice samples/invoice-reference-data.json "$OUT/invoice.pdf"
python3 render.py payslip samples/payslip-reference-data.json "$OUT/payslip.pdf"
# masks: thank-you lines (typo fix) and the removed bank-details block (2026-11, no banking on documents) on the invoice, "Conveyance" label on the payslip
python3 compare.py reference/invoice-reference.pdf "$OUT/invoice.pdf" "$OUT/invoice-diff.png" '[[80,575,540,640],[34,428,402,508]]'
python3 compare.py reference/payslip-reference.pdf "$OUT/payslip.pdf" "$OUT/payslip-diff.png" '[[45,408,160,426]]'
# Java renderer output (written by DocumentRendererTest into backend/target/fidelity)
JAVA_OUT="../../backend/target/fidelity"
if [ -f "$JAVA_OUT/invoice-java.pdf" ]; then
  # extra mask: invoices print "DUE DATE" where the reference quotation printed "VALID UNTIL"
  python3 compare.py reference/invoice-reference.pdf "$JAVA_OUT/invoice-java.pdf" "$OUT/invoice-java-diff.png" '[[80,575,540,640],[395,180,560,205],[34,428,402,508]]'
  python3 compare.py reference/payslip-reference.pdf "$JAVA_OUT/payslip-java.pdf" "$OUT/payslip-java-diff.png" '[[45,408,160,426]]'
else
  echo "Java renderer output not found (run the backend tests first); skipped"
fi
echo "PDF fidelity: PASS"
