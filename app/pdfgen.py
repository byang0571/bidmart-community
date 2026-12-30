"""A4 printable supply/demand sheet generator for BidMart."""
from __future__ import annotations

import io
import re
from pathlib import Path
from xml.sax.saxutils import escape

from trade_schedule import cx_label, normalize_trade_dates, weekday_cn

_PDF_ASSETS = Path(__file__).resolve().parent / "pdf_assets"
_PDF_VERSION = "0.1.0"

_STATUS_CN = {
    "pending": "待确认", "active": "有效", "matching": "匹配中",
    "locked": "已锁定", "closed": "已关闭", "expired": "已过期",
}


def fmt_amount(n) -> str:
    try:
        n = float(n or 0)
    except Exception:
        return str(n)
    if abs(n) >= 100_000_000:
        return f"{n / 100_000_000:g}亿"
    if abs(n) >= 10_000:
        return f"{n / 10000:g}万"
    return f"{n:,.0f}"


def money_text(parts) -> str:
    if not parts:
        return "—"
    return " + ".join(f"{p.get('currency', '')} {fmt_amount(p.get('amount'))}".strip() for p in parts)


def sum_money_parts(*groups) -> list[dict]:
    """Sum positive amounts by currency; never convert currencies."""
    out: list[dict] = []
    index: dict[str, int] = {}
    for group in groups:
        for c in (group or []):
            if not isinstance(c, dict):
                continue
            cur = str(c.get("currency") or "").strip().upper()
            try:
                amt = float(c.get("amount") or 0)
            except (TypeError, ValueError):
                continue
            if not cur or amt == 0:
                continue
            if cur in index:
                out[index[cur]]["amount"] = round(out[index[cur]]["amount"] + amt, 2)
            else:
                index[cur] = len(out)
                out.append({"currency": cur, "amount": round(amt, 2)})
    return out


def public_quote_lines(lines, pricing: dict) -> list[dict]:
    """Collapse internal multi-contract detail into neutral buyer-facing lines."""
    out: list[dict] = []
    index: dict[str, int] = {}
    for src in (lines or []):
        line = dict(src)
        kind = str(line.get("kind") or "")
        key = ""
        if kind == "extra":
            key = "extra_" + str(line.get("side") or "")
            line["label"] = "本次居间服务合同"
            line["subtitle"] = "本次报价对应的居间合同"
        elif kind == "seller_cap":
            key = "seller_cap"
            line["label"] = "本次居间服务合同"
            line["subtitle"] = "按报价约定由卖方承担"
        elif kind == "buyer_excess":
            if pricing.get("all_buyer_rebate"):
                key = "buyer_all"
                line["label"] = "本次居间服务合同"
                line["subtitle"] = "本次额外居间由买方承担"
            else:
                key = "buyer_excess"
                line["label"] = "超出返点上限 · 买家返"
                line["subtitle"] = line.get("subtitle") or "卖价可返上限；超出部分由买方承担"
        if not key:
            out.append(line)
            continue
        money = line.get("money") or []
        if key not in index:
            index[key] = len(out)
            line["money"] = []
            out.append(line)
        out[index[key]].setdefault("money", []).extend(money)
    for line in out:
        line["money"] = sum_money_parts(line.get("money") or [])
    return out


def _safe(v) -> str:
    return escape(str(v or ""))


def _plain(v) -> str:
    return " ".join(str(v or "").split())


def _cover_quantity(listing: dict) -> str:
    mn, mx, q = listing.get("quantity_min"), listing.get("quantity_max"), listing.get("quantity")
    if mn is None and mx is None:
        mn = mx = q
    unit = listing.get("quantity_unit") or "台"
    try:
        if mn is not None and mx is None and q is None:
            return f"{float(mn):g} {unit}起订"
        if mn is not None and mx is not None and float(mn) != float(mx):
            return f"{float(mn):g}–{float(mx):g} {unit}"
        val = mn if mn is not None else (mx if mx is not None else q)
        if val is not None:
            return f"{float(val):g} {unit}"
    except (TypeError, ValueError):
        pass
    return "待确认"


def _cover_location(listing: dict) -> str:
    direct = _plain(listing.get("trade_location"))
    if direct:
        return direct
    kind = listing.get("trade_location_type")
    region, city = _plain(listing.get("trade_location_region")), _plain(listing.get("trade_location_city"))
    if kind == "domestic":
        return "国内" + (" · " + (city or region) if (city or region) else "")
    if kind == "overseas":
        return "海外" + (" · " + (region or city) if (region or city) else "")
    return region or city or "待确认"


def _cover_rebate(listing: dict) -> str:
    value = listing.get("rebate_side")
    if not value:
        return ""
    return {"sell": "卖方承担（卖返）", "buy": "买方承担（买返）",
            "none": "无居间费"}.get(value, "待确认")


def _cover_source(listing: dict) -> str:
# 供需单建立人 = 创建这张供需单的账号显示名，不是录入渠道或手机号。
    return _watermark_name(listing.get("owner_name") or listing.get("source") or "")


def _watermark_name(value) -> str:
    """Only a display name can be exposed in a watermark; phone-like values are rejected."""
    name = _plain(value)
    if not name:
        return "BidMart 用户"
    if re.search(r"(?<!\d)(?:\+?86[- ]?)?1[3-9]\d{9}(?!\d)", name):
        return "BidMart 用户"
    return name[:40]


