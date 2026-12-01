"""Offline checks for free-only pricing gate."""
import importlib.util
import os
from pathlib import Path
import tempfile
import unittest
import free_agents_coordinator as coordinator

with tempfile.TemporaryDirectory() as temp:
    os.environ["GITHUB_WORKSPACE"] = temp
    spec = importlib.util.spec_from_file_location("free_agents", Path(__file__).with_name("free-agents.py"))
    runner = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(runner)

def table(name, model, input_price="Free", output_price="Free", cache_read="Free"):
    return (
        f"<table><tr><td>{name}</td><td><code>{model}</code></td><td>endpoint</td><td>sdk</td></tr></table>"
        f"<table><tr><td>{name}</td><td>{input_price}</td><td>{output_price}</td><td>{cache_read}</td><td>-</td></tr></table>"
    )

class PriceGateTests(unittest.TestCase):
    def test_all_allowlisted_free_models(self):
        for model, name in runner.MODEL_NAMES.items():
            runner.verify_official_prices(model, table(name, model))

    def test_paid_and_missing_prices_rejected(self):
        model = "hy4-flash-free"
        name = runner.MODEL_NAMES[model]
        for html in (table(name, model, "$0.01"),
                     table(name, model, output_price="$0.01"),
                     table(name, model, cache_read="$0.01"),
                     table(name, "hy4-flash"),
                     "<p>Hy4 flash Free</p>",
                     table(name, model) * 2):
            with self.assertRaises(RuntimeError):
                runner.verify_official_prices(model, html)

    def test_unknown_model_rejected(self):
        with self.assertRaises(RuntimeError):
            runner.verify_official_prices("paid-model", table("Paid", "paid-model"))

class CoordinatorTests(unittest.TestCase):
    def test_owner_request_formats_and_fixed_batch_roles(self):
        for kind, event, profile, task in (
            ("issues", {"issue": {"title": "[ai-free batch] Migrate", "body": "Public task"}}, "", ""),
            ("issue_comment", {"comment": {"body": "/ai-free batch Public task"}}, "", ""),
            ("workflow_dispatch", {}, "batch", "Public task"),
        ):
            self.assertEqual(("batch", "Public task"),
                             coordinator.parse_request(event, kind, profile, task))
        self.assertEqual(("migration", "tests", "audit"), coordinator.profiles_for("batch"))
        self.assertEqual(("smoke",), coordinator.profiles_for("smoke"))
        self.assertEqual("tests", coordinator.select_profile("batch", "tests"))
        self.assertEqual("smoke", coordinator.select_profile("smoke", ""))
        for requested, selected in (("batch", ""), ("batch", "smoke"), ("audit", "migration")):
            with self.assertRaises(ValueError):
                coordinator.select_profile(requested, selected)

    def test_invalid_requests_stop_before_worker_selection(self):
        for profile, task in (("paid", "task"), ("batch", ""), ("audit", "x" * 8001)):
            with self.assertRaises(ValueError):
                coordinator.parse_request({}, "workflow_dispatch", profile, task)
        with self.assertRaises(ValueError):
            coordinator.parse_request({"issue": {"title": "[ai-free other]", "body": "task"}}, "issues")

    def test_batch_assignments_are_disjoint_and_audit_is_read_only(self):
        production = "Common/src/main/java/tk/glucodata/drivers/libre2/Libre2Gen1ScanHistory.kt"
        tests = "Common/src/test/java/tk/glucodata/drivers/libre2/Libre2Gen1StorageTests.kt"
        native = "Common/src/main/cpp/net/libreview/mkrealhistory.cpp"
        other_test = "Common/src/test/java/tk/glucodata/WidgetTest.kt"
        unrelated = "Common/src/main/java/tk/glucodata/drivers/libre2/Libre2Gen2.kt"
        for path, expected in ((production, ["migration"]), (tests, ["tests"]),
                               (native, ["migration"]), (other_test, []), (unrelated, []),
                               ("tools/free-agents.py", []), (".github/workflows/free-agents.yml", [])):
            actual = [role for role in coordinator.BATCH_ROLES if runner.editable(role, path, True)]
            self.assertEqual(expected, actual, path)
        self.assertTrue(runner.editable("migration", tests))
        self.assertTrue(runner.editable("tests", other_test))

    def test_retry_only_for_early_clean_transient_failure(self):
        self.assertTrue(coordinator.should_retry(1, "HTTP 429", True, 12))
        self.assertTrue(coordinator.should_retry(1, "ECONNRESET", True, 120))
        for args in ((1, "HTTP 429", False, 12), (1, "HTTP 429", True, 121),
                     (1, "HTTP 401", True, 12), (1, "invalid config", True, 12),
                     (0, "HTTP 503", True, 12), (-9, "HTTP 503", True, 12)):
            self.assertFalse(coordinator.should_retry(*args))

    def test_report_uses_only_fixed_roles_statuses_and_artifact_ids(self):
        summary = coordinator.render_report(123, "a" * 40, coordinator.BATCH_ROLES,
            [{"name": "Agent (migration)", "conclusion": "success"},
             {"name": "Agent (tests)", "conclusion": "failure"},
             {"name": "Agent (audit)", "conclusion": "arbitrary unsafe text"}],
            [{"name": "free-agent-result-migration", "id": 456, "expired": False},
             {"name": "free-agent-result-tests", "id": 457, "expired": True}])
        self.assertIn("| migration | success | [Result]", summary)
        self.assertIn("/actions/runs/123/artifacts/456", summary)
        self.assertIn("| tests | failure | Unavailable |", summary)
        self.assertIn("| audit | unavailable | Unavailable |", summary)
        self.assertNotIn("arbitrary unsafe text", summary)
        self.assertNotIn("/artifacts/457", summary)
        self.assertIn("No proposal is applied or merged automatically.", summary)


if __name__ == "__main__":
    unittest.main()
