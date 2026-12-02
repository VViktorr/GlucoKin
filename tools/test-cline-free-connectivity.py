#!/usr/bin/env python3
"""Cline connectivity only: one real anonymous free response via loopback.
No repository, tool calls, credentials or Cline context is sent upstream.
"""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from free_external_agents import MODEL, complete, verify_price, request

PROMPT = "Return exactly FREE_CLINE_OK and nothing else."
ANSWER = "FREE_CLINE_OK"

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def send_body(self, code, body, content_type="application/json"):
        self.send_response(code)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def json_body(self, code, obj):
        self.send_body(code, json.dumps(obj).encode())

    def do_GET(self):
        self.server.model_requests += 1
        if self.path != "/v1/models":
            self.json_body(404, {"error": {"message": "blocked"}})
            return
        try:
            verify_price(request("/models"))
        except Exception:
            self.json_body(503, {"error": {"message": "free price gate refused"}})
            return
        self.json_body(200, {"object": "list", "data": [
            {"id": MODEL, "object": "model", "owned_by": "kilo"}]})

    def do_POST(self):
        self.server.completion_requests += 1
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if self.path != "/v1/chat/completions" or not 0 < size <= 1000000:
                raise ValueError()
            data = json.loads(self.rfile.read(size))
            messages = data.get("messages", [])
            if data.get("model") != MODEL or not any(
                isinstance(m, dict) and m.get("role") == "user"
                and PROMPT in json.dumps(m.get("content")) for m in messages
            ):
                raise ValueError()
            with self.server.lock:
                if self.server.used:
                    raise ValueError()
                self.server.used = True
        except Exception:
            self.json_body(400, {"error": {"message": "smoke scope refused"}})
            return
        try:
            # Only the constant prompt is forwarded; complete() checks live zero price.
            result = complete(PROMPT, max_tokens=1024)
            if result.strip() != ANSWER:
                raise ValueError()
            self.server.live_pass = True
            if data.get("stream"):
                common = {"id": "cline-free-smoke", "object": "chat.completion.chunk",
                          "created": 0, "model": MODEL}
                chunks = [
                    dict(common, choices=[{"index": 0, "delta": {"role": "assistant", "content": result},
                                           "finish_reason": None}]),
                    dict(common, choices=[{"index": 0, "delta": {}, "finish_reason": "stop"}]),
                ]
                body = "".join("data: " + json.dumps(c) + "\n\n" for c in chunks)
                self.send_body(200, (body + "data: [DONE]\n\n").encode(), "text/event-stream")
            else:
                self.json_body(200, {"id": "cline-free-smoke", "object": "chat.completion",
                    "created": 0, "model": MODEL, "choices": [{"index": 0,
                    "message": {"role": "assistant", "content": result}, "finish_reason": "stop"}]})
        except Exception:
            self.json_body(503, {"error": {"message": "live anonymous free smoke failed"}})

def main(binary):
    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    server.lock = threading.Lock()
    server.used = False
    server.live_pass = False
    server.model_requests = 0
    server.completion_requests = 0
    t = threading.Thread(target=server.serve_forever, daemon=True)
    t.start()
    try:
        with tempfile.TemporaryDirectory(prefix="cline-free-smoke-") as tmp:
            root = Path(tmp)
            home, empty, state = (root / n for n in ("home", "empty", "state"))
            for d in (home, empty, state):
                d.mkdir()
            env = {"HOME": str(home), "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                   "TERM": "dumb", "CI": "true", "NO_PROXY": "127.0.0.1,localhost",
                   "CLINE_SESSION_BACKEND_MODE": "local",
                   "CLINE_DATA_DIR": str(state / "data"),
                   "CLINE_COMMAND_PERMISSIONS": json.dumps({"allow": [], "deny": ["*"], "allowRedirects": False})}
            config = state / "data" / "settings"
            config.mkdir(parents=True, exist_ok=True)
            base = [str(Path(binary).resolve()), "--data-dir", str(state), "--config", str(config)]
            def invoke(args, timeout):
                return subprocess.run(base + args, cwd=empty, env=env, input="",
                    text=True, capture_output=True, timeout=timeout)
            # Pin the provider in the actual settings file, not just the auth CLI
            # exit status. Only a nonsecret loopback key is ever configured.
            provider = "openai-compatible"
            settings = {"provider": provider, "model": MODEL,
                        "baseUrl": "http://127.0.0.1:" + str(server.server_port) + "/v1",
                        "apiKey": "local-smoke-not-a-secret", "reasoning": {"enabled": False}}
            providers = {"version": 1, "lastUsedProvider": provider, "modes": {},
                         "providers": {provider: {"settings": settings,
                             "updatedAt": "2026-01-01T00:00:00.000Z", "tokenSource": "manual"}}}
            (config / "providers.json").write_text(json.dumps(providers))
            print("Cline isolated provider settings written", flush=True)
            proc = invoke(["--json", "--plan", "--auto-approve", "false",
                           "--provider", provider, "--model", MODEL,
                           "--key", "local-smoke-not-a-secret",
                           "--thinking", "none", "--retries", "1",
                           "--timeout", "120", PROMPT], 150)
            events = []
            for line in proc.stdout.splitlines():
                try:
                    event = json.loads(line)
                    if isinstance(event, dict):
                        events.append(event)
                except ValueError:
                    pass
            texts = [e.get("event", {}).get("text") for e in events
                     if e.get("type") == "agent_event" and isinstance(e.get("event"), dict)]
            texts += [e.get("text") for e in events if e.get("type") in ("run_result", "say")]
            received = any(isinstance(v, str) and v.strip() == ANSWER for v in texts)
            # Fixed diagnostics only; never dump CLI configuration or full errors.
            diagnostics = (proc.stderr + "\n" + proc.stdout).lower()
            categories = {
                "unauthorized": ("unauthorized", "401", "authentication failed"),
                "provider": ("invalid provider", "unknown provider", "provider not configured"),
                "argument": ("unknown option", "invalid argument", "invalid value", "must be"),
                "connection": ("econnrefused", "connection refused", "failed to fetch"),
                "model": ("unknown model", "model not found", "invalid model"),
                "approval": ("approval required", "auto-approve", "interactive mode"),
                "missing_credentials": ("no api key", "api key is required", "not authenticated", "no credentials"),
                "sandbox": ("sandbox", "permission denied", "not supported"),
                "model_config": ("model configuration", "model info", "model metadata", "provider configuration"),
            }
            print("Cline diagnostic categories:", [key for key, patterns in categories.items()
                  if any(p in diagnostics for p in patterns)], flush=True)
            print("Cline loopback requests:", server.model_requests,
                  server.completion_requests, flush=True)
            print("Cline event types:", sorted({e.get("type") for e in events
                  if e.get("type") in ("run_result", "agent_event", "error", "run_aborted")}), flush=True)
            print("Cline live free reply served:", server.live_pass, flush=True)
            print("Cline exact agent response observed:", received, flush=True)
            print("Cline exit:", proc.returncode, flush=True)
            if proc.returncode or not server.live_pass or not received:
                raise SystemExit("Cline connectivity not proven")
            print("Cline connectivity passed; shared Kilo free provider, no source sent.")
    finally:
        server.shutdown()
        server.server_close()

if __name__ == "__main__":
    main(sys.argv[1])
