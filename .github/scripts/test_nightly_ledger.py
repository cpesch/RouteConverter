import os
import sys
import unittest
from datetime import date

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import nightly_issue  # noqa: E402
import nightly_ledger as nl  # noqa: E402


class ParseTest(unittest.TestCase):
    def test_malformed_yields_empty(self):
        for text in ("", "nope", "[]", "1", None):
            self.assertEqual(nl.parse(text), nl.empty())

    def test_round_trip(self):
        ledger = nl.empty()
        nl.record_flaky(ledger, "abc", "2026-10-10", "pkg.FooTest#testX", "build")
        nl.set_infra(ledger, "build", 2)
        nl.add_drift(ledger, "2026-10-10", "build", "u", {"java": ["a", "b"]})
        self.assertEqual(nl.parse(nl.dump(ledger)), ledger)

    def test_legacy_single_streak_is_normalised(self):
        self.assertEqual(nl.parse('{"infra": {"streak": 2}}')["infra"], {"streaks": {"build": 2}})


class UpdateTest(unittest.TestCase):
    def test_same_night_counts_once(self):
        ledger = nl.empty()
        nl.record_flaky(ledger, "abc", "2026-10-10")
        nl.record_flaky(ledger, "abc", "2026-10-10")
        self.assertEqual(ledger["flaky"], {"abc": {"test": "", "workflow": "build", "dates": ["2026-10-10"]}})

    def test_flaky_entry_keeps_test_identity(self):
        ledger = nl.empty()
        nl.record_flaky(ledger, "abc", "2026-10-09", "pkg.FooTest#testX", "jdk-ea-canary")
        nl.record_flaky(ledger, "abc", "2026-10-10", "", "jdk-ea-canary")
        self.assertEqual(
            ledger["flaky"]["abc"],
            {"test": "pkg.FooTest#testX", "workflow": "jdk-ea-canary", "dates": ["2026-10-09", "2026-10-10"]},
        )
        self.assertEqual(nl.flaky_dates(ledger), {"abc": ["2026-10-09", "2026-10-10"]})

    def test_legacy_date_list_is_upgraded(self):
        ledger = nl.parse('{"flaky": {"abc": ["2026-10-10"]}}')
        self.assertEqual(ledger["flaky"]["abc"], {"test": "", "workflow": "build", "dates": ["2026-10-10"]})

    def test_empty_drift_is_not_recorded(self):
        ledger = nl.empty()
        nl.add_drift(ledger, "2026-10-10", "build", "u", {})
        self.assertEqual(ledger["drift"], [])

    def test_finish_prunes_and_stamps(self):
        ledger = nl.empty()
        nl.record_flaky(ledger, "old", "2026-09-01")
        nl.record_flaky(ledger, "new", "2026-10-09", "pkg.T#m")
        for i in range(nl.DRIFT_KEEP + 5):
            nl.add_drift(ledger, "2026-10-10", "build", f"u{i}", {"k": [str(i), None]})
        nl.finish(ledger, "owner/name", date(2026, 10, 11), "2026-10-11T03:30:00Z", "run")
        self.assertEqual(ledger["flaky"], {"new": {"test": "pkg.T#m", "workflow": "build", "dates": ["2026-10-09"]}})
        self.assertEqual(ledger["repo"], "owner/name")
        self.assertEqual(len(ledger["drift"]), nl.DRIFT_KEEP)
        self.assertEqual(ledger["drift"][-1]["run_url"], f"u{nl.DRIFT_KEEP + 4}")
        self.assertEqual((ledger["updated"], ledger["run_url"]), ("2026-10-11T03:30:00Z", "run"))


class FromIssuesTest(unittest.TestCase):
    def test_seeds_flaky_and_infra_and_lists_all_legacy_numbers(self):
        issues = [
            {"number": 3, "title": "nightly: drift log", "body": ""},
            {"number": 1, "title": "nightly: flaky ledger", "body": nightly_issue.write_state("", {"s": ["2026-10-10"]})},
            {"number": 2, "title": "nightly: infra streak", "body": nightly_issue.write_state("", {"streaks": {"build": 1}})},
            {"number": 4, "title": "nightly: FooTest [abc]", "body": ""},
        ]
        ledger, numbers = nl.from_issues(issues)
        self.assertEqual(numbers, [1, 2, 3])
        self.assertEqual(ledger["flaky"], {"s": {"test": "", "workflow": "build", "dates": ["2026-10-10"]}})
        self.assertEqual(ledger["infra"], {"streaks": {"build": 1}})


if __name__ == "__main__":
    unittest.main()
