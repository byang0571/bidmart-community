"""SQLite storage for BidMart."""
from __future__ import annotations

import json
import os
import sqlite3
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

BASE_DIR = Path(__file__).resolve().parent
DATA_DIR = Path(os.environ.get("BIDMART_DATA", str(BASE_DIR / "data")))
DB_PATH = Path(os.environ.get("BIDMART_DB", str(DATA_DIR / "bidmart.db")))
UPLOAD_DIR = Path(os.environ.get("BIDMART_UPLOADS", str(DATA_DIR / "uploads")))
TZ = timezone(timedelta(hours=8))

JSON_FIELDS = [
    "main_money", "commission_money", "rebate_money",
    "rebate_cap_money", "cap_money", "goods_tags", "trade_tags", "requirements", "sale_notes", "flow_steps", "trade_dates", "config_sheet", "buyer_profile",
]
JSON_DEFAULTS = {
    "main_money": [], "commission_money": [], "rebate_money": [],
    "rebate_cap_money": [], "cap_money": [], "goods_tags": [], "trade_tags": [], "requirements": [], "sale_notes": [],
    "flow_steps": [], "trade_dates": [], "config_sheet": {}, "buyer_profile": {},
}

# These columns existed in earlier releases. Databases created before v1.3.14
# may still contain them, so they must never leak through a SELECT * row.
REMOVED_LISTING_FIELDS = ("team_commission_money", "quote_mode", "seller", "buyer", "config_summary", "goods_location")

