"""Regression tests for multi-date schedules and manual CX hardware values."""
import os
import sys
import unittest
from datetime import date

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from parser import parse_message
from trade_schedule import extract_trade_dates, normalize_trade_dates

MODELS = [
    {"name": "B300", "category": "GPU 服务器", "aliases": ["B300", "超微 B300 4T", "戴尔 B300 4T"]},
    {"name": "5090 涡轮卡", "category": "GPU 显卡", "aliases": ["5090", "5090 涡轮卡"]},
]


class ScheduleAndCxTests(unittest.TestCase):
    def test_multiple_explicit_dates_become_structured_list(self):
        msg = "超微 B300 32台 200+5 买返 可交易日期：2027年1月4日、2027年1月5日、2027年1月6日、2027年1月7日"
        out = parse_message(msg, MODELS, today=date(2026, 12, 27))
        self.assertEqual(out["trade_dates"], ["2027-01-04", "2027-01-05", "2027-01-06", "2027-01-07"])
        self.assertEqual(out["trade_time"], "")
        self.assertEqual(out["valid_until"], "2027-01-07")
        self.assertNotIn("2027年1月4日、2027年1月5日", out["trade_tags"])
        self.assertNotIn("config_summary", out)

    def test_month_day_dates_inherit_explicit_year_or_roll_forward(self):
        dates, note = extract_trade_dates("可交易日期：2027年1月4日、1月5日、1月6日", date(2026, 12, 27))
        self.assertEqual(dates, ["2027-01-04", "2027-01-05", "2027-01-06"])
        self.assertEqual(note, "")
        out = parse_message("超微 B300 32台 200+5 买返 1月4日、1月5日可交易", MODELS, today=date(2026, 12, 27))
        self.assertEqual(out["trade_dates"], ["2027-01-04", "2027-01-05"])
        self.assertEqual(out["trade_time"], "")
        self.assertEqual(out["valid_until"], "2027-01-05")

    def test_iso_and_slash_dates_are_normalized_and_unique(self):
        self.assertEqual(normalize_trade_dates(["2027/1/5", "2027-01-04", "2027年1月5日", "bad"]), ["2027-01-04", "2027-01-05"])
        dates, _ = extract_trade_dates("2027-01-04、2027/1/5", date(2026, 12, 27))
        self.assertEqual(dates, ["2027-01-04", "2027-01-05"])

    def test_relative_phrase_stays_in_trade_time(self):
        out = parse_message("超微 B300 32台 200+5 买返 今天可以交易", MODELS, today=date(2026, 12, 27))
        self.assertEqual(out["trade_dates"], [])
        self.assertEqual(out["trade_time"], "今天可交易")
        self.assertEqual(out["valid_until"], "2026-12-27")

    def test_cx_hardware_is_extracted_but_no_config_summary(self):
        for raw, expected in (("CX7", "CX7"), ("CX8", "CX8")):
            out = parse_message(f"戴尔 B300 4T（{raw}）32台 200+5 买返", MODELS)
            self.assertEqual(out["cx_version"], expected)
            self.assertNotIn("config_summary", out)
            self.assertFalse(any("CX7 / CX8" in w for w in out["warnings"]))

    def test_cx_ambiguous_or_missing_requires_manual_confirmation(self):
        both = parse_message("戴尔 B300 4T CX7 / CX8 待确认 32台 200+5 买返", MODELS)
        self.assertEqual(both["cx_version"], "")
        self.assertTrue(any("同时出现 CX7 / CX8" in w for w in both["warnings"]))
        missing = parse_message("超微 B300 32台 200+5 买返", MODELS)
        self.assertEqual(missing["cx_version"], "")
        self.assertTrue(any("请人工确认 CX 硬件版本" in w for w in missing["warnings"]))
        gpu_card = parse_message("5090 涡轮卡 32张 200+5 买返", MODELS)
        self.assertEqual(gpu_card["cx_version"], "")
        self.assertFalse(any("CX7 / CX8" in w for w in gpu_card["warnings"]))


if __name__ == "__main__":
    unittest.main()
