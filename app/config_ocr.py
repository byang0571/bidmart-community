"""Config-sheet image OCR and config_sheet JSON normalization/editing support.

Tesseract is used only as a local OCR process on the uploaded image. The
recognition result is a draft: the Web/Android form always lets the user edit
rows before saving. No external network service receives the picture.
"""
from __future__ import annotations

import csv
import io
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

CORE_CATEGORIES = {"整机平台", "GPU 基板", "处理器", "内存", "NVMe SSD", "M.2 SSD", "DPU", "网络", "其他硬件"}
SERVICE_CATEGORIES = {"质保服务", "支持服务", "装配费", "线缆", "风罩配件"}


def _s(value, limit: int) -> str:
    return re.sub(r"\s+", " ", str(value or "")).strip()[:limit]


def _safe_qty(value):
    if value in (None, ""):
        return None
    try:
        n = float(value)
        if n < 0 or n > 1_000_000:
            return None
        return int(n) if n.is_integer() else round(n, 2)
    except Exception:
        return None


def normalize_config_sheet(value) -> dict:
    """Keep only the known config_sheet shape, safe for editing and PDF/H5."""
    if not isinstance(value, dict):
        return {}
    def clean_items(src, limit=80):
        if not isinstance(src, list):
            return []
        out = []
        for item in src:
            if not isinstance(item, dict):
                continue
            part = _s(item.get("part_no"), 120)
            cat = _s(item.get("category"), 60)
            desc = _s(item.get("description"), 500)
            if not (part or cat or desc):
                continue
            row = {
                "seq": len(out) + 1, "category": cat or "其他硬件",
                "part_no": part, "description": desc, "qty": _safe_qty(item.get("qty")),
            }
            src_seq = _safe_qty(item.get("source_seq"))
            if src_seq is not None:
                row["source_seq"] = int(src_seq)
            out.append(row)
            if len(out) >= limit:
                break
        return out
    items = clean_items(value.get("items"))
    if not items:
        return {}
    other = clean_items(value.get("other_items"))
    out = {
        "title": _s(value.get("title") or "服务器配置单", 160),
        "subtitle": _s(value.get("subtitle"), 240),
        "scope": _s(value.get("scope") or "单台核心配置", 80),
        "source": _s(value.get("source") or "人工核对", 200),
        "highlights": [_s(x, 160) for x in (value.get("highlights") or []) if _s(x, 160)][:20],
        "items": items,
        "notes": [_s(x, 400) for x in (value.get("notes") or []) if _s(x, 400)][:30],
    }
    if other:
        out["other_items"] = other
    src_count = _safe_qty(value.get("source_item_count"))
    if src_count is not None:
        out["source_item_count"] = int(src_count)
    return out


def _read_tsv(path: Path, psm: int, lang: str = "eng") -> list[dict]:
    exe = shutil.which("tesseract")
    if not exe:
        raise RuntimeError("OCR 引擎不可用，请联系管理员安装 Tesseract")
    proc = subprocess.run(
        [exe, str(path), "stdout", "-l", lang, "--psm", str(psm), "tsv"],
        capture_output=True, timeout=45, check=False,
    )
    if proc.returncode != 0:
        raise RuntimeError("配置单图片识别失败，请稍后重试")
    rows = []
    text = proc.stdout.decode("utf-8", "replace")
    for r in csv.DictReader(io.StringIO(text), delimiter="\t"):
        if r.get("level") != "5":
            continue
        try:
            conf = float(r.get("conf") or -1)
            if conf < 0:
                continue
            token = (r.get("text") or "").strip()
            if not token:
                continue
            rows.append({
                "text": token, "conf": conf,
                "left": int(r.get("left") or 0), "top": int(r.get("top") or 0),
                "width": int(r.get("width") or 0), "height": int(r.get("height") or 0),
            })
        except Exception:
            continue
    return rows


