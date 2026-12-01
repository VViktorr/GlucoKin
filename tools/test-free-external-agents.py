import unittest
from unittest.mock import patch
from decimal import InvalidOperation
from free_external_agents import verify_price, MODEL, complete, audit, Rejected

def catalog(**pricing):
    return {"data": [{"id": MODEL, "pricing": pricing}]}

class GateTests(unittest.TestCase):
    def test_explicit_free(self):
        self.assertEqual(MODEL, verify_price(catalog(prompt="0", completion=0, request="0.0")))
    def test_nonzero_unknown_and_missing(self):
        for value in (catalog(prompt="0", completion="0.01"),
                      catalog(prompt=0, completion=0, cache="unknown"),
                      catalog(prompt=0), {"data": []},
                      {"data": [{"id": MODEL, "pricing": {"prompt": 0, "completion": 0}}] * 2}):
            with self.assertRaises((ValueError, InvalidOperation)):
                verify_price(value)
    def test_paid_does_not_call_completion(self):
        with patch("free_external_agents.request", return_value=catalog(prompt=0, completion=1)) as api:
            with self.assertRaises(ValueError):
                complete("test")
            api.assert_called_once_with("/models")
    def test_fixed_model_and_no_tools(self):
        with patch("free_external_agents.request", side_effect=[catalog(prompt=0, completion=0),
             {"choices": [{"message": {"content": "ok"}}], "usage": {"cost": 0}}]) as api:
            self.assertEqual("ok", complete("test"))
            path, body = api.call_args.args
            self.assertEqual("/chat/completions", path)
            self.assertEqual(MODEL, body["model"])
            self.assertNotIn("tools", body)
            self.assertFalse(body["stream"])

    def test_retry_empty_only_and_recheck_prices(self):
        empty = {"choices": [{"message": {"content": ""}, "finish_reason": "length"}]}
        ok = {"choices": [{"message": {"content": "audit"}}]}
        with patch("free_external_agents.request", side_effect=[
            catalog(prompt=0, completion=0), empty, catalog(prompt=0, completion=0), ok]) as api:
            self.assertEqual("audit", audit("test"))
            self.assertEqual(4, api.call_count)
            self.assertEqual(8192, api.call_args.args[1]["max_tokens"])
        with patch("free_external_agents.request", side_effect=[
            catalog(prompt=0, completion=0), dict(empty, usage={"cost": 1})]) as api:
            with self.assertRaisesRegex(Rejected, "NONZERO_COST"):
                audit("test")
            self.assertEqual(2, api.call_count)

if __name__ == "__main__":
    unittest.main()
