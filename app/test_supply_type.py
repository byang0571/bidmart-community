"""Regression tests for seller spot/futures classification and supply cycle."""
import os
import sys
import unittest
from datetime import date

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from parser import parse_message

MODELS = [{"name": "B300", "category": "GPU 服务器", "aliases": ["B300", "超微 B300 4T"]}]


class SupplyTypeParserTests(unittest.TestCase):
    def test_futures_extracts_labeled_supply_cycle(self):
        out = parse_message("出售 超微 B300 32台 200+5 买返 期货，供货周期：45天内", MODELS, today=date(2026, 12, 28))
        self.assertEqual(out["supply_type"], "futures")
        self.assertEqual(out["supply_cycle"], "45天内")
        self.assertFalse(any("补充供货周期" in w for w in out["warnings"]))

    def test_futures_without_cycle_warns_and_stays_empty(self):
        out = parse_message("出售 超微 B300 32台 200+5 买返 期货", MODELS, today=date(2026, 12, 28))
        self.assertEqual(out["supply_type"], "futures")
        self.assertEqual(out["supply_cycle"], "")
        self.assertTrue(any("补充供货周期" in w for w in out["warnings"]))

    def test_spot_and_default_sell_are_spot(self):
        spot = parse_message("现货出售 超微 B300 32台 200+5 买返", MODELS, today=date(2026, 12, 28))
        self.assertEqual((spot["supply_type"], spot["supply_cycle"]), ("spot", ""))
        default = parse_message("出售 超微 B300 32台 200+5 买返", MODELS, today=date(2026, 12, 28))
        self.assertEqual((default["supply_type"], default["supply_cycle"]), ("spot", ""))


if __name__ == "__main__":
    unittest.main()
