#!/usr/bin/env python3
"""Cline SDK qualification, forwarding one fixed prompt to the verified free gateway."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from free_external_agents import MODEL, complete, verify_price, request, Rejected

PROMPT = "Return exactly FREE_CLINE_SDK_OK and nothing else."
ANSWER = "FREE_CLINE_SDK_OK"

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def send(self, code, body, kind="application/json"):
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def json(self, code, value):
        self.send(code, json.dumps(value).encode())

    def do_GET(self):
        if self.path != "/v1/models":
            self.json(404, {"error": {"message": "blocked"}})
            return
        try:
            verify_price(request("/models"))
            self.json(200, {"object": "list", "data": [{"id": MODEL,
                "object": "model", "owned_by": "kilo", "created": 0}]})
        except Exception:
            self.json(503, {"error": {"message": "free price gate refused"}})

    def do_POST(self):
        self.server.requests += 1
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if self.path != "/v1/chat/completions" or not 0 < length <= 1000000:
                raise Rejected("SCOPE")
            payload = json.loads(self.rfile.read(length))
            if payload.get("model") != MODEL or payload.get("tools"):
                raise Rejected("MODEL_OR_TOOLS")
            if not any(isinstance(m, dict) and m.get("role") == "user"
                       and PROMPT in json.dumps(m.get("content"))
                       for m in payload.get("messages", [])):
                raise Rejected("PROMPT")
            with self.server.lock:
                if self.server.used:
                    raise Rejected("REQUEST_LIMIT")
                self.server.used = True
            response = complete(PROMPT, max_tokens=1024)
            if response.strip() != ANSWER:
                raise Rejected("REPLY_MISMATCH")
            self.server.live_pass = True
            if payload.get("stream"):
                common = {"id": "sdk-smoke", "object": "chat.completion.chunk",
                          "created": 0, "model": MODEL}
                chunks = [
                    dict(common, choices=[{"index": 0, "delta": {"role": "assistant", "content": response}, "finish_reason": None}]),
                    dict(common, choices=[{"index": 0, "delta": {}, "finish_reason": "stop"}]),
                ]
                body = "".join("data: " + json.dumps(c) + "\n\n" for c in chunks)
                self.send(200, (body + "data: [DONE]\n\n").encode(), "text/event-stream")
            else:
                self.json(200, {"id": "sdk-smoke", "object": "chat.completion",
                    "created": 0, "model": MODEL, "choices": [{"index": 0,
                    "message": {"role": "assistant", "content": response}, "finish_reason": "stop"}]})
        except Exception as exc:
            self.server.failure = exc.code if isinstance(exc, Rejected) else type(exc).__name__
            self.json(503, {"error": {"message": "isolated smoke refused"}})

def main(script, output):
    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    server.lock = threading.Lock()
    server.used = server.live_pass = False
    server.requests = 0
    server.failure = None
    threading.Thread(target=server.serve_forever, daemon=True).start()
    output.mkdir(parents=True, exist_ok=True)
    rc = 1
    exact = False
    try:
        with tempfile.TemporaryDirectory(prefix="cline-sdk-home-") as home:
            env = {"HOME": home, "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                   "CI": "true", "NO_PROXY": "127.0.0.1,localhost"}
            proc = subprocess.run(["node", str(script.resolve()),
                f"http://127.0.0.1:{server.server_port}/v1"], cwd=home, env=env,
                capture_output=True, text=True, timeout=160)
            rc = proc.returncode
            exact = "SDK_EXACT_RESPONSE_OK" in proc.stdout.splitlines()
            for line in proc.stderr.splitlines():
                if line == "SDK_OUTPUT_MISMATCH" or line.startswith("SDK_ERROR_CATEGORIES "):
                    print(line[:200], flush=True)
    except subprocess.TimeoutExpired:
        server.failure = "SDK_TIMEOUT"
    finally:
        server.shutdown()
        server.server_close()
        passed = rc == 0 and exact and server.live_pass and server.used
        summary = {"sdk": "0.2.2", "model": MODEL, "passed": passed,
                   "live_free_reply": server.live_pass, "sdk_exact_reply": exact,
                   "requests": server.requests, "exit_code": rc, "failure": server.failure,
                   "source_sent": False, "tools": False}
        (output / "result.json").write_text(json.dumps(summary, indent=2) + "\n")
        print(json.dumps(summary), flush=True)
    if not passed:
        raise SystemExit("SDK live connectivity not proven")

if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
