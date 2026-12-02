import unittest
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.error import URLError
from unittest.mock import patch
from decimal import InvalidOperation
from free_external_agents import verify_price, MODEL, complete, audit, smoke_check, Rejected, MAX_REPORT_CHARS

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
             {"choices": [{"message": {"content": "ok"}, "finish_reason": "stop"}], "usage": {"cost": 0}}]) as api:
            self.assertEqual("ok", complete("test"))
            path, body = api.call_args.args
            self.assertEqual("/chat/completions", path)
            self.assertEqual(MODEL, body["model"])
            self.assertNotIn("tools", body)
            self.assertFalse(body["stream"])

    def test_retry_empty_or_nonempty_length_limited_response_and_recheck_prices(self):
        empty = {"choices": [{"message": {"content": ""}, "finish_reason": "length"}]}
        partial = {"choices": [{"message": {"content": "partial audit"}, "finish_reason": "length"}]}
        ok = {"choices": [{"message": {"content": "complete audit"}, "finish_reason": "stop"}]}
        for first in (empty, partial):
            with patch("free_external_agents.request", side_effect=[
                catalog(prompt=0, completion=0), first,
                catalog(prompt=0, completion=0), ok]) as api:
                self.assertEqual("complete audit", audit("test"))
                self.assertEqual(4, api.call_count)
                self.assertEqual(8192, api.call_args.args[1]["max_tokens"])
        with patch("free_external_agents.request", side_effect=[
            catalog(prompt=0, completion=0), partial,
            catalog(prompt=0, completion=0), ok]) as api:
            self.assertEqual("complete audit", audit("test"))
            self.assertEqual(4, api.call_count)

    def test_length_limited_retry_is_rejected(self):
        partial = {"choices": [{"message": {"content": "partial audit"}, "finish_reason": "length"}]}
        with patch("free_external_agents.request", side_effect=[
            catalog(prompt=0, completion=0), partial,
            catalog(prompt=0, completion=0), partial]) as api:
            with self.assertRaisesRegex(Rejected, "OUTPUT_LIMIT"):
                audit("test")
            self.assertEqual(4, api.call_count)

    def test_oversized_report_is_rejected_without_truncation(self):
        oversized = {"choices": [{"message": {"content": "x" * (MAX_REPORT_CHARS + 1)},
                                  "finish_reason": "stop"}]}
        with patch("free_external_agents.request", side_effect=[
            catalog(prompt=0, completion=0), oversized]) as api:
            with self.assertRaisesRegex(Rejected, "OUTPUT_OVERSIZE"):
                complete("test")
            self.assertEqual(2, api.call_count)

    def test_oversized_retry_is_rejected(self):
        partial = {"choices": [{"message": {"content": "partial"}, "finish_reason": "length"}]}
        oversized = {"choices": [{"message": {"content": "x" * (MAX_REPORT_CHARS + 1)},
                                  "finish_reason": "stop"}]}
        with patch("free_external_agents.request", side_effect=[
            catalog(prompt=0, completion=0), partial,
            catalog(prompt=0, completion=0), oversized]) as api:
            with self.assertRaisesRegex(Rejected, "OUTPUT_OVERSIZE"):
                audit("test")
            self.assertEqual(4, api.call_count)

    def test_smoke_timeout_retries_once_with_fresh_price_check(self):
        ok = {"choices": [{"message": {"content": "FREE_KILO_OK"}, "finish_reason": "stop"}]}
        with patch("free_external_agents.request", side_effect=[
            catalog(prompt=0, completion=0), TimeoutError(),
            catalog(prompt=0, completion=0), ok]) as api:
            self.assertEqual("FREE_KILO_OK", smoke_check())
            self.assertEqual(4, api.call_count)
        with patch("free_external_agents.request", side_effect=[
            catalog(prompt=0, completion=0), TimeoutError(),
            catalog(prompt=0, completion=1)]) as api:
            with self.assertRaisesRegex(Rejected, "PRICE_NOT_ZERO"):
                smoke_check()
            self.assertEqual(3, api.call_count)
        with patch("free_external_agents.request", side_effect=[
            catalog(prompt=0, completion=0), TimeoutError(),
            catalog(prompt=0, completion=0), TimeoutError()]) as api:
            with self.assertRaises(TimeoutError):
                smoke_check()
            self.assertEqual(4, api.call_count)

    def test_wrapped_smoke_timeout_retries_once_but_other_url_errors_do_not(self):
        ok = {"choices": [{"message": {"content": "FREE_KILO_OK"}, "finish_reason": "stop"}]}
        with patch("free_external_agents.request", side_effect=[
            catalog(prompt=0, completion=0), URLError(TimeoutError()),
            catalog(prompt=0, completion=0), ok]) as api:
            self.assertEqual("FREE_KILO_OK", smoke_check())
            self.assertEqual(4, api.call_count)
        with patch("free_external_agents.request", side_effect=[
            catalog(prompt=0, completion=0), URLError("DNS failure")]) as api:
            with self.assertRaises(URLError):
                smoke_check()
            self.assertEqual(2, api.call_count)
        with patch("free_external_agents.request", side_effect=[
            catalog(prompt=0, completion=0), URLError(TimeoutError()),
            catalog(prompt=0, completion=1)]) as api:
            with self.assertRaisesRegex(Rejected, "PRICE_NOT_ZERO"):
                smoke_check()
            self.assertEqual(3, api.call_count)

    def test_incomplete_finish_never_publishes_or_retries(self):
        for reason in ("content_filter", "tool_calls", "function_call", "error", None):
            with self.subTest(reason=reason):
                response = {"choices": [{"message": {"content": "partial audit"},
                                         "finish_reason": reason}]}
                with patch("free_external_agents.request", side_effect=[
                    catalog(prompt=0, completion=0), response]) as api:
                    with self.assertRaisesRegex(Rejected, "INCOMPLETE_FINISH"):
                        audit("test")
                    self.assertEqual(2, api.call_count)

    def test_smoke_only_does_not_read_source_or_request_audit(self):
        from free_external_agents import run
        with TemporaryDirectory() as tmp:
            out = Path(tmp) / "output"
            with patch("free_external_agents.complete", return_value="FREE_KILO_OK") as call:
                run(Path(tmp) / "missing_source", out, smoke_only=True)
            call.assert_called_once_with("Return exactly FREE_KILO_OK and nothing else.")
            result = json.loads((out / "result.json").read_text())
            self.assertEqual("passed", result["smoke"])
            self.assertEqual("not_run", result["report"])
            self.assertEqual("connectivity", result["scope"])
            self.assertFalse((out / "packaging-audit.txt").exists())

    def test_exact_report_limit_is_preserved(self):
        exact = "x" * MAX_REPORT_CHARS
        response = {"choices": [{"message": {"content": exact}, "finish_reason": "stop"}]}
        with patch("free_external_agents.request", side_effect=[catalog(prompt=0, completion=0), response]):
            self.assertEqual(exact, complete("test"))

    def test_nonzero_cost_is_rejected_before_output_handling(self):
        partial = {"choices": [{"message": {"content": "partial"}, "finish_reason": "length"}],
                   "usage": {"cost": 1}}
        with patch("free_external_agents.request", side_effect=[catalog(prompt=0, completion=0), partial]) as api:
            with self.assertRaisesRegex(Rejected, "NONZERO_COST"):
                audit("test")
            self.assertEqual(2, api.call_count)

if __name__ == "__main__":
    unittest.main()