def _category_for(part: str, desc: str) -> str:
    p, d = part.upper(), desc.upper()
    if p.startswith("SYS-") or "HGX8GPU" in d or "SERVER" in d and "CPU" in p:
        return "整机平台"
    if p.startswith("GPU-NVHGX") or "GPU BASEBOARD" in d:
        return "GPU 基板"
    if p.startswith("GPU-NVDPU") or "BLUEFIELD" in d or "DPU" in d:
        return "DPU"
    if p.startswith("P4XGNR") or ("XEON" in d and "CPU" not in d):
        return "处理器"
    if p.startswith("MEM-") or "DDR5" in d or "RDIMM" in d:
        return "内存"
    if p.startswith("HDS-") or "NVME" in d:
        return "M.2 SSD" if "M.2" in d or "M.2" in p else "NVMe SSD"
    if p.startswith("NIC-") or "CONNECTX" in d or "SUPERNIC" in d:
        return "网络"
    if p.startswith("EWCSC") or "WARRANT" in d or "LABOR" in d:
        return "质保服务"
    if p.startswith("SVC-") or "SUPPORT SERVICE" in d:
        return "支持服务"
    if p == "MC0037" or "ASSEMBLY FEE" in d:
        return "装配费"
    if p.startswith("CBL-") or "CABLE" in d:
        return "线缆"
    if p.startswith("MCP-") or "MYLAR" in d or "AIR BLOCK" in d:
        return "风罩配件"
    return "其他硬件"


def _clean_description(text: str) -> str:
    text = re.sub(r"(?<![A-Za-z])[|©®™](?![A-Za-z])", " ", text)
    text = text.replace("PCle", "PCIe").replace("Mvlar", "Mylar")
    text = re.sub(r"(^|\s)O%", r"\g<1>0%", text)
    text = re.sub(r"(?<=[A-Z0-9])\.(?=[A-Z][A-Z0-9-]*[,-])", ",", text)
    text = text.replace("8 SAp", "8 5Ap")
    return re.sub(r"\s+", " ", text).strip(" -—|:;,，；")


def _table_column_lines(path: Path, width: int, height: int) -> list[int]:
    """Detect strong vertical table rules; returns interior column boundaries."""
    try:
        from PIL import Image
        with Image.open(path) as im:
            rgb = im.convert("RGB")
            pixels = rgb.load()
    except Exception:
        return []
    y0, y1 = max(1, int(height * 0.10)), max(2, height - 2)
    x0, x1 = max(1, int(width * 0.08)), min(width - 1, int(width * 0.96))
    need = int(max(1, y1 - y0) * 0.72)
    hits = []
    for x in range(x0, x1):
        dark = 0
        for y in range(y0, y1):
            if max(pixels[x, y]) < 238:
                dark += 1
        if dark >= need:
            hits.append(x)
    groups: list[list[int]] = []
    for x in hits:
        if groups and x - groups[-1][-1] <= 3:
            groups[-1].append(x)
        else:
            groups.append([x])
    return [int(round(sum(g) / len(g))) for g in groups if len(g) <= 6]


def _ocr_part_text(text: str) -> str:
    p = re.sub(r"\s+", "", text or "").upper().strip("_-—")
    if p.startswith("MEM-"):
        p = p.replace("SLO1", "SL01")
    p = p.replace("MCO037", "MC0037")
    p = p.replace("MC6637", "MC0037")
    p = p.replace("P4XGNR6767P-SRV5F", "P4XGNR6767P-SRVSF")
    return p[:120]


