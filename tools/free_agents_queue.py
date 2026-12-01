"""One-day, fail-closed queue for the trusted Gen1 scheduler."""
from datetime import datetime, timedelta, timezone
import json
import os
import re
import urllib.parse
import urllib.request

REPOSITORY = "VViktorr/JugglucoNG-personal"
OWNER = "VViktorr"
START = datetime(2026, 11, 30, 23, tzinfo=timezone.utc)
DEADLINE = datetime(2026, 12, 1, 23, tzinfo=timezone.utc)
QUEUE_TITLE = re.compile(r"\[ai-queue batch\] .+")
MANUAL_TITLE = re.compile(r"\[ai-free (migration|tests|audit|batch)\](?: .*)?")


def in_window(now, reserve_minutes=25):
    """Do not launch a new model near or after the local midnight deadline."""
    return START <= now < DEADLINE - timedelta(minutes=reserve_minutes)


def choose_issue(issues):
    """Choose one oldest owner-created queue item; unresolved manual work blocks it."""
    owned = [i for i in issues if i.get("state") == "open"
             and i.get("user", {}).get("login") == OWNER
             and "pull_request" not in i]
    if any(MANUAL_TITLE.fullmatch(i.get("title", "")) for i in owned):
        return None, "A manual migration/test/audit task awaits review."
    eligible = [i for i in owned if QUEUE_TITLE.fullmatch(i.get("title", ""))
                and type(i.get("number")) is int and i["number"] > 0]
    if not eligible:
        return None, "No queued tasks."
    issue = min(eligible, key=lambda i: i["number"])
    task = issue.get("body") or ""
    if not isinstance(task, str) or not task.strip() or len(task) > 8000:
        raise ValueError("Invalid public queue task")
    return issue, ""


def has_claim(artifacts, number):
    name = f"free-agent-claim-{number}"
    # A claim is intentionally not reset by failure, rerun or missing report.
    return any(a.get("name") == name for a in artifacts)


def active_manual(runs, current):
    return any(r.get("id") != current
               and r.get("event") in ("issues", "issue_comment", "workflow_dispatch")
               and r.get("status") != "completed" for r in runs)


def api_get(token, path, **params):
    url = f"https://api.github.com/repos/{REPOSITORY}/{path}"
    if params:
        url += "?" + urllib.parse.urlencode(params)
    request = urllib.request.Request(url, headers={
        "Authorization": "Bearer " + token,
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "GlucoKin-one-day-agent-queue",
    })
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def collect(token, path, key=None, **params):
    """Bound API pagination and fail closed instead of ignoring more work."""
    result = []
    for page in range(1, 11):
        data = api_get(token, path, per_page=100, page=page, **params)
        rows = data[key] if key else data
        if not isinstance(rows, list):
            raise ValueError("Unexpected GitHub list")
        result.extend(rows)
        if len(rows) < 100:
            return result
    raise RuntimeError("Too many GitHub results; queue requires manual review")


def next_task(now=None):
    if os.environ.get("GITHUB_REPOSITORY") != REPOSITORY:
        raise ValueError("Unexpected repository")
    now = now or datetime.now(timezone.utc)
    if not in_window(now):
        return None, "Outside the 1 December Warsaw work window (including shutdown margin)."
    token = os.environ["PLAN_TOKEN"]
    issues = collect(token, "issues", state="open", sort="created", direction="asc")
    issue, reason = choose_issue(issues)
    if issue is None:
        return None, reason
    # Scheduled runs use a separate serial concurrency group. Respect an
    # independently started manual worker as well, even with no open issue.
    current = int(os.environ["GITHUB_RUN_ID"])
    for status in ("in_progress", "queued", "pending", "waiting", "requested"):
        runs = collect(token, "actions/workflows/free-agents.yml/runs",
                       "workflow_runs", status=status)
        if active_manual(runs, current):
            return None, "A manual OpenCode run is active."
    number = issue["number"]
    claims = collect(token, "actions/artifacts", "artifacts",
                     name=f"free-agent-claim-{number}")
    if has_claim(claims, number):
        return None, f"Queue issue #{number} already claimed; await review/closure."
    return issue, ""


def scheduled_request():
    if not in_window(datetime.now(timezone.utc), reserve_minutes=18):
        raise RuntimeError("Scheduled worker stopped at the daily deadline")
    if os.environ.get("GITHUB_REPOSITORY") != REPOSITORY:
        raise ValueError("Unexpected repository")
    number = os.environ.get("QUEUE_ISSUE", "")
    task = json.loads(os.environ["QUEUE_TASK_JSON"])
    if not re.fullmatch(r"[1-9][0-9]*", number) or not isinstance(task, str) or not task.strip() or len(task) > 8000:
        raise ValueError("Invalid scheduled task")
    return "batch", task
