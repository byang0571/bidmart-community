"""BidMart Chinese supply/demand message parser.

The parser is deliberately conservative: it extracts clear facts and puts
ambiguous or missing information into `warnings` so the UI can ask the user.
"""
from __future__ import annotations

import re
from datetime import date, timedelta
from typing import Any

from trade_schedule import cx_has_both, extract_cx_version, extract_trade_dates


TRAD = str.maketrans({
    "買": "买", "賣": "卖", "萬": "万", "這": "这", "個": "个", "貨": "货",
    "幣": "币", "臺": "台", "電": "电", "匯": "汇", "滙": "汇", "簽": "签",
    "約": "约", "驗": "验", "資": "资", "證": "证", "據": "据", "樓": "楼",
    "從": "从", "並": "并", "頭": "头", "總": "总", "價": "价", "數": "数",
    "國": "国", "際": "际", "區": "区", "點": "点", "鏈": "链", "轉": "转",
    "億": "亿", "網": "网", "絡": "络", "賬": "账", "帳": "账", "銀": "银",
    "證": "证", "齊": "齐", "單": "单", "據": "据", "實": "实", "現": "现",
})

CURRENCIES = {
    "CNY": "CNY", "RMB": "CNY", "人民币": "CNY", "人民幣": "CNY",
    "¥": "CNY", "￥": "CNY",
    "HKD": "HKD", "HK$": "HKD", "港币": "HKD", "港幣": "HKD", "港元": "HKD",
    "USD": "USD", "US$": "USD", "美元": "USD", "美金": "USD",
    "USDT": "USDT", "U": "USDT", "泰达币": "USDT", "泰達幣": "USDT", "TETHER": "USDT",
}

BRANDS = [
    ("超微", ("超微", "超威", "supermicro", "smci")),
    ("戴尔", ("戴尔", "戴爾", "dell")),
    ("华硕", ("华硕", "華碩", "asus")),
    ("技嘉", ("技嘉", "gigabyte")),
    ("浪潮", ("浪潮", "inspur")),
    ("联想", ("联想", "聯想", "lenovo")),
    ("惠普", ("惠普", "hpe", "hewlett")),
    ("英伟达", ("英伟达", "英偉達", "nvidia")),
]

LOCATION_WORDS = [
    ("中国香港", "香港", "overseas"),
    ("中国澳门", "澳门", "overseas"),
    ("中国台湾", "台湾", "overseas"),
    ("新加坡", "新加坡", "overseas"),
    ("美国", "美国", "overseas"),
    ("日本", "日本", "overseas"),
    ("韩国", "韩国", "overseas"),
    ("马来西亚", "马来西亚", "overseas"),
    ("英国", "英国", "overseas"),
    ("加拿大", "加拿大", "overseas"),
    ("澳大利亚", "澳大利亚", "overseas"),
    ("阿联酋", "迪拜", "overseas"),
    ("深圳", "深圳", "domestic"),
    ("上海", "上海", "domestic"),
    ("北京", "北京", "domestic"),
    ("广州", "广州", "domestic"),
    ("杭州", "杭州", "domestic"),
    ("成都", "成都", "domestic"),
    ("郑州", "郑州", "domestic"),
    ("武汉", "武汉", "domestic"),
    ("南京", "南京", "domestic"),
    ("国内", "国内", "domestic"),
    ("中国大陆", "中国大陆", "domestic"),
]

REQUIREMENT_TERMS = [
    "主体审核", "营业执照", "CIS", "资信证明", "脱敏余额截图", "验资",
    "约同台", "签合同", "律师楼签大小合同", "律师楼签约", "看货", "验货",
    "提货", "仓前验", "不动账", "压一付一", "直接进仓看货",
]

_MONEY_WITH_CUR = re.compile(
    r"(?P<cur>USDT|US\$|USD|HK\$|HKD|CNY|RMB|泰达币|泰達幣|港币|港幣|港元|"
    r"人民币|人民幣|美元|美金|Tether|[Uu](?![A-Za-z]))"
    r"\s*(?P<num>\d+(?:\.\d+)?)\s*(?P<unit>万|億|亿|w|W|k|K)?",
    re.IGNORECASE,
)
_PLAIN_UNIT = re.compile(r"(?P<num>\d+(?:\.\d+)?)\s*(?P<unit>万|亿)")


def numeric_unit(unit: str | None) -> float:
    if not unit:
        return 1.0
    if unit in ("万", "w", "W"):
        return 10_000.0
    if unit in ("亿", "億"):
        return 100_000_000.0
    if unit in ("k", "K"):
        return 1_000.0
    return 1.0


def norm(text: str) -> str:
    return (text or "").translate(TRAD)


def canon_currency(token: str) -> str:
    t = (token or "").strip()
    return CURRENCIES.get(t) or CURRENCIES.get(t.upper()) or CURRENCIES.get(t.replace("$", "S")) or t.upper()


def _clean_money_component(cur: str, amount: float, method: str = "", note: str = "") -> dict:
    return {"currency": cur, "amount": round(float(amount), 2), "method": method, "note": note}


