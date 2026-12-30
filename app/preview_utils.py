"""Safe, offline attachment previews for Web/H5 (images, PDF, Office, text).

Modern Office Open XML files are parsed with the Python standard library only;
no macro or embedded object is executed and no external service receives data.
"""
from __future__ import annotations

import csv
import io
import posixpath
import re
from pathlib import Path
from xml.etree import ElementTree as ET
from zipfile import BadZipFile, ZipFile

IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp"}
VIDEO_EXTS = {".mp4", ".mov", ".webm", ".mkv"}
TEXT_EXTS = {".txt", ".md", ".log", ".json"}
OFFICE_EXTS = {".docx", ".xlsx", ".pptx"}
LEGACY_OFFICE = {".doc": "旧版 Word (.doc)", ".xls": "旧版 Excel (.xls)", ".ppt": "旧版 PowerPoint (.ppt)"}


def _limited(value: str, limit: int) -> str:
    value = str(value or "").strip()
    return value if len(value) <= limit else value[:limit] + "…"


def _elements_text(elem, tag: str) -> str:
    return "".join((t.text or "") for t in elem.iter(tag))


def parse_docx(path: Path) -> dict:
    W = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"
    with ZipFile(path) as z:
        if "word/document.xml" not in z.namelist():
            raise ValueError("不是有效的 Word 文档")
        root = ET.fromstring(z.read("word/document.xml"))
    body = root.find(W + "body")
    blocks = []
    if body is None:
        return {"type": "document", "blocks": blocks, "format": "docx"}
    for child in list(body):
        if child.tag == W + "p":
            text = _elements_text(child, W + "t").strip()
            if not text:
                continue
            style_el = child.find(f"{W}pPr/{W}pStyle")
            style = (style_el.get(W + "val") if style_el is not None else "") or ""
            heading = style.lower().startswith("heading") or style.lower() == "title"
            if child.find(f"{W}pPr/{W}numPr") is not None:
                text = "• " + text
            blocks.append({"type": "heading" if heading else "paragraph", "text": _limited(text, 4000)})
        elif child.tag == W + "tbl":
            rows = []
            for tr in child.findall(W + "tr"):
                row = []
                for tc in tr.findall(W + "tc"):
                    paras = [_elements_text(p, W + "t").strip() for p in tc.findall(W + "p")]
                    row.append(_limited("\n".join(x for x in paras if x), 800))
                if row:
                    rows.append(row[:20])
                if len(rows) >= 200:
                    break
            if rows:
                blocks.append({"type": "table", "rows": rows})
        if len(blocks) >= 600:
            blocks.append({"type": "paragraph", "text": "…文档较长，预览仅显示前半部分，请下载原件查看全部。"})
            break
    return {"type": "document", "blocks": blocks, "format": "docx"}


def _xlsx_col_index(ref: str) -> int:
    n = 0
    for ch in re.sub(r"[^A-Z]", "", (ref or "").upper()):
        n = n * 26 + ord(ch) - 64
    return max(0, n - 1)


def parse_xlsx(path: Path) -> dict:
    NS = "{http://schemas.openxmlformats.org/spreadsheetml/2006/main}"
    REL = "{http://schemas.openxmlformats.org/officeDocument/2006/relationships}"
    PKG = "{http://schemas.openxmlformats.org/package/2006/relationships}"
    with ZipFile(path) as z:
        names = set(z.namelist())
        shared = []
        if "xl/sharedStrings.xml" in names:
            root = ET.fromstring(z.read("xl/sharedStrings.xml"))
            for si in root.findall(NS + "si"):
                shared.append(_elements_text(si, NS + "t"))
        wb = ET.fromstring(z.read("xl/workbook.xml"))
        rels_root = ET.fromstring(z.read("xl/_rels/workbook.xml.rels"))
        rels = {r.get("Id"): r.get("Target") for r in rels_root.findall(PKG + "Relationship")}
        sheets = []
        for sh in wb.find(NS + "sheets") or []:
            if len(sheets) >= 10:
                break
            name = sh.get("name") or ("Sheet" + str(len(sheets) + 1))
            target = rels.get(sh.get(REL + "id")) or ""
            if not target:
                continue
            full = target.lstrip("/")
            if not full.startswith("xl/"):
                full = posixpath.normpath("xl/" + full)
            if full not in names:
                continue
            root = ET.fromstring(z.read(full))
            rows = []
            sheet_data = root.find(NS + "sheetData")
            for row_el in (sheet_data or []):
                if len(rows) >= 300:
                    break
                vals = {}
                maxc = -1
                for c in row_el.findall(NS + "c"):
                    idx = _xlsx_col_index(c.get("r") or "")
                    if idx >= 30:
                        continue
                    typ = c.get("t") or ""
                    v = c.find(NS + "v")
                    if typ == "inlineStr":
                        val = _elements_text(c, NS + "t")
                    elif v is None:
                        val = ""
                    elif typ == "s":
                        try:
                            val = shared[int(v.text or 0)]
                        except Exception:
                            val = ""
                    elif typ == "b":
                        val = "TRUE" if (v.text or "") == "1" else "FALSE"
                    else:
                        val = v.text or ""
                    vals[idx] = _limited(val, 1000)
                    maxc = max(maxc, idx)
                if maxc >= 0:
                    rows.append([vals.get(i, "") for i in range(maxc + 1)])
            sheets.append({"name": name, "rows": rows})
    return {"type": "spreadsheet", "sheets": sheets, "format": "xlsx"}


