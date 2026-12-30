"""Rule-based matching between supply and demand listings."""
from __future__ import annotations

import json
import sqlite3


def _qty_bounds(x: dict) -> tuple[float | None, float | None]:
    q = x.get("quantity")
    qmin = x.get("quantity_min")
    qmax = x.get("quantity_max")
    if qmin is None and qmax is None and q is not None:
        qmin = qmax = q
    if qmin is None:
        qmin = q
    if qmax is None:
        qmax = q
    # A split-able supply can be sold from split_min upward.
    if x.get("can_split") and x.get("split_min"):
        try:
            qmin = min(float(qmin), float(x["split_min"])) if qmin is not None else float(x["split_min"])
        except Exception:
            pass
    return (float(qmin) if qmin is not None else None, float(qmax) if qmax is not None else None)


def money_total_same(m: list[dict]) -> dict[str, float]:
    out: dict[str, float] = {}
    for c in m or []:
        cur = c.get("currency") or ""
        out[cur] = out.get(cur, 0.0) + float(c.get("amount") or 0)
    return out


def _qty_text(a, b) -> str:
    def one(x):
        mn, mx = _qty_bounds(x)
        if mn is None and mx is None:
            return "未填"
        if mn == mx:
            return f"{int(mn):g} {x.get('quantity_unit') or '台'}"
        return f"{int(mn):g}–{int(mx):g} {x.get('quantity_unit') or '台'}"
    return f"{one(a)} ↔ {one(b)}"


def score_pair(supply: dict, demand: dict) -> dict | None:
    if supply.get("direction") != "sell" or demand.get("direction") != "buy":
        return None
    if supply.get("status") in ("closed", "expired") or demand.get("status") in ("closed", "expired"):
        return None

    supply_model = (supply.get("gpu_model") or "").strip()
    demand_model = (demand.get("gpu_model") or "").strip()
    if supply_model and demand_model and supply_model != demand_model:
        return None
    if not supply_model or not demand_model:
        return None

    score = 30
    reasons = [f"GPU 型号一致：{supply_model}"]
    watchouts: list[str] = []

    # Quantity overlap
    smn, smx = _qty_bounds(supply)
    dmn, dmx = _qty_bounds(demand)
    if smn is not None and smx is not None and dmn is not None and dmx is not None:
        overlap_lo, overlap_hi = max(smn, dmn), min(smx, dmx)
        if overlap_lo <= overlap_hi:
            score += 25
            reasons.append(f"数量可匹配：{_qty_text(supply, demand)}")
        else:
            watchouts.append(f"数量不重叠：{_qty_text(supply, demand)}")
            score -= 20
        if supply.get("can_split") and supply.get("split_min"):
            if dmn is not None and dmn < float(supply["split_min"]):
                watchouts.append(f"买方最少 {dmn:g} 台，低于卖方起拆 {supply['split_min']} 台")
    else:
        score += 10
        reasons.append("数量条件待补充，暂按中性匹配")
        watchouts.append("数量信息不完整")

    # Price component compatibility
    ss = money_total_same(supply.get("main_money") or [])
    ds = money_total_same(demand.get("main_money") or [])
    dc = money_total_same(demand.get("cap_money") or [])
    same_cur = set(ss) & set(ds)
    if ss and ds:
        score += 8
        if same_cur:
            reasons.append("主合同币种相同：" + "、".join(sorted(same_cur)))
            # if demand gave an upper cap, compare same currency
            caps = dc or ds
            ok = False
            for cur in same_cur:
                if cur in caps and caps[cur] and ss[cur] <= caps[cur]:
                    ok = True
            if ok:
                score += 10
                reasons.append("卖方主合同金额在买方上限内")
            elif caps:
                watchouts.append("卖方报价高于买方上限（同币种对比），需议价")
        else:
            score += 2
        watchouts.append("供应方与需求方币种不同，跨币种比价需人工确认")
    else:
        watchouts.append("金额信息不完整，无法比价")

    # Rebate direction
    rs, rd = supply.get("rebate_side"), demand.get("rebate_side")
    payer = {"buy": "买方承担", "sell": "卖方承担", "none": "无居间费", "pending": "待确认"}
    if rs and rd and rs != "pending" and rd != "pending":
        if rs == rd:
            score += 10
            reasons.append(payer.get(rs, "待确认") + "居间费条件一致")
        else:
            score += 3
            watchouts.append(f"居间费承担方不同：供应方 {payer.get(rs, rs)} / 需求方 {payer.get(rd, rd)}")
    else:
        watchouts.append("居间费承担方待确认")

    # Trade location
    ls, ld = (supply.get("trade_location") or "").strip(), (demand.get("trade_location") or "").strip()
    if ls and ld and ls == ld:
        score += 5
        reasons.append("交易地一致")
    elif not ls or not ld:
        watchouts.append("交易地待确认")
    else:
        watchouts.append("交易地不同（不阻止匹配）")

    # Shared requirements
    sr, dr = set(supply.get("requirements") or []), set(demand.get("requirements") or [])
    if sr & dr:
        score += 5
        reasons.append("共同交易强制条件：" + "、".join(list(sr & dr)[:3]))
    else:
        score += 1

    score = max(0, min(100, int(round(score))))
    return {
        "key": f'{supply["id"]}-{demand["id"]}',
        "supply_id": supply["id"],
        "demand_id": demand["id"],
        "score": score,
        "reasons": reasons[:6],
        "watchouts": watchouts[:5],
        "supply": compact(supply),
        "demand": compact(demand),
    }


def compact(x: dict) -> dict:
    keys = [
        "id", "code", "direction", "status", "is_featured", "supply_type", "supply_cycle", "title", "brand", "gpu_model", "gpu_category",
        "spec", "cx_version", "quantity", "quantity_unit", "quantity_min", "quantity_max",
        "can_split", "split_min", "main_money", "commission_money",
        "rebate_side", "cap_money", "invoice_mode", "trade_location", "trade_time", "trade_dates",
        "requirements", "sale_notes", "flow_steps", "owner_name",
        "created_at", "updated_at",
    ]
    return {k: x.get(k) for k in keys}


def get_all_matches(conn: sqlite3.Connection, specific: list[dict] | None = None, limit: int = 100,
                    min_score: int = 45) -> list[dict]:
    """Compute candidate pairs. If specific is provided, return matches for those listings only."""
    if specific is not None:
        ids = [int(x["id"]) for x in specific]
        if not ids:
            return []
        rows = conn.execute(
            "SELECT * FROM listings WHERE deleted=0 AND status NOT IN ('closed','expired')"
        ).fetchall()
    else:
        rows = conn.execute(
            "SELECT * FROM listings WHERE deleted=0 AND status NOT IN ('closed','expired')"
        ).fetchall()

    from db import listing_to_dict
    lists = [listing_to_dict(r) for r in rows]
    sells = [x for x in lists if x["direction"] == "sell"]
    buys = [x for x in lists if x["direction"] == "buy"]
    out: list[dict] = []
    for s in sells:
        for d in buys:
            if specific is not None and s["id"] not in ids and d["id"] not in ids:
                continue
            m = score_pair(s, d)
            if m and m["score"] >= min_score:
                out.append(m)
    out.sort(key=lambda m: (-m["score"], -max(m["supply_id"], m["demand_id"])))
    return out[:limit]
