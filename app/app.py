"""BidMart API and static-site server.

Run with:  gunicorn -w 2 -b 127.0.0.1:8000 app:app
"""
from __future__ import annotations

import csv
import io
import json
import os
import re
import secrets
import sqlite3
import tempfile
import zipfile
from datetime import datetime, timedelta
from functools import wraps
from pathlib import Path
from urllib.parse import quote

from flask import (
    Flask, Response, g, jsonify, request, send_file, send_from_directory, session,
)
from werkzeug.security import check_password_hash, generate_password_hash
from werkzeug.utils import secure_filename

from db import (
    DATA_DIR, DB_PATH, UPLOAD_DIR, audit, get_attachments, get_db, get_listing,
    get_models, init_db, listing_to_dict, make_listing_code, now_dt, now_str, today_str,
)
from matching import get_all_matches
from parser import parse_message, parse_money_text
from config_ocr import normalize_config_sheet, recognize_config_image
from preview_utils import build_preview
from purge_utils import purge_listing
from trade_schedule import cx_label, normalize_trade_dates, schedule_text

BASE_DIR = Path(__file__).resolve().parent
WEB_DIR = Path(os.environ.get("BIDMART_WEB", str(BASE_DIR.parent / "web")))
PUBLIC_BASE_URL = os.environ.get("BIDMART_BASE_URL", "").rstrip("/")


def _load_secret() -> str:
    env = os.environ.get("BIDMART_SECRET")
    if env:
        return env
    p = DATA_DIR / "secret.key"
    p.parent.mkdir(parents=True, exist_ok=True)
    if p.exists():
        return p.read_text(encoding="utf-8").strip()
    val = secrets.token_hex(32)
    p.write_text(val, encoding="utf-8")
    try:
        os.chmod(p, 0o600)
    except Exception:
        pass
    return val


init_db()

app = Flask(__name__, static_folder=str(WEB_DIR), static_url_path="/static")
app.config["SECRET_KEY"] = _load_secret()
app.config["MAX_CONTENT_LENGTH"] = 320 * 1024 * 1024
app.config["SESSION_COOKIE_HTTPONLY"] = True
app.config["SESSION_COOKIE_SAMESITE"] = "Lax"
app.config["PERMANENT_SESSION_LIFETIME"] = timedelta(days=7)
app.config["SEND_FILE_MAX_AGE_DEFAULT"] = 0
app.json.ensure_ascii = False

ALLOWED_EXTENSIONS = {
    ".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp",
    ".mp4", ".mov", ".webm", ".mkv",
    ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx",
    ".zip", ".txt", ".csv",
}
MONEY_FIELDS = ["main_money", "commission_money", "rebate_money", "rebate_cap_money", "cap_money"]
LIST_JSON_FIELDS = ["goods_tags", "trade_tags", "requirements", "sale_notes", "flow_steps", "trade_dates"]
DICT_JSON_FIELDS = ["config_sheet", "buyer_profile"]
BUYER_REQ_LEVELS = {"hard", "priority", "negotiable"}
BUYER_REQ_VISIBILITIES = {"public", "internal"}

LISTING_TEXT_FIELDS = [
    "direction", "status", "supply_type", "supply_cycle", "product_form", "title", "info_source", "brand", "gpu_model", "gpu_category", "spec", "cx_version",
    "quantity_unit", "price_basis", "rebate_side", "invoice_mode", "trade_location_type",
    "trade_location_region", "trade_location_city", "trade_location_note", "trade_location",
    "trade_time", "valid_until", "raw_text", "source",
]
LISTING_NUM_FIELDS = ["quantity", "quantity_min", "quantity_max", "split_min"]


# ---------------------------------------------------------------------------
# auth / small helpers
# ---------------------------------------------------------------------------
def current_user() -> dict | None:
    uid = session.get("user_id")
    if not uid:
        return None
    with get_db() as conn:
        row = conn.execute("SELECT id, username, phone, display_name, role, is_active, created_at, last_login_at, updated_at FROM users WHERE id=?", (uid,)).fetchone()
    if row and row["is_active"]:
        return dict(row)
    return None


def login_required(fn):
    @wraps(fn)
    def wrapper(*args, **kwargs):
        u = current_user()
        if not u:
            return jsonify(error="请先登录"), 401
        g.user = u
        return fn(*args, **kwargs)
    return wrapper


def err(message: str, status: int = 400):
    return jsonify(error=message), status


PHONE_RE = re.compile(r"^1[3-9]\d{9}$")
MANAGED_ROLES = ("admin", "manager", "sales", "finance")
ROLE_LABELS = {"superadmin": "超级管理员", "admin": "管理员", "manager": "主管", "sales": "业务员", "finance": "财务"}


def normalize_phone(value) -> str:
    s = re.sub(r"[\s\-]", "", str(value or ""))
    if s.startswith("+86"):
        s = s[3:]
    elif s.startswith("86") and len(s) == 13:
        s = s[2:]
    return s


def _is_admin() -> bool:
    return (g.user.get("role") or "") in ("admin", "superadmin")


def _model_write_denied():
    if (g.user.get("role") or "") != "superadmin":
        return err("仅超级管理员可修改 GPU 型号库", 403)
    return None


def _deletion_admin_denied():
    if (g.user.get("role") or "") not in ("superadmin", "admin"):
        return err("仅管理员可访问删除管理", 403)
    return None


def _deletion_impact(conn, row) -> dict:
    """Summarize everything a permanent purge will remove."""
    d = dict(row)
    lid, code = d["id"], d.get("code") or ""
    atts = [dict(r) for r in conn.execute("SELECT id, stored_name FROM attachments WHERE listing_id=?", (lid,)).fetchall()]
    shares = [dict(r) for r in conn.execute("SELECT id, token FROM shares WHERE listing_id=?", (lid,)).fetchall()]
    clauses = ["(entity_type='listing' AND entity_id IN (?,?))"]
    params: list[str] = [str(lid), str(code)]
    if atts:
        clauses.append("entity_type='attachment' AND entity_id IN (" + ",".join("?" for _ in atts) + ")")
        params.extend(str(a["id"]) for a in atts)
    if shares:
        clauses.append("entity_type='share' AND entity_id IN (" + ",".join("?" for _ in shares) + ")")
        params.extend(str(s["token"]) for s in shares)
    audit_count = conn.execute("SELECT COUNT(*) FROM audit_logs WHERE " + " OR ".join(clauses), params).fetchone()[0]
    stored = {str(a["stored_name"]) for a in atts if a.get("stored_name")}
    files_existing = sum(1 for name in stored if (UPLOAD_DIR / name).is_file())
    return {
        "id": lid, "code": code, "title": d.get("title") or "",
        "direction": d.get("direction") or "", "owner_name": d.get("owner_name") or "",
        "created_at": d.get("created_at") or "", "updated_at": d.get("updated_at") or "",
        "deleted_at": d.get("deleted_at") or d.get("updated_at") or "",
        "deleted_by": d.get("deleted_by"), "deleted_by_name": d.get("deleted_by_name") or d.get("owner_name") or "",
        "attachments": len(atts), "files": files_existing, "shares": len(shares), "audit_logs": int(audit_count),
    }


def _can_manage_listing(user: dict | None, listing) -> bool:
    """Superadmin manages all; owners and linked 信息来源 accounts edit a listing."""
    if not user:
        return False
    if (user.get("role") or "") == "superadmin":
        return True
    d = listing if isinstance(listing, dict) else {k: listing[k] for k in listing.keys()}
    owner = d.get("owner_id")
    uid = int(user.get("id") or 0)
    try:
        if owner is not None and int(owner) == uid:
            return True
        source_uid = d.get("info_source_user_id")
        return source_uid is not None and int(source_uid) == uid
    except Exception:
        return False


def _can_delete_listing(user: dict | None, listing) -> bool:
    if not user:
        return False
    if (user.get("role") or "") == "superadmin":
        return True
    d = listing if isinstance(listing, dict) else {k: listing[k] for k in listing.keys()}
    try:
        return d.get("owner_id") is not None and int(d.get("owner_id")) == int(user.get("id") or 0)
    except Exception:
        return False


def _can_change_listing_source(user: dict | None, listing) -> bool:
    """Only the creator or an administrator may reassign source/collaboration."""
    if not user:
        return False
    if (user.get("role") or "") in ("superadmin", "admin"):
        return True
    d = listing if isinstance(listing, dict) else {k: listing[k] for k in listing.keys()}
    try:
        return d.get("owner_id") is not None and int(d.get("owner_id")) == int(user.get("id") or 0)
    except Exception:
        return False


def _normalize_account_name(value) -> str:
    return " ".join(str(value or "").split())[:32]


def _resolve_info_source_user(conn, source_text, selected_id=None, current_uid=None, current_text=None):
    """Resolve free-text 信息来源 to a unique active account, or an explicitly
    selected duplicate account. Never fuzzy-matches and never grants on a
    name that maps to more than one active account."""
    key = _normalize_account_name(source_text)
    if not key:
        return None, "empty"
    current_key = _normalize_account_name(current_text)
    try:
        sid = int(selected_id) if selected_id not in (None, "", 0, "0") else None
    except Exception:
        raise ValueError("所选内部账号编号不正确")
    if sid is not None:
        u = conn.execute("SELECT id, display_name, is_active FROM users WHERE id=?", (sid,)).fetchone()
        if not u:
            raise ValueError("所选内部账号不存在，请重新选择")
        if _normalize_account_name(u["display_name"]) != key:
            raise ValueError("供需信息来源文字与所选内部账号不一致，请重新选择")
        if not u["is_active"]:
            if current_uid is not None and int(current_uid) == sid and current_key == key:
                return sid, "kept"
            raise ValueError("所选内部账号已停用，不能关联协同编辑权限")
        return sid, "selected"
    if current_uid is not None and current_key == key and current_key:
        return int(current_uid), "kept"
    matches = []
    for u in conn.execute("SELECT id, display_name FROM users WHERE is_active=1").fetchall():
        if _normalize_account_name(u["display_name"]) == key:
            matches.append(int(u["id"]))
    if len(matches) == 1:
        return matches[0], "unique"
    if len(matches) > 1:
        return None, "duplicate"
    return None, "text"


def _listing_forbidden():
    return err("无权限：仅建立人、供需信息来源关联账号或超级管理员可修改这张供需单", 403)


def _display_name(value) -> str:
    return " ".join(str(value or "").split())[:32]


def _creator_name(user: dict | None) -> str:
    """供需单建立人 is the creator's display name, never their login phone."""
    for key in ("display_name", "username"):
        name = _display_name((user or {}).get(key))
        if name and not re.search(r"1[3-9]\d{9}", re.sub(r"[\s-]", "", name)):
            return name
    return "未命名用户"


def _public_user(row: dict) -> dict:
    phone = row.get("phone") or row.get("username") or ""
    return {
        "id": row.get("id"), "phone": phone, "username": phone,
        "display_name": row.get("display_name") or "", "role": row.get("role") or "sales",
    }


def bool_int(v) -> int:
    if isinstance(v, bool):
        return 1 if v else 0
    if isinstance(v, str):
        return 1 if v.lower() in ("1", "true", "yes", "on") else 0
    return 1 if v else 0


def as_list(v) -> list:
    if isinstance(v, list):
        return v
    if isinstance(v, str) and v.strip():
        try:
            j = json.loads(v)
            if isinstance(j, list):
                return j
        except Exception:
            pass
        return [x.strip() for x in re.split(r"[\n,，、;；]+", v) if x.strip()]
    return []


def coerce_money(v) -> list[dict]:
    if isinstance(v, str):
        v = parse_money_text(v, default_currency="CNY")
    if not isinstance(v, list):
        return []
    out = []
    for c in v:
        if not isinstance(c, dict):
            continue
        cur = str(c.get("currency") or "").upper().strip()
        if cur in ("RMB", "人民币"):
            cur = "CNY"
        if cur in ("美元", "美金"):
            cur = "USD"
        cur = {"U": "USDT", "US$": "USD", "HK$": "HKD"}.get(cur, cur)
        try:
            amt = float(c.get("amount") or 0)
        except Exception:
            continue
        if not re.fullmatch(r"[A-Z]{2,8}", cur or ""):
            continue
        out.append({
            "currency": cur,
            "amount": round(amt, 2),
            "method": str(c.get("method") or ""),
            "note": str(c.get("note") or ""),
        })
    return out


def coerce_flow(v) -> list:
    if isinstance(v, str):
        v = as_list(v)
    if not isinstance(v, list):
        return []
    out = []
    for x in v:
        if isinstance(x, dict):
            title = str(x.get("title") or "").strip()
            if title:
                out.append({"title": title})
        elif str(x).strip():
            out.append({"title": str(x).strip()})
    return out


def _clean_buyer_text(value, limit: int) -> str:
    return " ".join(str(value or "").split())[:limit]


def normalize_buyer_profile(value) -> dict:
    """Normalize buyer-only structured profile. Empty object is valid and used
    for sell listings / legacy buy listings. Requirement items are capped to
    prevent oversized payloads; visibility defaults to public only when
    explicitly stated, otherwise internal (safe default)."""
    src = value if isinstance(value, dict) else {}
    structure = str(src.get("trade_structure") or "").strip().lower()
    if structure not in ("direct", "a_sign_b_pay"):
        structure = ""
    payment = str(src.get("payment_party") or "").strip().lower()
    if payment not in ("final_buyer", "signing_company"):
        payment = "final_buyer" if structure == "a_sign_b_pay" else ""
    reqs = []
    for item in (src.get("requirements") or [])[:40]:
        if isinstance(item, str):
            item = {"text": item}
        if not isinstance(item, dict):
            continue
        text = _clean_buyer_text(item.get("text"), 500)
        if not text:
            continue
        level = str(item.get("level") or "priority").strip().lower()
        if level not in BUYER_REQ_LEVELS:
            level = "priority"
        category = _clean_buyer_text(item.get("category"), 40) or "其他"
        visibility = str(item.get("visibility") or "internal").strip().lower()
        if visibility not in BUYER_REQ_VISIBILITIES:
            visibility = "internal"
        reqs.append({"text": text, "level": level, "category": category, "visibility": visibility})
    return {
        "trade_structure": structure,
        "rebate_prefer_sell": bool(bool_int(src.get("rebate_prefer_sell"))),
        "rebate_accept_buy": bool(bool_int(src.get("rebate_accept_buy"))),
        "final_buyer_internal": _clean_buyer_text(src.get("final_buyer_internal"), 80),
        "signing_company": _clean_buyer_text(src.get("signing_company"), 120),
        "payment_party": payment,
        "agent_agreement_confirm": bool(bool_int(src.get("agent_agreement_confirm"))),
        "final_buyer_not_sign": bool(bool_int(src.get("final_buyer_not_sign"))),
        "license_not_online": bool(bool_int(src.get("license_not_online"))),
        "onsite_verification": bool(bool_int(src.get("onsite_verification"))),
        "expected_delivery": _clean_buyer_text(src.get("expected_delivery"), 80),
        "payment_terms": _clean_buyer_text(src.get("payment_terms"), 200),
        "invoice_requirement": _clean_buyer_text(src.get("invoice_requirement"), 200),
        "external_requirements": str(src.get("external_requirements") or "").strip()[:2000],
        "internal_note": str(src.get("internal_note") or "").strip()[:2000],
        "requirements": reqs,
    }


