"""Offline checks for free-only pricing gate."""
import importlib.util
import os
from pathlib import Path
import tempfile
import unittest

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

if __name__ == "__main__":
    unittest.main()