def _four_column_rows(path: Path, width: int, height: int) -> list[dict] | None:
    """Parse a screenshot of the app's generated 4-column table.

    The generated table has explicit 项/类别 + Product ID + Description + ×Qty.
    English-only OCR cannot read the Chinese category column, so use an
    upscaled grayscale chi_sim+eng pass and the table's known 16/29/47/8%
    column layout (bounded by the outer vertical border).
    """
    try:
        from PIL import Image, ImageOps
        with Image.open(path) as im:
            rgb = im.convert("RGB")
            pixels = rgb.load()
    except Exception:
        return None
    y0, y1 = max(1, int(height * 0.06)), max(2, height - 4)
    strong = []
    for x in range(width):
        dark = sum(1 for y in range(y0, y1) if max(pixels[x, y]) < 245)
        if dark >= (y1 - y0) * 0.55 and x < width - 3:
            strong.append(x)
    if len(strong) < 2:
        return None
    x_left, x_right = strong[0], strong[-1]
    tmp = None
    try:
        g = ImageOps.autocontrast(ImageOps.grayscale(rgb))
        g = g.resize((width * 2, height * 2), Image.Resampling.LANCZOS)
        f = tempfile.NamedTemporaryFile(suffix=".png", delete=False)
        tmp = Path(f.name)
        f.close()
        g.save(tmp)
        words = _read_tsv(tmp, 6, "chi_sim+eng")
    except Exception:
        return None
    finally:
        if tmp is not None:
            try:
                tmp.unlink()
            except Exception:
                pass
    header = [w for w in words if w["top"] < height * 2 * 0.12]
    product = [w for w in header if "PRODUCT" in w["text"].upper()]
    qty_h = [w for w in header if w["text"].upper() == "QTY"]
    cat_h = [w for w in header if "/" in w["text"] or "类" in w["text"] or "项" in w["text"]]
    if not product or not qty_h or not cat_h:
        return None
    header_y = min(w["top"] for w in product)
    table_w = (x_right - x_left) * 2
    x0 = x_left * 2
    b1 = x0 + table_w * 0.16
    b2 = x0 + table_w * 0.45
    b3 = x0 + table_w * 0.92

    def col(w: dict) -> int:
        center = w["left"] + w["width"] / 2
        return 0 if center < b1 else (1 if center < b2 else (2 if center < b3 else 3))

    body = [w for w in words if w["top"] > header_y + 50]
    part_words = [w for w in sorted(body, key=lambda x: (x["top"], x["left"]))
                  if col(w) == 1 and re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._/-]{3,}", w["text"].strip())]
    rows: list[dict] = []
    for w in part_words:
        cy = w["top"] + w["height"] / 2
        if rows and abs(cy - rows[-1]["cy"]) <= 24:
            rows[-1]["parts"].append(w)
            rows[-1]["cy"] = (rows[-1]["cy"] + cy) / 2
        else:
            rows.append({"cy": cy, "parts": [w], "cats": [], "descs": [], "qtys": []})
    if not rows:
        return None
    for w in body:
        cy = w["top"] + w["height"] / 2
        idx = min(range(len(rows)), key=lambda i: abs(rows[i]["cy"] - cy))
        if abs(rows[idx]["cy"] - cy) > 72:
            continue
        c = col(w)
        if c == 0:
            t = w["text"].strip()
            if not re.fullmatch(r"\d{1,2}", t):
                rows[idx]["cats"].append(w)
        elif c == 2:
            rows[idx]["descs"].append(w)
        elif c == 3:
            t = w["text"].strip().replace("×", "x").replace("+", "x")
            q = re.fullmatch(r"[xX]?\s*(\d{1,4})", t)
            if q:
                rows[idx]["qtys"].append((w, int(q.group(1))))
            elif re.fullmatch(r"[xX]?\s*[lI1]", t):
                rows[idx]["qtys"].append((w, 1))
    out = []
    for r in rows:
        part = _ocr_part_text("".join(w["text"] for w in sorted(r["parts"], key=lambda x: x["left"])))
        def joined(ws: list[dict]) -> str:
            lines: list[tuple[float, list[dict]]] = []
            for w in sorted(ws, key=lambda x: (x["top"] + x["height"] / 2, x["left"])):
                cy = w["top"] + w["height"] / 2
                if lines and abs(cy - lines[-1][0]) <= 13:
                    lines[-1][1].append(w)
                    lines[-1] = ((lines[-1][0] * (len(lines[-1][1]) - 1) + cy) / len(lines[-1][1]), lines[-1][1])
                else:
                    lines.append((cy, [w]))
            return " ".join(" ".join(w["text"].strip() for w in sorted(line, key=lambda x: x["left"])) for _, line in lines)
        desc = _clean_description(joined(r["descs"]))
        desc = desc.replace("PCIeSx4", "PCIe5x4").replace("DDRS-6400", "DDR5-6400").replace("$512", "S512").replace("SED SYR", "SED 5YR").replace("X14DBG-LCSE", "X14DBG-L,CSE")
        explicit = re.sub(r"\s+", "", joined(r["cats"]))
        inferred = _category_for(part, desc)
        known = {re.sub(r"\s+", "", c): c for c in (CORE_CATEGORIES | SERVICE_CATEGORIES)}
        category = inferred if explicit in {"其他硬件", "其它硬件"} else (known.get(explicit) or inferred)
        qty = r["qtys"][0][1] if r["qtys"] else 1
        out.append({"category": category, "part_no": part, "description": desc, "qty": qty})
    return out