def _public_buyer_profile(value) -> dict:
    """Public-safe buyer profile for H5 / PDF snapshots. Never includes final
    buyer name, signing company, internal note or internal requirement items."""
    p = value if isinstance(value, dict) else {}
    public_reqs = []
    for item in (p.get("requirements") or []):
        if not isinstance(item, dict) or item.get("visibility") != "public":
            continue
        text = _clean_buyer_text(item.get("text"), 500)
        if not text:
            continue
        level = str(item.get("level") or "priority")
        if level not in BUYER_REQ_LEVELS:
            level = "priority"
        public_reqs.append({
            "text": text, "level": level,
            "category": _clean_buyer_text(item.get("category"), 40) or "其他",
        })
    return {
        "trade_structure": p.get("trade_structure") or "",
        "rebate_prefer_sell": bool(p.get("rebate_prefer_sell")),
        "rebate_accept_buy": bool(p.get("rebate_accept_buy")),
        "payment_party": p.get("payment_party") or "",
        "agent_agreement_confirm": bool(p.get("agent_agreement_confirm")),
        "final_buyer_not_sign": bool(p.get("final_buyer_not_sign")),
        "license_not_online": bool(p.get("license_not_online")),
        "onsite_verification": bool(p.get("onsite_verification")),
        "expected_delivery": p.get("expected_delivery") or "",
        "external_requirements": p.get("external_requirements") or "",
        "requirements": public_reqs,
    }


def normalize_listing_payload(data: dict, conn: sqlite3.Connection) -> dict:
    """Coerce a JSON payload into safe DB field values (only keys present)."""
    out: dict = {}
    buyer_profile_val: dict | None = None
    for f in LISTING_TEXT_FIELDS:
        if f in data:
            out[f] = "" if data[f] is None else str(data[f]).strip()
    for f in LISTING_NUM_FIELDS:
        if f in data:
            v = data[f]
            try:
                out[f] = float(v) if v not in (None, "") else None
            except Exception:
                out[f] = None
    if "can_split" in data:
        out["can_split"] = bool_int(data["can_split"])
    if "is_featured" in data:
        out["is_featured"] = bool_int(data["is_featured"])
    for f in MONEY_FIELDS:
        if f in data:
            money_val = coerce_money(data[f])
            if f == "rebate_cap_money":
                # One per-unit seller rebate cap, in a single currency.
                money_val = [x for x in money_val if float(x.get("amount") or 0) > 0
                             and str(x.get("currency") or "").upper() in ("CNY", "HKD", "USD", "USDT")][:1]
            out[f] = json.dumps(money_val, ensure_ascii=False)
    for f in LIST_JSON_FIELDS:
        if f in data:
            if f == "flow_steps":
                val = coerce_flow(data[f])
            elif f == "trade_dates":
                val = normalize_trade_dates(as_list(data[f]))
            elif f == "goods_tags":
                val = []
                for x in as_list(data[f]):
                    s = str(x).strip()
                    if s and s not in val:
                        val.append(s[:40])
            else:
                val = [str(x).strip() for x in as_list(data[f]) if str(x).strip()]
            out[f] = json.dumps(val, ensure_ascii=False)
    for f in DICT_JSON_FIELDS:
        if f in data:
            if f == "config_sheet":
                val = normalize_config_sheet(data[f])
            elif f == "buyer_profile":
                val = normalize_buyer_profile(data[f])
                buyer_profile_val = val
            else:
                val = data[f] if isinstance(data[f], dict) else {}
            out[f] = json.dumps(val, ensure_ascii=False)
    if "trade_location" in out:
        # The free-text location is authoritative; legacy selector columns are
        # cleared so stale 'domestic/overseas' categories never override it.
        out["trade_location_type"] = "pending"
        out["trade_location_region"] = ""
        out["trade_location_city"] = ""
        out["trade_location_note"] = ""

    if "direction" in out and out["direction"] not in ("sell", "buy"):
        out["direction"] = "sell"
    if "status" in out and out["status"] not in ("pending", "active", "matching", "locked", "closed", "expired"):
        out["status"] = "active"
    if "rebate_side" in out and out["rebate_side"] not in ("buy", "sell", "none", "pending"):
        out["rebate_side"] = "pending"
    if buyer_profile_val is not None and out.get("direction") == "sell":
        out["buyer_profile"] = json.dumps({})
    elif buyer_profile_val is not None:
        # v1.8.2: invoice/tax requirement is now the existing listing
        # `invoice_mode` field (single source of truth). Fall back to the old
        # buyer_profile.invoice_requirement value for older clients/records.
        if not out.get("invoice_mode") and buyer_profile_val.get("invoice_requirement"):
            out["invoice_mode"] = str(buyer_profile_val.get("invoice_requirement") or "").strip()[:200]
        prefer_sell = bool(buyer_profile_val.get("rebate_prefer_sell"))
        accept_buy = bool(buyer_profile_val.get("rebate_accept_buy"))
        if prefer_sell:
            out["rebate_side"] = "sell"
        elif accept_buy:
            out["rebate_side"] = "buy"
        # Legacy requirements field powers existing detail / H5 / PDF views.
        # Only public buyer requirement items are flattened; internal notes,
        # final-buyer identity and signing-company fields never enter it.
        out["requirements"] = json.dumps(
            [r["text"] for r in buyer_profile_val.get("requirements", []) if r.get("visibility") == "public"],
            ensure_ascii=False,
        )
    if "trade_location_type" in out and out["trade_location_type"] not in ("domestic", "overseas", "pending"):
        out["trade_location_type"] = "pending"
    if "cx_version" in out:
        cx = out["cx_version"].upper().replace("-", "")
        if cx in ("CX7", "CX8"):
            out["cx_version"] = cx
        elif cx in ("N/A", "NA", "OTHER", "不适用", "不適用"):
            out["cx_version"] = "N/A"
        else:
            out["cx_version"] = ""
    if out.get("direction") == "buy" and "sale_notes" in out:
        # Seller special notes are meaningful only for sell listings.
        out["sale_notes"] = "[]"
    # Selling-side rebate cap only applies to sell listings.
    if out.get("direction") == "buy" and "rebate_cap_money" in out:
        out["rebate_cap_money"] = "[]"

    # derive category/unit from model library if model known
    model_name = out.get("gpu_model")
    if model_name:
        m = conn.execute("SELECT * FROM models WHERE name=?", (model_name,)).fetchone()
        if m:
            if not out.get("gpu_category"):
                out["gpu_category"] = m["category"]
            if "quantity_unit" not in out:
                out["quantity_unit"] = m["unit"]
    if "title" in out and not out["title"]:
        bits = [out.get("brand", ""), out.get("gpu_model", ""), out.get("spec", "")]
        out["title"] = " ".join(x for x in bits if x) or "待确认型号"
    if "title" not in out and ("gpu_model" in out or "brand" in out or "spec" in out):
        # minimal update doesn't generate title unless missing; leave as-is
        pass
    return out


def _rebate_cap(listing: dict) -> dict | None:
    """Return the single positive per-unit seller rebate cap, if configured."""
    for x in (listing.get("rebate_cap_money") or []):
        if not isinstance(x, dict):
            continue
        cur = str(x.get("currency") or "").strip().upper()
        try:
            amt = float(x.get("amount") or 0)
        except (TypeError, ValueError):
            continue
        if cur and amt > 0:
            return {"currency": cur, "amount": round(amt, 2)}
    return None


def apply_buy_listing_semantics(vals: dict, existing: dict | None = None) -> str | None:
    """Enforce buyer-only field meaning before validating/saving a listing.

    Buyer listings have no original intermediary contract. Their existing
    `can_split` / `split_min` pair is reused for "agree to handshake order" and
    "handshake quantity". Returns an error message on an invalid handshake
    quantity, otherwise None. Mutates `vals` for fields that must be written.
    """
    direction = vals.get("direction") or (existing or {}).get("direction")
    if direction != "buy":
        return None
    vals["commission_money"] = json.dumps([], ensure_ascii=False)
    vals["rebate_cap_money"] = json.dumps([], ensure_ascii=False)
    if "can_split" in vals:
        agreed = bool(vals.get("can_split"))
    else:
        agreed = bool((existing or {}).get("can_split"))
    if "split_min" in vals:
        raw_qty = vals.get("split_min")
    else:
        raw_qty = (existing or {}).get("split_min")
    if agreed:
        try:
            qty = float(raw_qty)
        except (TypeError, ValueError):
            qty = 0.0
        if qty <= 0:
            return "同意握手单时必须填写大于 0 的握手单数量"
        vals["split_min"] = qty
    else:
        vals["split_min"] = None
    return None


def validate_supply_fields(vals: dict, existing: dict | None = None) -> str | None:
    """Normalize seller supply classification and enforce the futures cycle rule.

    Only keys relevant to this update are added. Buy listings carry no seller
    supply classification; futures supply listings always require a non-empty
    cycle (<=80 characters), while spot listings always store an empty cycle.
    """
    relevant = existing is None or any(k in vals for k in ("direction", "supply_type", "supply_cycle"))
    if not relevant:
        return None
    direction = vals.get("direction") or (existing or {}).get("direction", "sell")
    if direction == "buy":
        vals["supply_type"] = ""
        vals["supply_cycle"] = ""
        return None
    if "supply_type" in vals:
        supply_type = str(vals.get("supply_type") or "").strip().lower()
        if supply_type not in ("spot", "futures"):
            return "供货类型不正确，请选择现货或期货"
    else:
        prev = existing or {}
        supply_type = prev.get("supply_type") if prev.get("direction") == "sell" else ""
        if supply_type not in ("spot", "futures"):
            supply_type = "spot"
    if "supply_cycle" in vals:
        raw_cycle = vals.get("supply_cycle")
    else:
        prev = existing or {}
        raw_cycle = prev.get("supply_cycle", "") if prev.get("direction") == "sell" else ""
    cycle = re.sub(r"\s+", " ", str(raw_cycle or "")).strip()
    if len(cycle) > 80:
        return "供货周期不能超过 80 个字符"
    if supply_type == "futures" and not cycle:
        return "期货供货单必须填写供货周期"
    vals["supply_type"] = supply_type
    vals["supply_cycle"] = cycle if supply_type == "futures" else ""
    return None


def _compose_legacy_location(row: dict) -> str:
    typ = row.get("trade_location_type") or "pending"
    region = (row.get("trade_location_region") or "").strip()
    city = (row.get("trade_location_city") or "").strip()
    note = (row.get("trade_location_note") or "").strip()
    if typ == "domestic":
        text = "国内" + (" · " + (city or region) if (city or region) else "")
    elif typ == "overseas":
        text = "海外" + (" · " + (region or city) if (region or city) else "")
    else:
        text = city or region
    if note and note not in text:
        text = (text + " · " + note) if text else note
    return text


def sync_trade_location(vals: dict, existing: dict | None = None) -> None:
    """Backward compatibility for older apps and parser imports.

    New Web/Android clients send only `trade_location`. Older clients may still
    send the legacy selector fields; turn their effective combination into the
    single free-text value so display is never stale.
    """
    if "trade_location" in vals:
        return
    legacy_keys = ("trade_location_type", "trade_location_region", "trade_location_city", "trade_location_note")
    if not any(k in vals for k in legacy_keys):
        return
    merged = dict(existing or {})
    merged.update(vals)
    vals["trade_location"] = _compose_legacy_location(merged).strip()


def attachment_meta(a: dict, share_token: str | None = None, can_download: bool | None = None) -> dict:
    aid = a["id"]
    if share_token:
        base = f"/api/share/{share_token}/attachments/{aid}"
        cd = bool(can_download)
    else:
        base = f"/api/attachments/{aid}"
        cd = bool(a.get("allow_download", 1))
    out = {
        "id": aid, "filename": a["filename"], "size": a["size"], "mime": a["mime"],
        "kind": a["kind"], "description": a.get("description") or "",
        "created_at": a["created_at"], "can_download": cd,
    }
    if cd:
        out["url"] = base + "?inline=1"
        out["download_url"] = base + "/download"
        out["preview_url"] = base + "/preview"
    return out


def _mask_phone(phone: str) -> str:
    digits = re.sub(r"\D", "", str(phone or ""))
    return (digits[:3] + "****" + digits[-4:]) if len(digits) >= 7 else ""


def _fmt_amount_short(n) -> str:
    try:
        n = float(n or 0)
    except Exception:
        return str(n)
    if abs(n) >= 100_000_000:
        return f"{n / 100_000_000:g}亿"
    if abs(n) >= 10_000:
        return f"{n / 10_000:g}万"
    return f"{n:g}"


def _money_text_server(parts) -> str:
    return " + ".join(f"{p.get('currency', '')} {_fmt_amount_short(p.get('amount'))}".strip() for p in (parts or [])) or "—"


def _add_money_in_place(target: list[dict], extra: list[dict]) -> list[dict]:
    out = [dict(x) for x in target]
    for e in extra:
        hit = next((x for x in out if str(x.get("currency") or "").upper() == e["currency"]), None)
        if hit is not None:
            hit["amount"] = round(float(hit.get("amount") or 0) + float(e["amount"]), 2)
        else:
            out.append(dict(e))
    return out


def _sum_money_by_currency(*groups) -> list[dict]:
    """Sum positive money components by currency; never convert currencies."""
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


def _resolve_extra_targets(listing: dict, price_mode: str, extra: list[dict],
                           rebate_cap: dict | None, cap_over_mode: str) -> list[dict]:
    """Normalize each added commission contract and validate merge destinations.

    merge_target:
      auto     - legacy/default behavior for the current quote mode
      none     - show this extra commission as its own line
      main     - add this extra commission into the same-currency main contract
      original - add this extra commission into the same-currency original commission
    Merging is only allowed when the currency is identical; amounts are never converted.
    """
    main_curs = {str(x.get("currency") or "").upper() for x in (listing.get("main_money") or []) if float(x.get("amount") or 0) > 0}
    base_comm = [] if listing.get("direction") == "buy" else [x for x in (listing.get("commission_money") or []) if float(x.get("amount") or 0) > 0]
    base_curs = {str(x.get("currency") or "").upper() for x in base_comm}
    cap_cur = str((rebate_cap or {}).get("currency") or "").upper()
    resolved: list[dict] = []
    for src in extra or []:
        row = dict(src)
        cur = str(row.get("currency") or "").strip().upper()
        try:
            amt = float(row.get("amount") or 0)
        except (TypeError, ValueError):
            raise ValueError("额外居间金额格式不正确")
        if not cur or amt <= 0:
            continue
        target = str(row.get("merge_target") or "auto").strip().lower()
        if target not in ("auto", "none", "main", "original"):
            raise ValueError("额外居间合并方式不正确，请选择独立列示、并入主合同或并入原单居间")
        legacy_auto_merge = False
        if price_mode == "sell_capped" and rebate_cap and cur != cap_cur:
            raise ValueError(
                f"该供需单卖价可返上限币种为 {cap_cur}，额外居间请选择 {cap_cur}，不同币种不折算"
            )
        if target == "auto":
            if price_mode == "sell_capped":
                target = "main" if cap_cur and cap_cur in main_curs else "none"
            elif price_mode == "sell_merged":
                if base_curs:
                    # Legacy single-extra payloads merged into the neutral public
                    # commission line even when the extra currency differed.
                    # New quote forms always send an explicit merge_target, where
                    # the same-currency rule below is enforced.
                    target = "original"
                    legacy_auto_merge = True
                else:
                    target = "main"
                    legacy_auto_merge = True
            else:
                target = "none"
        if cap_over_mode == "all_buyer" and target != "none":
            raise ValueError("选择全部买家返时，本次额外居间不能再并入主合同或原单居间")
        if target == "main" and cur not in main_curs and not legacy_auto_merge:
            raise ValueError(f"额外居间 {cur} 与主合同币种不同，不能并入主合同，不同币种不折算")
        if target == "original" and cur not in base_curs and not legacy_auto_merge:
            raise ValueError(f"本供需单没有同币种（{cur}）的原单居间，不能并入原单居间")
        row["currency"] = cur
        row["amount"] = round(amt, 2)
        row["merge_target"] = target
        resolved.append(row)
    return resolved


