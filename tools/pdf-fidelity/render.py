"""Reference interpreter of the layout specs (Python twin of the Java renderer).

Used to prove the stationery + spec reproduce the owner's reference PDFs, and
as an executable description of the rules the Java renderer must follow:
  - text baseline origin (x, y) in top-left page coordinates, like the specs
  - align left / right (x is the right edge) / center (x is the centre)
  - text that is too wide shrinks (not below minSize), then is cut with "…"
  - draw order: under-stationery, dynamic shapes and text, over-stationery
"""
import json
import sys
from pathlib import Path

import pymupdf

DOCS = Path(__file__).resolve().parents[2] / "backend/src/main/resources/documents"


def rgb(hexstr):
    h = hexstr.lstrip("#")
    return tuple(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4))


class Renderer:
    def __init__(self, spec_name):
        self.spec = json.loads((DOCS / "layouts" / spec_name).read_text())
        self.fonts = {k: pymupdf.Font(fontfile=str(DOCS / v)) for k, v in self.spec["fonts"].items()}

    def width(self, font, text, size):
        return self.fonts[font].text_length(text, fontsize=size)

    def fit(self, font, text, size, max_width, min_size):
        if not max_width:
            return text, size
        s = size
        while self.width(font, text, s) > max_width and s - 0.25 >= min_size:
            s -= 0.25
        if self.width(font, text, s) <= max_width:
            return text, s
        while text and self.width(font, text + "…", s) > max_width:
            text = text[:-1]
        return text.rstrip() + "…", s

    def text(self, page, font, size, color, x, y, value, align="left", max_width=None, min_size=None):
        value, size = self.fit(font, value, size, max_width, min_size or size)
        w = self.width(font, value, size)
        if align == "right":
            x -= w
        elif align == "center":
            x -= w / 2
        page.insert_text((x, y), value, fontsize=size, fontname=font, fontfile=None, color=rgb(color))
        return x + w

    def new_page(self, doc):
        under = pymupdf.open(DOCS / self.spec["stationery"]["under"])
        doc.insert_pdf(under)
        page = doc[-1]
        for name, f in self.spec["fonts"].items():
            page.insert_font(fontname=name, fontfile=str(DOCS / f))
        return page

    def finish_page(self, page):
        over = pymupdf.open(DOCS / self.spec["stationery"]["over"])
        page.show_pdf_page(page.rect, over, 0, overlay=True)

    def slot(self, page, key, value, after=None):
        s = self.spec["slots"][key]
        x = after if (after is not None and s.get("followsSlot")) else s["x"]
        if s.get("uppercase"):
            value = value.upper()
        return self.text(page, s["font"], s["size"], s["color"], x, s["y"], value, s.get("align", "left"),
                         s.get("maxWidth"), s.get("minSize", s["size"] * 0.7))


def render_invoice(data, out):
    r = Renderer("invoice.json")
    sp, c = r.spec, r.spec["constants"]
    rows = sp["lineItems"]["baselines"]
    items = data["items"]
    pages = max(1, -(-len(items) // len(rows)))
    doc = pymupdf.open()
    for p in range(pages):
        page = r.new_page(doc)
        last = p == pages - 1
        r.slot(page, "title", data["title"])
        r.slot(page, "number", f'{data["title"]} NO: {data["number"]}')
        r.slot(page, "issueDate", data["issueDate"])
        end = r.slot(page, "secondDateLabel", data["secondDateLabel"] + " ")
        r.slot(page, "secondDate", data["secondDate"], after=end)
        r.slot(page, "recipientLine1", data["recipient"][0])
        if len(data["recipient"]) > 1:
            r.slot(page, "recipientLine2", data["recipient"][1])
        li = sp["lineItems"]
        for i, desc in enumerate(items[p * len(rows):(p + 1) * len(rows)]):
            r.text(page, li["font"], li["size"], li["color"], li["x"], rows[i], desc.upper(), "left", li["maxWidth"], li["minSize"])
        # No banking details on quotations/invoices/credit notes (2026-11); the layout has no bank slots any more.
        if last:
            t = sp["totals"]
            for i, (label, value) in enumerate(data["totals"][: t["maxBoxes"]]):
                top = t["firstTop"] + i * t["step"]
                page.draw_rect(pymupdf.Rect(t["x0"], top, t["x1"], top + t["height"]), color=None, fill=rgb(t["fill"]), width=0)
                L, V = t["label"], t["value"]
                r.text(page, L["font"], L["size"], L["color"], L["x"], top + L["baselineOffset"], label)
                r.text(page, V["font"], V["size"], V["color"], V["rightX"], top + V["baselineOffset"], value, "right",
                       V["rightX"] - L["x"] - r.width(L["font"], label, L["size"]) - 8, V["minSize"])
        r.slot(page, "thankYou", c["thankYou"]); r.slot(page, "thankYouSub", c["thankYouSub"])
        r.slot(page, "footerCopyright", c["footerCopyright"].format(year=data["year"]))
        r.slot(page, "footerPage", c["footerPage"].format(page=f"{p + 1:02d}"))
        r.finish_page(page)
    doc.save(out)


def render_payslip(data, out):
    r = Renderer("payslip.json")
    c = r.spec["constants"]
    doc = pymupdf.open()
    page = r.new_page(doc)
    r.slot(page, "subtitle", c["subtitle"].format(month=data["month"]))
    r.slot(page, "conveyanceLabel", c["conveyanceLabel"])
    r.slot(page, "netPayWords", c["netPayWords"].format(words=data["netPayWords"]))
    r.slot(page, "footerCopyright", c["footerCopyright"].format(year=data["year"]))
    r.slot(page, "footerPage", c["footerPage"].format(page="01"))
    for k, v in data["fields"].items():
        r.slot(page, k, v if v not in (None, "") else c["emptyAmount"])
    r.finish_page(page)
    doc.save(out)


if __name__ == "__main__":
    kind, data_file, out = sys.argv[1:4]
    data = json.loads(Path(data_file).read_text())
    {"invoice": render_invoice, "payslip": render_payslip}[kind](data, out)
