"""Create the first Community Edition superadmin from environment variables.

Required:
  BIDMART_ADMIN_PHONE
  BIDMART_ADMIN_PASSWORD
Optional:
  BIDMART_ADMIN_NAME (default: Byang)
"""
from __future__ import annotations

import os
import sys

from werkzeug.security import generate_password_hash

from db import get_db, init_db, now_str


def main() -> int:
    phone = os.environ.get("BIDMART_ADMIN_PHONE", "").strip()
    password = os.environ.get("BIDMART_ADMIN_PASSWORD", "")
    name = os.environ.get("BIDMART_ADMIN_NAME", "Byang").strip() or "Byang"
    if not phone or len(phone) < 3:
        print("BIDMART_ADMIN_PHONE is required", file=sys.stderr)
        return 2
    if len(password) < 8:
        print("BIDMART_ADMIN_PASSWORD must be at least 8 characters", file=sys.stderr)
        return 2

    init_db()
    conn = get_db()
    existing = conn.execute("SELECT id FROM users WHERE role='superadmin' ORDER BY id LIMIT 1").fetchone()
    if existing:
        print("A superadmin already exists; no changes made.")
        conn.close()
        return 0
    now = now_str()
    conn.execute(
        "INSERT INTO users(username, phone, password_hash, display_name, role, is_active, created_at, last_login_at, updated_at) "
        "VALUES(?,?,?,?,?,1,?,?,?)",
        (phone, phone, generate_password_hash(password), name, "superadmin", now, now, now),
    )
    conn.commit()
    conn.close()
    print(f"Superadmin created: {name} ({phone})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