def parse_money_text(text: str, default_currency: str | None = "CNY") -> list[dict]:
    """Parse text such as `USD 150万 + USDT 20万` or `CNY 2370万; USD 3万`.

    Returns a list of money components. If there is no explicit currency and
    default_currency is provided, that currency is used (with the caller able
    to tell the user it was inferred).
    """
    t = norm(text).strip()
    # Numeric thousands separators are common in copied/price-formatted text:
    # "CNY 2,350万" / "CNY 23,500,000". Only remove commas that sit between
    # digits so list separators and prose commas remain intact.
    t = re.sub(r"(?<=\d)[,，](?=\d)", "", t)
    if not t:
        return []
    found: list[dict] = []
    for m in _MONEY_WITH_CUR.finditer(t):
        cur = canon_currency(m.group("cur"))
        if cur not in ("CNY", "HKD", "USD", "USDT"):
            continue
        amount = float(m.group("num")) * numeric_unit(m.group("unit"))
        found.append(_clean_money_component(cur, amount))
    if found:
        return found
    # No currency token: accept amounts with 万/亿 as CNY-ish.
    if default_currency:
        for m in _PLAIN_UNIT.finditer(t):
            amount = float(m.group("num")) * numeric_unit(m.group("unit"))
            found.append(_clean_money_component(default_currency, amount))
        if found:
            return found
        # bare numbers (e.g. "268+13=281") → use default currency
        for m in re.finditer(r"\d+(?:\.\d+)?", t):
            found.append(_clean_money_component(default_currency, float(m.group(0)) * 10000))
    return found


def _extract_formula(t: str) -> tuple[list[dict], list[dict], list[str]] | None:
    """Parse formulas like 2370+30=2400万 and 268+13=281.

    Returns (main_money, commission_money, warnings).
    """
    m = re.search(
        r"(?P<a>\d+(?:\.\d+)?)\s*(?P<ua>万|亿)?\s*\+\s*(?P<b>\d+(?:\.\d+)?)\s*"
        r"(?P<ub>万|亿)?\s*=\s*(?P<c>\d+(?:\.\d+)?)\s*(?P<uc>万|亿)?",
        t,
    )
    if not m:
        return None
    unit = m.group("ua") or m.group("ub") or m.group("uc")
    mult = numeric_unit(unit)
    warnings: list[str] = []
    if not unit:
        # The chat convention in the supplied examples is 万 when omitted.
        mult = 10000.0
        warnings.append("金额单位未明，已按“万”估算，请确认")
    a = float(m.group("a")) * mult
    b = float(m.group("b")) * mult
    c = float(m.group("c")) * mult
    if abs((a + b) - c) > max(1.0, c * 0.0001):
        warnings.append("原文算式验算不通过，请核对主合同、原单居间合同与合计")
    return (
        [_clean_money_component("CNY", a)],
        [_clean_money_component("CNY", b)],
        warnings,
    )


_AMOUNT_TOKEN = re.compile(
    r"(?<![A-Za-z0-9.])(?:(?P<cur>USDT|US\$|USD|HK\$|HKD|CNY|RMB|"
    r"泰达币|泰達幣|港币|港幣|港元|人民币|人民幣|美元|美金|Tether|"
    r"[Uu](?![A-Za-z]))\s*)?"
    r"(?P<num>\d+(?:\.\d+)?)\s*(?P<unit>万|萬|億|亿|[wWkK])?(?![A-Za-z])",
    re.IGNORECASE,
)


def _price_stack_gap(t: str, a: dict, b: dict) -> str:
    return t[a["end"]:b["start"]]


def _extract_price_stack(t: str) -> tuple[list[dict], list[dict], list[dict], list[str]] | None:
    """Parse the brokerage quote stack `200+5` / `200+5+5` / `A+B=total`.

    In this business, a bare plus stack is not a multi-currency payment split:
    the first amount is the main contract, the second is the original listing's
    intermediary contract, and the optional third is our team's added fee.
    """
    tokens: list[dict] = []
    for m in _AMOUNT_TOKEN.finditer(t):
        raw_cur = m.group("cur")
        cur = canon_currency(raw_cur) if raw_cur else ""
        if raw_cur and cur not in ("CNY", "HKD", "USD", "USDT"):
            continue
        tokens.append({"currency": cur, "num": float(m.group("num")),
                       "unit": m.group("unit") or "", "start": m.start(), "end": m.end()})

    i = 0
    while i < len(tokens) - 1:
        run = [tokens[i]]
        j = i + 1
        while j < len(tokens) and re.fullmatch(r"\s*\+\s*", _price_stack_gap(t, run[-1], tokens[j])):
            run.append(tokens[j])
            j += 1
        if len(run) >= 2:
            total = None
            if j < len(tokens) and re.fullmatch(r"\s*=\s*", _price_stack_gap(t, run[-1], tokens[j])):
                total = tokens[j]
            warnings: list[str] = []
            all_tokens = run + ([total] if total else [])
            unit_hint = next((tok["unit"] for tok in all_tokens if tok["unit"]), "")
            if unit_hint:
                default_mult = numeric_unit(unit_hint)
            else:
                default_mult = 10000.0
                warnings.append("金额单位未明，已按“万”估算，请确认")

            first_explicit = next((tok["currency"] for tok in run if tok["currency"]), "")
            if not run[0]["currency"] and first_explicit:
                warnings.append("首个金额未标币种，已按同链后续币种显示，请确认")
            if not any(tok["currency"] for tok in run):
                warnings.append("原文未注明币种，已按 CNY 显示，请确认")
            current_cur = run[0]["currency"] or first_explicit or "CNY"
            parts: list[dict] = []
            for tok in run:
                if tok["currency"]:
                    current_cur = tok["currency"]
                mult = numeric_unit(tok["unit"].upper()) if tok["unit"] else default_mult
                parts.append(_clean_money_component(current_cur, tok["num"] * mult))

            if len(parts) == 2:
                warnings.append("原文按 A+B 报价：A=主合同金额，B=原单居间合同金额，请确认")
            else:
                warnings.append("原文含三段及以上报价：系统仅识别第1段为主合同金额、第2段为原单居间合同金额，其余分段不再记录，请人工确认")
            if len(parts) > 3:
                warnings.append("报价链超过3段，系统仅取前2段，其余请人工确认")

            if total:
                total_mult = numeric_unit(total["unit"].upper()) if total["unit"] else default_mult
                total_amount = total["num"] * total_mult
                total_cur = total["currency"] or current_cur
                used = parts[:2]
                if len(parts) == len(run) and len({p["currency"] for p in used} | {total_cur}) == 1:
                    if abs(sum(float(p["amount"]) for p in used) - total_amount) > max(1.0, total_amount * 0.0001):
                        warnings.append("原文算式验算不通过，请核对主合同、原单居间合同与合计")
            return parts[:1], parts[1:2], warnings
        i = j
    return None


