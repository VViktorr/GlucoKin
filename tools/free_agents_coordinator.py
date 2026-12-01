#!/usr/bin/env python3
"""Trusted, deterministic orchestration for the free Gen1 agent workflow."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import urllib.request
from free_agents_queue import next_task, scheduled_request

PROFILES = ("smoke", "migration", "tests", "audit", "batch")
BATCH_ROLES = ("migration", "tests", "audit")
REPOSITORY = "VViktorr/JugglucoNG-personal"
SHA = re.compile(r"[0-9a-f]{40}")


def parse_request(event, kind, manual_profile="", manual_task=""):
    if kind == "workflow_dispatch":
        profile, task = manual_profile, manual_task
    elif kind == "issues":
        match = re.fullmatch(r"\[ai-free (smoke|migration|tests|audit|batch)\](?: .*)?",
                             event["issue"]["title"])
        if not match:
            raise ValueError("Invalid task title")
        profile, task = match.group(1), event["issue"].get("body") or ""
    elif kind == "issue_comment":
        match = re.fullmatch(r"/ai-free (smoke|migration|tests|audit|batch)(?:\s+([\s\S]*))?",
                             event["comment"]["body"].strip())
        if not match:
            raise ValueError("Invalid comment command")
        profile, task = match.group(1), match.group(2) or ""
    else:
        raise ValueError("Unsupported event")
    if profile not in PROFILES or len(task) > 8000 or (profile != "smoke" and not task.strip()):
        raise ValueError("Unknown profile, task missing or too long")
    return profile, task


def request_from_env():
    if os.environ["GITHUB_EVENT_NAME"] == "schedule":
        return scheduled_request()
    event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())
    return parse_request(event, os.environ["GITHUB_EVENT_NAME"],
                         os.environ.get("REQUEST_PROFILE", ""), os.environ.get("REQUEST_TASK", ""))


def profiles_for(profile):
    if profile not in PROFILES:
        raise ValueError("Unknown profile")
    return BATCH_ROLES if profile == "batch" else (profile,)


def select_profile(requested, selected):
    allowed = profiles_for(requested)
    if not selected and requested != "batch":
        return requested
    if selected not in allowed:
        raise ValueError("Worker role does not match request")
    return selected


def should_retry(returncode, stderr, clean, elapsed):
    # A single early transport/rate-limit failure may be retried on the SAME
    # free model. No retry for generated edits, late failures or unknown errors.
    return (returncode > 0 and clean and 0 <= elapsed <= 120 and
            re.search(r"\b(?:HTTP(?: status)?[ :]+(?:429|502|503|504)|429 Too Many Requests|"
                      r"503 Service Unavailable|ECONNRESET|ETIMEDOUT|EAI_AGAIN)\b",
                      stderr, re.IGNORECASE) is not None)


def plan():
    scheduled = os.environ["GITHUB_EVENT_NAME"] == "schedule"
    number = ""
    task = ""
    if scheduled:
        issue, reason = next_task()
        if issue is None:
            print(reason)
            with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
                summary.write("### Queue idle\n\n" + reason + "\n")
            with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
                out.write('ready=false\nprofiles=["audit"]\n')
            return
        number = str(issue["number"])
        task = issue["body"]
        requested = "batch"
    else:
        requested, _ = request_from_env()
    source = Path(os.environ["GITHUB_WORKSPACE"]) / "source"
    base = subprocess.check_output(["git", "-C", str(source), "rev-parse", "HEAD"],
                                   text=True).strip()
    if not SHA.fullmatch(base):
        raise ValueError("Invalid base commit")
    if scheduled:
        claim = Path(os.environ["GITHUB_WORKSPACE"]) / "queue-claim.json"
        claim.write_text(json.dumps({"issue": int(number), "base": base,
                                     "run": int(os.environ["GITHUB_RUN_ID"])}) + "\n",
                         encoding="utf-8")
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
        out.write("ready=true\n")
        out.write("profiles=" + json.dumps(profiles_for(requested), separators=(",", ":")) + "\n")
        out.write("base=" + base + "\n")
        out.write("queue_issue=" + number + "\n")
        out.write("queue_task_json=" + json.dumps(task) + "\n")


def render_report(run_id, base, profiles, jobs, artifacts):
    if not isinstance(run_id, int) or run_id <= 0:
        raise ValueError("Invalid run ID")
    run_url = f"https://github.com/{REPOSITORY}/actions/runs/{run_id}"
    lines = ["## OpenCode – free Gen1 agents", "", f"[GitHub Actions #{run_id}]({run_url})",
             f"Source snapshot: `{base}`" if SHA.fullmatch(base) else "Source snapshot: unavailable",
             "", "| Role | Job result | Artifact |", "| --- | --- | --- |"]
    statuses = {"success", "failure", "cancelled", "skipped", "neutral", "timed_out",
                "action_required", "stale", "startup_failure", "queued", "in_progress", "completed"}
    for role in profiles:
        if role not in PROFILES or role == "batch":
            raise ValueError("Unknown worker role")
        job = next((j for j in jobs if j.get("name") == f"Agent ({role})"), {})
        result = job.get("conclusion") or job.get("status")
        if result not in statuses:
            result = "unavailable"
        artifact = next((a for a in artifacts if a.get("name") == f"free-agent-result-{role}"
                         and not a.get("expired") and type(a.get("id")) is int and a["id"] > 0), None)
        link = f"[Result]({run_url}/artifacts/{artifact['id']})" if artifact else "Unavailable"
        lines.append(f"| {role} | {result} | {link} |")
    if not profiles:
        lines.append("| plan | unavailable | Unavailable |")
    lines += ["", "Success means the worker completed its configured checks; it does not mean",
              "the proposed application changes compile, pass tests or are approved.",
              "Review each artifact and its base commit before applying anything. Failed or",
              "missing results remain open; rerun failed jobs or submit another scoped request.",
              "No proposal is applied or merged automatically."]
    return "\n".join(lines) + "\n"


def report():
    if os.environ["GITHUB_REPOSITORY"] != REPOSITORY:
        raise ValueError("Unexpected repository")
    token = os.environ["REPORT_TOKEN"]
    run_id = int(os.environ["GITHUB_RUN_ID"])
    api = f"https://api.github.com/repos/{REPOSITORY}"
    def call(path, body=None):
        data = None if body is None else json.dumps(body).encode("utf-8")
        req = urllib.request.Request(api + path, data=data, headers={
            "Authorization": "Bearer " + token,
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "Content-Type": "application/json",
            "User-Agent": "GlucoKin-free-agent-coordinator",
        })
        with urllib.request.urlopen(req, timeout=30) as response:
            return json.load(response)
    profiles = json.loads(os.environ.get("PLAN_PROFILES") or "[]")
    jobs = call(f"/actions/runs/{run_id}/jobs?filter=latest&per_page=100")["jobs"]
    artifacts = call(f"/actions/runs/{run_id}/artifacts?per_page=100")["artifacts"]
    summary = render_report(run_id, os.environ.get("PLAN_BASE", ""), profiles, jobs, artifacts)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as out:
        out.write(summary)
    event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())
    issue = event.get("issue", {})
    number = issue.get("number")
    if os.environ.get("GITHUB_EVENT_NAME") == "schedule":
        scheduled_number = os.environ.get("QUEUE_ISSUE", "")
        if not re.fullmatch(r"[1-9][0-9]*", scheduled_number):
            raise ValueError("Invalid scheduled report issue")
        number = int(scheduled_number)
    if type(number) is int and number > 0 and "pull_request" not in issue:
        call(f"/issues/{number}/comments", {"body": summary})


if __name__ == "__main__":
    if sys.argv[1:] == ["plan"]:
        plan()
    elif sys.argv[1:] == ["report"]:
        report()
    else:
        raise SystemExit("Expected plan or report")