SCHEMA = r"""
CREATE TABLE IF NOT EXISTS users (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  username TEXT NOT NULL UNIQUE,
  phone TEXT,
  password_hash TEXT NOT NULL,
  display_name TEXT NOT NULL DEFAULT '',
  role TEXT NOT NULL DEFAULT 'sales',
  is_active INTEGER NOT NULL DEFAULT 1,
  created_at TEXT NOT NULL,
  last_login_at TEXT,
  updated_at TEXT NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS models (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name TEXT NOT NULL UNIQUE,
  category TEXT NOT NULL DEFAULT 'GPU 服务器',
  aliases TEXT NOT NULL DEFAULT '[]',
  unit TEXT NOT NULL DEFAULT '台',
  active INTEGER NOT NULL DEFAULT 1,
  sort_order INTEGER NOT NULL DEFAULT 100,
  created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS listings (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  code TEXT NOT NULL UNIQUE,
  direction TEXT NOT NULL DEFAULT 'sell',
  status TEXT NOT NULL DEFAULT 'active',
  is_featured INTEGER NOT NULL DEFAULT 0,
  supply_type TEXT NOT NULL DEFAULT 'spot',
  supply_cycle TEXT NOT NULL DEFAULT '',
  title TEXT NOT NULL DEFAULT '',
  info_source TEXT NOT NULL DEFAULT '',
  info_source_user_id INTEGER,
  brand TEXT NOT NULL DEFAULT '',
  gpu_model TEXT NOT NULL DEFAULT '',
  gpu_category TEXT NOT NULL DEFAULT '',
  spec TEXT NOT NULL DEFAULT '',
  cx_version TEXT NOT NULL DEFAULT '',
  quantity REAL,
  quantity_unit TEXT NOT NULL DEFAULT '台',
  quantity_min REAL,
  quantity_max REAL,
  can_split INTEGER NOT NULL DEFAULT 0,
  split_min REAL,
  price_basis TEXT NOT NULL DEFAULT 'pending',
  main_money TEXT NOT NULL DEFAULT '[]',
  commission_money TEXT NOT NULL DEFAULT '[]',
  rebate_side TEXT NOT NULL DEFAULT 'pending',
  rebate_money TEXT NOT NULL DEFAULT '[]',
  rebate_cap_money TEXT NOT NULL DEFAULT '[]',
  cap_money TEXT NOT NULL DEFAULT '[]',
  product_form TEXT NOT NULL DEFAULT '',
  goods_tags TEXT NOT NULL DEFAULT '[]',
  invoice_mode TEXT NOT NULL DEFAULT '',
  config_sheet TEXT NOT NULL DEFAULT '{}',
  buyer_profile TEXT NOT NULL DEFAULT '{}',
  trade_location_type TEXT NOT NULL DEFAULT 'pending',
  trade_location_region TEXT NOT NULL DEFAULT '',
  trade_location_city TEXT NOT NULL DEFAULT '',
  trade_location_note TEXT NOT NULL DEFAULT '',
  trade_location TEXT NOT NULL DEFAULT '',
  goods_location TEXT NOT NULL DEFAULT '',
  trade_time TEXT NOT NULL DEFAULT '',
  trade_dates TEXT NOT NULL DEFAULT '[]',
  valid_until TEXT NOT NULL DEFAULT '',
  trade_tags TEXT NOT NULL DEFAULT '[]',
  requirements TEXT NOT NULL DEFAULT '[]',
  sale_notes TEXT NOT NULL DEFAULT '[]',
  flow_steps TEXT NOT NULL DEFAULT '[]',
  raw_text TEXT NOT NULL DEFAULT '',
  source TEXT NOT NULL DEFAULT '手动录入',
  owner_id INTEGER,
  owner_name TEXT NOT NULL DEFAULT '',
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted INTEGER NOT NULL DEFAULT 0,
  deleted_at TEXT NOT NULL DEFAULT '',
  deleted_by INTEGER,
  deleted_by_name TEXT NOT NULL DEFAULT '',
  share_blocked INTEGER NOT NULL DEFAULT 0,
  share_blocked_at TEXT NOT NULL DEFAULT '',
  share_blocked_by INTEGER,
  share_blocked_by_name TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_listings_created ON listings(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_listings_model ON listings(gpu_model);
CREATE INDEX IF NOT EXISTS idx_listings_direction ON listings(direction);

CREATE TABLE IF NOT EXISTS attachments (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  listing_id INTEGER NOT NULL,
  filename TEXT NOT NULL,
  stored_name TEXT NOT NULL,
  mime TEXT NOT NULL DEFAULT 'application/octet-stream',
  size INTEGER NOT NULL DEFAULT 0,
  kind TEXT NOT NULL DEFAULT 'document',
  description TEXT NOT NULL DEFAULT '',
  allow_download INTEGER NOT NULL DEFAULT 1,
  uploaded_by INTEGER,
  created_at TEXT NOT NULL,
  deleted INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_attachments_listing ON attachments(listing_id);

CREATE TABLE IF NOT EXISTS shares (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  listing_id INTEGER NOT NULL,
  created_by INTEGER,
  created_by_name TEXT NOT NULL DEFAULT '',
  created_by_phone TEXT NOT NULL DEFAULT '',
  token TEXT NOT NULL UNIQUE,
  allow_download INTEGER NOT NULL DEFAULT 0,
  hide_commission_amount INTEGER NOT NULL DEFAULT 1,
  hide_rebate_amount INTEGER NOT NULL DEFAULT 1,
  show_rebate_side INTEGER NOT NULL DEFAULT 1,
  expires_at TEXT,
  revoked INTEGER NOT NULL DEFAULT 0,
  view_count INTEGER NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL,
  buyer_label TEXT NOT NULL DEFAULT '',
  extra_commission_money TEXT NOT NULL DEFAULT '[]',
  price_mode TEXT NOT NULL DEFAULT 'legacy',
  pricing_json TEXT NOT NULL DEFAULT '{}',
  snapshot_json TEXT NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS audit_logs (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER,
  username TEXT NOT NULL DEFAULT '',
  action TEXT NOT NULL,
  entity_type TEXT NOT NULL DEFAULT '',
  entity_id TEXT NOT NULL DEFAULT '',
  detail TEXT NOT NULL DEFAULT '',
  created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS settings (
  key TEXT PRIMARY KEY,
  value TEXT NOT NULL
);
"""


def now_dt() -> datetime:
    return datetime.now(TZ).replace(tzinfo=None)


def now_str() -> str:
    return now_dt().strftime("%Y-%m-%d %H:%M:%S")


def today_str() -> str:
    return now_dt().strftime("%Y-%m-%d")


def get_db() -> sqlite3.Connection:
    DB_PATH.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(str(DB_PATH), timeout=30)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys=ON")
    conn.execute("PRAGMA journal_mode=WAL")
    return conn


def _legacy_trade_location(row) -> str:
    """Turn pre-v1.3.21 structured location fields into one free-text value."""
    r = dict(row)
    typ = r.get("trade_location_type") or "pending"
    region = (r.get("trade_location_region") or "").strip()
    city = (r.get("trade_location_city") or "").strip()
    note = (r.get("trade_location_note") or "").strip()
    if typ == "domestic":
        text = "国内" + (" · " + (city or region) if (city or region) else "")
    elif typ == "overseas":
        text = "海外" + (" · " + (region or city) if (region or city) else "")
    else:
        text = city or region
    if note and note not in text:
        text = (text + " · " + note) if text else note
    return text


