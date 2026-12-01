#!/usr/bin/env python3
"""Free-only, read-only GitHub agent runner. Never executes generated code."""
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import urllib.request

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
    event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())
    kind = os.environ["GITHUB_EVENT_NAME"]
    if kind == "workflow_dispatch":
        profile, task = os.environ.get("REQUEST_PROFILE", ""), os.environ.get("REQUEST_TASK", "")
    elif kind == "issues":
        m = re.fullmatch(r"\[ai-free (smoke|migration|tests|audit)\](?: .*)?", event["issue"]["title"])
        if not m:
            raise ValueError("Invalid task title")
        profile, task = m.group(1), event["issue"].get("body") or ""
    else:
        m = re.fullmatch(r"/ai-free (smoke|migration|tests|audit)(?:\s+([\s\S]*))?", event["comment"]["body"].strip())
        if not m:
            raise ValueError("Invalid comment command")
        profile, task = m.group(1), m.group(2) or ""
    if profile not in MODELS or len(task) > 8000 or (profile != "smoke" and not task.strip()):
        raise ValueError("Unknown profile, task missing or too long")
    return profile, task

def verify_free(model):
    # Fail closed: verify both input and output prices in the current public
    # catalog. No account credentials are supplied even if pricing changes.
    with urllib.request.urlopen("https://models.dev/api.json", timeout=30) as resp:
        catalog = json.load(resp)
    cost = catalog["opencode"]["models"][model]["cost"]
    if cost.get("input") != 0 or cost.get("output") != 0:
        raise RuntimeError("Model not explicitly free in current catalog")
    for key in ("cache_read", "cache_write", "reasoning"):
        if cost.get(key, 0) != 0:
            raise RuntimeError("Model has non-zero auxiliary price")

def editable(profile, p):
    if profile == "migration":
        return bool(GEN1.fullmatch(p) or GEN1_TEST.fullmatch(p) or p in NATIVE)
    return profile == "tests" and bool(TEST.fullmatch(p))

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
    profile, task = request()
    model = MODELS[profile]
    verify_free(model)
    model_id = "opencode/" + model
    base = git(SOURCE, "rev-parse", "HEAD").decode().strip()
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
        if profile in ("migration", "tests"):
            # Existing files only, checked again after generation.
            for p in work.rglob("*"):
                if p.is_file() and editable(profile, p.relative_to(work).as_posix()):
                    permissions.append({"action": "edit", "resource": p.relative_to(work).as_posix(), "effect": "allow"})
        config = {
            "$schema": "https://opencode.ai/config.json",
            "model": model_id,
            "small_model": model_id,
            "enabled_providers": ["opencode"],
            "autoupdate": False,
            "share": "disabled",
            "permissions": permissions,
        }
        (work / "opencode.json").write_text(json.dumps(config))
        env = {
            "PATH": os.environ["PATH"], "HOME": str(home),
            "XDG_CONFIG_HOME": str(home / "config"), "XDG_DATA_HOME": str(home / "data"),
            "XDG_CACHE_HOME": str(home / "cache"), "CI": "true", "TERM": "dumb",
        }
        # The free catalog can be unavailable to signed-out CLI versions.
        # Stop rather than authenticate or substitute a different model.
        listed = subprocess.run(["opencode", "models"], cwd=work, env=env,
                                text=True, capture_output=True, timeout=90)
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
                "For audit, report findings only. Task: " + task
            )
        run = subprocess.run(["opencode", "run", "--standalone", "--auto", "--model", model_id, prompt],
                             cwd=work, env=env, text=True, capture_output=True, timeout=720)
        (OUT / "report.txt").write_text(run.stdout[:100000] + "\n" + run.stderr[:20000])
        if run.returncode:
            raise RuntimeError("OpenCode request failed; inspect report; no paid fallback")
        if profile == "smoke" and "FREE_AGENT_OK" not in run.stdout:
            raise RuntimeError("Unexpected smoke response")
        # Reject modifications to control files, binary/renamed/new/deleted
        # files and anything outside the profile. Never apply or run the diff.
        git(work, "add", "-A")
        names = [os.fsdecode(p) for p in git(work, "diff", "--cached", "--name-only", "-z").split(b"\0") if p]
        if len(names) > 12 or any(not editable(profile, p) for p in names):
            raise RuntimeError("Proposed changes outside allowed scope")
        if git(work, "diff", "--cached", "--summary").strip():
            raise RuntimeError("File creation, deletion or mode change is not allowed")
        patch = git(work, "diff", "--cached", "--no-ext-diff", "--no-textconv")
        if len(patch) > 100_000 or b"Binary files " in patch or b"GIT binary patch" in patch:
            raise RuntimeError("Invalid or oversized patch")
        (OUT / "proposal.patch").write_bytes(patch)
        (OUT / "status.txt").write_text(f"Profile: {profile}\nModel: {model_id}\nBase: {base}\nChanged files: {len(names)}\nNo generated code executed; no changes published.\n")
        print(f"Free agent completed: {profile}, {len(names)} proposed files. Review artifact.")

if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        # Keep diagnostics minimal; never print untrusted agent output to CI.
        (OUT / "error.txt").write_text(type(exc).__name__ + ": " + str(exc)[:1000])
        raise SystemExit("Free agent stopped. See result artifact.")