def _public_pricing(listing: dict, price_mode: str, extra: list[dict],
                    hide_commission: bool = False, hide_rebate: bool = False,
                    show_rebate_side: bool = True, cap_over_mode: str = "split") -> dict:
    """Build the client-facing pricing structure.

    Each added commission is an independent contract. Its merge_target decides
    whether it is shown separately, added to the same-currency main contract, or
    added to the same-currency original commission. Sell-side cap handling tries
    the cap per unit across all added commissions; when exceeded the generator
    may choose split (seller up to cap, buyer excess) or all_buyer.
    """
    side = listing.get("rebate_side") or "pending"
    payer = {"buy": "买方承担", "sell": "卖方承担", "none": "无居间费"}.get(side, "待确认")
    base_comm = [] if listing.get("direction") == "buy" else [dict(x) for x in (listing.get("commission_money") or []) if float(x.get("amount") or 0) > 0]
    extra = [dict(x) for x in (extra or []) if float(x.get("amount") or 0) > 0]
    if extra:
        hide_commission = False  # quotes carrying extra must expose full structure
        hide_rebate = False
        show_rebate_side = True
    rebate_cap = _rebate_cap(listing) if listing.get("direction") == "sell" else None
    cap_currency = str((rebate_cap or {}).get("currency") or "").upper()
    cap_amount = float((rebate_cap or {}).get("amount") or 0)
    cap_unit = listing.get("quantity_unit") or "套"
    if any(str(x.get("merge_target") or "auto") == "auto" for x in extra):
        extra = _resolve_extra_targets(listing, price_mode, extra, rebate_cap, cap_over_mode)
    extra_n = len(extra)
    total_extra = round(sum(float(x.get("amount") or 0) for x in extra), 2)
    cap_exceeded = bool(price_mode == "sell_capped" and rebate_cap and total_extra > cap_amount + 1e-9)
    all_buyer_rebate = bool(cap_exceeded and cap_over_mode == "all_buyer")
    main = [dict(x) for x in (listing.get("main_money") or [])]
    base_original = [dict(x) for x in base_comm]
    lines: list[dict] = []
    seller_absorbed: list[dict] = []
    buyer_excess: list[dict] = []
    main_merged_extra_money: list[dict] = []
    base_merged_extra_money: list[dict] = []
    main_merged = False
    main_absorbed = False
    main_merged_extra = False

    def add_amount(group: list[dict], cur: str, amt: float) -> None:
        if amt <= 0:
            return
        hit = next((x for x in group if str(x.get("currency") or "").upper() == cur.upper()), None)
        if hit is not None:
            hit["amount"] = round(float(hit.get("amount") or 0) + amt, 2)
        else:
            group.append({"currency": cur.upper(), "amount": round(amt, 2)})

    def extra_line_label(i: int) -> str:
        return "本次居间服务合同" + (f" {i}" if extra_n > 1 else "")

    if price_mode == "sell_capped" and rebate_cap:
        if all_buyer_rebate:
            for i, row in enumerate(extra, 1):
                cur = str(row.get("currency") or cap_currency).upper()
                amt = round(float(row.get("amount") or 0), 2)
                add_amount(buyer_excess, cur, amt)
                lines.append({
                    "label": extra_line_label(i),
                    "subtitle": f"本次额外居间全部由买家承担 · 卖价可返上限 {_money_text_server([rebate_cap])}/{cap_unit}",
                    "money": [{"currency": cur, "amount": amt}], "side": "买方承担", "kind": "buyer_excess",
                })
        else:
            remaining_cap = cap_amount
            for i, row in enumerate(extra, 1):
                cur = str(row.get("currency") or cap_currency).upper()
                amt = round(float(row.get("amount") or 0), 2)
                absorbed_amt = round(min(amt, max(0.0, remaining_cap)), 2)
                remaining_cap = round(max(0.0, remaining_cap - absorbed_amt), 2)
                excess_amt = round(max(0.0, amt - absorbed_amt), 2)
                target = str(row.get("merge_target") or "none").lower()
                if absorbed_amt > 0:
                    add_amount(seller_absorbed, cur, absorbed_amt)
                    if target == "main":
                        add_amount(main, cur, absorbed_amt)
                        add_amount(main_merged_extra_money, cur, absorbed_amt)
                        main_merged = True
                    elif target == "original":
                        add_amount(base_original, cur, absorbed_amt)
                        add_amount(base_merged_extra_money, cur, absorbed_amt)
                    else:
                        label = "卖价可返 · 额外居间" if extra_n == 1 else extra_line_label(i)
                        subtitle = ("上限内每" + cap_unit + "由卖方承担 · 独立列示") if extra_n == 1 else "上限内卖方承担 · 独立列示"
                        lines.append({
                            "label": label, "subtitle": subtitle,
                            "money": [{"currency": cur, "amount": absorbed_amt}],
                            "side": "卖方承担", "kind": "seller_cap",
                        })
                if excess_amt > 0:
                    add_amount(buyer_excess, cur, excess_amt)
                    label = "超出返点上限 · 买家返" if extra_n == 1 else f"超出返点上限 · 买家返 {i}"
                    lines.append({
                        "label": label,
                        "subtitle": f"卖价可返上限 {_money_text_server([rebate_cap])}/{cap_unit}；超出部分由买方承担",
                        "money": [{"currency": cur, "amount": excess_amt}],
                        "side": "买方承担", "kind": "buyer_excess",
                    })
    elif price_mode == "sell_merged":
        main_targets = 0
        for i, row in enumerate(extra, 1):
            cur = str(row.get("currency") or "").upper()
            amt = round(float(row.get("amount") or 0), 2)
            target = str(row.get("merge_target") or "none").lower()
            if target == "main":
                add_amount(main, cur, amt)
                add_amount(main_merged_extra_money, cur, amt)
                main_targets += 1
            elif target == "original":
                add_amount(base_original, cur, amt)
                add_amount(base_merged_extra_money, cur, amt)
            else:
                lines.append({
                    "label": extra_line_label(i), "subtitle": "本次报价对应的独立居间合同",
                    "money": [{"currency": cur, "amount": amt}], "side": "卖方承担", "kind": "extra",
                })
        main_absorbed = bool(not base_comm and extra_n > 0 and main_targets == extra_n and not lines)
    elif price_mode == "buy_split":
        main_targets = 0
        for i, row in enumerate(extra, 1):
            cur = str(row.get("currency") or "").upper()
            amt = round(float(row.get("amount") or 0), 2)
            target = str(row.get("merge_target") or "none").lower()
            if target == "main":
                add_amount(main, cur, amt)
                add_amount(main_merged_extra_money, cur, amt)
                main_targets += 1
            elif target == "original":
                add_amount(base_original, cur, amt)
                add_amount(base_merged_extra_money, cur, amt)
            else:
                lines.append({
                    "label": extra_line_label(i), "subtitle": "本次报价对应的独立居间合同",
                    "money": [{"currency": cur, "amount": amt}], "side": "买方承担", "kind": "extra",
                })
        main_absorbed = bool(not base_comm and extra_n > 0 and main_targets == extra_n and not lines)
    if base_original:
        if side == "buy":
            base_label, base_subtitle, base_side, base_kind = "原单居间合同", "供需单原有居间安排", "买方承担", "original"
        elif price_mode == "sell_capped":
            base_label, base_subtitle, base_side, base_kind = "原单居间合同", "供需单原有居间安排", "卖方承担", "original"
        else:
            base_label, base_subtitle, base_side, base_kind = "居间合同金额", "居间费用由卖方承担", "卖方承担", "merged"
        if len(base_original) > 1:
            base_subtitle += " · 不同币种分别列示"
        lines.insert(0, {
            "label": base_label, "subtitle": base_subtitle,
            "money": base_original, "side": base_side, "kind": base_kind,
        })
    main_merged_extra = bool(main_merged_extra_money and not main_merged)
    show_commission = not hide_commission
    if not show_commission:
        lines = []
    expr_parts = []
    if main:
        expr_parts.append(_money_text_server(main))
    for line in lines:
        if line.get("money"):
            expr_parts.append(_money_text_server(line["money"]))
    expression = " + ".join(expr_parts) if expr_parts else "—"
    visible_comm: list[dict] = []
    for line in lines:
        visible_comm = _add_money_in_place(visible_comm, line.get("money") or [])
    total_money = _sum_money_by_currency(main, visible_comm)
    if all_buyer_rebate:
        rebate_payer = "买方承担（全部额外居间）"
    else:
        rebate_payer = "" if main_absorbed else (payer if show_rebate_side else "待确认")
    return {
        "price_mode": price_mode,
        "show_commission": show_commission,
        # Sell rebate with NO original commission becomes a single main
        # contract quotation: expose no rebate side/payer/commission wording
        # to the buyer, only the adjusted main contract amount above.
        "main_absorbed": main_absorbed,
        "rebate_side": "" if main_absorbed else (side if show_rebate_side else "pending"),
        "rebate_payer": "" if main_absorbed else rebate_payer,
        "main_money": main,
        "lines": lines,
        "commission_count": len(lines),
        "visible_commission_money": visible_comm,
        "expression": expression,
        "total_money": total_money,
        "total_text": _money_text_server(total_money),
        "price_basis": listing.get("price_basis") or "pending",
        "quantity_unit": listing.get("quantity_unit") or "台",
        "rebate_cap_money": [dict(rebate_cap)] if rebate_cap else [],
        "rebate_cap_unit": cap_unit if rebate_cap else "",
        "extra_commission_money": list(extra),
        "extra_commission_count": extra_n,
        "extra_basis": "unit" if price_mode == "sell_capped" else "",
        "seller_absorbed_money": seller_absorbed,
        "buyer_excess_money": buyer_excess,
        "main_merged": bool(main_merged),
        "main_merged_extra": main_merged_extra,
        "main_merged_extra_money": main_merged_extra_money,
        "cap_over_mode": "all_buyer" if all_buyer_rebate else "split",
        "cap_exceeded": cap_exceeded,
        "all_buyer_rebate": all_buyer_rebate,
        "_hide_commission": bool(hide_commission),
        "_hide_rebate": bool(hide_rebate),
        "_show_rebate_side": bool(show_rebate_side),
    }


def _public_pricing_clean(pricing: dict) -> dict:
    return {k: v for k, v in (pricing or {}).items() if not str(k).startswith("_")}


def share_to_dict(row: sqlite3.Row | dict, include_internal: bool = False) -> dict:
    d = dict(row)
    token = str(d.get("token") or "")
    name = str(d.get("created_by_name") or "分享人").strip() or "分享人"
    masked = _mask_phone(d.get("created_by_phone") or "")
    trace = token[:8].upper()
    try:
        pricing = json.loads(d.get("pricing_json") or "{}")
        if not isinstance(pricing, dict):
            pricing = {}
    except Exception:
        pricing = {}
    try:
        snapshot = json.loads(d.get("snapshot_json") or "{}")
        if not isinstance(snapshot, dict):
            snapshot = {}
    except Exception:
        snapshot = {}
    mode = d.get("price_mode") or "legacy"
    out = {
        "id": d.get("id"),
        "listing_id": d.get("listing_id"),
        "token": token,
        "url": f"/s/{token}",
        "allow_download": bool(d.get("allow_download")),
        "hide_commission_amount": bool(d.get("hide_commission_amount")),
        "hide_rebate_amount": bool(d.get("hide_rebate_amount")),
        "show_rebate_side": bool(d.get("show_rebate_side")),
        "expires_at": d.get("expires_at"),
        "revoked": bool(d.get("revoked")),
        "view_count": d.get("view_count", 0),
        "created_at": d.get("created_at"),
        "sharer_name": name,
        "sharer_phone_masked": masked,
        "trace_code": trace,
        "watermark_text": "分享人：" + name + " · 追溯码：" + trace,
        "is_legacy": mode == "legacy",
        "price_mode": mode,
        "status": _share_status(d),
        "pricing": _public_pricing_clean(pricing) if pricing else {},
        "formula_text": str(pricing.get("expression") or "") if pricing else "",
    }
    if include_internal:
        extra = []
        try:
            extra = json.loads(d.get("extra_commission_money") or "[]")
        except Exception:
            extra = []
        internal = snapshot.get("internal") if isinstance(snapshot.get("internal"), dict) else {}
        out.update({
            "buyer_label": d.get("buyer_label") or "",
            "extra_commission_money": extra if isinstance(extra, list) else [],
            "base_commission_money": internal.get("base_commission_money") or [],
            "base_main_money": internal.get("base_main_money") or [],
            "created_by_id": int(d.get("created_by") or 0),
        })
    return out


def get_share(conn, listing_id: int, user_id: int | None):
    """Return this user's legacy all-purpose link for a listing, if any.
    Layered customer quotes are separate rows and are returned by quote APIs."""
    if not user_id:
        return None
    r = conn.execute(
        "SELECT * FROM shares WHERE listing_id=? AND created_by=? AND price_mode='legacy' "
        "ORDER BY id DESC LIMIT 1", (listing_id, int(user_id)),
    ).fetchone()
    return dict(r) if r else None


def ensure_share(conn, listing_id: int, user: dict, days: int = 7) -> dict:
    """Get or create one token per (listing, sharer); each carries its own trace."""
    uid = int(user.get("id") or 0)
    if not uid:
        raise ValueError("分享人账号无效")
    listing_flag = conn.execute("SELECT share_blocked FROM listings WHERE id=?", (listing_id,)).fetchone()
    blocked = bool(listing_flag and listing_flag["share_blocked"])
    r = conn.execute(
        "SELECT * FROM shares WHERE listing_id=? AND created_by=? AND price_mode='legacy' "
        "ORDER BY id DESC LIMIT 1", (listing_id, uid),
    ).fetchone()
    if r:
        name = _creator_name(user)
        phone = str(user.get("phone") or "")
        if (r["created_by_name"] or "") != name or (r["created_by_phone"] or "") != phone:
            conn.execute("UPDATE shares SET created_by_name=?, created_by_phone=? WHERE id=?", (name, phone, r["id"]))
            conn.commit()
            r = conn.execute("SELECT * FROM shares WHERE id=?", (r["id"],)).fetchone()
        if blocked and not r["revoked"]:
            conn.execute("UPDATE shares SET revoked=1 WHERE id=?", (r["id"],))
            conn.commit()
            r = conn.execute("SELECT * FROM shares WHERE id=?", (r["id"],)).fetchone()
        return dict(r)
    token = secrets.token_urlsafe(10)
    while conn.execute("SELECT 1 FROM shares WHERE token=?", (token,)).fetchone():
        token = secrets.token_urlsafe(10)
    exp = (now_dt() + timedelta(days=days)).strftime("%Y-%m-%d %H:%M:%S")
    name = _creator_name(user)
    phone = str(user.get("phone") or "")
    conn.execute(
        "INSERT INTO shares(listing_id, created_by, created_by_name, created_by_phone, token, allow_download, "
        "hide_commission_amount, hide_rebate_amount, show_rebate_side, expires_at, created_at, price_mode) "
        "VALUES(?,?,?,?,?,0,1,1,1,?,?,'legacy')",
        (listing_id, uid, name, phone, token, exp, now_str()),
    )
    if blocked:
        conn.execute("UPDATE shares SET revoked=1 WHERE token=?", (token,))
    audit(conn, user, "create_share", "listing", str(listing_id), f"share_by={uid}; token={token[:8]}")
    conn.commit()
    return dict(conn.execute("SELECT * FROM shares WHERE token=?", (token,)).fetchone())