def _extract_money(t: str, models: list[dict]) -> tuple[list[dict], list[dict], list[dict], list[str]]:
    """Return (main, commission, cap, warnings). Team fees are not recorded."""
    warnings: list[str] = []
    main: list[dict] = []
    commission: list[dict] = []
    cap: list[dict] = []

    # 0) Brokerage quote stack: 200+5 / 200+5+5 / A+B=total.
    stacked = _extract_price_stack(t)
    if stacked:
        main, commission, sw = stacked
        warnings.extend(sw)
        cm = re.search(r"上限\s*(USDT|USD|HKD|CNY|RMB|美元|美金|港币|人民币)?\s*(\d+(?:\.\d+)?)\s*(万|亿)?", t)
        if cm:
            cap_cur = canon_currency(cm.group(1)) if cm.group(1) else main[0]["currency"]
            cap_mult = numeric_unit(cm.group(3)) if cm.group(3) else (10000.0 if "万" in t else 1.0)
            cap.append(_clean_money_component(cap_cur, float(cm.group(2)) * cap_mult))
        return main, commission, cap, warnings

    # 1) Explicit multi-currency / currency-tagged numbers.
    cur_matches = list(_MONEY_WITH_CUR.finditer(t))
    # Remove tail currency token matches which are just words (e.g. 美金结算).
    cur_amounts: list[dict] = []
    for m in cur_matches:
        cur = canon_currency(m.group("cur"))
        if cur in ("CNY", "HKD", "USD", "USDT"):
            cur_amounts.append(_clean_money_component(cur, float(m.group("num")) * numeric_unit(m.group("unit"))))
    if cur_amounts:
        # If the message contains a formula with currencies, main + commission are
        # the two sides; otherwise all currency-tagged amounts are main components.
        if "+" in t and re.search(r"=\s*\d", t):
            # e.g. USD 150万 + USD 3万 = USD 153万 → first is main, second commission
            main = cur_amounts[:1]
            commission = cur_amounts[1:]
        else:
            main = cur_amounts
            if len(main) > 1:
                warnings.append("检测到多币种组合：" + _compact_money(main) + "（不自动合计）")
        # Cap in a currency-tagged message? skip for now unless explicit 上限.
        cm = re.search(r"上限\s*(USDT|USD|HKD|CNY|RMB|美元|美金|港币|人民币)?\s*(\d+(?:\.\d+)?)\s*(万|亿)?", t)
        if cm:
            cap_cur = canon_currency(cm.group(1)) if cm.group(1) else main[0]["currency"] if main else "CNY"
            cap_mult = numeric_unit(cm.group(3)) if cm.group(3) else (10000.0 if "万" in t else 1.0)
            cap.append(_clean_money_component(cap_cur, float(cm.group(2)) * cap_mult))
        return main, commission, cap, warnings

    # 2) Plain number formula (2370+30=2400万 / 268+13=281).
    formula = _extract_formula(t)
    if formula:
        main, commission, fw = formula
        warnings.extend(fw)
        cm = re.search(r"上限\s*(\d+(?:\.\d+)?)\s*(万|亿)?", t)
        if cm:
            cap_mult = numeric_unit(cm.group(2)) if cm.group(2) else (10000.0 if "万" in t else 1.0)
            cap.append(_clean_money_component("CNY", float(cm.group(1)) * cap_mult))
        return main, commission, cap, warnings

    # 3) 上限 x万, remove it from the text before looking for the main price.
    cap_match = re.search(r"上限\s*(?:CNY|RMB|人民币)?\s*(\d+(?:\.\d+)?)\s*(万|亿)?", t)
    working = t
    if cap_match:
        cap_mult = numeric_unit(cap_match.group(2)) if cap_match.group(2) else (10000.0 if "万" in t else 1.0)
        cap.append(_clean_money_component("CNY", float(cap_match.group(1)) * cap_mult))
        working = t[:cap_match.start()] + t[cap_match.end():]

    # 4) 2410万, 2365万 etc.
    pm = _PLAIN_UNIT.search(working)
    if pm:
        main = [_clean_money_component("CNY", float(pm.group("num")) * numeric_unit(pm.group("unit")))]
        warnings.append("原文未注明币种，已按 CNY 显示，请确认")
    elif cap:
        warnings.append("原文未注明币种，已按 CNY 显示，请确认")

    return main, commission, cap, warnings


def _compact_money(parts: list[dict]) -> str:
    return " + ".join(f"{p['currency']} {fmt_amount(p['amount'])}" for p in parts)