def parse_pptx(path: Path) -> dict:
    A = "{http://schemas.openxmlformats.org/drawingml/2006/main}"
    with ZipFile(path) as z:
        slides = []
        names = [n for n in z.namelist() if re.fullmatch(r"ppt/slides/slide\d+\.xml", n)]
        names.sort(key=lambda n: int(re.search(r"(\d+)\.xml$", n).group(1)))
        for idx, name in enumerate(names[:60], 1):
            root = ET.fromstring(z.read(name))
            blocks = []
            for p in root.iter(A + "p"):
                text = "".join((t.text or "") for t in p.iter(A + "t")).strip()
                if text:
                    blocks.append({"type": "paragraph", "text": _limited(text, 1800)})
            for tbl in root.iter(A + "tbl"):
                rows = []
                for tr in tbl.findall(A + "tr"):
                    row = []
                    for tc in tr.findall(A + "tc"):
                        txt = "\n".join("".join((t.text or "") for t in p.iter(A + "t")).strip() for p in tc.iter(A + "p")).strip()
                        row.append(_limited(txt, 500))
                    if row:
                        rows.append(row[:12])
                    if len(rows) >= 100:
                        break
                if rows:
                    blocks.append({"type": "table", "rows": rows})
            slides.append({"name": f"第 {idx} 页", "blocks": blocks[:200]})
    return {"type": "slides", "slides": slides, "format": "pptx"}


def _decode_text(raw: bytes) -> str:
    for enc in ("utf-8-sig", "gb18030", "utf-16", "latin-1"):
        try:
            return raw.decode(enc)
        except Exception:
            continue
    return raw.decode("utf-8", "replace")


def build_preview(path: Path, filename: str, kind: str, url: str | None = None, download_url: str | None = None) -> dict:
    ext = Path(filename or "").suffix.lower()
    base = {"filename": filename, "ext": ext.lstrip("."), "url": url, "download_url": download_url}
    if ext in IMAGE_EXTS or kind == "image":
        return {**base, "type": "image"}
    if ext == ".pdf":
        return {**base, "type": "pdf"}
    if ext in VIDEO_EXTS or kind == "video":
        return {**base, "type": "video"}
    if ext in LEGACY_OFFICE:
        return {**base, "type": "unsupported", "message": f"检测到{LEGACY_OFFICE[ext]}。浏览器无法直接渲染旧版二进制格式，请下载后用 Office/WPS 打开，或另存为 .{ext[1:]}x 后重新上传。"}
    if ext == ".zip":
        return {**base, "type": "unsupported", "message": "压缩包不支持在线展开预览，请下载后解压查看。"}
    try:
        if ext == ".docx":
            return {**base, **parse_docx(path)}
        if ext == ".xlsx":
            return {**base, **parse_xlsx(path)}
        if ext == ".pptx":
            return {**base, **parse_pptx(path)}
    except (BadZipFile, KeyError, ET.ParseError, ValueError) as exc:
        return {**base, "type": "unsupported", "message": "文件已损坏或不是有效的 Office 文档，无法在线预览。"}
    if ext == ".csv":
        text = _decode_text(path.read_bytes()[:1_500_000])
        rows = []
        try:
            for i, row in enumerate(csv.reader(io.StringIO(text))):
                if i >= 300:
                    break
                rows.append([_limited(x, 1000) for x in row[:30]])
        except Exception:
            pass
        return {**base, "type": "table", "sheets": [{"name": filename, "rows": rows}]}
    if ext in TEXT_EXTS or (kind == "document" and ext in {".txt", ".md"}):
        raw = path.read_bytes()
        text = _decode_text(raw[:400_000])
        truncated = len(raw) > 400_000
        return {**base, "type": "text", "content": text, "truncated": truncated}
    return {**base, "type": "unsupported", "message": "此文件格式暂不支持在线预览，请下载原件查看。"}
