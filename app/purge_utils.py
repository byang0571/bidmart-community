"""Permanent listing purge: database rows, attachment files, shares and audit."""
from __future__ import annotations

import secrets
import sqlite3
from pathlib import Path


def purge_listing(conn: sqlite3.Connection, listing_id: int, upload_dir: Path) -> dict | None:
    """Permanently remove one listing and everything tied to it.

    Files are first atomically moved into a hidden staging folder on the same
    filesystem. They are unlinked after the DB transaction commits. If the DB
    transaction fails, moved files are restored.
    """
    upload_dir = Path(upload_dir)
    conn.execute("BEGIN IMMEDIATE")
    moved: list[tuple[Path, Path]] = []
    try:
        row = conn.execute("SELECT * FROM listings WHERE id=?", (listing_id,)).fetchone()
        if not row:
            conn.rollback()
            return None
        code = row["code"] if isinstance(row, sqlite3.Row) else row["code"]
        attachments = [dict(r) for r in conn.execute(
            "SELECT * FROM attachments WHERE listing_id=?", (listing_id,)
        ).fetchall()]
        shares = [dict(r) for r in conn.execute(
            "SELECT * FROM shares WHERE listing_id=?", (listing_id,)
        ).fetchall()]
        attachment_ids = [str(a["id"]) for a in attachments]
        share_tokens = [str(s["token"]) for s in shares if s.get("token")]
        stored_names = list(dict.fromkeys(str(a["stored_name"]) for a in attachments if a.get("stored_name")))
        staging = upload_dir / ".purge"
        for stored_name in stored_names:
            src = upload_dir / stored_name
            if not src.is_file():
                continue
            staging.mkdir(parents=True, exist_ok=True)
            dst = staging / (secrets.token_hex(8) + "_" + Path(stored_name).name)
            src.replace(dst)
            moved.append((src, dst))
        conn.execute("DELETE FROM attachments WHERE listing_id=?", (listing_id,))
        conn.execute("DELETE FROM shares WHERE listing_id=?", (listing_id,))
        audit_clauses = ["(entity_type='listing' AND entity_id IN (?,?))"]
        audit_params: list[str] = [str(listing_id), str(code)]
        if attachment_ids:
            audit_clauses.append(
                "entity_type='attachment' AND entity_id IN (" + ",".join("?" for _ in attachment_ids) + ")"
            )
            audit_params.extend(attachment_ids)
        if share_tokens:
            audit_clauses.append(
                "entity_type='share' AND entity_id IN (" + ",".join("?" for _ in share_tokens) + ")"
            )
            audit_params.extend(share_tokens)
        audit_rows = conn.execute(
            "SELECT COUNT(*) FROM audit_logs WHERE " + " OR ".join(audit_clauses), audit_params
        ).fetchone()[0]
        conn.execute("DELETE FROM audit_logs WHERE " + " OR ".join(audit_clauses), audit_params)
        conn.execute("DELETE FROM listings WHERE id=?", (listing_id,))
        conn.commit()
    except Exception:
        conn.rollback()
        for src, dst in reversed(moved):
            try:
                if dst.exists():
                    src.parent.mkdir(parents=True, exist_ok=True)
                    dst.replace(src)
            except Exception:
                pass
        raise
    cleanup_errors = []
    for _, dst in moved:
        try:
            dst.unlink(missing_ok=True)
        except Exception as exc:
            cleanup_errors.append(str(exc))
    try:
        (upload_dir / ".purge").rmdir()
    except Exception:
        pass
    return {
        "listing_id": listing_id, "code": str(code),
        "attachments": len(attachments), "files_removed": len(moved),
        "shares": len(shares), "audit_logs_removed": int(audit_rows),
        "cleanup_errors": cleanup_errors,
    }