def fmt_amount(n: float) -> str:
    n = float(n or 0)
    if abs(n) >= 100_000_000:
        return f"{n / 100_000_000:g}亿"
    if abs(n) >= 10_000:
        v = n / 10000
        return f"{v:g}万"
    return f"{n:g}"


def _extract_quantity(t: str) -> dict:
    ranges = []
    for m in re.finditer(r"(\d+)\s*(?:[-–—~至到]\s*(\d+))?\s*(台|套|张|片)", t):
        start = m.start()
        prev = t[max(0, start - 4):start]
        if any(k in prev for k in ("可拆", "起拆", "拆分", "握手单")):
            continue
        after = t[m.end():m.end() + 4]
        if "起订" in after or "起批" in after:
            continue
        # 「现场 8 个压测位 / 可同时压测 8 台机」是检测能力，不是可交易数量。
        nearby = t[max(0, start - 10):start]
        if any(k in nearby for k in ("压测", "测试", "机位", "工位")):
            continue
        ranges.append((int(m.group(1)), int(m.group(2)) if m.group(2) else int(m.group(1)), m.group(3)))
    qty = {}
    if ranges:
        a, b, unit = ranges[0]
        qty["quantity"] = b
        qty["quantity_min"] = a
        qty["quantity_max"] = b
        if unit:
            qty["quantity_unit"] = unit
    # MOQ / 起订数量 is intentionally different from total quantity: only the
    # minimum order quantity is known, total quantity is not inferred.
    moq = re.search(
        r"(?:起订(?:量|数量)?\s*[:：]?\s*(\d+(?:\.\d+)?)\s*(套|台|张|片)?)"
        r"|(?:(\d+(?:\.\d+)?)\s*(套|台|张|片)\s*(?:起订|起批|起售))",
        t,
    )
    if moq:
        if moq.group(1):
            num, unit = moq.group(1), (moq.group(2) or "套")
        else:
            num, unit = moq.group(3), (moq.group(4) or "套")
        qty["quantity"] = None
        qty["quantity_min"] = float(num)
        qty["quantity_max"] = None
        qty["quantity_unit"] = unit or "套"
        qty["moq"] = True
    sm = re.search(r"(?:可拆|起拆|可分拆|可分)\s*(\d+)\s*(?:台|套)", t)
    if sm:
        qty["can_split"] = True
        qty["split_min"] = int(sm.group(1))
    return qty


def _extract_flow(t: str) -> list[dict]:
    m = re.search(r"(?:交易流程|流程)\s*(?:是\s*)?(?:[:：]\s*)?(.*)", t)
    if not m:
        return []
    s = m.group(1)
    s = re.sub(r"^[\s:：是]+", "", s)
    # Stop at a clear sentence end.
    s = s.split("。")[0].split("\n")[0].strip().strip("；; ")
    s = s.replace("不动帐", "不动账")
    # Remove trailing timing phrases.
    s = re.sub(r"[，,；;]?\s*(?:今天|今日|明天|明日|尽快|马上)\s*(?:可以|可)?\s*交易\s*[；;。]?$", "", s)
    # "提供CIS，开资信证明，双方到律师楼签约大小合同 签约后下午交货压一付一 這個快"
    parts = [p.strip(" ，,；;。") for p in re.split(r"[-–—→>，,；;、]+|\s{2,}|\s+", s) if p.strip(" ，,；;。")]
    # The above split on single spaces keeps tokens like "签约后下午交货压一付一" as one step,
    # which is acceptable; normalize traditional characters and remove filler.
    parts = [norm(p).replace("這個快", "").replace("这个快", "").strip() for p in parts]
    parts = [p.replace("不动帐", "不动账") for p in parts if p]
    cleaned_parts = []
    for p in parts:
        p = re.sub(r"^[\s:：是]+", "", p).strip()
        p = re.sub(r"(?<=[\u4e00-\u9fff])(?=CIS)", " ", p, flags=re.I)
        p = re.sub(r"(?<=CIS)(?=[\u4e00-\u9fff])", " ", p, flags=re.I)
        p = re.sub(r"\s+", " ", p).strip()
        if p:
            cleaned_parts.append(p)
    parts = cleaned_parts
    # Deduplicate consecutive equal tokens.
    out: list[dict] = []
    for p in parts:
        if out and out[-1]["title"] == p:
            continue
        out.append({"title": p})
    return out


def _extract_location(t: str) -> tuple[str, str, str, str]:
    region = ""
    city = ""
    ltype = "pending"
    goods = ""
    for reg, word, typ in LOCATION_WORDS:
        if word and word in t:
            region = reg
            city = word if word not in ("国内", "中国大陆") else ""
            ltype = typ
            break
    return ltype, region, city, goods


def _buyer_requirement_category(term: str) -> str:
    if term in ("营业执照", "资信证明", "脱敏余额截图", "CIS"):
        return "证照"
    if term == "验资":
        return "验资"
    if "合同" in term:
        return "合同"
    if term in ("看货", "验货", "提货", "仓前验", "约同台", "直接进仓看货"):
        return "验收/交付"
    if term in ("不动账", "压一付一"):
        return "付款"
    if term == "主体审核":
        return "主体审核"
    return "其他"


def _buyer_name_capture(t: str, patterns: list[str], reject: tuple[str, ...] = ()) -> str:
    for pat in patterns:
        m = re.search(pat, t)
        if not m:
            continue
        val = m.group(1).strip(" ：:，,。；;、\"“”'")
        val = re.split(r"不能|不线上|无法|不会|需要|须|并且|而且|所以|因此|安排|支付|签约|同时", val)[0].strip()
        if val and not any(x in val for x in reject):
            return val[:80]
    return ""