def public_listing_view(l: dict, share: dict, atts: list[dict], token: str | None) -> tuple[dict, list[dict]]:
    """Return a copy of listing with sensitive parts removed for a public share."""
    out = dict(l)
    for k in (
        "owner_id", "owner_name", "source", "info_source", "info_source_user_id",
        "deleted", "deleted_at", "deleted_by", "deleted_by_name", "seller", "buyer",
        "team_commission_money", "quote_mode", "is_featured",
        "share_blocked", "share_blocked_at", "share_blocked_by", "share_blocked_by_name",
        "can_manage", "can_delete", "can_edit_source", "share", "quotes", "matches", "_hidden",
    ):
        out.pop(k, None)
    out["buyer_profile"] = _public_buyer_profile(l.get("buyer_profile"))
    out["raw_text"] = ""  # do not leak possible contacts in raw text via public link
    out["commission_money"] = [] if share.get("hide_commission_amount") else out.get("commission_money", [])
    if l.get("direction") == "buy":
        out["commission_money"] = []
    out["rebate_money"] = [] if share.get("hide_rebate_amount") else out.get("rebate_money", [])
    if not share.get("show_rebate_side"):
        out["rebate_side"] = "pending"
    out["_hidden"] = {
        "commission_amount": bool(share.get("hide_commission_amount")),
        "rebate_amount": bool(share.get("hide_rebate_amount")),
        "raw_text": True,
    }
    atts_out = []
    for a in atts:
        cd = bool(share.get("allow_download")) and bool(a.get("allow_download", 1))
        atts_out.append(attachment_meta(a, token if token else None, cd))
    out["attachments"] = atts_out
    return out, atts_out


def _clean_buyer_label(value) -> str:
    text = " ".join(str(value or "").split())
    if len(text) > 80:
        raise ValueError("报价对象 / 买家备注不能超过 80 个字符")
    return text


def _extract_extra_money(data: dict) -> list[dict]:
    raw = data.get("extra_commission_money")
    if raw is None and data.get("extra_money") is not None:
        raw = data.get("extra_money")
    if raw is None and ("extra_currency" in data or "extra_amount" in data):
        cur = str(data.get("extra_currency") or "").strip().upper()
        try:
            amt = float(data.get("extra_amount") or 0)
        except Exception:
            raise ValueError("额外居间金额格式不正确")
        if amt != amt or amt < 0:
            raise ValueError("额外居间金额不能为负数")
        raw = [{"currency": cur, "amount": amt}] if amt > 0 else []
    if raw in (None, ""):
        raw = []
    if not isinstance(raw, list):
        raise ValueError("额外居间格式不正确，请填写多份居间列表")
    extra: list[dict] = []
    for c in raw:
        if not isinstance(c, dict):
            raise ValueError("额外居间格式不正确")
        cur = str(c.get("currency") or "").strip().upper()
        cur = {"RMB": "CNY", "人民币": "CNY", "美元": "USD", "美金": "USD", "U": "USDT", "US$": "USD", "HK$": "HKD"}.get(cur, cur)
        try:
            amt = float(c.get("amount") or 0)
        except (TypeError, ValueError):
            raise ValueError("额外居间金额格式不正确")
        if amt != amt or amt < 0:
            raise ValueError("额外居间金额不能为负数")
        if amt == 0:
            continue
        if not re.fullmatch(r"[A-Z]{2,8}", cur or ""):
            raise ValueError("额外居间币种格式不正确")
        target = str(c.get("merge_target") or "auto").strip().lower()
        if target not in ("auto", "none", "main", "original"):
            raise ValueError("额外居间合并方式不正确，请选择独立列示、并入主合同或并入原单居间")
        extra.append({
            "currency": cur,
            "amount": round(amt, 2),
            "method": str(c.get("method") or ""),
            "note": str(c.get("note") or ""),
            "merge_target": target,
        })
    if len(extra) > 20:
        raise ValueError("每份报价最多填写20份额外居间")
    return extra


def _quote_snapshot(listing: dict, atts: list[dict], mode: str, extra: list[dict],
                    hide_commission: bool, hide_rebate: bool, show_rebate_side: bool,
                    cap_over_mode: str = "split") -> tuple[dict, dict]:
    full = _public_pricing(listing, mode, extra, hide_commission, hide_rebate, show_rebate_side, cap_over_mode)
    settings = {
        "hide_commission_amount": full["_hide_commission"],
        "hide_rebate_amount": full["_hide_rebate"],
        "show_rebate_side": full["_show_rebate_side"],
    }
    pub, _ = public_listing_view(dict(listing), settings, [], None)
    pub["main_money"] = list(full["main_money"])
    pub["commission_money"] = list(full["visible_commission_money"]) if full["show_commission"] else []
    if full.get("main_absorbed"):
        pub["rebate_side"] = ""
        pub["rebate_money"] = []
    pub["attachments"] = [{
        "id": a.get("id"), "filename": a.get("filename") or "", "size": a.get("size") or 0,
        "mime": a.get("mime") or "application/octet-stream", "kind": a.get("kind") or "document",
        "description": a.get("description") or "", "created_at": a.get("created_at") or "",
        "allow_download": 1 if a.get("allow_download", 1) else 0,
    } for a in (atts or [])]
    public_pricing = _public_pricing_clean(full)
    snapshot = {
        "version": 1,
        "listing": pub,
        "pricing": public_pricing,
        "internal": {
            "base_main_money": list(listing.get("main_money") or []),
            "base_commission_money": ([] if listing.get("direction") == "buy" else list(listing.get("commission_money") or [])),
            "extra_commission_money": list(extra or []),
            "base_rebate_cap_money": list(listing.get("rebate_cap_money") or []),
            "base_rebate_side": listing.get("rebate_side") or "pending",
            "cap_over_mode": full.get("cap_over_mode") or "split",
        },
    }
    return public_pricing, snapshot


def _create_quote(conn, listing_row, user: dict, data: dict) -> dict:
    listing = listing_to_dict(listing_row)
    side = listing.get("rebate_side") or "pending"
    if side not in ("buy", "sell"):
        raise ValueError("请先确认这张供需单的居间费承担方（买返或卖返），再生成客户报价")
    buyer_label = _clean_buyer_label(data.get("buyer_label"))
    extra = _extract_extra_money(data)
    rebate_cap = _rebate_cap(listing) if side == "sell" and listing.get("direction") == "sell" else None
    raw_cap_mode = str(data.get("cap_over_mode") or "split").strip().lower()
    if raw_cap_mode not in ("split", "all_buyer"):
        raise ValueError("超过卖价可返上限时，请选择按上限分摊或全部买家返")
    if rebate_cap:
        mode = "sell_capped"
        if any(str(x.get("currency") or "").upper() != rebate_cap["currency"] for x in extra):
            raise ValueError(
                f"该供需单卖价可返上限币种为 {rebate_cap['currency']}，额外居间请选择 {rebate_cap['currency']}，不同币种不折算"
            )
        total_extra = round(sum(float(x.get("amount") or 0) for x in extra), 2)
        effective_cap_mode = "all_buyer" if raw_cap_mode == "all_buyer" and total_extra > float(rebate_cap["amount"]) + 1e-9 else "split"
    else:
        mode = "buy_split" if side == "buy" else "sell_merged"
        effective_cap_mode = "split"
    extra = _resolve_extra_targets(listing, mode, extra, rebate_cap, effective_cap_mode)
    # Sell-rebate allows any supported currency. Same-currency extra is folded
    # into the matching original commission amount; a different currency is
    # left un-converted and displayed separately. There is no FX conversion.
    allow_download = bool_int(data.get("allow_download", 0))
    hide_commission = bool_int(data.get("hide_commission_amount", 0))
    hide_rebate = bool_int(data.get("hide_rebate_amount", 0))
    show_side = bool_int(data.get("show_rebate_side", 1))
    try:
        days = int(data.get("expires_days", 7))
    except Exception:
        days = 7
    expires_at = None if days <= 0 else (now_dt() + timedelta(days=min(days, 3650))).strftime("%Y-%m-%d %H:%M:%S")
    atts = get_attachments(conn, listing["id"])
    pricing, snapshot = _quote_snapshot(listing, atts, mode, extra, bool(hide_commission), bool(hide_rebate), bool(show_side), effective_cap_mode)
    effective_hide_comm = bool(pricing.get("show_commission") is False)
    effective_hide_rebate = bool(hide_rebate and not extra)
    effective_show_side = bool(show_side or extra)
    token = secrets.token_urlsafe(12)
    while conn.execute("SELECT 1 FROM shares WHERE token=?", (token,)).fetchone():
        token = secrets.token_urlsafe(12)
    uid = int(user.get("id") or 0)
    cur = conn.execute(
        "INSERT INTO shares(listing_id, created_by, created_by_name, created_by_phone, token, allow_download, "
        "hide_commission_amount, hide_rebate_amount, show_rebate_side, expires_at, revoked, view_count, created_at, "
        "buyer_label, extra_commission_money, price_mode, pricing_json, snapshot_json) "
        "VALUES(?,?,?,?,?,?,?,?,?,?,0,0,?,?,?,?,?,?)",
        (
            listing["id"], uid, _creator_name(user), str(user.get("phone") or ""), token,
            1 if allow_download else 0, 1 if effective_hide_comm else 0, 1 if effective_hide_rebate else 0,
            1 if effective_show_side else 0, expires_at, now_str(), buyer_label,
            json.dumps(extra, ensure_ascii=False), mode,
            json.dumps(pricing, ensure_ascii=False), json.dumps(snapshot, ensure_ascii=False),
        ),
    )
    audit(conn, user, "create_quote", "listing", str(listing["id"]),
          f"quote={cur.lastrowid}; mode={mode}; buyer={buyer_label[:30]}; extra={_money_text_server(extra)}")
    conn.commit()
    return dict(conn.execute("SELECT * FROM shares WHERE id=?", (cur.lastrowid,)).fetchone())


def _list_quotes(conn, listing_id: int) -> list[dict]:
    """All quote records on one listing are visible to enabled internal accounts.
    Creator identity is kept on every record; only the creator or a superadmin
    may mutate a quote (see api_quote_update)."""
    rows = conn.execute(
        "SELECT * FROM shares WHERE listing_id=? AND price_mode!='legacy' "
        "ORDER BY created_at DESC, id DESC", (listing_id,),
    ).fetchall()
    return [share_to_dict(r, include_internal=True) for r in rows]