def build_pdf(listing: dict, variant: str = "external", share: dict | None = None,
              share_url: str | None = None, exported_by: str | None = None) -> bytes:
    from reportlab.lib import colors
    from reportlab.lib.pagesizes import A4
    from reportlab.lib.styles import ParagraphStyle
    from reportlab.lib.units import mm
    from reportlab.pdfbase import pdfmetrics
    from reportlab.pdfbase.ttfonts import TTFont
    from reportlab.platypus import (
        SimpleDocTemplate, Paragraph, Spacer, Table, TableStyle, PageBreak, Image, KeepTogether,
    )
    from reportlab.platypus.flowables import Flowable

    # Embed a proper CJK family with real Latin metrics and a real bold face.
    # STSong-Light renders Latin like C N Y and 128– 256 with uneven gaps and
    # has no bold companion; the Noto fonts above replace it on every page.
    font_dir = _PDF_ASSETS / "fonts"
    registered = set(pdfmetrics.getRegisteredFontNames())
    for font_name, file_name in (
        ("BmSans", "NotoSansSC-400.ttf"), ("BmSansBold", "NotoSansSC-700.ttf"),
        ("BmSerif", "NotoSerifSC-400.ttf"), ("BmSerifBold", "NotoSerifSC-700.ttf"),
    ):
        if font_name not in registered:
            pdfmetrics.registerFont(TTFont(font_name, str(font_dir / file_name)))
    pdfmetrics.registerFontFamily("BmSans", normal="BmSans", bold="BmSansBold",
                                  italic="BmSans", boldItalic="BmSansBold")
    pdfmetrics.registerFontFamily("BmSerif", normal="BmSerif", bold="BmSerifBold",
                                  italic="BmSerif", boldItalic="BmSerifBold")
    F = "BmSans"
    external = variant != "internal"
    SEAL_NAME = _watermark_name(exported_by or (listing.get("owner_name") or ""))
    SHARE_TOKEN = str((share or {}).get("token") or "")
    SHARE_TRACE = SHARE_TOKEN[:8].upper()
    SEAL_LABEL = (SEAL_NAME + (" · " + SHARE_TRACE if SHARE_TRACE else "")) if share else SEAL_NAME
    INK = colors.HexColor("#0d1726")
    LIME = colors.HexColor("#c8f45a")
    MUTED = colors.HexColor("#66788a")
    LINE = colors.HexColor("#dfe6df")
    PALE = colors.HexColor("#f4f8f0")

    class _AnchoredDisclaimer(Flowable):
        """Draw the legal note inside the current page's footer band (zero flow height)."""
        def __init__(self, text: str):
            Flowable.__init__(self)
            self.text = text

        def wrap(self, avail_width, avail_height):
            return avail_width, 0

        def draw(self):
            ax, ay = self.canv.absolutePosition(0, 0)
            self.canv.saveState()
            self.canv.setFont(F, 7.2)
            self.canv.setFillColor(MUTED)
            self.canv.drawString(17 * mm - ax, 17.2 * mm - ay, self.text)
            self.canv.restoreState()

    def P(text, size=9, color=INK, leading=None, bold=False, space_after=1):
        return Paragraph(
            text,
            ParagraphStyle(
                "p", fontName=F, fontSize=size, leading=leading or size * 1.55,
                textColor=color, wordWrap="CJK", spaceAfter=space_after,
            ),
        )

    def heading(text):
        t = Table([[P(f"<b>{_safe(text)}</b>", 10.5, INK)]], colWidths=[176 * mm])
        t.setStyle(TableStyle([
            ("LINEABOVE", (0, 0), (-1, 0), 0.7, INK),
            ("TOPPADDING", (0, 0), (-1, -1), 2),
            ("BOTTOMPADDING", (0, 0), (-1, -1), 1),
            ("LEFTPADDING", (0, 0), (-1, -1), 0),
        ]))
        return t

    # The table must total the 176 mm text width: 2 × (24 + 64). The old
    # 28 + 72 columns were 200 mm wide and ReportLab centred the overflow
    # 34 pt outside the left text margin, making every row sit out of line.
    def kv_table(pairs, widths=(24 * mm, 64 * mm)):
        cells = []
        row = []
        for k, v in pairs:
            row += [P(_safe(k), 8.4, MUTED, 13), P(_safe(v), 8.4, INK, 13)]
            if len(row) >= 4:
                cells.append(row)
                row = []
        if row:
            cells.append(row + [""] * (4 - len(row)))
        t = Table(cells, colWidths=[widths[0], widths[1], widths[0], widths[1]])
        t.setStyle(TableStyle([
            ("VALIGN", (0, 0), (-1, -1), "TOP"),
            ("LEFTPADDING", (0, 0), (-1, -1), 0),
            ("RIGHTPADDING", (0, 0), (-1, -1), 3),
            ("TOPPADDING", (0, 0), (-1, -1), 1),
            ("BOTTOMPADDING", (0, 0), (-1, -1), 1),
        ]))
        return t

    def draw_watermark(canvas, doc, cover=False):
        """Repeated diagonal exporter-name watermark, under the document content."""
        pw, ph = A4
        canvas.saveState()
        canvas.translate(pw / 2, ph / 2)
        canvas.rotate(30)
        canvas.setFillColor(colors.HexColor("#615f48" if cover else "#52677a"))
        canvas.setFillAlpha(0.08 if cover else 0.06)
        font, size = (("BmSerifBold", 54) if cover else ("BmSansBold", 46))
        canvas.setFont(font, size)
        text_width = canvas.stringWidth(SEAL_LABEL, font, size)
        step_x = max(220, text_width + 96)
        step_y = 136
        for row in range(-4, 5):
            offset = step_x / 2 if row % 2 else 0
            for col in range(-2, 3):
                canvas.drawString(col * step_x + offset - text_width / 2, row * step_y, SEAL_LABEL)
        canvas.restoreState()

    def draw_cover(canvas, doc):
        """Quiet Paper archive cover, drawn in the 1240 × 1754 design grid."""
        pw, ph = A4
        u = pw / 1240.0
        F = "BmSerif"  # cover keeps the archival Song-style serif; page 2 is Sans

        def X(v):
            return v * u

        def Y(v):
            return ph - v * u

        def txt(x, baseline, value, font, size, color_hex, align="left", tracking=0.0, stroke=0.0):
            value = str(value or "")
            fs = size * u
            fill = colors.HexColor(color_hex)
            canvas.setFillColor(fill)
            if stroke:
                canvas.setStrokeColor(fill)
                canvas.setLineWidth(stroke * u)
            tw = pdfmetrics.stringWidth(value, font, fs)
            if tracking:
                tw += max(0, len(value) - 1) * tracking * u
            xx = X(x)
            if align == "center":
                xx -= tw / 2
            elif align == "right":
                xx -= tw
            text_obj = canvas.beginText(xx, Y(baseline))
            text_obj.setFont(font, fs)
            if tracking:
                text_obj.setCharSpace(tracking * u)
            if stroke:
                text_obj.setTextRenderMode(2)
            text_obj.textOut(value)
            canvas.drawText(text_obj)

        def rule(y, x1=96, x2=1144, thick=1.5, color_hex="#73795d"):
            canvas.setStrokeColor(colors.HexColor(color_hex))
            canvas.setLineWidth(thick * u)
            canvas.line(X(x1), Y(y), X(x2), Y(y))

        def fitted(value, font, size, max_width, min_size=44):
            value = _plain(value) or "—"
            while size > min_size and pdfmetrics.stringWidth(value, font, size * u) > max_width * u:
                size -= 2
            if pdfmetrics.stringWidth(value, font, size * u) > max_width * u:
                while len(value) > 1 and pdfmetrics.stringWidth(value + "…", font, size * u) > max_width * u:
                    value = value[:-1]
                value = value.rstrip() + "…"
            return value, size

        canvas.saveState()
        paper = _PDF_ASSETS / "archive_paper.jpg"
        if paper.exists():
            canvas.drawImage(str(paper), 0, 0, width=pw, height=ph, preserveAspectRatio=False)
        else:
            canvas.setFillColor(colors.HexColor("#f3ead9"))
            canvas.rect(0, 0, pw, ph, fill=1, stroke=0)

        draw_watermark(canvas, doc, cover=True)

        # Masthead
        txt(96, 130, "BidMart", "Times-Bold", 57, "#2d2e24", tracking=-0.8)
        txt(354, 140, "GPU 算力供需工作台", F, 25, "#6e7159", tracking=0.8)
        txt(1144, 101, "PRIVATE TRADE LEDGER", "Courier-Bold", 20, "#6f725a", "right", 1.25)
        txt(1144, 133, f"ARCHIVE / V{_PDF_VERSION}", "Courier-Bold", 20, "#6f725a", "right", 1.25)
        rule(167.5, 96, 1144, 1.5, "#73795d")

        # Title, subtitle, ledger number and wax seal
        txt(96, 252, "GPU COMPUTE · SUPPLY / DEMAND", "Courier-Bold", 23, "#6f7654", tracking=1.15)
        txt(96, 397, "算力供需单", F, 142, "#22241b", tracking=-2.4, stroke=1.25)
        rule(465.5, 96, 147, 1.5, "#747d55")
        txt(165, 472, "交易归档 · " + ("对外脱敏版" if external else "内部完整版"),
            F, 32, "#646951", tracking=1.4)
        txt(96, 563, "LEDGER NO.", "Courier-Bold", 20, "#7b7e66", tracking=1.25)
        txt(251, 563, listing.get("code") or "—", "Courier-Bold", 50, "#34372a", tracking=1.3)

        seal = _PDF_ASSETS / "wax_seal.png"
        if seal.exists():
            canvas.saveState()
            canvas.translate(X(1010), Y(343.5))
            canvas.rotate(-5)
            sw = 268 * u
            sh = sw * 399.0 / 426.0
            canvas.drawImage(str(seal), -sw / 2, -sh / 2, width=sw, height=sh, mask="auto")
            canvas.restoreState()
        txt(1010, 477, "原文为凭", F, 29, "#6f251f", "center", 1.6, 0.45)
        txt(1010, 513, "BIDMART · ARCHIVE SEAL", "Courier-Bold", 16, "#8e664f", "center", 1.15)
        rule(635.5, 96, 1144, 1.3, "#9da183")

        # Subject and its status line
        txt(96, 695, "SUBJECT / 标的", F, 21, "#737a56", tracking=1.1)
        title_value, title_size = fitted(_plain(listing.get("title")) or "待确认型号", F, 78, 1048, 46)
        txt(96, 714 + title_size * 0.90, title_value, F, title_size, "#23251c", tracking=-0.9, stroke=0.95)
        status_label = {"pending": "待确认", "active": "有效", "matching": "匹配中", "locked": "已锁定",
                        "closed": "已关闭", "expired": "已过期"}.get(listing.get("status"), listing.get("status") or "待确认")
        dir_label = {"sell": "出售", "buy": "采购"}.get(listing.get("direction"), "待确认")
        tags = [dir_label, status_label, _plain(listing.get("gpu_category"))]
        tags_text = "  ·  ".join(x for x in tags if x)
        while pdfmetrics.stringWidth(tags_text, F, 29 * u) > 1048 * u and len(tags_text) > 8:
            tags_text = tags_text[:-1]
        txt(96, 846, tags_text, F, 29, "#4f5745", tracking=0.3)

        # Ledger grid: two columns, three rows. Values come only from this listing.
        rule(910, 96, 1144, 2.0, "#555f45")
        rule(1039, 96, 1144, 1.0, "#abb092")
        rule(1168, 96, 1144, 1.0, "#abb092")
        rule(1297, 96, 1144, 2.0, "#555f45")
        canvas.setStrokeColor(colors.HexColor("#abb092"))
        canvas.setLineWidth(1.0 * u)
        canvas.line(X(651), Y(912), X(651), Y(1295))

        rebate_value = _cover_rebate(listing)
        if external and share and not share.get("show_rebate_side"):
            rebate_value = "未展示"
        cover_pricing = (share or {}).get("pricing") if external else None
        if external and isinstance(cover_pricing, dict):
            if cover_pricing.get("all_buyer_rebate"):
                rebate_value = "买方承担（全部额外居间）"
            elif cover_pricing.get("rebate_payer"):
                rebate_value = cover_pricing.get("rebate_payer")
        cover_absorbed = bool(isinstance(cover_pricing, dict) and cover_pricing.get("main_absorbed"))
        cover_total = sum_money_parts(listing.get("main_money"), listing.get("commission_money"))
        cover_unit = listing.get("quantity_unit") or "台"
        cover_unit_suffix = f" / {cover_unit}" if listing.get("price_basis") == "unit" else ""
        cover_total_label = "对外总金额 / TOTAL" if external else "总金额 / TOTAL"
        if external:
            cover_second = ("金额口径 / BASIS", "多币种分别合计 · 不折算" if len(cover_total) > 1 else "对外可见金额合计")
        else:
            cover_second = ("主合同报价 / QUOTATION", "一价主合同") if cover_absorbed else ("居间费承担方 / REBATE", rebate_value)
        rows = [
            [("可交易数量 / QUANTITY", _cover_quantity(listing)),
             ("交易地 / LOCATION", _cover_location(listing))],
            [(cover_total_label, money_text(cover_total) + cover_unit_suffix), cover_second],
            [("供需单建立人 / CREATOR", _cover_source(listing)),
             ("归档编号 / REFERENCE", listing.get("code") or "—")],
        ]
        for row_i, row in enumerate(rows):
            row_top = 910 + row_i * 129
            for col_i, (label, value) in enumerate(row):
                x = 96 if col_i == 0 else 682
                max_w = 520 if col_i == 0 else 442
                txt(x, row_top + 37, label, F, 22, "#7e8069", tracking=0.7)
                value = _plain(value) or "—"
                value_size = 42
                while value_size > 29 and pdfmetrics.stringWidth(value, F, value_size * u) > max_w * u:
                    value_size -= 1
                txt(x, row_top + 91, value, F, value_size, "#2c2f24", tracking=0.15, stroke=0.32)

        # NOTE panel
        canvas.setFillColor(colors.HexColor("#e9e5d0"))
        canvas.rect(X(96), Y(1480), X(1144 - 96), (1480 - 1334) * u, fill=1, stroke=0)
        canvas.setFillColor(colors.HexColor("#7e8761"))
        canvas.rect(X(96), Y(1480), X(4), (1480 - 1334) * u, fill=1, stroke=0)
        txt(128, 1385, "NOTE / 说明", F, 19, "#6b7651", tracking=0.5)
        confirmed = listing.get("status") != "pending"
        txt(280, 1386, "本页根据已人工确认的供需记录生成。" if confirmed else "本页根据待人工确认的供需记录生成。",
            F, 27, "#474c3a", tracking=0.15)
        txt(280, 1431, "原始消息永久保留；金额按币种独立呈现，不作自动折算。",
            F, 27, "#474c3a", tracking=0.15)

        # Closing line and archive footer
        txt(96, 1542, "一条消息，经过核对，成为一张有据可依的供需单。", F, 33, "#545845", tracking=0.15)
        rule(1629.5, 96, 1144, 1.5, "#8e9275")
        txt(96, 1669, "Byang · GPU Computing Server-BidMart", F, 22, "#767961", tracking=0.35)
        txt(726, 1671, "原文留痕 · 编号可查", F, 25, "#6d7155", "center", tracking=1.35)
        txt(1144, 1668, "BidMart Community / 01", "Courier-Bold", 21, "#767961", "right", tracking=0.5)
        canvas.restoreState()

    def page_footer(canvas, doc):
        if doc.page == 1:
            draw_cover(canvas, doc)
            return
        draw_watermark(canvas, doc, cover=False)
        canvas.saveState()
        canvas.setStrokeColor(LINE)
        canvas.line(17 * mm, 14 * mm, 193 * mm, 14 * mm)
        canvas.setFont(F, 6.8)
        canvas.setFillColor(MUTED)
        canvas.drawString(17 * mm, 9.5 * mm, "GPU Computing Server-BidMart · Community Edition")
        canvas.drawCentredString(A4[0] / 2, 9.5 * mm, ((("分享人：" if external else "导出人：") + SEAL_NAME + (" · 追溯码：" + SHARE_TRACE if SHARE_TRACE else "")) if share else ("导出人：" + SEAL_NAME)))
        canvas.drawRightString(193 * mm, 9.5 * mm,
                               ("对外脱敏版" if external else "内部完整版") + f" · 第 {doc.page} 页")
        canvas.restoreState()

    buf = io.BytesIO()
    # ReportLab's default frame adds 6 pt padding inside the margins. Pull the
    # document margins in by that amount so paragraphs, paragraph tables and
    # the heading rules all share the same 17 mm left / 193 mm right guides.
    doc = SimpleDocTemplate(buf, pagesize=A4, leftMargin=17 * mm - 6, rightMargin=17 * mm - 6,
                            topMargin=15 * mm, bottomMargin=20 * mm)
    story = []
    story.append(PageBreak())

    # Masthead
    mast = Table([
        [P('<font size="23"><b>BidMart</b></font>', 22, INK),
         P("SUPPLY NOTICE<br/><font size='16'><b>供 需 信 息 单</b></font>", 7, MUTED, 25)],
    ], colWidths=[88 * mm, 88 * mm])
    mast.setStyle(TableStyle([("ALIGN", (1, 0), (1, 0), "RIGHT"), ("VALIGN", (0, 0), (-1, -1), "TOP"),
                              ("LEFTPADDING", (0, 0), (-1, -1), 0), ("RIGHTPADDING", (0, 0), (-1, -1), 0)]))
    story.append(mast)
    rule = Table([[""]], colWidths=[176 * mm], rowHeights=[1.8])
    rule.setStyle(TableStyle([("BACKGROUND", (0, 0), (-1, -1), INK)]))
    story.append(Spacer(1, 2))
    story.append(rule)
    story.append(Spacer(1, 4))

    is_sell = listing.get("direction") == "sell"
    dir_text = "出售" if is_sell else "采购"
    status_cn = _STATUS_CN.get(listing.get("status"), listing.get("status") or "待确认")
    status_pills = [dir_text, listing.get("code", ""), status_cn]
    loc_now = _cover_location(listing)
    if loc_now and loc_now != "待确认":
        status_pills.append(loc_now)
    if len(listing.get("main_money") or []) > 1:
        status_pills.append("组合付款")
    story.append(P("  <font color='#5a6f66'>·</font>  ".join(_safe(x) for x in status_pills), 8.5, MUTED))
    if external and share:
        story.append(Spacer(1, 2))
        story.append(P("<b>责任水印</b>　分享人：" + _safe(SEAL_NAME) + "　追溯码：" + _safe(SHARE_TRACE) + "　谁分享谁负责", 7.2, MUTED, 11))
    elif share:
        story.append(Spacer(1, 2))
        story.append(P("<b>内部留档追溯</b>　导出人：" + _safe(SEAL_NAME) + "　追溯码：" + _safe(SHARE_TRACE) + "　内部完整版", 7.2, MUTED, 11))
    story.append(Spacer(1, 3))
    title = listing.get("title") or "待确认型号"
    qty_txt = ""
    qmin, qmax = listing.get("quantity_min"), listing.get("quantity_max")
    unit_txt = listing.get("quantity_unit") or "台"
    if qmin is not None and qmax is None and listing.get("quantity") is None:
        qty_txt = f"{float(qmin):g} {unit_txt}起订"
    elif qmin is not None and qmax is not None and qmin != qmax:
        qty_txt = f"{float(qmin):g}–{float(qmax):g} {listing.get('quantity_unit') or '台'}"
    elif qmin is not None or qmax is not None or listing.get("quantity") is not None:
        q = listing.get("quantity") or qmin or qmax
        qty_txt = f"{float(q):g} {listing.get('quantity_unit') or '台'}"
    if listing.get("direction") == "buy":
        if listing.get("can_split"):
            hs_txt = (f"同意握手单 {float(listing.get('split_min')):g} {unit_txt}"
                      if listing.get("split_min") else "同意握手单（数量待补充）")
        else:
            hs_txt = "不同意握手单"
        qty_txt = (qty_txt + " · " + hs_txt) if qty_txt else hs_txt
    elif listing.get("can_split") and listing.get("split_min"):
        qty_txt += f" · 可拆 {listing.get('split_min')} {unit_txt}"
    title_para = P(f"<b>{_safe(title)}</b>", 27, INK, 33)
    if qty_txt:
        headline = Table([[title_para, P(_safe(qty_txt), 9.5, MUTED, 14)]], colWidths=[136 * mm, 40 * mm])
        headline.setStyle(TableStyle([
            ("VALIGN", (0, 0), (-1, -1), "BOTTOM"), ("ALIGN", (1, 0), (1, 0), "RIGHT"),
            ("LEFTPADDING", (0, 0), (-1, -1), 0), ("RIGHTPADDING", (0, 0), (-1, -1), 0),
            ("TOPPADDING", (0, 0), (-1, -1), 0), ("BOTTOMPADDING", (0, 0), (-1, -1), 0),
        ]))
        story.append(headline)
    else:
        story.append(title_para)
    story.append(Spacer(1, 4))
    if listing.get("raw_text"):
        story.append(P("供需单建立人：" + _safe(_cover_source(listing)) +
                       "　·　创建：" + _safe(listing.get("created_at") or ""), 7.5, MUTED))
    story.append(Spacer(1, 3))

    # Seller supply classification: a colored, always-visible badge for cards
    # and printed sheets. Futures also exposes the seller's delivery cycle.
    is_sell = listing.get("direction") == "sell"
    is_futures = is_sell and listing.get("supply_type") == "futures"
    supply_cycle = str(listing.get("supply_cycle") or "").strip() if is_futures else ""
    if is_sell:
        if is_futures:
            supply_bg, supply_fg = "#fff3da", "#8a520a"
            supply_line = "卖家货源　<b>期货</b>" + ("　｜　供货周期：" + _safe(supply_cycle) if supply_cycle else "")
        else:
            supply_bg, supply_fg = "#ecf7ee", "#22643d"
            supply_line = "卖家货源　<b>现货</b>"
        supply_tbl = Table([[P(supply_line, 9.2, colors.HexColor(supply_fg), 13)]], colWidths=[176 * mm])
        supply_tbl.setStyle(TableStyle([
            ("BACKGROUND", (0, 0), (-1, -1), colors.HexColor(supply_bg)),
            ("BOX", (0, 0), (-1, -1), 0.55, colors.HexColor("#e8c57b" if is_futures else "#b7ddbb")),
            ("LEFTPADDING", (0, 0), (-1, -1), 9), ("RIGHTPADDING", (0, 0), (-1, -1), 9),
            ("TOPPADDING", (0, 0), (-1, -1), 3), ("BOTTOMPADDING", (0, 0), (-1, -1), 3),
        ]))
        story.append(supply_tbl)
        story.append(Spacer(1, 4))
    goods_tags = [str(x).strip() for x in (listing.get("goods_tags") or []) if str(x).strip()]
    if goods_tags:
        story.append(P("货物属性 / 通道：<b>" + _safe(" / ".join(goods_tags)) + "</b>", 9, colors.HexColor("#286336"), 13))
        story.append(Spacer(1, 3))

    # headline amounts
    def amt_box(label, value, accent=False):
        bg = colors.HexColor("#eef9d5") if accent else colors.HexColor("#f7faf7")
        return Paragraph(f"<font size='7.5' color='#6c7c88'>{_safe(label)}</font><br/>"
                         f"<font size='16'><b>{_safe(value)}</b></font>",
                         ParagraphStyle("a", fontName=F, fontSize=9, leading=24, textColor=INK, wordWrap="CJK"))

    pricing = (share or {}).get("pricing") if external else None
    if not isinstance(pricing, dict):
        pricing = {}
    if pricing.get("price_mode"):
        is_capped = pricing.get("price_mode") == "sell_capped"
        cap_money = pricing.get("rebate_cap_money") or []
        main_money = pricing.get("main_money") or listing.get("main_money") or []
        visible_comm = pricing.get("visible_commission_money") or []
        total_money = pricing.get("total_money") or sum_money_parts(main_money, visible_comm)
        unit = pricing.get("quantity_unit") or listing.get("quantity_unit") or "台"
        unit_suffix = f" / {unit}" if (pricing.get("price_basis") == "unit" or listing.get("price_basis") == "unit" or pricing.get("extra_basis") == "unit") else ""
        total_label = "对外总金额" + (f"（每{unit}）" if unit_suffix else "")
        cells = [[amt_box(total_label, money_text(total_money) + unit_suffix, True)]]
        money_tbl = Table(cells, colWidths=[176 * mm])
        money_tbl.setStyle(TableStyle([
            ("BACKGROUND", (0, 0), (-1, -1), colors.HexColor("#eef9d5")),
            ("BOX", (0, 0), (-1, -1), 0.5, colors.HexColor("#b6cf84")),
            ("INNERGRID", (0, 0), (-1, -1), 0.4, LINE),
            ("LEFTPADDING", (0, 0), (-1, -1), 8), ("RIGHTPADDING", (0, 0), (-1, -1), 8),
            ("TOPPADDING", (0, 0), (-1, -1), 5), ("BOTTOMPADDING", (0, 0), (-1, -1), 5),
        ]))
        story.append(money_tbl)
        story.append(Spacer(1, 3))
        lines = pricing.get("lines") or []
        visible_lines = public_quote_lines(lines, pricing) if pricing.get("show_commission", True) else []
        story.append(P("<b>对外报价与金额构成</b>　按币种分别列示", 10.5, INK, 15))
        story.append(Spacer(1, 4))
        line_rows = []
        # 对外 PDF 不展示任何“已含额外居间/已含返点”的合并提示；合并明细只在内部显示。
        main_sub = ""
        line_rows.append([
            P("<b>—</b>", 9.2, colors.HexColor("#4d6f16"), 13),
            P("<b>主合同金额</b>" + (f"<br/><font size='7.2' color='#81929c'>{_safe(main_sub)}</font>" if main_sub else ""), 9.2, INK, 13),
            P(f"<b>{_safe(money_text(main_money) + unit_suffix)}</b>", 10.5, INK, 14),
            P("主合同", 8, MUTED, 13),
        ])
        for i, line in enumerate(visible_lines, 1):
            subtitle = line.get("subtitle") or ""
            line_rows.append([
                P(f"<b>{i:02d}</b>", 9.2, colors.HexColor("#4d6f16"), 13),
                P(f"<b>{_safe(line.get('label') or '居间合同')}</b>"
                  + (f"<br/><font size='7.2' color='#81929c'>{_safe(subtitle)}</font>" if subtitle else ""),
                  9.2, INK, 13),
                P(f"<b>{_safe(money_text(line.get('money')) + unit_suffix)}</b>", 10.5, INK, 14),
                P(_safe(line.get("side") or ""), 8, MUTED, 13),
            ])
        total_sub = "多币种分别合计，不做汇率折算" if len(total_money) > 1 else "本报价全部对外可见金额合计"
        line_rows.append([
            P("", 9.2, INK, 13),
            P(f"<b>对外总金额</b><br/><font size='7.2' color='#5e7446'>{_safe(total_sub)}</font>", 9.2, INK, 13),
            P(f"<b>{_safe(money_text(total_money) + unit_suffix)}</b>", 11, INK, 14),
            P("合计", 8, MUTED, 13),
        ])
        commission_tbl = Table(line_rows, colWidths=[10 * mm, 86 * mm, 48 * mm, 32 * mm])
        commission_tbl.setStyle(TableStyle([
            ("BACKGROUND", (0, 0), (-1, -1), colors.HexColor("#fbfdf9")),
            ("BACKGROUND", (0, -1), (-1, -1), colors.HexColor("#eef5dc")),
            ("LINEABOVE", (0, -1), (-1, -1), 0.8, colors.HexColor("#a9c270")),
            ("BOX", (0, 0), (-1, -1), 0.5, colors.HexColor("#cbd9c8")),
            ("INNERGRID", (0, 0), (-1, -1), 0.32, LINE),
            ("VALIGN", (0, 0), (-1, -1), "MIDDLE"),
            ("LEFTPADDING", (0, 0), (-1, -1), 5), ("RIGHTPADDING", (0, 0), (-1, -1), 5),
            ("TOPPADDING", (0, 0), (-1, -1), 5), ("BOTTOMPADDING", (0, 0), (-1, -1), 5),
        ]))
        story.append(commission_tbl)
        story.append(Spacer(1, 3))
        if is_capped and cap_money:
            cap_unit = pricing.get("rebate_cap_unit") or unit
            extra = sum_money_parts(pricing.get("extra_commission_money") or [])
            cap_note = "卖价可返上限：" + _safe(money_text(cap_money)) + "/" + _safe(cap_unit) + (("；本次额外居间：" + _safe(money_text(extra) + "/" + cap_unit)) if extra else "；本次未填额外居间")
            if pricing.get("all_buyer_rebate"):
                cap_note += "；已选择全部额外居间由买家承担"
            story.append(P(cap_note + "。", 8, MUTED, 12))
            story.append(Spacer(1, 4))
        if not pricing.get("show_commission", True):
            story.append(P("本报价未公开居间合同金额。", 7.5, MUTED))
            story.append(Spacer(1, 4))
    else:
        show_commission = not (external and share and share.get("hide_commission_amount"))
        rebate = listing.get("rebate_side")
        rebate_txt = {"buy": "买方承担", "sell": "卖方承担", "none": "无居间费"}.get(rebate, "待确认")
        fallback_total = sum_money_parts(listing.get("main_money"), listing.get("commission_money"))
        fallback_unit = listing.get("quantity_unit") or "台"
        fallback_unit_suffix = f" / {fallback_unit}" if listing.get("price_basis") == "unit" else ""
        fallback_total_label = "对外总金额" if external else "总金额"
        cells = [[amt_box(fallback_total_label, money_text(fallback_total) + fallback_unit_suffix, True)]]
        if show_commission and listing.get("direction") != "buy":
            cells[0].append(amt_box("原单居间合同金额", money_text(listing.get("commission_money")), False))
        cells[0].append(amt_box("居间费承担方", rebate_txt, False))
        widths = [176 * mm / len(cells[0])] * len(cells[0])
        money_tbl = Table(cells, colWidths=widths)
        money_tbl.setStyle(TableStyle([
            ("BACKGROUND", (0, 0), (-1, -1), colors.HexColor("#f7faf7")),
            ("BOX", (0, 0), (-1, -1), 0.5, LINE),
            ("INNERGRID", (0, 0), (-1, -1), 0.4, LINE),
            ("LEFTPADDING", (0, 0), (-1, -1), 8), ("RIGHTPADDING", (0, 0), (-1, -1), 8),
            ("TOPPADDING", (0, 0), (-1, -1), 3), ("BOTTOMPADDING", (0, 0), (-1, -1), 3),
        ]))
        story.append(money_tbl)
        story.append(Spacer(1, 4))
        cap_money = listing.get("rebate_cap_money") or []
        if cap_money:
            cap_unit = listing.get("quantity_unit") or "套"
            story.append(P("卖价可返上限（每" + _safe(cap_unit) + "）：" + _safe(money_text(cap_money)) + "；上限内并入主合同（同币种）或额外单列（异币种），超出上限部分由买家承担。", 8, MUTED, 12))
            story.append(Spacer(1, 4))

        if external and listing.get("direction") != "buy" and listing.get("commission_money"):
            hidden = []
            if show_commission is False:
                hidden.append("原单居间合同金额")
            if hidden:
                story.append(P("本页已隐藏：" + "、".join(hidden) + "（对外脱敏版）", 7.5, MUTED))
                story.append(Spacer(1, 4))

    # equipment
    story.append(heading("设备与数量"))
    is_module = listing.get("product_form") == "模组"
    equip_rows = []
    if listing.get("product_form"):
        equip_rows.append(("商品形态", listing.get("product_form")))
    equip_rows += [
        ("品牌", listing.get("brand") or "—"),
        ("GPU 型号", listing.get("gpu_model") or "—"),
        ("规格", listing.get("spec") or "—"),
    ]
    if not is_module:
        equip_rows.append(("CX 硬件", cx_label(listing.get("cx_version")) or "待确认"))
    equip_rows += [
        ("起订量" if (qmin is not None and qmax is None and listing.get("quantity") is None) else "数量", qty_txt or "—"),
        ("报价口径", {"total": "总价", "unit": ("单套价" if (is_module or listing.get("quantity_unit") == "套") else "单台价")}.get(listing.get("price_basis"), "待确认")),
    ]
    if goods_tags:
        equip_rows.append(("货物属性 / 通道", " / ".join(goods_tags)))
    equip_rows.append(("有效期", listing.get("valid_until") or "—"))
    story.append(kv_table(equip_rows))
    story.append(Spacer(1, 3))

    # trade / location
    story.append(heading("交易方式与交易地"))
    loc_detail = _cover_location(listing)
    trade_pairs = []
    if is_sell:
        trade_pairs.append(("供货类型", "期货" if is_futures else "现货"))
        if is_futures:
            trade_pairs.append(("供货周期", supply_cycle or "—"))
    trade_pairs += [
        ("交易地", loc_detail or "—"),
        ("上限价", money_text(listing.get("cap_money"))),
        ("发票 / 税务要求", listing.get("invoice_mode") or "未填写"),
        *([("卖价可返上限（每" + (listing.get("quantity_unit") or "套") + "）", money_text(listing.get("rebate_cap_money")))] if listing.get("rebate_cap_money") else []),
        ("结算币种", "、".join(dict.fromkeys([x.get("currency") for x in listing.get("main_money") or []])) or "—"),
    ]
    trade_dates = normalize_trade_dates(listing.get("trade_dates") or [])
    trade_note = str(listing.get("trade_time") or "").strip()
    if trade_dates:
        story.append(P("到货 / 可交易日期", 8.4, MUTED, 13))
        story.append(Spacer(1, 2))
        date_cells = []
        for iso in trade_dates:
            weekday = weekday_cn(iso)
            date_cells.append(P(
                f"<b>{_safe(iso)}</b>" + (f"<br/><font size='7' color='#66788a'>{_safe(weekday)}</font>" if weekday else ""),
                8.6, INK, 13,
            ))
        while len(date_cells) % 4:
            date_cells.append("")
        date_rows = [date_cells[i:i + 4] for i in range(0, len(date_cells), 4)]
        date_tbl = Table(date_rows, colWidths=[44 * mm] * 4)
        date_tbl.setStyle(TableStyle([
            ("BACKGROUND", (0, 0), (-1, -1), colors.HexColor("#f4f8f0")),
            ("BOX", (0, 0), (-1, -1), 0.45, LINE),
            ("INNERGRID", (0, 0), (-1, -1), 0.35, LINE),
            ("VALIGN", (0, 0), (-1, -1), "MIDDLE"),
            ("LEFTPADDING", (0, 0), (-1, -1), 6),
            ("RIGHTPADDING", (0, 0), (-1, -1), 4),
            ("TOPPADDING", (0, 0), (-1, -1), 2),
            ("BOTTOMPADDING", (0, 0), (-1, -1), 2),
        ]))
        story.append(date_tbl)
        if trade_note:
            story.append(Spacer(1, 2))
            story.append(P("其他时间说明：" + _safe(trade_note), 8.2, MUTED, 12))
        story.append(Spacer(1, 2))
    else:
        trade_pairs.insert(3, ("可交易时间", trade_note or "—"))
    story.append(kv_table(trade_pairs))
    story.append(Spacer(1, 3))

    # seller special remarks (sell listings only)
    sale_notes = [str(x).strip() for x in (listing.get("sale_notes") or []) if str(x).strip()]
    if listing.get("direction") == "sell" and sale_notes:
        story.append(heading("卖方特别备注"))
        note_rows = [[P("• " + _safe(note), 8.8, colors.HexColor("#6e4d10"), 13.2)] for note in sale_notes]
        note_table = Table(note_rows, colWidths=[176 * mm])
        note_table.setStyle(TableStyle([
            ("BACKGROUND", (0, 0), (-1, -1), colors.HexColor("#fffaf0")),
            ("BOX", (0, 0), (-1, -1), 0.45, colors.HexColor("#ead9b8")),
            ("LEFTPADDING", (0, 0), (-1, -1), 8),
            ("RIGHTPADDING", (0, 0), (-1, -1), 8),
            ("TOPPADDING", (0, 0), (-1, -1), 1.5),
            ("BOTTOMPADDING", (0, 0), (-1, -1), 1.5),
        ]))
        story.append(Spacer(1, 2))
        story.append(note_table)
        story.append(Spacer(1, 3))

    # flow
    flow = listing.get("flow_steps") or []
    if flow:
        story.append(heading("交易流程"))
        flow_rows = []
        for i, step in enumerate(flow):
            title = step.get("title") if isinstance(step, dict) else str(step)
            if not str(title or "").strip():
                continue
            flow_rows.append([
                P(f"<b>{len(flow_rows) + 1:02d}</b>", 8.4, colors.HexColor("#4d6f16"), 12.5),
                P(_safe(title), 8.7, INK, 12.5),
            ])
        if flow_rows:
            flow_table = Table(flow_rows, colWidths=[10 * mm, 166 * mm])
            style = [
                ("VALIGN", (0, 0), (-1, -1), "TOP"),
                ("LEFTPADDING", (0, 0), (0, -1), 4),
                ("RIGHTPADDING", (0, 0), (0, -1), 4),
                ("LEFTPADDING", (1, 0), (1, -1), 5),
                ("RIGHTPADDING", (1, 0), (1, -1), 2),
                ("TOPPADDING", (0, 0), (-1, -1), 1.5),
                ("BOTTOMPADDING", (0, 0), (-1, -1), 1.5),
                ("LINEBELOW", (0, 0), (-1, -2), 0.35, LINE),
            ]
            flow_table.setStyle(TableStyle(style))
            story.append(Spacer(1, 2))
            story.append(flow_table)
        story.append(Spacer(1, 3))

    # requirements
    reqs = listing.get("requirements") or []
    if reqs:
        story.append(heading("交易强制条件"))
        story.append(P("　".join(_safe(x) for x in reqs), 8.8, INK, 14))
        story.append(Spacer(1, 3))

    if not external and listing.get("raw_text"):
        story.append(heading("原始消息"))
        story.append(P(_safe(listing.get("raw_text")), 8.5, MUTED, 14))
        story.append(Spacer(1, 3))

    atts = listing.get("attachments") or []
    if atts:
        attach_names_only = bool(external and share and not share.get("allow_download"))
        story.append(heading("附件清单" + (" · 仅名称展示" if attach_names_only else "")))
        story.append(P("　".join(_safe(a.get("filename")) for a in atts), 8.5, INK, 13))
        if attach_names_only:
            story.append(Spacer(1, 2))
            story.append(P("本分享未开启附件预览与下载，不提供下载入口或可下载附件嵌入。", 7.4, MUTED, 11))
        story.append(Spacer(1, 3))

    # share / QR
    if external and share_url:
        try:
            import qrcode
            from reportlab.lib.utils import ImageReader
            img = qrcode.make(share_url)
            b = io.BytesIO()
            img.save(b, format="PNG")
            b.seek(0)
            qr = Image(b, 16 * mm, 16 * mm)
        except Exception:
            qr = P("在线查看：" + _safe(share_url), 8, MUTED)
        share_tools = "在线查看 / 转发 / 附件下载" if share and share.get("allow_download") else "在线查看 / 转发"
        share_attach_note = "" if (share and share.get("allow_download")) else "<br/><font size='7'>附件预览/下载默认关闭</font>"
        block = Table([[P(f"<b>{_safe(share_tools)}</b><br/>{_safe(share_url)}<br/>"
                          "微信扫一扫打开 H5", 7.6, MUTED, 12.5), qr]],
                      colWidths=[153 * mm, 23 * mm])
        block.setStyle(TableStyle([("VALIGN", (0, 0), (-1, -1), "MIDDLE"),
                                   ("LEFTPADDING", (0, 0), (-1, -1), 0), ("RIGHTPADDING", (0, 0), (-1, -1), 0)]))
        story.append(block)
        story.append(Spacer(1, 2))

    # The note used to be a normal Paragraph: when the main body happened to fill
    # the page exactly, it alone spilled onto a nearly blank extra page. Anchor it
    # inside the footer band of the current page instead of consuming flow height.
    story.append(_AnchoredDisclaimer("本信息单由 GPU Computing Server-BidMart 生成，仅作供需信息展示，不构成最终合同。交易前请核验主体、资质与资金证明。"))

    cfg = listing.get("config_sheet") or {}
    cfg_items = cfg.get("items") if isinstance(cfg, dict) else None
    if isinstance(cfg_items, list) and cfg_items:
        story.append(PageBreak())
        story.append(P("服务器配置单", 23, INK, 30))
        story.append(Spacer(1, 3))
        if cfg.get("title"):
            story.append(P("<b>" + _safe(cfg.get("title")) + "</b>", 11.8, INK, 17))
        meta = " · ".join(x for x in [cfg.get("subtitle"), cfg.get("scope"), f"{len(cfg_items)} 项"] if x)
        if meta:
            story.append(P(_safe(meta), 8.3, MUTED, 12))
        highlights = [str(x) for x in (cfg.get("highlights") or []) if str(x).strip()]
        if highlights:
            story.append(Spacer(1, 3))
            story.append(P("　 ".join("· " + _safe(x) for x in highlights), 8.4, INK, 13))
        story.append(Spacer(1, 4))

        def cfg_cell(value, size=7.2, color=INK, bold=False):
            txt = _safe(value)
            if bold:
                txt = "<b>" + txt + "</b>"
            return Paragraph(txt, ParagraphStyle("cfgcell", fontName=F, fontSize=size, leading=size * 1.36,
                                                  textColor=color, wordWrap="CJK", spaceAfter=0))

        rows = [[cfg_cell("#", 7.3, INK, True), cfg_cell("类别", 7.3, INK, True),
                 cfg_cell("SMC Product ID", 7.3, INK, True), cfg_cell("SMC Material Description", 7.3, INK, True),
                 cfg_cell("Qty", 7.3, INK, True)]]
        for i, item in enumerate(cfg_items):
            if not isinstance(item, dict):
                continue
            part = str(item.get("part_no") or "")
            rows.append([
                cfg_cell(str(item.get("seq") or (i + 1)), 7.2, MUTED),
                cfg_cell(item.get("category") or "配置", 7.2, INK),
                cfg_cell(part, 6.4, INK, True),
                cfg_cell(item.get("description") or "", 7.05, INK),
                cfg_cell(str(item.get("qty") if item.get("qty") is not None else "—"), 7.7, INK, True),
            ])
        tbl = Table(rows, colWidths=[7 * mm, 17 * mm, 48 * mm, 90 * mm, 14 * mm], repeatRows=1)
        tbl.setStyle(TableStyle([
            ("BACKGROUND", (0, 0), (-1, 0), colors.HexColor("#eaf0e5")),
            ("ROWBACKGROUNDS", (0, 1), (-1, -1), [colors.white, colors.HexColor("#fafcf8")]),
            ("LINEBELOW", (0, 0), (-1, 0), 0.55, colors.HexColor("#7e8d73")),
            ("LINEBELOW", (0, 1), (-1, -1), 0.3, LINE),
            ("VALIGN", (0, 0), (-1, -1), "TOP"),
            ("ALIGN", (4, 0), (4, -1), "RIGHT"),
            ("LEFTPADDING", (0, 0), (-1, -1), 3.5), ("RIGHTPADDING", (0, 0), (-1, -1), 3.5),
            ("TOPPADDING", (0, 0), (-1, -1), 4.5), ("BOTTOMPADDING", (0, 0), (-1, -1), 4.5),
        ]))
        story.append(tbl)
        notes = [str(x) for x in (cfg.get("notes") or []) if str(x).strip()]
        if notes:
            story.append(Spacer(1, 3))
            story.append(P("<br/>".join("· " + _safe(x) for x in notes), 7.0, MUTED, 11))
        if cfg.get("source"):
            story.append(Spacer(1, 3))
            story.append(P("配置来源：" + _safe(cfg.get("source")), 6.8, MUTED, 10))

    doc.build(story, onFirstPage=page_footer, onLaterPages=page_footer)
    return buf.getvalue()