def _extract_buyer_profile(t: str) -> dict[str, Any]:
    """Extract buyer-oriented structure, preference and dynamic requirement
    items from a free-form Chinese procurement message. All results are an
    editable draft; ambiguous/missing values stay empty or warn upstream."""
    a_sign = bool(re.search(
        r"A\s*签\s*B\s*付|代采|代签|安排.{0,16}公司.{0,20}签(?:订|署)?[^，,。；;\n]{0,8}合同|"
        r"由.{0,12}公司.{0,10}签(?:订|署)?[^，,。；;\n]{0,8}合同",
        t, re.I,
    ))
    trade_structure = "a_sign_b_pay" if a_sign else "direct"

    final_buyer = _buyer_name_capture(
        t,
        [
            r"(?:最终买家|实际买家|实际付款方|最终付款方)(?:为|是|叫|[:：])?\s*([^\s，,。；;\n]{1,30})",
            r"(?:最终买家|实际买家)(?:为|是|叫|[:：])\s*([\u4e00-\u9fffA-Za-z0-9（）()·\-]{1,30})",
        ],
        reject=("最终买家", "实际买家", "买方", "买家", "一家", "某"),
    )
    signing_company = _buyer_name_capture(
        t,
        [
            r"(?:签约公司|代签公司|签约主体|受托公司)(?:为|是|叫|[:：])?\s*([^\s，,。；;\n]{1,40})",
            r"(?:安排|委托|由)\s*([\u4e00-\u9fffA-Za-z0-9（）()·\-]{2,30}公司)\s*(?:进行|负责|代为)?签",
        ],
        reject=("一家", "某", "这家", "该", "公司", "他们", "最终买家", "我方", "买家", "对方", "当地"),
    )
    if a_sign:
        if re.search(r"(?:支付|付款).{0,12}(?:最终买家|实际买家)|(?:最终买家|实际买家).{0,12}(?:支付|付款)", t):
            payment_party = "final_buyer"
        elif re.search(r"(?:支付|付款).{0,12}(?:签约公司|代签公司)|(?:签约公司|代签公司).{0,12}(?:支付|付款)", t):
            payment_party = "signing_company"
        else:
            payment_party = "final_buyer"
    else:
        payment_party = ""
    agent_agreement = bool(re.search(r"代采协议|委托代采|授权代签|授权.{0,8}签", t)) or a_sign
    final_buyer_not_sign = bool(re.search(
        r"(?:不能|不|无需|不需要).{0,4}(?:直接)?签(?:订|署)?[^，,。；;\n]{0,8}合同|"
        r"(?:最终买家|实际买家).{0,8}(?:不直接签|不签合同|不出面签)",
        t,
    ))
    license_not_online = bool(
        re.search(r"(?:不能|不|无需|不需要).{0,6}(?:线上|在线).{0,8}(?:发|发送|提供|上传)?[^，,。；;\n]{0,6}营业执照", t)
        or re.search(r"营业执照.{0,12}(?:不|不能|无需|不需要).{0,6}(?:线上|在线|上传|发送|提供)", t)
    )
    onsite_verification = bool(re.search(
        r"现场.{0,10}(?:配合|可以|可|接受|支持)?.{0,6}验资|验资.{0,10}(?:现场|到场|面验)", t
    ))

    prefer_sell = bool(re.search(
        r"卖方返|卖家返|卖返|卖方承担|卖家承担|卖方返佣|卖家返佣|由卖方|由卖家|卖方优先|卖家优先|"
        r"(?:卖方|卖家).{0,10}(?:优先|承担|让利|返点|返佣|返)",
        t,
    ))
    accept_buy = bool(re.search(
        r"买方返|买家返|买返|买方承担|买家承担|买方返佣|买家返佣|由买方|由买家|买方兜底|买家兜底|"
        r"(?:买方|买家).{0,12}(?:也|都|同样)?(?:可以|能|可|愿意)?(?:返|承担|让利|返点|返佣)|"
        r"(?:卖方|卖家).{0,8}(?:不能|无法|不).{0,8}返.{0,12}(?:买方|买家)",
        t,
    ))

    reqs: list[dict[str, Any]] = []

    def add_req(text: str, level: str = "hard", category: str = "其他", visibility: str = "public") -> None:
        text = text.strip()
        if text and not any(x["text"] == text for x in reqs):
            reqs.append({"text": text[:500], "level": level, "category": category, "visibility": visibility})

    if trade_structure == "a_sign_b_pay":
        add_req("须接受 A签B付：由最终买家安排的签约公司签署采购合同，最终买家不直接签合同", "hard", "交易结构")
        if payment_party == "final_buyer":
            add_req("付款由最终买家完成，签约公司不承担最终付款", "hard", "付款")
        if license_not_online:
            add_req("最终买家不线上提供营业执照，本系统不要求上传", "hard", "证照")
        if agent_agreement:
            add_req("最终买家向签约公司出具《代采协议》；线上仅确认状态，不强制上传", "hard", "代采协议")
        if onsite_verification:
            add_req("可现场配合验资，时间、地点及方式另行确认", "hard", "验资")

    for term in REQUIREMENT_TERMS:
        if term not in t:
            continue
        if trade_structure == "a_sign_b_pay" and term in ("营业执照", "验资", "签合同"):
            continue
        add_req(term, "hard", _buyer_requirement_category(term))

    external = ""
    if trade_structure == "a_sign_b_pay":
        first = "须接受 A签B付交易结构：由最终买家安排的签约公司签署采购合同，最终买家不直接签合同"
        if payment_party == "final_buyer":
            first += "，付款由最终买家完成"
        first += "。"
        tail = []
        if license_not_online:
            tail.append("最终买家不线上提供营业执照")
        if onsite_verification:
            tail.append("可现场配合验资")
        if agent_agreement:
            tail.append("最终买家向签约公司出具《代采协议》")
        external = first + ("，".join(tail) + "。" if tail else "")
    else:
        public_texts = [x["text"] for x in reqs if x["visibility"] == "public"]
        external = ("；".join(public_texts) + "。") if public_texts else ""

    internal_note = ""
    if final_buyer or signing_company or trade_structure == "a_sign_b_pay":
        segs = []
        if final_buyer:
            segs.append(f"最终买家：{final_buyer}（仅内部可见）")
        if signing_company:
            segs.append(f"签约公司：{signing_company}")
        elif trade_structure == "a_sign_b_pay":
            segs.append("签约公司：由最终买家安排，名称待补充")
        internal_note = "；".join(segs) + "。对外不公开最终买家名称、联系人及证照资料；具体对接与验资时间地点另行确认。"

    return {
        "trade_structure": trade_structure,
        "rebate_prefer_sell": prefer_sell,
        "rebate_accept_buy": accept_buy,
        "final_buyer_internal": final_buyer,
        "signing_company": signing_company,
        "payment_party": payment_party,
        "agent_agreement_confirm": agent_agreement,
        "final_buyer_not_sign": final_buyer_not_sign,
        "license_not_online": license_not_online,
        "onsite_verification": onsite_verification,
        "expected_delivery": "",
        "payment_terms": "",
        "invoice_requirement": "",
        "external_requirements": external,
        "internal_note": internal_note,
        "requirements": reqs,
    }


