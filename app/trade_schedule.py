"""Trade-schedule date helpers shared by parser, API, PDF and migrations."""
from __future__ import annotations

import re
from datetime import date, datetime


_DATE_TOKEN = re.compile(
    r"(?P<y1>20\d{2})\s*年\s*(?P<m1>\d{1,2})\s*月\s*(?P<d1>\d{1,2})\s*日?"
    r"|(?<!\d)(?P<y2>20\d{2})\s*[-/.]\s*(?P<m2>\d{1,2})\s*[-/.]\s*(?P<d2>\d{1,2})(?!\d)"
    r"|(?<!\d)(?P<m3>\d{1,2})\s*月\s*(?P<d3>\d{1,2})\s*日"
)
_WEEKDAYS = ("周一", "周二", "周三", "周四", "周五", "周六", "周日")
_CX7_RE = re.compile(r"(?:(?<![A-Za-z0-9])CX\s*-?\s*7(?![0-9])|ConnectX\s*-\s*7|NVCX7)", re.I)
_CX8_RE = re.compile(r"(?:(?<![A-Za-z0-9])CX\s*-?\s*8(?![0-9])|ConnectX\s*-\s*8|NVCX8)", re.I)


def _safe_date(year: int, month: int, day: int) -> date | None:
    try:
        return date(year, month, day)
    except ValueError:
        return None


def extract_trade_dates(text: str, today: date | None = None) -> tuple[list[str], str]:
    """Extract explicit dates and return (sorted ISO dates, non-date schedule note).

    Month-day dates without a year follow the last explicit year in the same
    message; otherwise they roll to next year when the month/day has passed.
    For pure relative phrases (今天/明天) the dates list is empty and the caller
    keeps the original trade_time phrase.
    """
    source = str(text or "")
    today = today or date.today()
    found: list[date] = []
    spans: list[tuple[int, int]] = []
    last_year: int | None = None
    for match in _DATE_TOKEN.finditer(source):
        groups = match.groupdict()
        if groups.get("y1"):
            year, month, day = int(groups["y1"]), int(groups["m1"]), int(groups["d1"])
            last_year = year
        elif groups.get("y2"):
            year, month, day = int(groups["y2"]), int(groups["m2"]), int(groups["d2"])
            last_year = year
        else:
            month, day = int(groups["m3"]), int(groups["d3"])
            year = last_year or today.year
        parsed = _safe_date(year, month, day)
        if not parsed:
            continue
        if not groups.get("y1") and not groups.get("y2") and last_year is None:
            if parsed < today:
                parsed = _safe_date(year + 1, month, day) or parsed
        found.append(parsed)
        spans.append(match.span())
    if not found:
        return [], source.strip()

    chunks: list[str] = []
    pos = 0
    for start, end in spans:
        chunks.append(source[pos:start])
        pos = end
    chunks.append(source[pos:])
    remainder = "".join(chunks)
    remainder = re.sub(
        r"^\s*(?:到货时间|到货日期|可交易日期|可交易时间|交易时间|到货日|到货)\s*[:：]\s*",
        "",
        remainder,
    )
    remainder = re.sub(r"[\s、，,；;。]+", " ", remainder).strip(" -–—/.")
    if remainder in ("可交易", "可以交易", "交易", "可提货", "到货"):
        remainder = ""
    return sorted({d.isoformat() for d in found}), remainder


def normalize_trade_dates(values) -> list[str]:
    """Normalize API/UI dates to sorted unique ISO YYYY-MM-DD strings."""
    if not isinstance(values, (list, tuple)):
        return []
    out: set[str] = set()
    for value in values:
        raw = str(value or "").strip()
        if not raw:
            continue
        parsed: date | None = None
        if re.fullmatch(r"\d{4}-\d{2}-\d{2}", raw):
            parsed = _safe_date(int(raw[0:4]), int(raw[5:7]), int(raw[8:10]))
        else:
            for fmt in ("%Y/%m/%d", "%Y.%m.%d", "%Y年%m月%d日"):
                try:
                    parsed = datetime.strptime(raw, fmt).date()
                    break
                except ValueError:
                    continue
        if parsed:
            out.add(parsed.isoformat())
    return sorted(out)


def weekday_cn(iso: str) -> str:
    try:
        return _WEEKDAYS[date.fromisoformat(str(iso)).weekday()]
    except Exception:
        return ""


def extract_cx_version(text: str | None) -> str:
    """Return CX7/CX8 only when the text names exactly one generation."""
    raw = str(text or "")
    found = set()
    if _CX7_RE.search(raw):
        found.add("CX7")
    if _CX8_RE.search(raw):
        found.add("CX8")
    return next(iter(found)) if len(found) == 1 else ""


def cx_has_both(text: str | None) -> bool:
    raw = str(text or "")
    return bool(_CX7_RE.search(raw) and _CX8_RE.search(raw))


def cx_label(value: str | None) -> str:
    return {"CX7": "CX7", "CX8": "CX8", "N/A": "不适用"}.get(str(value or ""), "")


def schedule_text(listing: dict, separator: str = "、") -> str:
    """Plain-text schedule for exports: explicit dates first, then any note."""
    dates = normalize_trade_dates(listing.get("trade_dates") or [])
    note = str(listing.get("trade_time") or "").strip()
    if dates:
        return separator.join(dates) + (("；" + note) if note else "")
    return note