def init_db() -> None:
    UPLOAD_DIR.mkdir(parents=True, exist_ok=True)
    with get_db() as conn:
        conn.executescript(SCHEMA)
        cols = {r[1] for r in conn.execute("PRAGMA table_info(users)").fetchall()}
        if "phone" not in cols:
            conn.execute("ALTER TABLE users ADD COLUMN phone TEXT")
        if "updated_at" not in cols:
            conn.execute("ALTER TABLE users ADD COLUMN updated_at TEXT NOT NULL DEFAULT ''")
        listing_cols = {r[1] for r in conn.execute("PRAGMA table_info(listings)").fetchall()}
        if "config_sheet" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN config_sheet TEXT NOT NULL DEFAULT '{}'")
        if "buyer_profile" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN buyer_profile TEXT NOT NULL DEFAULT '{}'")
        if "rebate_cap_money" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN rebate_cap_money TEXT NOT NULL DEFAULT '[]'")
        if "product_form" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN product_form TEXT NOT NULL DEFAULT ''")
        if "goods_tags" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN goods_tags TEXT NOT NULL DEFAULT '[]'")
        # v1.8.2: unify the old buyer_profile.invoice_requirement into the
        # existing invoice_mode column (lossless, one-time whenever empty).
        for r in conn.execute(
            "SELECT id, invoice_mode, buyer_profile FROM listings "
            "WHERE COALESCE(invoice_mode,'')='' AND COALESCE(buyer_profile,'') NOT IN ('','{}')"
        ).fetchall():
            try:
                bp = json.loads(r["buyer_profile"] or "{}")
                legacy_inv = str(bp.get("invoice_requirement") or "").strip() if isinstance(bp, dict) else ""
                if legacy_inv:
                    conn.execute("UPDATE listings SET invoice_mode=? WHERE id=?", (legacy_inv[:200], r["id"]))
            except Exception:
                pass
        if "cx_version" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN cx_version TEXT NOT NULL DEFAULT ''")
        if "trade_dates" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN trade_dates TEXT NOT NULL DEFAULT '[]'")
        if "sale_notes" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN sale_notes TEXT NOT NULL DEFAULT '[]'")
        if "is_featured" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN is_featured INTEGER NOT NULL DEFAULT 0")
        if "supply_type" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN supply_type TEXT NOT NULL DEFAULT 'spot'")
        if "supply_cycle" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN supply_cycle TEXT NOT NULL DEFAULT ''")
        if "trade_location" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN trade_location TEXT NOT NULL DEFAULT ''")
        if "info_source" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN info_source TEXT NOT NULL DEFAULT ''")
        if "info_source_user_id" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN info_source_user_id INTEGER")
        if "deleted_at" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN deleted_at TEXT NOT NULL DEFAULT ''")
        if "deleted_by" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN deleted_by INTEGER")
        if "deleted_by_name" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN deleted_by_name TEXT NOT NULL DEFAULT ''")
        if "share_blocked" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN share_blocked INTEGER NOT NULL DEFAULT 0")
        if "share_blocked_at" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN share_blocked_at TEXT NOT NULL DEFAULT ''")
        if "share_blocked_by" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN share_blocked_by INTEGER")
        if "share_blocked_by_name" not in listing_cols:
            conn.execute("ALTER TABLE listings ADD COLUMN share_blocked_by_name TEXT NOT NULL DEFAULT ''")
        attachment_cols = {r[1] for r in conn.execute("PRAGMA table_info(attachments)").fetchall()}
        if "description" not in attachment_cols:
            conn.execute("ALTER TABLE attachments ADD COLUMN description TEXT NOT NULL DEFAULT ''")
        # Existing non-sell records have no seller supply type. Legacy sell
        # records default to spot until the seller changes them in the editor.
        conn.execute("UPDATE listings SET supply_type='', supply_cycle='' WHERE direction!='sell'")
        # One-time lossless location migration: keep the old readable display
        # text plus its note, but let every future edit use one free-text field.
        for r in conn.execute(
            "SELECT id, trade_location_type, trade_location_region, trade_location_city, trade_location_note "
            "FROM listings WHERE COALESCE(trade_location,'')=''"
        ).fetchall():
            txt = _legacy_trade_location(r)
            if txt:
                conn.execute("UPDATE listings SET trade_location=? WHERE id=?", (txt, r["id"]))
        # Per-user share links. Older releases allowed one token per listing and
        # tied it to the listing owner; preserve that token while adding the
        # sharer snapshot required for accountable watermarks.
        share_cols = {r[1] for r in conn.execute("PRAGMA table_info(shares)").fetchall()}
        if "created_by" not in share_cols:
            fallback = conn.execute("SELECT id FROM users WHERE role='superadmin' ORDER BY id LIMIT 1").fetchone()
            fallback_uid = fallback[0] if fallback else None
            conn.execute("ALTER TABLE shares RENAME TO shares_legacy_v13120")
            conn.execute(
                "CREATE TABLE shares ("
                "id INTEGER PRIMARY KEY AUTOINCREMENT, listing_id INTEGER NOT NULL, "
                "created_by INTEGER, created_by_name TEXT NOT NULL DEFAULT '', created_by_phone TEXT NOT NULL DEFAULT '', "
                "token TEXT NOT NULL UNIQUE, allow_download INTEGER NOT NULL DEFAULT 0, "
                "hide_commission_amount INTEGER NOT NULL DEFAULT 1, hide_rebate_amount INTEGER NOT NULL DEFAULT 1, "
                "show_rebate_side INTEGER NOT NULL DEFAULT 1, expires_at TEXT, revoked INTEGER NOT NULL DEFAULT 0, "
                "view_count INTEGER NOT NULL DEFAULT 0, created_at TEXT NOT NULL, "
                "buyer_label TEXT NOT NULL DEFAULT '', extra_commission_money TEXT NOT NULL DEFAULT '[]', "
                "price_mode TEXT NOT NULL DEFAULT 'legacy', pricing_json TEXT NOT NULL DEFAULT '{}', snapshot_json TEXT NOT NULL DEFAULT '')"
            )
            legacy = conn.execute(
                "SELECT s.*, l.owner_id AS listing_owner_id, l.owner_name AS listing_owner_name "
                "FROM shares_legacy_v13120 s LEFT JOIN listings l ON l.id=s.listing_id"
            ).fetchall()
            for s in legacy:
                uid = s["listing_owner_id"] or fallback_uid
                user = conn.execute("SELECT display_name, phone FROM users WHERE id=?", (uid,)).fetchone() if uid else None
                name = (s["listing_owner_name"] or (user["display_name"] if user else "") or "原始分享人").strip()
                phone = (user["phone"] if user else "") or ""
                conn.execute(
                    "INSERT INTO shares(listing_id,created_by,created_by_name,created_by_phone,token,allow_download,"
                    "hide_commission_amount,hide_rebate_amount,show_rebate_side,expires_at,revoked,view_count,created_at) "
                    "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    (s["listing_id"], uid, name, phone, s["token"], s["allow_download"], s["hide_commission_amount"],
                     s["hide_rebate_amount"], s["show_rebate_side"], s["expires_at"], s["revoked"], s["view_count"], s["created_at"]),
                )
            conn.execute("DROP TABLE shares_legacy_v13120")
        # v1.4.0 introduced per-buyer layered quotes. One internal user can now
        # own many immutable quoted links for the same listing, so the historical
        # uniqueness is intentionally removed. Legacy rows stay readable and are
        # distinguished by price_mode='legacy'.
        share_cols = {r[1] for r in conn.execute("PRAGMA table_info(shares)").fetchall()}
        for col, ddl in (
            ("buyer_label", "TEXT NOT NULL DEFAULT ''"),
            ("extra_commission_money", "TEXT NOT NULL DEFAULT '[]'"),
            ("price_mode", "TEXT NOT NULL DEFAULT 'legacy'"),
            ("pricing_json", "TEXT NOT NULL DEFAULT '{}'"),
            ("snapshot_json", "TEXT NOT NULL DEFAULT ''"),
        ):
            if col not in share_cols:
                conn.execute(f"ALTER TABLE shares ADD COLUMN {col} {ddl}")
        conn.execute("DROP INDEX IF EXISTS idx_shares_listing_user")
        conn.execute("CREATE INDEX IF NOT EXISTS idx_shares_listing_creator ON shares(listing_id, created_by, price_mode)")
        # One-time exact, unique active display-name backfill for existing
        # 供需信息来源 values. Future text is resolved by the API on save only.
        migrated = conn.execute("SELECT value FROM settings WHERE key='info_source_link_backfill_v140'").fetchone()
        if not migrated:
            accounts: dict[str, list[int]] = {}
            for u in conn.execute("SELECT id, display_name FROM users WHERE is_active=1").fetchall():
                key = " ".join(str(u["display_name"] or "").split())
                if key:
                    accounts.setdefault(key, []).append(int(u["id"]))
            for lrow in conn.execute("SELECT id, info_source FROM listings WHERE info_source_user_id IS NULL AND TRIM(COALESCE(info_source,''))!=''").fetchall():
                key = " ".join(str(lrow["info_source"] or "").split())
                ids = accounts.get(key) or []
                if len(ids) == 1:
                    conn.execute("UPDATE listings SET info_source_user_id=? WHERE id=?", (ids[0], lrow["id"]))
            conn.execute("INSERT OR REPLACE INTO settings(key, value) VALUES('info_source_link_backfill_v140', ?)", (now_str(),))
        conn.execute("CREATE INDEX IF NOT EXISTS idx_listings_source_user ON listings(info_source_user_id)")
        conn.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_users_phone ON users(phone)")
        conn.commit()


