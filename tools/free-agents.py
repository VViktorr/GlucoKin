#!/usr/bin/env python3
"""Free-only, read-only GitHub agent runner. Never executes generated code."""
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import time
import urllib.request
import urllib.error
from html.parser import HTMLParser
from free_agents_coordinator import request_from_env, select_profile, should_retry

ROOT = Path(os.environ["GITHUB_WORKSPACE"])
SOURCE = ROOT / "source"
OUT = ROOT / "agent-result"
OUT.mkdir(exist_ok=True)
MODELS = {
    "smoke": "hy4-flash-free",
    "migration": "deepseek-v4.1-flash-free",
    "tests": "nemotron-3.5-lightning-free",
    "audit": "hy4-flash-free",
}
GEN1 = re.compile(r"Common/src/main/java/tk/glucodata/drivers/libre2/Libre2Gen1[^/]*\.kt$")
GEN1_TEST = re.compile(r"Common/src/test/java/tk/glucodata/drivers/libre2/Libre2Gen1[^/]*\.kt$")
NATIVE = {
    "Common/src/main/cpp/SensorGlucoseData.hpp",
    "Common/src/main/cpp/sensoren.hpp",
    "Common/src/main/cpp/libre2.cpp",
    "Common/src/main/cpp/calibrate/calculate.cpp",
    "Common/src/main/cpp/net/libreview/mkrealhistory.cpp",
    "Common/src/main/cpp/net/libreview/libreview.cpp",
}
TEST = re.compile(r"Common/src/test(?:Mobile|Wear)?/java/[^/]+(?:/[^/]+)*\.(?:kt|java)$")
def git(cwd, *args):
    return subprocess.check_output(["git", "-C", str(cwd), *args])
def request():
    return request_from_env()

MODEL_NAMES = {
    "hy4-flash-free": "Hy4 flash Free",
    "deepseek-v4.1-flash-free": "DeepSeek V4.1 Flash Free",
    "nemotron-3.5-lightning-free": "Nemotron 3.5 Lightning Free",
}
PRICING_URL = "https://opencode.ai/docs/console/models/"

class TableRows(HTMLParser):
    """Read table cells, not arbitrary mentions of 'free'."""
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.rows = []
        self.row = None
        self.cell = None

    def handle_starttag(self, tag, attrs):
        if tag == "tr":
            self.row = []
        elif tag in ("td", "th") and self.row is not None:
            self.cell = []

    def handle_data(self, data):
        if self.cell is not None:
            self.cell.append(data)

    def handle_endtag(self, tag):
        if tag in ("td", "th") and self.cell is not None:
            self.row.append(" ".join("".join(self.cell).split()))
            self.cell = None
        elif tag == "tr" and self.row is not None:
            self.rows.append(self.row)
            self.row = None

def verify_official_prices(model, html):
    if model not in MODEL_NAMES:
        raise RuntimeError("Unknown free model ID")
    table = TableRows()
    table.feed(html)
    name = MODEL_NAMES[model].casefold()
    ids = [row for row in table.rows if len(row) == 4 and
           row[0].casefold() == name and row[1] == model]
    prices = [row for row in table.rows if len(row) == 5 and row[0].casefold() == name]
    if len(ids) != 1 or len(prices) != 1:
        raise RuntimeError("Official model ID or price row missing/ambiguous")
    price = [value.casefold() for value in prices[0][1:]]
    if price[:2] != ["free", "free"] or any(v not in ("free", "-", "—") for v in price[2:]):
        raise RuntimeError("Official pricing is not entirely free")

def verify_free(model):
    # Only a transport failure can use the second official public source.
    # A nonzero price or a missing model in a valid catalog always stops.
    if model not in MODEL_NAMES:
        raise RuntimeError("Model not allowlisted")
    try:
        with urllib.request.urlopen("https://models.dev/api.json", timeout=30) as resp:
            catalog = json.load(resp)
    except (urllib.error.URLError, TimeoutError) as exc:
        print("Catalog unavailable: " + type(exc).__name__ + "; checking official pricing page", flush=True)
        req = urllib.request.Request(PRICING_URL, headers={"Accept": "text/html",
            "User-Agent": "GlucoKin-free-agent-price-check/1.1"})
        with urllib.request.urlopen(req, timeout=30) as resp:
            html = resp.read(4_000_001)
        if len(html) > 4_000_000:
            raise RuntimeError("Official pricing response too large")
        verify_official_prices(model, html.decode("utf-8"))
        print("Free price confirmed by official OpenCode documentation", flush=True)
        return
    cost = catalog["opencode"]["models"][model]["cost"]
    if cost.get("input") != 0 or cost.get("output") != 0:
        raise RuntimeError("Model not explicitly free in current catalog")
    for key in ("cache_read", "cache_write", "reasoning"):
        if cost.get(key, 0) != 0:
            raise RuntimeError("Model has non-zero auxiliary price")
    print("Free price confirmed by models.dev", flush=True)


