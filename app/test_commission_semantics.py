"""Regression tests for BidMart's two-tier brokerage-fee semantics.

200 + 5      -> main contract + original-listing intermediary contract
200 + 5 + 5  -> third leg is no longer recorded (v1.3.14 removed team fees)
Buyer/seller "买返/卖返" is the fee payer, not a refund recipient.
Quote modes and buyer/seller identities are no longer parsed or returned.
"""
import json
import os
import sys
import unittest
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from parser import parse_message

MODELS = [
    {"name": "B300", "category": "GPU 服务器", "aliases": ["B300", "超微 B300 4T"]},
    {"name": "H200", "category": "GPU 服务器", "aliases": ["H200"]},
]


def amounts(parts):
    return [(p["currency"], p["amount"]) for p in parts]


class CommissionSemanticsTests(unittest.TestCase):
    def test_200_plus_5_is_main_and_original_intermediary_contract(self):
        out = parse_message("超微 B300 200+5 买返", MODELS)
        self.assertEqual(amounts(out["main_money"]), [("CNY", 2_000_000.0)])
        self.assertEqual(amounts(out["commission_money"]), [("CNY", 50_000.0)])
        self.assertNotIn("team_commission_money", out)
        self.assertEqual(out["rebate_side"], "buy")

    def test_200_plus_5_plus_5_keeps_only_first_two_legs_and_warns(self):
        out = parse_message("超微 B300 200+5+5 买返", MODELS)
        self.assertEqual(amounts(out["main_money"]), [("CNY", 2_000_000.0)])
        self.assertEqual(amounts(out["commission_money"]), [("CNY", 50_000.0)])
        self.assertNotIn("team_commission_money", out)
        self.assertTrue(any("三段及以上报价" in w and "不再记录" in w for w in out["warnings"]))

    def test_formula_with_total_keeps_three_tiers_separate(self):
        out = parse_message("超微 B300 32台 2370+30=2400万 买返", MODELS)
        self.assertEqual(amounts(out["main_money"]), [("CNY", 23_700_000.0)])
        self.assertEqual(amounts(out["commission_money"]), [("CNY", 300_000.0)])
        self.assertNotIn("team_commission_money", out)
        self.assertFalse(any("验算不通过" in w for w in out["warnings"]))

    def test_mixed_currency_stack_and_buyer_payer_wording(self):
        out = parse_message("超威 B300 货物所在地（香港）\n\nUSD 280W+USDT 5W\n\n居间费可以一票制，买家返，合同内分账", MODELS)
        self.assertEqual(amounts(out["main_money"]), [("USD", 2_800_000.0)])
        self.assertEqual(amounts(out["commission_money"]), [("USDT", 50_000.0)])
        self.assertNotIn("team_commission_money", out)
        self.assertEqual(out["rebate_side"], "buy")
        self.assertNotIn("quote_mode", out)
        self.assertNotIn("一票制", out["trade_tags"])
        self.assertNotIn("一票制", out["requirements"])
        self.assertEqual(out["invoice_mode"], "")
        self.assertNotIn("goods_location", out)
        self.assertEqual(out["brand"], "超微")

    def test_exact_user_message_does_not_mistake_test_capacity_for_quantity(self):
        msg = Path(__file__).resolve().parent / "tests/fixtures/amount-semantics-test-message.txt"
        out = parse_message(msg.read_text(encoding="utf-8"), MODELS)
        self.assertEqual(amounts(out["main_money"]), [("USD", 2_800_000.0)])
        self.assertEqual(amounts(out["commission_money"]), [("USDT", 50_000.0)])
        self.assertNotIn("team_commission_money", out)
        self.assertIsNone(out["quantity"])
        self.assertIsNone(out["quantity_min"])
        self.assertIsNone(out["quantity_max"])
        self.assertIsNone(out["split_min"])
        self.assertNotIn("goods_location", out)
        self.assertEqual(out["rebate_side"], "buy")
        self.assertNotIn("quote_mode", out)
        self.assertNotIn("一票制", out["trade_tags"])
        self.assertNotIn("一票制", out["requirements"])
        self.assertEqual(out["invoice_mode"], "")
        self.assertTrue(any("未识别到可交易数量" in w for w in out["warnings"]))
        self.assertTrue(any("原单居间合同" in w for w in out["warnings"]))

    def test_sell_side_wording_means_seller_bears_the_fee(self):
        out = parse_message("超微 B300 200+5 由卖方承担", MODELS)
        self.assertEqual(out["rebate_side"], "sell")
        self.assertEqual(amounts(out["main_money"]), [("CNY", 2_000_000.0)])
        self.assertEqual(amounts(out["commission_money"]), [("CNY", 50_000.0)])

    def test_one_ticket_is_no_longer_a_quote_mode_or_tag(self):
        out = parse_message("超微 B300 32台 CNY2800万一票制 卖返", MODELS)
        self.assertEqual(amounts(out["main_money"]), [("CNY", 28_000_000.0)])
        self.assertEqual(out["commission_money"], [])
        self.assertNotIn("team_commission_money", out)
        self.assertEqual(out["rebate_side"], "sell")
        self.assertNotIn("quote_mode", out)
        self.assertNotIn("一票制", out["trade_tags"])
        self.assertNotIn("一票制", out["requirements"])
        self.assertEqual(out["invoice_mode"], "")

    def test_one_ticket_amount_parses_without_quote_mode(self):
        out = parse_message("超微 B300 32台 CNY2850万一票制 卖返", MODELS)
        self.assertEqual(amounts(out["main_money"]), [("CNY", 28_500_000.0)])
        self.assertEqual(out["commission_money"], [])
        self.assertNotIn("team_commission_money", out)
        self.assertEqual(out["rebate_side"], "sell")
        self.assertNotIn("quote_mode", out)
        self.assertEqual(out["invoice_mode"], "")

    def test_buyer_handshake_quantity_and_no_original_commission(self):
        out = parse_message("求购 H200 16台 200+5万 买返 同意握手单，握手单数量2台", MODELS)
        self.assertEqual(out["direction"], "buy")
        self.assertEqual(out["quantity"], 16)
        self.assertTrue(out["can_split"])
        self.assertEqual(out["split_min"], 2.0)
        self.assertEqual(out["commission_money"], [])
        self.assertFalse(any("原单居间" in w for w in out["warnings"]))

    def test_buyer_handshake_disagree_clears_quantity(self):
        out = parse_message("求购 H200 16台 240万 买返 不同意握手单", MODELS)
        self.assertEqual(out["direction"], "buy")
        self.assertFalse(out["can_split"])
        self.assertIsNone(out["split_min"])
        self.assertEqual(out["commission_money"], [])

    def test_buyer_handshake_agree_requires_quantity_warning(self):
        out = parse_message("求购 H200 16台 240万 买返 同意握手单", MODELS)
        self.assertTrue(out["can_split"])
        self.assertIsNone(out["split_min"])
        self.assertTrue(any("请填写握手单数量" in w for w in out["warnings"]))

    def test_parties_are_not_extracted_or_returned(self):
        out = parse_message("超微 B300 32台 200+5 买返 联系人周先生 电话13800138000 深圳某某科技有限公司", MODELS)
        self.assertNotIn("seller", out)
        self.assertNotIn("buyer", out)
        dumped = json.dumps(out, ensure_ascii=False)
        self.assertNotIn("13800138000", dumped)
        self.assertNotIn("某某科技有限公司", dumped)


if __name__ == "__main__":
    unittest.main()
