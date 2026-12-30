import json, sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from parser import parse_message

MODELS = [
    {"name": "B300", "category": "GPU 服务器", "aliases": ["B300 4T", "超微 B300 4T", "戴尔 B300 4T", "B300"]},
    {"name": "GB300", "category": "GPU 整柜 / 服务器", "aliases": ["GB300 NVL72", "GB300 4T", "GB300"]},
    {"name": "H200", "category": "GPU 服务器", "aliases": ["H200 SXM", "H200 141G", "H200 8卡", "H200"]},
    {"name": "5090 涡轮卡", "category": "GPU 显卡", "aliases": ["5090", "RTX 5090 涡轮", "5090涡轮", "5090 涡轮卡"]},
    {"name": "PRO 6000", "category": "GPU 显卡", "aliases": ["pro6000", "RTX PRO 6000", "Pro 6000", "PRO 6000"]},
]

MESSAGES = [
    "【出售3】超微 4T 32台 可拆16台 2370+30=2400万 买返 交易流程：主体审核-仓前验不动帐-验货提货，今天可以交易；",
    "【出售4】超微 4T 4-16台  2410万一票制  买返 交易流程：直接进仓看货，明天可以交易",
    "【出售5】戴尔 B300 4T（CX8）128-256台 2365万  上限2380 卖返  流程：营业执照、脱敏余额截图，约同台 ，签合同、验资、看货，交易；",
    "香港美元交易，一次性買128台，超威4T，268+13=281 交易流程：提供CIS，开资信证明，双方到律师楼签约大小合同 签约后下午交货压一付一 這個快",
    "【出售6】香港美元交易 戴尔 B300 4T（CX8）128-256台 USD150万+USDT20万 卖返 交易流程：提供CIS-开资信证明-律师楼签大小合同，今天可以交易",
    "求购 H200 8卡 16台 240万 买返，交易地 国内 深圳",
]

for msg in MESSAGES:
    print("=" * 100)
    print(msg)
    out = parse_message(msg, MODELS)
    print(json.dumps(out, ensure_ascii=False, indent=2))

outs = [parse_message(m, MODELS) for m in MESSAGES]
checks = {
    "msg1_core": outs[0]["direction"] == "sell" and outs[0]["gpu_model"] == "B300" and outs[0]["quantity"] == 32 and outs[0]["split_min"] == 16,
    "msg1_money": outs[0]["main_money"][0]["amount"] == 23700000 and outs[0]["commission_money"][0]["amount"] == 300000 and outs[0]["rebate_side"] == "buy",
    "msg1_flow": [s["title"] for s in outs[0]["flow_steps"]] == ["主体审核", "仓前验不动账", "验货提货"],
    "msg2_range_quote_mode_removed": outs[1]["quantity_min"] == 4 and outs[1]["quantity_max"] == 16 and "quote_mode" not in outs[1] and "一票制" not in outs[1]["trade_tags"] and "一票制" not in outs[1]["requirements"],
    "msg3_cap": outs[2]["cap_money"][0]["amount"] == 23800000,
    "msg3_cx8": outs[2]["cx_version"] == "CX8" and "config_summary" not in outs[2] and outs[2]["rebate_side"] == "sell",
    "msg4_stack_main": [c["currency"] for c in outs[4]["main_money"]] == ["USD"] and outs[4]["main_money"][0]["amount"] == 1500000,
    "msg4_stack_commission": [c["currency"] for c in outs[4]["commission_money"]] == ["USDT"] and outs[4]["commission_money"][0]["amount"] == 200000,
    "msg4_location": outs[4]["trade_location_type"] == "overseas" and outs[4]["trade_location_region"] == "中国香港",
    "msg6_buy": outs[5]["direction"] == "buy" and outs[5]["gpu_model"] == "H200" and outs[5]["trade_location_type"] == "domestic",
}
print("=" * 100)
for k, v in checks.items():
    print(("PASS " if v else "FAIL ") + k)
if not all(checks.values()):
    raise SystemExit(1)