def editable(profile, p, batch=False):
    if profile == "migration":
        return bool(GEN1.fullmatch(p) or p in NATIVE or
                    (not batch and GEN1_TEST.fullmatch(p)))
    return profile == "tests" and bool((GEN1_TEST if batch else TEST).fullmatch(p))

def snapshot(src, dst):
    for raw in git(src, "ls-files", "-z").split(b"\0"):
        if not raw:
            continue
        name = os.fsdecode(raw)
        p = src / name
        # Public source only. No screenshots, logs, settings, signing files,
        # Git metadata, workflow scripts, or user records enter the workspace.
        if not (GEN1.fullmatch(name) or GEN1_TEST.fullmatch(name) or
                name in NATIVE or TEST.fullmatch(name) or
                name in ("AGENTS.md", "docs/libre2-managed-driver.md")):
            continue
        if p.is_symlink() or not p.is_file() or p.stat().st_size > 2_000_000:
            continue
        q = dst / name
        q.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(p, q)

def main():
    requested, task = request()
    profile = select_profile(requested, os.environ.get("AGENT_PROFILE", ""))
    batch = requested == "batch"
    model = MODELS[profile]
    verify_free(model)
    model_id = "opencode/" + model
    base = git(SOURCE, "rev-parse", "HEAD").decode().strip()
    if os.environ.get("AGENT_BASE", base) != base:
        raise RuntimeError("Worker source differs from coordinator snapshot")
    (OUT / "base.txt").write_text(base + "\n")
    with tempfile.TemporaryDirectory(prefix="free-agent-") as tmp:
        tmp = Path(tmp)
        work = tmp / "work"
        home = tmp / "home"
        work.mkdir()
        home.mkdir()
        if profile != "smoke":
            snapshot(SOURCE, work)
        git(work, "init", "-q")
        git(work, "config", "user.name", "Free agent snapshot")
        git(work, "config", "user.email", "agent@invalid")
        git(work, "add", ".")
        git(work, "commit", "-qm", "Snapshot", "--allow-empty")
        (work / ".git/info/exclude").write_text("opencode.json\n")
        # No shell, external files, network tools, subagents or MCP.
        # Only selected source files are present. All model calls are
        # anonymous; no GitHub token or API key is inherited.
        permissions = [
            {"action": "*", "resource": "*", "effect": "deny"},
            *[{"action": a, "resource": "*", "effect": "allow"} for a in ("read", "glob", "grep")],
            {"action": "read", "resource": ".git/*", "effect": "deny"},
            {"action": "external_directory", "resource": "*", "effect": "deny"},
        ]
        assigned = sorted(p.relative_to(work).as_posix() for p in work.rglob("*")
                          if p.is_file() and editable(profile, p.relative_to(work).as_posix(), batch))
        for path in assigned:
            permissions.append({"action": "edit", "resource": path, "effect": "allow"})
        (OUT / "assignment.json").write_text(json.dumps({
            "base": base, "profile": profile, "batch": batch, "allowed_files": assigned,
        }, indent=2) + "\n")
        config = {
            "$schema": "https://opencode.ai/config.json",
            "model": model_id,
            "policies": [
                {"action": "provider.use", "resource": "*", "effect": "deny"},
                {"action": "provider.use", "resource": "opencode", "effect": "allow"},
                {"action": "tool.use", "resource": "shell:*", "effect": "deny"},
                {"action": "tool.use", "resource": "webfetch:*", "effect": "deny"},
                {"action": "tool.use", "resource": "websearch:*", "effect": "deny"},
                {"action": "tool.use", "resource": "subagent:*", "effect": "deny"},
            ],
            "formatter": False,
            "compaction": {"auto": False},
            "permissions": permissions,
        }
        config_text = json.dumps(config)
        (work / "opencode.json").write_text(config_text)
        global_config = home / "config/opencode"
        global_config.mkdir(parents=True)
        (global_config / "opencode.json").write_text(json.dumps({"update": "disable"}))
        env = {
            "PATH": os.environ["PATH"], "HOME": str(home),
            "XDG_CONFIG_HOME": str(home / "config"), "XDG_DATA_HOME": str(home / "data"),
            "XDG_CACHE_HOME": str(home / "cache"), "CI": "true", "TERM": "dumb",
        }
        # The free catalog can be unavailable to signed-out CLI versions.
        # Stop rather than authenticate or substitute a different model.
        listed = subprocess.run(["opencode", "models"], cwd=work, env=env,
                                text=True, capture_output=True, timeout=90)
        (OUT / "models.txt").write_text(listed.stdout[:40000] + "\n" + listed.stderr[:10000])
        if listed.returncode or model_id not in listed.stdout.split():
            raise RuntimeError("Anonymous selected model unavailable; no paid fallback")
        if profile == "smoke":
            prompt = "Return exactly FREE_AGENT_OK. Do not edit any file or run any tool."
        else:
            prompt = (
                "Work only on the supplied public GlucoKin Gen1 snapshot. Read AGENTS.md. "
                "No execution or network; propose a focused change only within the allowed files. "
                "Do not change glucose/calibration behavior without evidence, test expectations just "
                "to make tests pass, or the database/wire format. Report tests as not run. "
                "For audit, report findings only. "
                + ("In this batch, migration owns production files only; tests own Gen1 test files only; "
                   "audit is read-only. Report cross-role recommendations instead of editing them. "
                   if batch else "")
                + "Task: " + task
            )
        print("Starting selected anonymous free model: " + model_id, flush=True)
        command = ["opencode", "run", "--standalone", "--auto", "--model", model_id, prompt]
        started = time.monotonic()
        attempts = 1
        run = subprocess.run(command, cwd=work, env=env, text=True, capture_output=True, timeout=720)
        (OUT / "report.txt").write_text(run.stdout[:100000] + "\n" + run.stderr[:20000])
        if run.returncode and should_retry(run.returncode, run.stderr,
                not git(work, "status", "--porcelain", "--untracked-files=all").strip()
                and (work / "opencode.json").read_text() == config_text, time.monotonic() - started):
            (OUT / "attempt1.txt").write_text(run.stdout[:100000] + "\n" + run.stderr[:20000])
            print("One early transport retry on the same free model", flush=True)
            verify_free(model)
            remaining = int(720 - (time.monotonic() - started))
            if remaining < 60:
                raise RuntimeError("Retry budget exhausted")
            attempts += 1
            run = subprocess.run(command, cwd=work, env=env, text=True,
                                 capture_output=True, timeout=remaining)
            (OUT / "report.txt").write_text(run.stdout[:100000] + "\n" + run.stderr[:20000])
        if run.returncode:
            raise RuntimeError("OpenCode request failed; inspect report; no paid fallback")
        if profile == "smoke" and "FREE_AGENT_OK" not in run.stdout:
            raise RuntimeError("Unexpected smoke response")
        # Reject modifications to control files, binary/renamed/new/deleted
        # files and anything outside the profile. Never apply or run the diff.
        git(work, "add", "-A")
        names = [os.fsdecode(p) for p in git(work, "diff", "--cached", "--name-only", "-z").split(b"\0") if p]
        if len(names) > 12 or any(p not in assigned for p in names):
            raise RuntimeError("Proposed changes outside allowed scope")
        if git(work, "diff", "--cached", "--summary").strip():
            raise RuntimeError("File creation, deletion or mode change is not allowed")
        patch = git(work, "diff", "--cached", "--no-ext-diff", "--no-textconv")
        if len(patch) > 100_000 or b"Binary files " in patch or b"GIT binary patch" in patch:
            raise RuntimeError("Invalid or oversized patch")
        if patch:
            git(work, "diff", "--cached", "--check")
            # Verify against the original snapshot, in an independent Git index.
            # Do not execute or apply generated source.
            check_env = dict(os.environ, GIT_INDEX_FILE=str(tmp / "verify-index"))
            subprocess.run(["git", "-C", str(work), "read-tree", "HEAD"],
                           env=check_env, check=True, capture_output=True)
            subprocess.run(["git", "-C", str(work), "apply", "--check", "--cached", "-"],
                           env=check_env, input=patch, check=True, capture_output=True)
        (OUT / "proposal.patch").write_bytes(patch)
        (OUT / "result.json").write_text(json.dumps({
            "profile": profile, "model": model_id, "base": base,
            "changed_files": names, "attempts": attempts, "patch_check": "passed",
            "application_tests": "not_run", "published": False,
        }, indent=2) + "\n")
        (OUT / "status.txt").write_text(f"Profile: {profile}\nModel: {model_id}\nBase: {base}\nChanged files: {len(names)}\nAttempts: {attempts}\nPatch scope and applicability checked. No generated code executed; no changes published.\n")
        if summary := os.environ.get("GITHUB_STEP_SUMMARY"):
            with open(summary, "a", encoding="utf-8") as out:
                out.write(f"### {profile}: {model_id}\n\n"
                          f"Base: `{base}` · Files proposed: {len(names)} · Attempts: {attempts}\n\n"
                          "Patch validation passed; application tests not run. Review the artifact.\n")
        print(f"Free agent completed: {profile}, {len(names)} proposed files. Review artifact.")

if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        # Keep diagnostics minimal; never print untrusted agent output to CI.
        (OUT / "error.txt").write_text(type(exc).__name__ + ": " + str(exc)[:1000])
        raise SystemExit("Free agent stopped: " + type(exc).__name__ + ". See result artifact.")