def _list_quotes_paged(conn, listing_id: int, q: str = "", status: str = "all",
                       sort: str = "newest", page: int = 1, page_size: int = 10,
                       paged: bool = True, creator_id: int | None = None) -> dict:
    """Server-side search/filter/sort/pagination for one listing's internal
    collaborative quote ledger. `counts` cover the current creator scope;
    `filtered_counts` additionally apply the search text."""
    rows = conn.execute(
        "SELECT * FROM shares WHERE listing_id=? AND price_mode!='legacy' "
        "ORDER BY created_at DESC, id DESC", (listing_id,),
    ).fetchall()
    now = now_dt()
    q_clean = " ".join(str(q or "").split())[:80]
    q_low = q_clean.lower()
    q_up = q_clean.upper()
    # Creator options are built from all quotes before the creator filter.
    creator_totals: dict[int, dict] = {}
    for row in rows:
        d = dict(row)
        cid = int(d.get("created_by") or 0)
        name = str(d.get("created_by_name") or "").strip() or "未命名账号"
        item = creator_totals.get(cid)
        if item is None:
            creator_totals[cid] = {"id": cid, "name": name, "count": 1}
        else:
            item["count"] += 1
    creators = sorted(creator_totals.values(), key=lambda x: (-int(x["count"]), x["name"], x["id"]))
    if creator_id is not None and int(creator_id) > 0:
        rows = [r for r in rows if int(r["created_by"] or 0) == int(creator_id)]
    counts = {"all": 0, "active": 0, "revoked": 0, "expired": 0}
    filtered_counts = {"all": 0, "active": 0, "revoked": 0, "expired": 0}
    records: list[tuple[str, dict]] = []
    for row in rows:
        d = dict(row)
        st = _share_status(d, now)
        counts["all"] += 1
        counts[st] = counts.get(st, 0) + 1
        if q_low:
            buyer = str(d.get("buyer_label") or "").lower()
            token = str(d.get("token") or "").upper()
            creator = str(d.get("created_by_name") or "").lower()
            if q_low not in buyer and q_up not in token and q_low not in creator:
                continue
        filtered_counts["all"] += 1
        filtered_counts[st] = filtered_counts.get(st, 0) + 1
        if status in ("active", "revoked", "expired") and st != status:
            continue
        records.append((st, d))
    if sort == "oldest":
        records.sort(key=lambda x: (x[1].get("created_at") or "", x[1].get("id") or 0))
    else:
        records.sort(key=lambda x: (x[1].get("created_at") or "", x[1].get("id") or 0), reverse=True)
        sort = "newest"
    total = len(records)
    if paged:
        try:
            page_size = int(page_size)
        except Exception:
            page_size = 10
        page_size = max(1, min(50, page_size))
        try:
            page = int(page)
        except Exception:
            page = 1
        pages = max(1, (total + page_size - 1) // page_size)
        page = max(1, min(page, pages))
        start = (page - 1) * page_size
        sliced = records[start:start + page_size]
    else:
        page = 1
        page_size = max(1, total)
        pages = 1
        sliced = records
    return {
        "items": [share_to_dict(d, include_internal=True) for _, d in sliced],
        "total": total, "page": page, "pages": pages, "page_size": page_size,
        "status": status, "q": q_clean, "sort": sort,
        "counts": counts, "filtered_counts": filtered_counts,
        "creators": creators, "creator_id": (int(creator_id) if creator_id and int(creator_id) > 0 else None),
    }


def _share_status(row: dict, now=None) -> str:
    if row.get("revoked"):
        return "revoked"
    if row.get("expires_at"):
        try:
            if datetime.strptime(row["expires_at"], "%Y-%m-%d %H:%M:%S") < (now or now_dt()):
                return "expired"
        except Exception:
            pass
    return "active"


def _quote_snapshot_from_row(row: dict) -> dict:
    try:
        snap = json.loads(row.get("snapshot_json") or "{}")
        if isinstance(snap, dict) and isinstance(snap.get("listing"), dict):
            return snap
    except Exception:
        pass
    return {}


def listing_card(conn, row, match_map: dict | None = None) -> dict:
    l = listing_to_dict(row) if not isinstance(row, dict) else dict(row)
    if match_map is not None:
        l["match_count"] = match_map.get(l["id"], 0)
    return l


def matches_map(conn):
    ms = get_all_matches(conn, limit=500)
    c: dict[int, int] = {}
    for m in ms:
        c[m["supply_id"]] = c.get(m["supply_id"], 0) + 1
        c[m["demand_id"]] = c.get(m["demand_id"], 0) + 1
    return c, ms


def share_valid(conn, token: str):
    row = conn.execute("SELECT * FROM shares WHERE token=?", (token,)).fetchone()
    if not row:
        return None, "分享链接不存在"
    s = dict(row)
    if s.get("revoked"):
        return None, "分享链接已关闭"
    if s.get("expires_at"):
        try:
            if datetime.strptime(s["expires_at"], "%Y-%m-%d %H:%M:%S") < now_dt():
                return None, "分享链接已过期"
        except Exception:
            pass
    return s, ""


def get_user_by_id(conn, uid):
    r = conn.execute("SELECT id, username, phone, display_name, role, is_active, created_at, last_login_at, updated_at FROM users WHERE id=?", (uid,)).fetchone()
    return dict(r) if r else None


# ---------------------------------------------------------------------------
# Auth
# ---------------------------------------------------------------------------
@app.get("/api/auth/me")
def api_auth_me():
    u = current_user()
    return jsonify(user=u)


@app.get("/api/directory/users")
@login_required
def api_directory_users():
    """Active internal accounts for 信息来源 suggestions; never exposes phones."""
    with get_db() as conn:
        rows = conn.execute(
            "SELECT id, display_name, role FROM users WHERE is_active=1 "
            "AND TRIM(COALESCE(display_name,''))!='' ORDER BY display_name COLLATE NOCASE, id"
        ).fetchall()
    items = [{"id": int(r["id"]), "display_name": _display_name(r["display_name"]), "role": r["role"] or "sales"}
             for r in rows if _display_name(r["display_name"])]
    return jsonify(items=items)


@app.post("/api/auth/login")
def api_auth_login():
    data = request.get_json(silent=True) or {}
    phone = normalize_phone(data.get("phone") or data.get("username"))
    password = data.get("password") or ""
    if not phone or not password:
        return err("请输入手机号和密码")
    if not PHONE_RE.fullmatch(phone):
        return err("请输入正确的 11 位手机号")
    with get_db() as conn:
        row = conn.execute("SELECT * FROM users WHERE phone=?", (phone,)).fetchone()
        if not row or not row["is_active"] or not check_password_hash(row["password_hash"], password):
            return err("手机号或密码错误", 401)
        session.clear()
        session.permanent = True
        session["user_id"] = row["id"]
        conn.execute("UPDATE users SET last_login_at=? WHERE id=?", (now_str(), row["id"]))
        audit(conn, dict(row), "login", "user", str(row["id"]))
        conn.commit()
        return jsonify(user=_public_user(dict(row)))


@app.post("/api/auth/logout")
def api_auth_logout():
    session.clear()
    return jsonify(ok=True)


@app.post("/api/auth/change-password")
@login_required
def api_auth_change_password():
    """Any logged-in user can change their own password after verifying it."""
    data = request.get_json(silent=True) or {}
    current = str(data.get("current_password") or "")
    new = str(data.get("new_password") or "")
    confirm = data.get("confirm_password")
    if not current or not new:
        return err("请输入当前密码和新密码")
    if confirm is not None and str(confirm) != new:
        return err("两次输入的新密码不一致")
    if len(new) < 8:
        return err("新密码至少 8 位")
    if len(new) > 128:
        return err("新密码不能超过 128 位")
    if new == current:
        return err("新密码不能与当前密码相同")
    with get_db() as conn:
        row = conn.execute("SELECT * FROM users WHERE id=?", (g.user["id"],)).fetchone()
        if not row or not row["is_active"]:
            return err("账号不存在或已停用", 404)
        if not check_password_hash(row["password_hash"], current):
            return err("当前密码不正确", 400)
        conn.execute(
            "UPDATE users SET password_hash=?, updated_at=? WHERE id=?",
            (generate_password_hash(new), now_str(), row["id"]),
        )
        audit(conn, dict(row), "change_password", "user", str(row["id"]), "self_service")
        conn.commit()
    return jsonify(ok=True, message="登录密码已修改，下次登录请使用新密码")


# ---------------------------------------------------------------------------
# Accounts (highest administrator only)
# ---------------------------------------------------------------------------
def _user_admin_item(row) -> dict:
    d = dict(row)
    phone = d.get("phone") or d.get("username") or ""
    return {
        "id": d.get("id"), "phone": phone, "display_name": d.get("display_name") or "",
        "role": d.get("role") or "sales", "is_active": bool(d.get("is_active")),
        "created_at": d.get("created_at") or "", "last_login_at": d.get("last_login_at") or "",
        "updated_at": d.get("updated_at") or "",
    }


def _account_denied():
    if (g.user.get("role") or "") != "superadmin":
        return err("只有最高管理员可以管理账号", 403)
    return None


@app.get("/api/admin/users")
@login_required
def api_admin_users():
    denied = _account_denied()
    if denied: return denied
    with get_db() as conn:
        rows = conn.execute(
            "SELECT id, username, phone, display_name, role, is_active, created_at, last_login_at, updated_at "
            "FROM users ORDER BY CASE role WHEN 'superadmin' THEN 0 ELSE 1 END, id"
        ).fetchall()
    return jsonify(
        items=[_user_admin_item(r) for r in rows],
        roles=[{"value": k, "label": ROLE_LABELS[k]} for k in MANAGED_ROLES],
        current_id=g.user.get("id"),
    )


@app.post("/api/admin/users")
@login_required
def api_admin_users_create():
    denied = _account_denied()
    if denied: return denied
    data = request.get_json(silent=True) or {}
    phone = normalize_phone(data.get("phone"))
    name = _display_name(data.get("display_name"))
    password = str(data.get("password") or "")
    role = str(data.get("role") or "sales").strip()
    if not PHONE_RE.fullmatch(phone):
        return err("请输入正确的 11 位手机号")
    if not name:
        return err("显示名称不能为空")
    if len(password) < 8:
        return err("初始密码至少 8 位")
    if role not in MANAGED_ROLES:
        return err("角色不正确")
    with get_db() as conn:
        if conn.execute("SELECT 1 FROM users WHERE phone=? OR username=?", (phone, phone)).fetchone():
            return err("该手机号已存在", 409)
        now = now_str()
        cur = conn.execute(
            "INSERT INTO users(username, phone, password_hash, display_name, role, is_active, created_at, updated_at) "
            "VALUES(?,?,?,?,?,1,?,?)",
            (phone, phone, generate_password_hash(password), name, role, now, now),
        )
        uid = cur.lastrowid
        audit(conn, g.user, "create_account", "user", str(uid), f"{phone} · {name} · {role}")
        conn.commit()
        row = conn.execute(
            "SELECT id, username, phone, display_name, role, is_active, created_at, last_login_at, updated_at "
            "FROM users WHERE id=?", (uid,)
        ).fetchone()
    return jsonify(item=_user_admin_item(row)), 201


@app.patch("/api/admin/users/<int:uid>")
@login_required
def api_admin_user_update(uid):
    denied = _account_denied()
    if denied: return denied
    data = request.get_json(silent=True) or {}
    with get_db() as conn:
        row = conn.execute("SELECT * FROM users WHERE id=?", (uid,)).fetchone()
        if not row:
            return err("账号不存在", 404)
        fields: dict = {}
        if "display_name" in data:
            name = _display_name(data.get("display_name"))
            if not name:
                return err("显示名称不能为空")
            fields["display_name"] = name
        if "role" in data and data.get("role") != row["role"]:
            if row["role"] == "superadmin":
                return err("最高管理员不能被降级")
            role = str(data.get("role") or "")
            if role not in MANAGED_ROLES:
                return err("角色不正确")
            fields["role"] = role
        if "is_active" in data:
            active = bool_int(data.get("is_active"))
            if not active and (row["role"] == "superadmin" or uid == g.user.get("id")):
                return err("最高管理员不能被停用")
            fields["is_active"] = active
        if "password" in data and str(data.get("password") or ""):
            password = str(data.get("password") or "")
            if len(password) < 8:
                return err("新密码至少 8 位")
            fields["password_hash"] = generate_password_hash(password)
        if not fields:
            return err("没有可更新的内容")
        fields["updated_at"] = now_str()
        assignments = ", ".join(f"{k}=?" for k in fields)
        conn.execute(f"UPDATE users SET {assignments} WHERE id=?", [*fields.values(), uid])
        if "display_name" in fields:
            conn.execute("UPDATE listings SET owner_name=?, source=? WHERE owner_id=?",
                         (_creator_name({"display_name": fields["display_name"]}), _creator_name({"display_name": fields["display_name"]}), uid))
            # A linked 信息来源 account keeps its permission by account ID; refresh
            # the visible name so it follows the account's current display name.
            conn.execute("UPDATE listings SET info_source=? WHERE info_source_user_id=?",
                         (_display_name(fields["display_name"]), uid))
        changed = [k for k in fields if k not in ("password_hash", "updated_at")]
        if "password_hash" in fields: changed.append("password")
        audit(conn, g.user, "update_account", "user", str(uid), ",".join(changed))
        conn.commit()
        fresh = conn.execute(
            "SELECT id, username, phone, display_name, role, is_active, created_at, last_login_at, updated_at "
            "FROM users WHERE id=?", (uid,)
        ).fetchone()
    return jsonify(item=_user_admin_item(fresh), user=_public_user(dict(fresh)) if uid == g.user.get("id") else None)


# ---------------------------------------------------------------------------
# Android app update manifest
# ---------------------------------------------------------------------------
APP_UPDATE_PATH = BASE_DIR / "app_update.json"


def _read_app_update() -> dict:
    try:
        data = json.loads(APP_UPDATE_PATH.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {"native": {}, "hot": {}}
    except Exception:
        return {"native": {}, "hot": {}}


@app.get("/api/app/update")
def api_app_update():
    """Public, no-store manifest consumed by the installed Android app.

    `native` is an installable APK release. `hot` is allow-listed display copy
    (never code), applied immediately after the person confirms the notes.
    """
    payload = _read_app_update()
    payload.setdefault("native", {})
    payload.setdefault("hot", {})
    response = jsonify(payload)
    response.headers["Cache-Control"] = "no-store, max-age=0"
    return response


@app.put("/api/app/update")
@login_required
def api_app_update_publish():
    if not _is_admin():
        return err("无权限", 403)
    data = request.get_json(silent=True)
    if not isinstance(data, dict) or not isinstance(data.get("native", {}), dict) or not isinstance(data.get("hot", {}), dict):
        return err("更新配置格式不正确")
    payload = {"native": data.get("native") or {}, "hot": data.get("hot") or {}}
    try:
        tmp = APP_UPDATE_PATH.with_suffix(".json.tmp")
        tmp.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
        os.replace(tmp, APP_UPDATE_PATH)
    except Exception as exc:
        return err(f"保存更新配置失败：{exc}", 500)
    with get_db() as conn:
        audit(conn, g.user, "publish_app_update", "app_update",
              str(payload.get("native", {}).get("version_name") or ""),
              str(payload.get("hot", {}).get("version") or ""))
        conn.commit()
    return jsonify(ok=True, update=payload)


# ---------------------------------------------------------------------------
# Dashboard / settings / models
# ---------------------------------------------------------------------------
@app.get("/api/dashboard")
@login_required
def api_dashboard():
    with get_db() as conn:
        rows = conn.execute("SELECT * FROM listings WHERE deleted=0").fetchall()
        lists = [listing_to_dict(r) for r in rows]
        cmap, ms = matches_map(conn)
        active = [x for x in lists if x["status"] not in ("closed", "expired")]
        today = today_str()
        today_new = sum(1 for x in active if (x["created_at"] or "").startswith(today))
        top = sorted(active, key=lambda x: (-cmap.get(x["id"], 0), -(x["id"] or 0)))[:5]
        for x in top:
            x["match_count"] = cmap.get(x["id"], 0)
        return jsonify({
            "total": len(active), "sell": sum(1 for x in active if x["direction"] == "sell"),
            "buy": sum(1 for x in active if x["direction"] == "buy"),
            "today_new": today_new, "pending_review": sum(1 for x in active if x["status"] == "pending"),
            "pending_matches": len(ms), "matches_high": sum(1 for m in ms if m["score"] >= 85),
            "pending_deletions": conn.execute("SELECT COUNT(*) FROM listings WHERE deleted=1").fetchone()[0],
            "top_listings": top,
        })


@app.get("/api/models")
@login_required
def api_models():
    with get_db() as conn:
        models = get_models(conn)
        for m in models:
            m["usage_count"] = conn.execute(
                "SELECT COUNT(*) c FROM listings WHERE deleted=0 AND gpu_model=?", (m["name"],)
            ).fetchone()["c"]
        return jsonify(items=models)


@app.post("/api/models")
@login_required
def api_models_create():
    denied = _model_write_denied()
    if denied:
        return denied
    data = request.get_json(silent=True) or {}
    name = str(data.get("name") or "").strip()
    if not name:
        return err("型号名称不能为空")
    category = str(data.get("category") or "GPU 服务器").strip()
    unit = str(data.get("unit") or ("张" if "显卡" in category else "台")).strip()
    aliases = as_list(data.get("aliases"))
    try:
        sort_order = int(data.get("sort_order") or 100)
    except Exception:
        sort_order = 100
    with get_db() as conn:
        if conn.execute("SELECT 1 FROM models WHERE lower(name)=lower(?)", (name,)).fetchone():
            return err("型号已存在")
        cur = conn.execute(
            "INSERT INTO models(name, category, aliases, unit, active, sort_order, created_at) VALUES(?,?,?,?,1,?,?)",
            (name, category, json.dumps(aliases, ensure_ascii=False), unit, sort_order, now_str()),
        )
        audit(conn, g.user, "create_model", "model", str(cur.lastrowid), name)
        conn.commit()
        mid = cur.lastrowid
        m = dict(conn.execute("SELECT * FROM models WHERE id=?", (mid,)).fetchone())
        m["aliases"] = json.loads(m["aliases"] or "[]")
        return jsonify(item=m), 201


@app.patch("/api/models/<int:mid>")
@login_required
def api_models_update(mid):
    denied = _model_write_denied()
    if denied:
        return denied
    data = request.get_json(silent=True) or {}
    with get_db() as conn:
        row = conn.execute("SELECT * FROM models WHERE id=?", (mid,)).fetchone()
        if not row:
            return err("型号不存在", 404)
        fields = {}
        if "name" in data and str(data["name"]).strip():
            fields["name"] = str(data["name"]).strip()
        if "category" in data:
            fields["category"] = str(data.get("category") or "GPU 服务器").strip()
        if "aliases" in data:
            fields["aliases"] = json.dumps(as_list(data["aliases"]), ensure_ascii=False)
        if "unit" in data:
            fields["unit"] = str(data["unit"] or "台").strip()
        if "active" in data:
            fields["active"] = bool_int(data["active"])
        if "sort_order" in data:
            try:
                fields["sort_order"] = int(data["sort_order"])
            except Exception:
                pass
        if fields:
            conn.execute("UPDATE models SET " + ",".join(f"{k}=?" for k in fields) + " WHERE id=?",
                         list(fields.values()) + [mid])
            audit(conn, g.user, "update_model", "model", str(mid))
            conn.commit()
        m = dict(conn.execute("SELECT * FROM models WHERE id=?", (mid,)).fetchone())
        m["aliases"] = json.loads(m["aliases"] or "[]")
        return jsonify(item=m)


# ---------------------------------------------------------------------------
# Listings
# ---------------------------------------------------------------------------
@app.post("/api/intake/parse")
@login_required
def api_intake_parse():
    data = request.get_json(silent=True) or {}
    text = (data.get("text") or "").strip()
    if not text:
        return err("请粘贴原始消息")
    with get_db() as conn:
        models = get_models(conn)
    parsed = parse_message(text, models)
    parsed["owner_name"] = _creator_name(g.user)
    return jsonify(parsed=parsed, source_text=text)


@app.post("/api/config-sheet/recognize")
@login_required
def api_config_sheet_recognize():
    """OCR an uploaded configuration screenshot into an editable draft."""
    f = request.files.get("image") or request.files.get("file")
    if f is None:
        files = request.files.getlist("files")
        f = files[0] if files else None
    if f is None or not (f.filename or "").strip():
        return err("请选择配置单图片")
    ext = Path(f.filename).suffix.lower()
    if ext not in (".jpg", ".jpeg", ".png", ".webp", ".bmp"):
        return err("仅支持 JPG / PNG / WEBP / BMP 配置单图片", 400)
    fd, tmp_name = tempfile.mkstemp(prefix="bidmart-cfg-", suffix=ext)
    total = 0
    try:
        with os.fdopen(fd, "wb") as out:
            while True:
                chunk = f.stream.read(1024 * 1024)
                if not chunk:
                    break
                total += len(chunk)
                if total > 10 * 1024 * 1024:
                    raise ValueError("配置单图片不能超过 10MB")
                out.write(chunk)
        result = recognize_config_image(Path(tmp_name))
    except ValueError as exc:
        return err(str(exc), 400)
    except RuntimeError as exc:
        return err(str(exc), 503)
    except Exception as exc:
        return err(f"配置单识别失败：{exc}", 500)
    finally:
        try:
            Path(tmp_name).unlink(missing_ok=True)
        except Exception:
            pass
    return jsonify(result)


@app.get("/api/listings")
@login_required
def api_listings():
    args = request.args
    q = (args.get("q") or "").strip().lower()
    direction = args.get("direction", "all")
    model_sel = [x for x in (args.get("model") or "").split(",") if x]
    currency_sel = [x.upper() for x in (args.get("currency") or "").split(",") if x]
    combo = args.get("combo") == "1"
    loc = args.get("location") or ""
    rebate = args.get("rebate") or ""
    status_sel = args.get("status") or ""
    sort = args.get("sort") or "smart"
    with get_db() as conn:
        rows = conn.execute("SELECT * FROM listings WHERE deleted=0").fetchall()
        all_items = [listing_to_dict(r) for r in rows]
        for x in all_items:
            x["can_manage"] = _can_manage_listing(g.user, x)
            x["can_delete"] = _can_delete_listing(g.user, x)
            x["can_edit_source"] = _can_change_listing_source(g.user, x)
        cmap, _ = matches_map(conn)
        total_all = len(all_items)
        sell_all = sum(1 for x in all_items if x["direction"] == "sell")
        buy_all = sum(1 for x in all_items if x["direction"] == "buy")
        items = all_items
        if q:
            def hay(x):
                return " ".join(str(x.get(k) or "") for k in (
                    "code", "title", "brand", "gpu_model", "spec", "raw_text",
                ))
            items = [x for x in items if q in hay(x).lower()]
        if direction in ("sell", "buy"):
            items = [x for x in items if x["direction"] == direction]
        if model_sel:
            items = [x for x in items if x["gpu_model"] in model_sel]
        if currency_sel:
            def has_cur(x):
                for f in ("main_money", "commission_money", "cap_money"):
                    for c in x.get(f) or []:
                        if (c.get("currency") or "").upper() in currency_sel:
                            return True
                return False
            items = [x for x in items if has_cur(x)]
        if combo:
            items = [x for x in items if len(x.get("main_money") or []) > 1]
        if loc in ("domestic", "overseas", "pending"):
            items = [x for x in items if x["trade_location_type"] == loc]
        if rebate in ("buy", "sell"):
            items = [x for x in items if x["rebate_side"] == rebate]
        if status_sel:
            items = [x for x in items if x["status"] == status_sel]
        for x in items:
            x["match_count"] = cmap.get(x["id"], 0)
        if sort == "new":
            items.sort(key=lambda x: (x["created_at"] or "", x["id"]), reverse=True)
        elif sort == "model":
            items.sort(key=lambda x: (x.get("gpu_model") or "", -x["id"]))
        elif sort == "match":
            items.sort(key=lambda x: (-x.get("match_count", 0), -(x["id"] or 0)))
        else:
            items.sort(key=lambda x: (
                -(1 if x.get("is_featured") else 0),
                -x.get("match_count", 0),
                -(x["id"] or 0),
            ))
        return jsonify(items=items, total=len(items), facets={"all": total_all, "sell": sell_all, "buy": buy_all})


@app.get("/api/listings/export.csv")
@login_required
def api_listings_export():
    with get_db() as conn:
        rows = conn.execute("SELECT * FROM listings WHERE deleted=0 ORDER BY id DESC").fetchall()
    buf = io.StringIO()
    w = csv.writer(buf)
    w.writerow(["编号", "方向", "状态", "重点推荐", "供货类型", "供货周期", "标题", "品牌", "GPU型号", "规格", "CX硬件", "数量", "主合同金额", "原单居间合同金额", "居间费承担方", "交易地", "可交易时间", "卖方特别备注", "负责人", "创建时间"])
    def mt(ls): return " + ".join(f"{c.get('currency')} {c.get('amount')}" for c in (ls or []))
    for r in rows:
        x = listing_to_dict(r)
        w.writerow([
            x["code"], "出售" if x["direction"] == "sell" else "采购", x["status"],
            "是" if x.get("is_featured") else "否",
            ({ "spot": "现货", "futures": "期货" }.get(x.get("supply_type"), "") if x["direction"] == "sell" else ""),
            (x.get("supply_cycle") or "" if x["direction"] == "sell" and x.get("supply_type") == "futures" else ""),
            x["title"],
            x["brand"], x["gpu_model"], x["spec"], cx_label(x.get("cx_version")) or "待确认",
            x["quantity"], mt(x["main_money"]),
            mt(x["commission_money"]),
            {"buy": "买方承担", "sell": "卖方承担", "none": "无居间费"}.get(x["rebate_side"], "待确认"),
            x.get("trade_location") or _compose_legacy_location(x),
            schedule_text(x, " / "),
            "；".join(x.get("sale_notes") or []) if x["direction"] == "sell" else "",
            x["owner_name"], x["created_at"],
        ])
    data = "\ufeff" + buf.getvalue()
    return Response(data, mimetype="text/csv; charset=utf-8",
                    headers={"Content-Disposition": "attachment; filename=bidmart-listings.csv"})


@app.post("/api/listings")
@login_required
def api_listings_create():
    data = request.get_json(silent=True) or {}
    with get_db() as conn:
        vals = normalize_listing_payload(data, conn)
        buy_error = apply_buy_listing_semantics(vals)
        if buy_error:
            return err(buy_error, 400)
        if vals.get("direction") == "sell":
            vals["buyer_profile"] = json.dumps({})
        if len(str(vals.get("info_source") or "")) > 200:
            return err("供需信息来源不能超过 200 个字符")
        try:
            source_uid, _source_state = _resolve_info_source_user(
                conn, vals.get("info_source"), data.get("info_source_user_id")
            )
        except ValueError as exc:
            return err(str(exc), 400)
        vals["info_source_user_id"] = source_uid
        if source_uid:
            acc = conn.execute("SELECT display_name FROM users WHERE id=?", (source_uid,)).fetchone()
            if acc:
                vals["info_source"] = _display_name(acc["display_name"])
        sync_trade_location(vals)
        supply_error = validate_supply_fields(vals)
        if supply_error:
            return err(supply_error)
        if "direction" not in vals:
            return err("缺少供需方向")
        if not vals.get("title"):
            vals["title"] = " ".join(x for x in [vals.get("brand", ""), vals.get("gpu_model", ""), vals.get("spec", "")] if x) or "待确认型号"
        if "status" not in vals:
            vals["status"] = "pending"
        code = make_listing_code(conn, vals["direction"])
        now = now_str()
        vals["code"] = code
        vals["owner_id"] = g.user["id"]
        vals["owner_name"] = _creator_name(g.user)
        vals["source"] = vals["owner_name"]
        vals["created_at"] = now
        vals["updated_at"] = now
        # use only actual columns
        cols = list(vals.keys())
        cur = conn.execute(f"INSERT INTO listings({','.join(cols)}) VALUES({','.join('?' for _ in cols)})", [vals[c] for c in cols])
        lid = cur.lastrowid
        audit(conn, g.user, "create_listing", "listing", code)
        conn.commit()
        row = conn.execute("SELECT * FROM listings WHERE id=?", (lid,)).fetchone()
        return jsonify(item=listing_to_dict(row)), 201


@app.get("/api/listings/<int:lid>")
@login_required
def api_listing_detail(lid):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=0", (lid,)).fetchone()
        if not row:
            return err("供需单不存在", 404)
        l = listing_to_dict(row)
        l["can_manage"] = _can_manage_listing(g.user, row)
        l["can_delete"] = _can_delete_listing(g.user, row)
        l["can_edit_source"] = _can_change_listing_source(g.user, row)
        atts = get_attachments(conn, lid)
        l["attachments"] = [attachment_meta(a) for a in atts]
        ms = get_all_matches(conn, [l], limit=20, min_score=30)
        l["matches"] = ms
        l["match_count"] = len(ms)
        s = get_share(conn, lid, g.user["id"])
        l["share"] = share_to_dict(s, include_internal=True) if s else None
        l["quotes"] = _list_quotes(conn, lid)
        return jsonify(item=l)


@app.patch("/api/listings/<int:lid>")
@login_required
def api_listing_update(lid):
    data = request.get_json(silent=True) or {}
    with get_db() as conn:
        row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=0", (lid,)).fetchone()
        if not row:
            return err("供需单不存在", 404)
        if not _can_manage_listing(g.user, row):
            return _listing_forbidden()
        vals = normalize_listing_payload(data, conn)
        buy_error = apply_buy_listing_semantics(vals, dict(row))
        if buy_error:
            return err(buy_error, 400)
        if vals.get("direction") == "sell":
            vals["buyer_profile"] = json.dumps({})
        if len(str(vals.get("info_source") or "")) > 200:
            return err("供需信息来源不能超过 200 个字符")
        current_uid = row["info_source_user_id"]
        current_uid_int = int(current_uid) if current_uid is not None else None
        old_key = _normalize_account_name(row["info_source"])
        new_key = _normalize_account_name(vals.get("info_source")) if "info_source" in vals else old_key
        source_text_changed = "info_source" in data and new_key != old_key
        selected_present = "info_source_user_id" in data
        try:
            selected_uid = int(data.get("info_source_user_id")) if data.get("info_source_user_id") not in (None, "", 0, "0") else None
        except Exception:
            return err("所选内部账号编号不正确", 400)
        source_selected_changed = selected_present and selected_uid != current_uid_int
        if (source_text_changed or source_selected_changed) and not _can_change_listing_source(g.user, row):
            return err("无权限：只有建立人或管理员可以更换供需信息来源及协同编辑账号", 403)
        if source_text_changed or source_selected_changed:
            try:
                source_uid, _source_state = _resolve_info_source_user(
                    conn, vals.get("info_source", row["info_source"]),
                    selected_uid if selected_present else None,
                    current_uid=current_uid_int, current_text=row["info_source"],
                )
            except ValueError as exc:
                return err(str(exc), 400)
            vals["info_source_user_id"] = source_uid
            if source_uid:
                acc = conn.execute("SELECT display_name FROM users WHERE id=?", (source_uid,)).fetchone()
                if acc:
                    vals["info_source"] = _display_name(acc["display_name"])
        elif "info_source" in vals:
            # Collaborators keep their existing source untouched when editing
            # other fields; don't rewrite display text just because a form sent
            # the unchanged value back.
            vals.pop("info_source", None)
        sync_trade_location(vals, dict(row))
        supply_error = validate_supply_fields(vals, dict(row))
        if supply_error:
            return err(supply_error)
        vals.pop("code", None)
        vals.pop("source", None)  # 来源始终由创建人显示名决定，客户端不能覆盖
        if vals:
            vals["updated_at"] = now_str()
            conn.execute("UPDATE listings SET " + ",".join(f"{k}=?" for k in vals) + " WHERE id=?",
                         list(vals.values()) + [lid])
            audit(conn, g.user, "update_listing", "listing", str(lid), ",".join(vals.keys()))
            conn.commit()
        fresh = conn.execute("SELECT * FROM listings WHERE id=?", (lid,)).fetchone()
        out = listing_to_dict(fresh)
        out["can_manage"] = _can_manage_listing(g.user, fresh)
        out["can_delete"] = _can_delete_listing(g.user, fresh)
        out["can_edit_source"] = _can_change_listing_source(g.user, fresh)
        return jsonify(item=out)


@app.delete("/api/listings/<int:lid>")
@login_required
def api_listing_delete(lid):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=0", (lid,)).fetchone()
        if not row:
            return err("供需单不存在", 404)
        if not _can_delete_listing(g.user, row):
            return _listing_forbidden()
        now = now_str()
        name = _creator_name(g.user)
        # User-facing delete is only a reversible visibility removal. Files,
        # shares and related rows stay intact until an administrator performs
        # the second confirmation in the deletion-management page.
        conn.execute(
            "UPDATE listings SET deleted=1, deleted_at=?, deleted_by=?, deleted_by_name=?, updated_at=? WHERE id=?",
            (now, g.user["id"], name, now, lid),
        )
        audit(conn, g.user, "request_delete_listing", "listing", str(lid), f"{row['code']} · 已从盘面隐藏，待管理员二次确认清除")
        conn.commit()
        impact = _deletion_impact(conn, conn.execute("SELECT * FROM listings WHERE id=?", (lid,)).fetchone())
        return jsonify(ok=True, removed=True, permanently_deleted=False, pending_deletion=impact,
                       message="供需单已从盘面移除，等待管理员在删除管理页二次确认后彻底清除")


@app.get("/api/admin/deletions")
@login_required
def api_admin_deletions():
    denied = _deletion_admin_denied()
    if denied:
        return denied
    with get_db() as conn:
        rows = conn.execute(
            "SELECT * FROM listings WHERE deleted=1 ORDER BY COALESCE(NULLIF(deleted_at,''),updated_at) DESC, id DESC"
        ).fetchall()
        items = [_deletion_impact(conn, row) for row in rows]
    return jsonify(items=items, total=len(items))


@app.post("/api/admin/deletions/<int:lid>/restore")
@login_required
def api_admin_deletion_restore(lid):
    denied = _deletion_admin_denied()
    if denied:
        return denied
    with get_db() as conn:
        row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=1", (lid,)).fetchone()
        if not row:
            return err("删除申请不存在", 404)
        conn.execute(
            "UPDATE listings SET deleted=0, deleted_at='', deleted_by=NULL, deleted_by_name='', updated_at=? WHERE id=?",
            (now_str(), lid),
        )
        audit(conn, g.user, "restore_deleted_listing", "listing", str(lid), f"{row['code']} · 管理员恢复显示")
        conn.commit()
    return jsonify(ok=True, restored=True, id=lid, code=row["code"])


@app.post("/api/admin/deletions/<int:lid>/purge")
@login_required
def api_admin_deletion_purge(lid):
    denied = _deletion_admin_denied()
    if denied:
        return denied
    data = request.get_json(silent=True) or {}
    with get_db() as conn:
        row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=1", (lid,)).fetchone()
        if not row:
            return err("删除申请不存在", 404)
        code = str(row["code"] or "")
        confirm = str(data.get("confirm") or "").strip()
        if not confirm or confirm.upper() != code.upper():
            return err("请输入准确的供需单编号进行二次确认", 400)
        try:
            result = purge_listing(conn, lid, UPLOAD_DIR)
        except Exception as exc:
            return err(f"彻底删除失败：{exc}", 500)
        if result is None:
            return err("删除申请不存在", 404)
    return jsonify(ok=True, permanently_deleted=True, deleted=result, message="供需单及全部关联数据已彻底删除，无法恢复")


@app.get("/api/admin/shares")
@login_required
def api_admin_shares():
    """All share/trace records for administrators, with trace-code search."""
    denied = _deletion_admin_denied()
    if denied:
        return denied
    q = str(request.args.get("q") or "").strip().lower()
    status_filter = str(request.args.get("status") or "").strip().lower()
    with get_db() as conn:
        rows = conn.execute(
            "SELECT s.*, l.code AS listing_code, l.title AS listing_title, l.direction AS listing_direction, "
            "l.owner_name AS listing_owner, l.deleted AS listing_deleted, "
            "l.share_blocked AS listing_share_blocked, l.share_blocked_at, l.share_blocked_by_name "
            "FROM shares s LEFT JOIN listings l ON l.id=s.listing_id "
            "ORDER BY s.created_at DESC, s.id DESC"
        ).fetchall()
        now = now_dt()
        all_items = []
        for row in rows:
            d = dict(row)
            base = share_to_dict(d, include_internal=True)
            status = _share_status(d, now)
            expired = status == "expired"
            item = {
                **base, "id": d.get("id"), "listing_id": d.get("listing_id"),
                "listing_code": d.get("listing_code") or "", "listing_title": d.get("listing_title") or "",
                "listing_direction": d.get("listing_direction") or "", "listing_owner": d.get("listing_owner") or "",
                "listing_deleted": bool(d.get("listing_deleted")), "sharer_phone": d.get("created_by_phone") or "",
                "listing_share_blocked": bool(d.get("listing_share_blocked")),
                "share_blocked_at": d.get("share_blocked_at") or "",
                "share_blocked_by_name": d.get("share_blocked_by_name") or "",
                "status": status, "is_expired": expired,
            }
            all_items.append(item)
        summary = {
            "total": len(all_items),
            "active": sum(1 for x in all_items if x["status"] == "active"),
            "revoked": sum(1 for x in all_items if x["status"] == "revoked"),
            "expired": sum(1 for x in all_items if x["status"] == "expired"),
            "views": sum(int(x.get("view_count") or 0) for x in all_items),
            "blocked_listings": len({x["listing_id"] for x in all_items if x.get("listing_share_blocked")}),
        }
        items = all_items
        if q:
            def hay(x):
                return " ".join(str(x.get(k) or "") for k in (
                    "trace_code", "token", "sharer_name", "sharer_phone", "sharer_phone_masked",
                    "listing_code", "listing_title", "listing_owner", "buyer_label", "price_mode", "formula_text",
                )).lower()
            items = [x for x in items if q in hay(x)]
        if status_filter in ("active", "revoked", "expired"):
            items = [x for x in items if x["status"] == status_filter]
    return jsonify(items=items, total=len(items), summary=summary, q=q, status=status_filter)


@app.post("/api/admin/shares/listing/<int:lid>/force-close")
@login_required
def api_admin_force_close_listing_shares(lid):
    """Administrator force-closes sharing for one listing and revokes all its links."""
    denied = _deletion_admin_denied()
    if denied:
        return denied
    with get_db() as conn:
        row = conn.execute("SELECT * FROM listings WHERE id=?", (lid,)).fetchone()
        if not row:
            return err("供需单不存在", 404)
        shares = conn.execute("SELECT id, revoked FROM shares WHERE listing_id=?", (lid,)).fetchall()
        newly_revoked = sum(1 for s in shares if not s["revoked"])
        now = now_str()
        conn.execute("UPDATE shares SET revoked=1 WHERE listing_id=?", (lid,))
        already = bool(row["share_blocked"])
        if not already:
            conn.execute(
                "UPDATE listings SET share_blocked=1, share_blocked_at=?, share_blocked_by=?, share_blocked_by_name=? WHERE id=?",
                (now, g.user["id"], _creator_name(g.user), lid),
            )
        if not already or newly_revoked:
            audit(conn, g.user, "force_close_listing_shares", "listing", str(lid),
                  f"{row['code']} · 强制关闭分享；撤销 {newly_revoked} 条有效链接，共 {len(shares)} 条")
        conn.commit()
    return jsonify(ok=True, share_blocked=True, listing_id=lid, code=row["code"],
                   revoked=newly_revoked, total_shares=len(shares), already_blocked=already,
                   message="已强制关闭该供需单的全部分享，原有链接立即失效")


@app.post("/api/admin/shares/listing/<int:lid>/release")
@login_required
def api_admin_release_listing_shares(lid):
    """Lift the block; old links stay revoked and owners may create new ones."""
    denied = _deletion_admin_denied()
    if denied:
        return denied
    with get_db() as conn:
        row = conn.execute("SELECT * FROM listings WHERE id=?", (lid,)).fetchone()
        if not row:
            return err("供需单不存在", 404)
        was_blocked = bool(row["share_blocked"])
        if was_blocked:
            conn.execute(
                "UPDATE listings SET share_blocked=0, share_blocked_at='', share_blocked_by=NULL, share_blocked_by_name='' WHERE id=?",
                (lid,),
            )
            audit(conn, g.user, "release_listing_shares", "listing", str(lid),
                  f"{row['code']} · 解除强制关闭；旧链接保持已撤销，可由用户重新生成")
            conn.commit()
    return jsonify(ok=True, share_blocked=False, listing_id=lid, code=row["code"],
                   message="已解除强制关闭；原有已撤销链接不会自动恢复，用户可重新启用分享")


@app.get("/api/matches")
@login_required
def api_matches():
    with get_db() as conn:
        ms = get_all_matches(conn, limit=100, min_score=45)
        return jsonify(items=ms, total=len(ms))


@app.get("/api/listings/<int:lid>/matches")
@login_required
def api_listing_matches(lid):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=0", (lid,)).fetchone()
        if not row:
            return err("供需单不存在", 404)
        ms = get_all_matches(conn, [listing_to_dict(row)], limit=50, min_score=30)
        return jsonify(items=ms, total=len(ms))


# ---------------------------------------------------------------------------
# Attachments
# ---------------------------------------------------------------------------
def _clean_attachment_description(value) -> str:
    text = str(value or "").replace("\r\n", "\n").replace("\r", "\n").strip()
    if len(text) > 300:
        raise ValueError("附件说明不能超过 300 个字符")
    return text


def _save_upload(f, listing_id: int, uid: int, allow_download: int = 1, description: str = ""):
    filename = (f.filename or "file").replace("\\", "/").rsplit("/", 1)[-1].strip() or "file"
    filename = "".join(ch for ch in filename if ord(ch) >= 32).strip()[:180] or "file"
    ext = Path(filename).suffix.lower()
    if ext not in ALLOWED_EXTENSIONS:
        raise ValueError("不支持的文件类型: " + ext)
    stored = secrets.token_hex(16) + ext
    path = UPLOAD_DIR / stored
    UPLOAD_DIR.mkdir(parents=True, exist_ok=True)
    f.save(str(path))
    size = path.stat().st_size
    if size == 0:
        path.unlink(missing_ok=True)
        raise ValueError("文件为空")
    if ext in (".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp"):
        if size > 10 * 1024 * 1024:
            path.unlink(missing_ok=True); raise ValueError("图片不能超过 10MB")
    elif ext in (".mp4", ".mov", ".webm", ".mkv"):
        if size > 200 * 1024 * 1024:
            path.unlink(missing_ok=True); raise ValueError("视频不能超过 200MB")
    elif size > 30 * 1024 * 1024:
        path.unlink(missing_ok=True); raise ValueError("文档不能超过 30MB")
    mime = f.mimetype or "application/octet-stream"
    if ext in (".jpg", ".jpeg"):
        mime = "image/jpeg"; kind = "image"
    elif ext == ".png":
        mime = "image/png"; kind = "image"
    elif ext == ".webp":
        mime = "image/webp"; kind = "image"
    elif ext in (".mp4", ".mov", ".webm", ".mkv"):
        mime = "video/mp4" if ext == ".mp4" else "video/" + ext[1:]
        kind = "video"
    elif ext == ".pdf":
        mime = "application/pdf"; kind = "document"
    elif ext == ".docx":
        mime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"; kind = "document"
    elif ext == ".xlsx":
        mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"; kind = "document"
    else:
        kind = "document"
    with get_db() as conn:
        cur = conn.execute(
            "INSERT INTO attachments(listing_id, filename, stored_name, mime, size, kind, description, allow_download, uploaded_by, created_at) VALUES(?,?,?,?,?,?,?,?,?,?)",
            (listing_id, filename, stored, mime, size, kind, description, allow_download, uid, now_str()),
        )
        conn.commit()
        return cur.lastrowid


@app.post("/api/listings/<int:lid>/attachments")
@login_required
def api_attachments_upload(lid):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=0", (lid,)).fetchone()
        if not row:
            return err("供需单不存在", 404)
        if not _can_manage_listing(g.user, row):
            return _listing_forbidden()
    files = request.files.getlist("files") or request.files.getlist("file")
    if not files:
        return err("没有收到文件")
    raw_descs = request.form.getlist("descriptions")
    single_desc = request.form.get("description") or ""
    try:
        descriptions = []
        for idx in range(len(files)):
            raw = raw_descs[idx] if idx < len(raw_descs) else (single_desc if len(files) == 1 else "")
            descriptions.append(_clean_attachment_description(raw))
    except ValueError as e:
        return err(str(e), 400)
    created = []
    try:
        for f, desc in zip(files, descriptions):
            aid = _save_upload(f, lid, g.user["id"], 1, desc)
            created.append(aid)
    except ValueError as e:
        return err(str(e), 400)
    with get_db() as conn:
        atts = [attachment_meta(dict(conn.execute("SELECT * FROM attachments WHERE id=?", (aid,)).fetchone())) for aid in created]
        audit(conn, g.user, "upload_attachment", "listing", str(lid), ",".join(str(x) for x in created))
        conn.commit()
    return jsonify(items=atts), 201


@app.patch("/api/attachments/<int:aid>")
@login_required
def api_attachment_update(aid):
    data = request.get_json(silent=True) or {}
    if "description" not in data:
        return err("缺少附件说明字段")
    try:
        description = _clean_attachment_description(data.get("description"))
    except ValueError as e:
        return err(str(e), 400)
    with get_db() as conn:
        row = conn.execute(
            "SELECT a.*, l.owner_id AS listing_owner_id, l.info_source_user_id AS listing_source_user_id "
            "FROM attachments a "
            "JOIN listings l ON l.id=a.listing_id WHERE a.id=? AND a.deleted=0 AND l.deleted=0",
            (aid,),
        ).fetchone()
        if not row:
            return err("附件不存在", 404)
        if not _can_manage_listing(g.user, {"owner_id": row["listing_owner_id"], "info_source_user_id": row["listing_source_user_id"]}):
            return _listing_forbidden()
        conn.execute("UPDATE attachments SET description=? WHERE id=?", (description, aid))
        audit(conn, g.user, "update_attachment_description", "attachment", str(aid), row["filename"])
        conn.commit()
        fresh = dict(conn.execute("SELECT * FROM attachments WHERE id=?", (aid,)).fetchone())
    return jsonify(ok=True, attachment=attachment_meta(fresh))


@app.delete("/api/attachments/<int:aid>")
@login_required
def api_attachment_delete(aid):
    with get_db() as conn:
        row = conn.execute(
            "SELECT a.*, l.owner_id AS listing_owner_id, l.info_source_user_id AS listing_source_user_id "
            "FROM attachments a "
            "JOIN listings l ON l.id=a.listing_id WHERE a.id=? AND a.deleted=0 AND l.deleted=0",
            (aid,),
        ).fetchone()
        if not row:
            return err("附件不存在", 404)
        if not _can_manage_listing(g.user, {"owner_id": row["listing_owner_id"], "info_source_user_id": row["listing_source_user_id"]}):
            return _listing_forbidden()
        conn.execute("UPDATE attachments SET deleted=1 WHERE id=?", (aid,))
        audit(conn, g.user, "delete_attachment", "attachment", str(aid), row["filename"])
        conn.commit()
    return jsonify(ok=True)


def _send_attachment(row, as_attachment: bool):
    path = UPLOAD_DIR / row["stored_name"]
    if not path.exists():
        return err("文件不存在", 404)
    return send_file(str(path), mimetype=row.get("mime") or "application/octet-stream",
                     as_attachment=as_attachment, download_name=row["filename"], conditional=True, max_age=0)


@app.get("/api/attachments/<int:aid>")
@login_required
def api_attachment_get(aid):
    inline = request.args.get("inline") == "1"
    with get_db() as conn:
        row = conn.execute(
            "SELECT a.* FROM attachments a JOIN listings l ON l.id=a.listing_id "
            "WHERE a.id=? AND a.deleted=0 AND l.deleted=0", (aid,),
        ).fetchone()
        if not row:
            return err("附件不存在", 404)
        if not row["allow_download"]:
            return err("该附件不允许下载", 403)
        if not inline:
            audit(conn, g.user, "download_attachment", "attachment", str(aid), row["filename"])
            conn.commit()
    return _send_attachment(dict(row), as_attachment=not inline)


@app.get("/api/attachments/<int:aid>/download")
@login_required
def api_attachment_download(aid):
    with get_db() as conn:
        row = conn.execute(
            "SELECT a.* FROM attachments a JOIN listings l ON l.id=a.listing_id "
            "WHERE a.id=? AND a.deleted=0 AND l.deleted=0", (aid,),
        ).fetchone()
        if not row:
            return err("附件不存在", 404)
        if not row["allow_download"]:
            return err("该附件不允许下载", 403)
        audit(conn, g.user, "download_attachment", "attachment", str(aid), row["filename"])
        conn.commit()
    return _send_attachment(dict(row), as_attachment=True)


@app.get("/api/attachments/<int:aid>/preview")
@login_required
def api_attachment_preview(aid):
    with get_db() as conn:
        row = conn.execute(
            "SELECT a.* FROM attachments a JOIN listings l ON l.id=a.listing_id "
            "WHERE a.id=? AND a.deleted=0 AND l.deleted=0", (aid,),
        ).fetchone()
        if not row:
            return err("附件不存在", 404)
        if not row["allow_download"]:
            return err("该附件不允许预览", 403)
        path = UPLOAD_DIR / row["stored_name"]
        if not path.exists():
            return err("文件不存在", 404)
        meta = attachment_meta(dict(row))
        data = build_preview(path, row["filename"], row["kind"], meta.get("url"), meta.get("download_url"))
        audit(conn, g.user, "preview_attachment", "attachment", str(aid), row["filename"])
        conn.commit()
    return jsonify(preview=data, attachment=meta)


@app.post("/api/attachments/download-zip")
@login_required
def api_attachments_zip():
    data = request.get_json(silent=True) or {}
    ids = data.get("ids")
    if ids is None and data.get("listing_id"):
        with get_db() as conn:
            ids = [a["id"] for a in get_attachments(conn, int(data["listing_id"]))]
    if not isinstance(ids, list) or not ids:
        return err("没有可下载的附件")
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
        with get_db() as conn:
            for aid in ids:
                row = conn.execute("SELECT * FROM attachments WHERE id=? AND deleted=0", (aid,)).fetchone()
                if not row or not row["allow_download"]:
                    continue
                path = UPLOAD_DIR / row["stored_name"]
                if path.exists():
                    z.write(str(path), arcname=row["filename"])
            audit(conn, g.user, "download_zip", "listing", str(data.get("listing_id") or ""), ",".join(map(str, ids)))
            conn.commit()
    buf.seek(0)
    return send_file(buf, mimetype="application/zip", as_attachment=True, download_name="bidmart-attachments.zip")


# ---------------------------------------------------------------------------
# Share links (public) and PDF export
# ---------------------------------------------------------------------------
@app.post("/api/listings/<int:lid>/share")
@login_required
def api_share_update(lid):
    with get_db() as conn:
        listing_row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=0", (lid,)).fetchone()
        if not listing_row:
            return err("供需单不存在", 404)
        if listing_row["share_blocked"]:
            return err("该供需单分享已被管理员强制关闭，请联系管理员处理", 403)
        # Every authenticated user may share any visible listing. Each person
        # gets a separate link/token, so the watermark can identify the sharer.
        s = ensure_share(conn, lid, g.user)
        data = request.get_json(silent=True) or {}
        fields = {}
        for f in ("allow_download", "hide_commission_amount",
                  "hide_rebate_amount", "show_rebate_side", "revoked"):
            if f in data:
                fields[f] = bool_int(data[f])
        if "expires_days" in data:
            try:
                days = int(data.get("expires_days"))
                if days <= 0:
                    fields["expires_at"] = None
                else:
                    fields["expires_at"] = (now_dt() + timedelta(days=days)).strftime("%Y-%m-%d %H:%M:%S")
            except Exception:
                pass
        if "expires_at" in data and "expires_days" not in data:
            fields["expires_at"] = data["expires_at"] or None
        if fields:
            conn.execute("UPDATE shares SET " + ",".join(f"{k}=?" for k in fields) + " WHERE id=?",
                         list(fields.values()) + [s["id"]])
            audit(conn, g.user, "update_share", "listing", str(lid), f"share_by={g.user['id']}; token={s['token'][:8]}")
            conn.commit()
        s = get_share(conn, lid, g.user["id"])
        return jsonify(share=share_to_dict(s, include_internal=True), url=PUBLIC_BASE_URL + "/s/" + s["token"] if PUBLIC_BASE_URL else "/s/" + s["token"])


@app.get("/api/listings/<int:lid>/quotes")
@login_required
def api_listing_quotes(lid):
    with get_db() as conn:
        row = conn.execute("SELECT id FROM listings WHERE id=? AND deleted=0", (lid,)).fetchone()
        if not row:
            return err("供需单不存在", 404)
        args = request.args
        # Legacy callers without page/page_size still receive all quote records
        # on this listing. New Web/Android pass explicit paging parameters.
        paged = ("page" in args) or ("page_size" in args)
        q = str(args.get("q") or "").strip()
        status = str(args.get("status") or "all").strip().lower()
        if status not in ("all", "active", "revoked", "expired"):
            status = "all"
        sort = str(args.get("sort") or "newest").strip().lower()
        if sort not in ("newest", "oldest"):
            sort = "newest"
        creator_id = None
        raw_creator = str(args.get("creator_id") or "").strip()
        if raw_creator and raw_creator.lower() not in ("all", "0"):
            try:
                parsed_creator = int(raw_creator)
                if parsed_creator > 0:
                    creator_id = parsed_creator
            except Exception:
                creator_id = None
        try:
            page = int(args.get("page") or 1)
        except Exception:
            page = 1
        try:
            page_size = int(args.get("page_size") or 10)
        except Exception:
            page_size = 10
        data = _list_quotes_paged(
            conn, lid, q=q, status=status, sort=sort,
            page=page, page_size=page_size, paged=paged, creator_id=creator_id,
        )
    return jsonify(**data)


@app.post("/api/listings/<int:lid>/quotes")
@login_required
def api_quote_create(lid):
    """Create an immutable, per-buyer layered quote for this internal user."""
    data = request.get_json(silent=True) or {}
    with get_db() as conn:
        listing_row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=0", (lid,)).fetchone()
        if not listing_row:
            return err("供需单不存在", 404)
        if listing_row["share_blocked"]:
            return err("该供需单分享已被管理员强制关闭，请联系管理员处理", 403)
        try:
            q = _create_quote(conn, listing_row, g.user, data)
        except ValueError as exc:
            return err(str(exc), 400)
        base = PUBLIC_BASE_URL if PUBLIC_BASE_URL else request.url_root.rstrip("/")
        out = share_to_dict(q, include_internal=True)
        return jsonify(share=out, url=base + "/s/" + q["token"]), 201


@app.patch("/api/quotes/<int:qid>")
@login_required
def api_quote_update(qid):
    """Only mutable presentation settings can change; price/extra are immutable."""
    data = request.get_json(silent=True) or {}
    with get_db() as conn:
        row = conn.execute("SELECT * FROM shares WHERE id=? AND price_mode!='legacy'", (qid,)).fetchone()
        if not row:
            return err("报价不存在", 404)
        uid = int(g.user.get("id") or 0)
        role = (g.user.get("role") or "")
        is_owner = int(row["created_by"] or 0) == uid
        is_superadmin = role == "superadmin"
        is_admin = role in ("admin", "superadmin")
        revoke_only = ("revoked" in data and bool_int(data.get("revoked")) == 1 and set(data.keys()) <= {"revoked"})
        # Creator and superadmin keep full presentation/lifecycle control.
        # A regular admin (role=admin) may revoke any quote, but cannot alter
        # another creator's buyer label, attachment switch or expiry.
        if not is_owner and not is_superadmin and not (is_admin and revoke_only):
            return err("仅报价创建人或超级管理员可修改报价设置；管理员可撤销任意报价", 403)
        fields: dict = {}
        if "buyer_label" in data:
            try:
                fields["buyer_label"] = _clean_buyer_label(data.get("buyer_label"))
            except ValueError as exc:
                return err(str(exc), 400)
        if "allow_download" in data:
            fields["allow_download"] = 1 if bool_int(data.get("allow_download")) else 0
        if "revoked" in data:
            want_revoked = bool_int(data.get("revoked"))
            if row["revoked"] and not want_revoked:
                return err("已撤销的报价不可恢复，请复制生成新报价", 400)
            fields["revoked"] = want_revoked
        if "expires_days" in data:
            try:
                days = int(data.get("expires_days"))
            except Exception:
                return err("有效期天数不正确", 400)
            fields["expires_at"] = None if days <= 0 else (now_dt() + timedelta(days=min(days, 3650))).strftime("%Y-%m-%d %H:%M:%S")
        elif "expires_at" in data:
            fields["expires_at"] = data.get("expires_at") or None
        if fields:
            conn.execute("UPDATE shares SET " + ",".join(f"{k}=?" for k in fields) + " WHERE id=?",
                         list(fields.values()) + [qid])
            audit(conn, g.user, "update_quote", "quote", str(qid), ",".join(fields.keys()))
            conn.commit()
        fresh = dict(conn.execute("SELECT * FROM shares WHERE id=?", (qid,)).fetchone())
    return jsonify(share=share_to_dict(fresh, include_internal=True))


@app.get("/api/quotes/<int:qid>/pdf")
@login_required
def api_quote_pdf(qid):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM shares WHERE id=? AND price_mode!='legacy'", (qid,)).fetchone()
        if not row:
            return err("报价不存在", 404)
        # Quote records on a listing are a shared internal ledger. Any enabled
        # internal account may download the record PDF; only mutation remains
        # restricted to the creator or a superadmin.
        d = dict(row)
        snap = _quote_snapshot_from_row(d)
        if not snap:
            return err("报价快照缺失，无法生成 PDF", 409)
        l = snap["listing"]
        public = share_to_dict(d, include_internal=False)
        url = (PUBLIC_BASE_URL if PUBLIC_BASE_URL else request.url_root.rstrip("/")) + "/s/" + d["token"]
        if d.get("revoked") or _share_status(d) != "active":
            url = None
        from pdfgen import build_pdf
        data = build_pdf(l, variant="external", share=public, share_url=url,
                         exported_by=(d.get("created_by_name") or _creator_name(g.user)))
        audit(conn, g.user, "export_quote_pdf", "quote", str(qid),
              f"mode={d.get('price_mode')}; buyer={str(d.get('buyer_label') or '')[:30]}")
        conn.commit()
    name = f"{l.get('code') or 'BidMart'}-客户报价.pdf"
    return send_file(io.BytesIO(data), mimetype="application/pdf", as_attachment=True, download_name=name)


@app.get("/api/share/<token>")
def api_share_view(token):
    with get_db() as conn:
        s, msg = share_valid(conn, token)
        if not s:
            return err(msg, 410)
        row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=0", (s["listing_id"],)).fetchone()
        if not row:
            return err("供需单不存在", 404)
        snap = _quote_snapshot_from_row(s)
        if snap:
            pub = snap["listing"]
            atts_pub = []
            for a in (pub.get("attachments") or []):
                cd = bool(s.get("allow_download")) and bool(a.get("allow_download", 1))
                atts_pub.append(attachment_meta(a, token, cd))
            pub["attachments"] = atts_pub
        else:
            l = listing_to_dict(row)
            atts = get_attachments(conn, s["listing_id"])
            pub, atts_pub = public_listing_view(l, s, atts, token)
        conn.execute("UPDATE shares SET view_count=view_count+1 WHERE id=?", (s["id"],))
        conn.commit()
        return jsonify(listing=pub, share=share_to_dict(s, include_internal=False), now=now_str())


@app.get("/api/share/<token>/attachments/<int:aid>")
def api_share_attachment(token, aid):
    with get_db() as conn:
        s, msg = share_valid(conn, token)
        if not s:
            return err(msg, 410)
        if not s["allow_download"]:
            return err("发布者未开启附件下载", 403)
        row = conn.execute(
            "SELECT a.* FROM attachments a JOIN listings l ON l.id=a.listing_id "
            "WHERE a.id=? AND a.listing_id=? AND a.deleted=0 AND l.deleted=0",
            (aid, s["listing_id"]),
        ).fetchone()
        if not row:
            return err("附件不存在", 404)
        if not row["allow_download"]:
            return err("该附件不允许下载", 403)
        if request.args.get("download") == "1" or request.path.endswith("/download"):
            audit(conn, None, "share_download_attachment", "share", token, row["filename"])
            conn.commit()
            return _send_attachment(dict(row), as_attachment=True)
        return _send_attachment(dict(row), as_attachment=False)


@app.get("/api/share/<token>/attachments/<int:aid>/download")
def api_share_attachment_download(token, aid):
    return api_share_attachment(token, aid)


@app.get("/api/share/<token>/attachments/<int:aid>/preview")
def api_share_attachment_preview(token, aid):
    with get_db() as conn:
        s, msg = share_valid(conn, token)
        if not s:
            return err(msg, 410)
        if not s["allow_download"]:
            return err("分享人未开启附件预览 / 下载", 403)
        row = conn.execute(
            "SELECT a.* FROM attachments a JOIN listings l ON l.id=a.listing_id "
            "WHERE a.id=? AND a.listing_id=? AND a.deleted=0 AND l.deleted=0",
            (aid, s["listing_id"]),
        ).fetchone()
        if not row:
            return err("附件不存在", 404)
        if not row["allow_download"]:
            return err("该附件不允许预览", 403)
        path = UPLOAD_DIR / row["stored_name"]
        if not path.exists():
            return err("文件不存在", 404)
        meta = attachment_meta(dict(row), token, True)
        data = build_preview(path, row["filename"], row["kind"], meta.get("url"), meta.get("download_url"))
        audit(conn, None, "share_preview_attachment", "share", token, row["filename"])
        conn.commit()
    return jsonify(preview=data, attachment=meta)


def _pdf_download(lid: int, variant: str):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=0", (lid,)).fetchone()
        if not row:
            return err("供需单不存在", 404)
        l = listing_to_dict(row)
        atts = get_attachments(conn, lid)
        l["attachments"] = atts
        # Every PDF export is attributable: ensure this user's trace record so
        # both external and internal PDFs carry the same queryable trace code.
        s = ensure_share(conn, lid, g.user)
        share = s
        if variant != "internal":
            url = (PUBLIC_BASE_URL if PUBLIC_BASE_URL else request.url_root.rstrip("/")) + "/s/" + s["token"]
        else:
            url = None
        from pdfgen import build_pdf
        data = build_pdf(l, variant=variant, share=share, share_url=url,
                         exported_by=_creator_name(g.user))
        audit(conn, g.user, "export_pdf", "listing", str(lid), variant)
        conn.commit()
    name = f"{l['code']}-{'内部完整版' if variant == 'internal' else '对外脱敏版'}.pdf"
    return send_file(io.BytesIO(data), mimetype="application/pdf", as_attachment=True, download_name=name)


@app.get("/api/listings/<int:lid>/pdf")
@login_required
def api_listing_pdf(lid):
    return _pdf_download(lid, "internal" if request.args.get("variant") == "internal" else "external")


@app.get("/api/share/<token>/pdf")
def api_share_pdf(token):
    with get_db() as conn:
        s, msg = share_valid(conn, token)
        if not s:
            return err(msg, 410)
        lid = s["listing_id"]
        row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=0", (lid,)).fetchone()
        if not row:
            return err("供需单不存在", 404)
        snap = _quote_snapshot_from_row(s)
        if snap:
            l = snap["listing"]
            share_for_pdf = share_to_dict(s, include_internal=False)
        else:
            l = listing_to_dict(row)
            l["attachments"] = get_attachments(conn, lid)
            share_for_pdf = s
        url = (PUBLIC_BASE_URL if PUBLIC_BASE_URL else request.url_root.rstrip("/")) + "/s/" + token
        from pdfgen import build_pdf
        data = build_pdf(l, variant="external", share=share_for_pdf, share_url=url, exported_by=(s.get("created_by_name") or "分享人"))
        return send_file(io.BytesIO(data), mimetype="application/pdf", as_attachment=True, download_name=l["code"] + "-对外版.pdf")


def _qr_png(text: str):
    import qrcode
    img = qrcode.make(text)
    buf = io.BytesIO()
    img.save(buf, format="PNG")
    buf.seek(0)
    return buf


@app.get("/api/listings/<int:lid>/share/qr.png")
@login_required
def api_listing_share_qr(lid):
    with get_db() as conn:
        listing_row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=0", (lid,)).fetchone()
        if not listing_row:
            return err("供需单不存在", 404)
        if listing_row["share_blocked"]:
            return err("该供需单分享已被管理员强制关闭，请联系管理员处理", 403)
        s = ensure_share(conn, lid, g.user)
        base = PUBLIC_BASE_URL if PUBLIC_BASE_URL else request.url_root.rstrip("/")
        url = base + "/s/" + s["token"]
    return send_file(_qr_png(url), mimetype="image/png", max_age=0)


@app.get("/api/share/<token>/qr.png")
def api_share_qr(token):
    with get_db() as conn:
        s, msg = share_valid(conn, token)
        if not s:
            return err(msg, 410)
    base = PUBLIC_BASE_URL if PUBLIC_BASE_URL else request.url_root.rstrip("/")
    return send_file(_qr_png(base + "/s/" + token), mimetype="image/png", max_age=0)


# ---------------------------------------------------------------------------
# Files / misc
# ---------------------------------------------------------------------------
@app.get("/api/files")
@login_required
def api_files():
    with get_db() as conn:
        rows = conn.execute(
            "SELECT a.*, l.code, l.title, l.gpu_model, l.direction FROM attachments a JOIN listings l ON a.listing_id=l.id "
            "WHERE a.deleted=0 AND l.deleted=0 ORDER BY a.created_at DESC"
        ).fetchall()
        items = []
        for r in rows:
            d = dict(r)
            items.append({
                "id": d["id"], "listing_id": d["listing_id"], "listing_code": d["code"], "listing_title": d["title"],
                "direction": d["direction"], "gpu_model": d["gpu_model"], "filename": d["filename"],
                "description": d.get("description") or "",
                "size": d["size"], "mime": d["mime"], "kind": d["kind"], "created_at": d["created_at"],
                "download_url": f"/api/attachments/{d['id']}/download", "url": f"/api/attachments/{d['id']}?inline=1",
                "preview_url": f"/api/attachments/{d['id']}/preview",
                "can_download": bool(d["allow_download"]),
            })
        return jsonify(items=items, total=len(items))


# ---------------------------------------------------------------------------
# Front-end & PWA routes
# ---------------------------------------------------------------------------
@app.get("/")
def serve_index():
    return send_from_directory(str(WEB_DIR), "index.html")


@app.get("/login")
def serve_login():
    return send_from_directory(str(WEB_DIR), "index.html")


@app.get("/s/<token>")
def serve_share_page(token):
    return send_from_directory(str(WEB_DIR), "share.html")


@app.get("/sw.js")
def serve_sw():
    return send_from_directory(str(WEB_DIR), "sw.js", mimetype="application/javascript")


@app.get("/manifest.webmanifest")
def serve_manifest():
    return send_from_directory(str(WEB_DIR), "manifest.webmanifest", mimetype="application/manifest+json")


@app.get("/favicon.ico")
def favicon():
    return send_from_directory(str(WEB_DIR), "icon-192.png", mimetype="image/png")


@app.get("/<path:path>")
def spa_fallback(path):
    if path.startswith("api/"):
        return jsonify(error="not found"), 404
    if path and os.path.exists(os.path.join(str(WEB_DIR), path)) and "." in path:
        return send_from_directory(str(WEB_DIR), path)
    return send_from_directory(str(WEB_DIR), "index.html")


@app.errorhandler(413)
def too_large(e):
    return jsonify(error="文件太大，单次上传上限 320MB"), 413


@app.errorhandler(404)
def not_found(e):
    if request.path.startswith("/api/"):
        return jsonify(error="not found"), 404
    return send_from_directory(str(WEB_DIR), "index.html")


@app.get("/api/health")
def health():
    return jsonify(ok=True, time=now_str())


if __name__ == "__main__":
    app.run(host="127.0.0.1", port=8000, debug=False)