def parse_message(text: str, models: list[dict], today: date | None = None) -> dict[str, Any]:
    """Parse free-form Chinese message. `models` is a list of dicts from models table."""
    today = today or date.today()
    raw = text or ""
    t = re.sub(r"(?<=\d)[,，](?=\d)", "", norm(raw).strip())
    warnings: list[str] = []

    # Direction
    direction = None
    if re.search(r"(出售|售卖|出让|供给|供货|现货出售|出\s*\d|S\s*\d)", t):
        direction = "sell"
    elif re.search(r"(求购|采购|收购|需求|买入)", t):
        direction = "buy"
    if direction is None:
        warnings.append("原文未写明方向（出售 / 采购），请选择")
        direction = "sell"

    # Seller supply classification. Only explicit futures wording switches the
    # type; a futures message without a usable cycle gets a confirmation warning
    # and the UI/backend still require the seller to fill it before saving.
    supply_type = "spot" if direction == "sell" else ""
    supply_cycle = ""
    if direction == "sell":
        if re.search(r"期货|期单", t):
            supply_type = "futures"
            cm = re.search(
                r"(?:供货周期|供货期|交货周期|交期|交付周期|周期)\s*[:：]?\s*([^\s，,。；;、]{1,80})",
                t,
            )
            if not cm:
                cm = re.search(
                    r"((?:\d+(?:\.\d+)?|[一二三四五六七八九十两半]+)\s*(?:个)?(?:工作日|天|周|个月|月|年)(?:内|左右|后)?)",
                    t,
                )
            if cm:
                supply_cycle = cm.group(1).strip("：:，,。；;、")[:80]
            else:
                warnings.append("原文提及期货，请补充供货周期（如 45 天 / 2027年3月）")
        elif re.search(r"现货", t):
            supply_type = "spot"

    # Brand
    brand = ""
    low = t.lower()
    for name, aliases in BRANDS:
        if any(a.lower() in low for a in aliases):
            brand = name
            break

    # Model via model library aliases
    matched_model = None
    best_len = 0
    for m in models:
        aliases = [m.get("name", "")] + list(m.get("aliases") or [])
        for a in aliases:
            if a and a.lower() in low and len(a) > best_len:
                matched_model = m
                best_len = len(a)
    gpu_model = matched_model["name"] if matched_model else ""
    gpu_category = matched_model.get("category", "") if matched_model else ""
    inferred_model = False
    if not gpu_model and re.search(r"\b4\s*T\b|4T", low, re.I):
        gpu_model = "B300"
        gpu_category = "GPU 服务器"
        inferred_model = True
        warnings.append("原文未写明 GPU 型号，已根据“4T”建议 B300，请确认")
    if not gpu_model:
        warnings.append("未识别到 GPU 型号，请选择或新增型号")

    # Product form: a GPU module is not a full server (and is counted in sets,
    # without CX server hardware). Existing server/显卡 messages keep legacy behavior.
    product_form = ""
    if re.search(r"模组|模块|模塊", t, re.I):
        product_form = "模组"
    elif re.search(r"整机|整櫃|整柜|服务器|服務器", t, re.I):
        product_form = "整机"
    elif re.search(r"显卡|顯卡|涡轮卡|渦輪卡", t, re.I):
        product_form = "显卡"
    if product_form == "模组":
        gpu_category = "GPU 模组"

    # Spec and manual-confirmable CX hardware generation.
    spec = ""
    sm = re.search(r"(\d+(?:\.\d+)?)\s*T\b", t, re.I)
    if sm:
        spec = f"{sm.group(1)}T"
    if not spec and product_form == "模组" and re.search(r"SXM", t, re.I):
        spec = "SXM"
    cx_version = extract_cx_version(t)
    if product_form == "模组":
        # Modules do not carry the server CX-HW confirmation. Keep any explicit
        # CX value if the source happened to mention it, but never warn.
        pass
    elif cx_has_both(t):
        warnings.append("原文同时出现 CX7 / CX8，请人工确认 CX 硬件版本")
    elif not cx_version and ("服务器" in (gpu_category or "") or "整柜" in (gpu_category or "")):
        warnings.append("原文未明确 CX7 / CX8 硬件，请人工确认 CX 硬件版本")

    # Quantity
    qty = _extract_quantity(t)
    if direction == "buy":
        # For procurement, "拆包" is not a seller split: it is the handshake
        # order switch. Only explicit "握手单" wording maps to agree + quantity.
        qty["can_split"] = False
        qty["split_min"] = None
        hs_no = bool(re.search(
            r"(?:不同意|不接受|拒绝|不做|不签|无需|不需要).{0,8}握手单|"
            r"握手单.{0,8}(?:不同意|不接受|拒绝|不做|不签)",
            t,
        ))
        hs_qty = re.search(r"握手单(?:数量)?\s*(?:为|是|有|[:：])?\s*(\d+(?:\.\d+)?)\s*(?:台|套|张)?", t)
        hs_yes = bool(re.search(r"(?:同意|接受|可以|可).{0,6}握手单", t)) or bool(hs_qty)
        if hs_qty and not hs_no:
            handshake_qty = float(hs_qty.group(1))
            if handshake_qty > 0:
                qty["can_split"] = True
                qty["split_min"] = handshake_qty
            else:
                warnings.append("握手单数量必须大于 0，请确认")
        elif hs_yes and not hs_no:
            qty["can_split"] = True
            qty["split_min"] = None
            warnings.append("已同意握手单，请填写握手单数量")
    quantity = qty.get("quantity")
    quantity_unit = qty.get("quantity_unit") or ("套" if product_form == "模组" else "台")
    if quantity is None and qty.get("quantity_min") is None:
        warnings.append("未识别到可交易数量，请补充")

    # Money
    # Seller per-unit rebate cap ("卖价可返 上限2W一套") is not a price cap.
    rebate_cap: list[dict] = []
    rebate_cap_qty_unit = ""
    cap_match = re.search(
        r"(?:卖价可返(?:点)?|卖价返|可返)[^，,。；;\n]{0,18}?上限\s*"
        r"(?P<cur>USDT|US\$|USD|HK\$|HKD|CNY|RMB|美元|美金|港币|人民币|人民幣|U)?\s*"
        r"(?P<num>\d+(?:\.\d+)?)\s*(?P<unit>万|萬|億|亿|[wWkK])?\s*(?:/|每|一)?\s*(?P<qunit>套|台|张|片)?",
        t, re.I,
    )
    t_money = t
    if cap_match:
        rebate_cap_qty_unit = cap_match.group("qunit") or quantity_unit
        t_money = t[:cap_match.start()] + " " + t[cap_match.end():]
    main, commission, cap, mw = _extract_money(t_money, models)
    if cap_match:
        cap_cur = canon_currency(cap_match.group("cur")) if cap_match.group("cur") else ((main[0]["currency"] if main else "CNY"))
        cap_amt = float(cap_match.group("num")) * numeric_unit(cap_match.group("unit"))
        if cap_cur in ("CNY", "HKD", "USD", "USDT") and cap_amt > 0:
            rebate_cap = [_clean_money_component(cap_cur, cap_amt)]
    if direction == "buy":
        # Buyer listings have no original intermediary contract; only main and
        # optional cap prices apply.
        commission = []
        mw = [w for w in mw if "原单居间" not in w]
    warnings.extend(mw)
    if not main:
        warnings.append("未识别到主合同金额，请补充")

    # Buyer-oriented profile (only meaningful for procurement/buy listings).
    buyer_profile = _extract_buyer_profile(t) if direction == "buy" else {}

    # Rebate
    rebate_side = "pending"
    if re.search(r"(买返|买方返佣|买家返佣|买家返|买方承担|买家承担|由买方承担|由买家承担|买佣)", t):
        rebate_side = "buy"
    elif re.search(r"(卖价可返|卖价可返点|卖价返|卖返|卖方返佣|卖家返佣|卖家返|卖方承担|卖家承担|由卖方承担|由卖家承担|卖佣)", t):
        rebate_side = "sell"
    if rebate_cap and direction != "buy":
        # "卖价可返" is a seller-side rebate capacity; any over-cap portion is
        # split by the quote rule, not by relabeling the listing as buy-side.
        rebate_side = "sell"
    if direction == "buy" and buyer_profile:
        if buyer_profile.get("rebate_prefer_sell"):
            rebate_side = "sell"
        elif buyer_profile.get("rebate_accept_buy"):
            rebate_side = "buy"
        if not buyer_profile.get("rebate_prefer_sell") and not buyer_profile.get("rebate_accept_buy") and rebate_side != "pending":
            if rebate_side == "sell":
                buyer_profile["rebate_prefer_sell"] = True
            elif rebate_side == "buy":
                buyer_profile["rebate_accept_buy"] = True
    if rebate_side == "pending":
        if direction == "buy":
            warnings.append("原文未提及返点偏好（卖方返优先 / 买方返可接受），请确认")
        else:
            warnings.append("原文未提及买返 / 卖返，请确认居间费由买方还是卖方承担")

    invoice_mode = ""
    trade_time = ""
    valid_until = ""
    trade_dates, date_note = extract_trade_dates(t, today)
    if trade_dates:
        valid_until = max(trade_dates)
        # The parser sees the whole message, so the remainder is not a schedule
        # note. Structured dates take over; relative words are not double-counted.
        trade_time = ""
    elif re.search(r"今天|今日", t):
        trade_time = "今天可交易"
        valid_until = today.isoformat()
    elif re.search(r"当日|当天", t):
        trade_time = "当日看货提货"
        valid_until = today.isoformat()
    elif re.search(r"明天|明日", t):
        trade_time = "明天可交易"
        valid_until = (today + timedelta(days=1)).isoformat()
    elif re.search(r"这个快|這個快|尽快|马上|现货", t):
        trade_time = "尽快 / 现货"
        valid_until = today.isoformat()

    # Trade location
    ltype, region, city, goods = _extract_location(t)
    if ltype == "pending":
        warnings.append("原文未注明交易地（国内 / 海外），请确认")
    # Common phrase "香港美元交易" => overseas Hong Kong
    if "香港" in t and ltype == "pending":
        ltype, region, city = "overseas", "中国香港", "香港"
    trade_location = (city or region) if ltype == "domestic" else (region or city)

    # Requirements and flow. Buyer listings use the structured buyer profile;
    # legacy `requirements` receives only public-safe requirement texts.
    flow_steps = _extract_flow(t)
    if direction == "buy":
        requirements = [x["text"] for x in buyer_profile.get("requirements", []) if x.get("visibility") == "public"]
    elif product_form == "模组":
        requirements = []
        step_texts = [s.get("title", "") for s in flow_steps]
        if re.search(r"CIS", t, re.I):
            if re.search(r"审|審", t) and ("香港" in t or any("香港" in s for s in step_texts)):
                requirements.append("香港 CIS 过审")
            else:
                requirements.append("CIS")
        pure_flow_terms = {"签合同", "看货", "验货", "提货", "约同台", "直接进仓看货"}
        for term in REQUIREMENT_TERMS:
            if term == "CIS" or term in pure_flow_terms:
                continue
            if term in t and term not in requirements:
                if any(term in s for s in step_texts):
                    continue
                requirements.append(term)
    else:
        requirements = []
        for term in REQUIREMENT_TERMS:
            if term in t and term not in requirements:
                # avoid "律师楼签大小合同" + "律师楼签约" redundancy is acceptable
                requirements.append(term)
    # If no explicit 交易流程, the requirement list can remain empty; don't fabricate.

    # Structured cargo attributes / channel labels (e.g. 带绿通).
    goods_tags: list[str] = []
    if re.search(r"带绿通|帶綠通|绿通|綠通", t):
        goods_tags.append("带绿通")

    # Tags
    tags = []
    if len(main) > 1:
        tags.append("组合付款")
    if ltype == "overseas":
        tags.append("海外")
    elif ltype == "domestic":
        tags.append("国内")
    if trade_time and not trade_dates:
        tags.append(trade_time)

    # Price basis (always pending unless clear). Do not guess unit vs total.
    price_basis = "pending"
    if re.search(r"(?:每|单|一)\s*(?:套|台|张|片)(?:价)?|/\s*(?:套|台|张|片)", t):
        price_basis = "unit"
    elif re.search(r"总价|總價", t):
        price_basis = "total"
    if price_basis == "pending" and (main or commission):
        if product_form == "模组" or "套" in quantity_unit:
            warnings.append("原文未说明报价口径（总价 / 单套价），请确认")
        else:
            warnings.append("原文未说明报价口径（总价 / 单台价），请确认")

    # Title
    parts = [p for p in [brand, gpu_model, spec] if p]
    if product_form == "模组" and "模组" not in (spec or ""):
        parts.append("模组")
    title = " ".join(parts).strip() or "待确认型号"

    return {
        "title": title,
        "direction": direction,
        "supply_type": supply_type,
        "supply_cycle": supply_cycle,
        "brand": brand,
        "gpu_model": gpu_model,
        "gpu_category": gpu_category,
        "spec": spec,
        "product_form": product_form,
        "cx_version": cx_version,
        "quantity": quantity,
        "quantity_unit": quantity_unit,
        "quantity_min": qty.get("quantity_min"),
        "quantity_max": qty.get("quantity_max"),
        "can_split": bool(qty.get("can_split", False)),
        "split_min": qty.get("split_min"),
        "price_basis": price_basis,
        "main_money": main,
        "commission_money": commission,
        "rebate_side": rebate_side,
        "rebate_money": [],
        "rebate_cap_money": rebate_cap,
        "rebate_cap_unit": rebate_cap_qty_unit,
        "cap_money": cap,
        "goods_tags": goods_tags,
        "invoice_mode": invoice_mode,
        "trade_location": trade_location,
        "trade_location_type": ltype,
        "trade_location_region": region,
        "trade_location_city": city,
        "trade_location_note": "",
        "trade_time": trade_time,
        "trade_dates": trade_dates,
        "valid_until": valid_until,
        "trade_tags": tags,
        "requirements": requirements,
        "buyer_profile": buyer_profile,
        "flow_steps": flow_steps,
        "warnings": warnings,
        "inferred_model": inferred_model,
    }


def parse_money_text_or_400(text: str) -> list[dict]:
    """Small helper for API input; accepts `CNY 2370万`, `USD150万+USDT20万`."""
    return parse_money_text(text, default_currency="CNY")