def _dumps(v: Any, default: Any) -> str:
    if v is None:
        v = default
    return json.dumps(v, ensure_ascii=False, separators=(",", ":"))


def listing_to_dict(row: sqlite3.Row | dict) -> dict:
    d = dict(row)
    for k in REMOVED_LISTING_FIELDS:
        d.pop(k, None)
    for k in JSON_FIELDS:
        raw = d.get(k)
        try:
            val = json.loads(raw) if isinstance(raw, str) and raw else (raw if raw is not None else JSON_DEFAULTS[k])
        except Exception:
            val = JSON_DEFAULTS[k]
        if val is None:
            val = JSON_DEFAULTS[k]
        d[k] = val
    # Buyer (procurement) listings never carry an original intermediary
    # contract. Keep the legacy column for sell listings only; hide any old
    # stored value on buy listings so it cannot leak into detail/PDF/share.
    if d.get("direction") == "buy":
        d["commission_money"] = []
    return d


def get_listing(conn: sqlite3.Connection, listing_id: int) -> dict | None:
    row = conn.execute("SELECT * FROM listings WHERE id=? AND deleted=0", (listing_id,)).fetchone()
    return listing_to_dict(row) if row else None


def get_listing_by_code(conn: sqlite3.Connection, code: str) -> dict | None:
    row = conn.execute("SELECT * FROM listings WHERE code=? AND deleted=0", (code,)).fetchone()
    return listing_to_dict(row) if row else None