def recognize_config_image(path: Path) -> dict:
    """OCR a table screenshot into config_sheet draft using column geometry."""
    try:
        from PIL import Image
        with Image.open(path) as im:
            width, height = im.size
    except Exception:
        width, height = 1280, 1800
    words3 = _read_tsv(path, 3)
    words6 = _read_tsv(path, 6)
    if not words3 and not words6:
        raise ValueError("图片中没有识别到文字，请上传清晰的配置单截图")
    four_hint = any(
        w["text"].strip() == "/" and w["top"] < height * 0.12 and w["left"] < width * 0.15
        for w in (words3 + words6)
    )
    four_rows = _four_column_rows(path, width, height) if four_hint else None
    if four_rows:
        for i, r in enumerate(four_rows, 1):
            r["source_seq"] = i
            r["seq"] = i
        hardware = [r for r in four_rows if r["category"] in CORE_CATEGORIES and r["category"] != "其他硬件"]
        config = {
            "title": (four_rows[0]["part_no"] + " 服务器配置单") if four_rows else "服务器配置单（待核对）",
            "subtitle": _s(four_rows[0]["description"], 110) if four_rows else "图片自动识别 · 请人工核对",
            "scope": "单台核心配置",
            "source": "配置单图片自动识别（发布前人工核对）",
            "source_item_count": len(four_rows),
            "highlights": [f"{r['category']} ×{r['qty']}" for r in hardware[:8]],
            "items": four_rows,
            "notes": ["自动识别结果为初稿：请逐项核对料号、描述和数量后再发布；原图会作为附件保留。"],
        }
        return {"config_sheet": normalize_config_sheet(config), "warnings": [], "recognized_rows": len(four_rows), "core_rows": len(four_rows), "hardware_rows": len(hardware)}
    header = [w for w in words6 if 0 <= w["top"] < height * 0.45]
    smc = sorted([w for w in header if w["text"].upper() == "SMC"], key=lambda w: w["left"])
    part_x = smc[0]["left"] if smc else int(width * 0.05)
    desc_x = smc[1]["left"] if len(smc) > 1 else int(width * 0.38)
    qty_tokens = [w for w in header if re.sub(r"[^A-Z]", "", w["text"].upper()) == "QTY"]
    qty_x = min((w["left"] for w in qty_tokens), default=int(width * 0.84))
    product_tokens = [w for w in header if "PRODUCT" in w["text"].upper()]
    header_y = min((w["top"] for w in product_tokens), default=min((w["top"] for w in header), default=0))
    if desc_x <= part_x + 80:
        desc_x = int(width * 0.38)
    # Prefer real vertical table rules from the rendered table. OCR token lefts
    # alone are unreliable for centred cells (a description's first word can
    # start well left of the header's "SMC Mat Description" label).
    lines = _table_column_lines(path, width, height)
    if len(lines) >= 2:
        col1_right, col2_right = lines[0], lines[1]
    else:
        col1_right = desc_x - max(15, int(width * 0.012))
        col2_right = qty_x - max(18, int(width * 0.015))

    def col_of(w: dict) -> int:
        center = w["left"] + w["width"] / 2
        return 0 if center < col1_right else (1 if center < col2_right else 2)

    body3 = [w for w in words3 if w["top"] > header_y + 22]
    part_words = []
    for w in sorted(body3, key=lambda x: (x["top"], x["left"])):
        t = w["text"].strip()
        if col_of(w) != 0 or not re.fullmatch(r"[A-Za-z][A-Za-z0-9._/-]{3,}", t):
            continue
        if t.upper() in {"SMC", "PRODUCT", "MATERIAL", "DESCRIPTION", "QTY"}:
            continue
        part_words.append(w)
    raw_parts: list[dict] = []
    for w in part_words:
        cy = w["top"] + w["height"] / 2
        if raw_parts and abs(cy - raw_parts[-1]["cy"]) <= 10:
            raw_parts[-1]["text"] += w["text"].strip()
            raw_parts[-1]["conf"] = min(raw_parts[-1]["conf"], w["conf"])
            raw_parts[-1]["cy"] = (raw_parts[-1]["cy"] + cy) / 2
        else:
            raw_parts.append({"text": w["text"].strip(), "cy": cy, "conf": w["conf"]})
    desc_by_row: list[list[dict]] = [[] for _ in raw_parts]
    for w in body3:
        if col_of(w) != 1:
            continue
        cy = w["top"] + w["height"] / 2
        if raw_parts:
            idx = min(range(len(raw_parts)), key=lambda i: abs(raw_parts[i]["cy"] - cy))
            if abs(raw_parts[idx]["cy"] - cy) <= 24:
                desc_by_row[idx].append(w)
    qty_by_row: list[int | None] = [None] * len(raw_parts)
    for w in words6:
        if w["top"] <= header_y + 25 or col_of(w) != 2 or not re.fullmatch(r"\d{1,4}", w["text"]):
            continue
        cy = w["top"] + w["height"] / 2
        if raw_parts:
            idx = min(range(len(raw_parts)), key=lambda i: abs(raw_parts[i]["cy"] - cy))
            if abs(raw_parts[idx]["cy"] - cy) <= 24:
                qty_by_row[idx] = int(w["text"])
    warnings = []
    rows = []
    for i, part in enumerate(raw_parts):
        pieces = sorted(desc_by_row[i], key=lambda w: (w["top"] + w["height"] / 2, w["left"]))
        lines_text: list[tuple[float, list[dict]]] = []
        for w in pieces:
            cy = w["top"] + w["height"] / 2
            if lines_text and abs(cy - lines_text[-1][0]) <= 6:
                lines_text[-1][1].append(w)
                lines_text[-1] = ((lines_text[-1][0] * (len(lines_text[-1][1]) - 1) + cy) / len(lines_text[-1][1]), lines_text[-1][1])
            else:
                lines_text.append((cy, [w]))
        text_lines = []
        for _, line in lines_text:
            line.sort(key=lambda w: w["left"])
            text_lines.append(" ".join(w["text"].strip() for w in line))
        desc = _clean_description(" ".join(text_lines))
        qty = qty_by_row[i]
        if qty is None:
            qty = 1
            warnings.append(f"第 {i + 1} 行（{part['text']}）未可靠识别数量，已暂填 1，请核对。")
        if part["conf"] < 55:
            warnings.append(f"第 {i + 1} 行料号识别置信度较低（{part['conf']:.0f}%），请重点核对：{part['text']}。")
        part_text = _ocr_part_text(part["text"])
        cat = _category_for(part_text, desc)
        rows.append({
            "source_seq": i + 1, "category": cat, "part_no": part_text,
            "description": _clean_description(desc), "qty": qty,
        })
    # A source table row is a config row. Keep warranty, support, assembly,
    # cable and air-block rows visible in the editable table too instead of
    # hiding them in other_items.
    core = [r for r in rows if r["category"] in CORE_CATEGORIES and r["category"] != "其他硬件"]
    for i, r in enumerate(rows, 1):
        r["seq"] = i
    config = {
        "title": (rows[0]["part_no"] + " 服务器配置单") if rows else "服务器配置单（待核对）",
        "subtitle": _s(rows[0]["description"], 110) if rows else "图片自动识别 · 请人工核对",
        "scope": "单台核心配置",
        "source": "配置单图片自动识别（发布前人工核对）",
        "source_item_count": len(rows),
        "highlights": [f"{r['category']} ×{r['qty']}" for r in core[:8]],
        "items": rows,
        "notes": ["自动识别结果为初稿：请逐项核对料号、描述和数量后再发布；原图会作为附件保留。"],
    }
    if not rows:
        warnings.insert(0, "未识别到配置行，请上传更清晰的配置单截图，或手动添加行。")
    return {"config_sheet": normalize_config_sheet(config), "warnings": warnings, "recognized_rows": len(rows), "core_rows": len(rows), "hardware_rows": len(core)}