def get_attachments(conn: sqlite3.Connection, listing_id: int, include_deleted: bool = False) -> list[dict]:
    q = "SELECT * FROM attachments WHERE listing_id=?"
    if not include_deleted:
        q += " AND deleted=0"
    q += " ORDER BY id ASC"
    rows = conn.execute(q, (listing_id,)).fetchall()
    return [dict(r) for r in rows]


def audit(conn: sqlite3.Connection, user: dict | None, action: str, entity_type: str = "", entity_id: str = "", detail: str = "") -> None:
    try:
        conn.execute(
            "INSERT INTO audit_logs(user_id, username, action, entity_type, entity_id, detail, created_at) VALUES(?,?,?,?,?,?,?)",
            (user.get("id") if user else None, (user or {}).get("username", ""), action, entity_type, str(entity_id), detail[:1000], now_str()),
        )
    except Exception:
        pass


def make_listing_code(conn: sqlite3.Connection, direction: str, day: str | None = None) -> str:
    d = now_dt()
    day = day or d.strftime("%y%m%d")
    prefix = "S" if direction == "sell" else "D"
    like = f"BM-{prefix}-{day}-%"
    row = conn.execute("SELECT code FROM listings WHERE code LIKE ? ORDER BY code DESC LIMIT 1", (like,)).fetchone()
    seq = 1
    if row:
        try:
            seq = int(row["code"].rsplit("-", 1)[1]) + 1
        except Exception:
            seq = 1
    return f"BM-{prefix}-{day}-{seq:03d}"


def get_models(conn: sqlite3.Connection) -> list[dict]:
    rows = conn.execute("SELECT * FROM models ORDER BY sort_order ASC, id ASC").fetchall()
    out = []
    for r in rows:
        d = dict(r)
        try:
            d["aliases"] = json.loads(d.get("aliases") or "[]")
        except Exception:
            d["aliases"] = []
        out.append(d)
    return out


def get_match_count(conn: sqlite3.Connection, listing: dict) -> int:
    from matching import get_all_matches
    # Avoid circular import: matching imports helpers from db only.
    ms = get_all_matches(conn, [listing], limit=50)
    return len(ms)
