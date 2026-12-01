# Free AI collaboration

The `Free AI agents (Gen1)` workflow on `main` is a zero-credential, fail-closed pilot for the public GlucoKin source. No paid providers or API keys are configured. OpenCode free availability can change, and anonymous runner access may be refused. A refused run stops, never switches to a paid model.

## Start a task

Only the repository owner can initiate jobs. Open an issue named `[ai-free migration] Short task` with a public task description, or comment on an owner-created issue: `/ai-free tests Fix the specific compiler warnings in the Gen1 tests`. The available profiles are:

- `smoke`: Hy4 Flash Free, verifies connectivity without source.
- `migration`: DeepSeek V4.1 Flash Free, proposes changes to existing Gen1 Kotlin and selected shared C++ files.
- `tests`: Nemotron 3.5 Lightning Free, proposes changes to existing Kotlin/Java unit tests.
- `audit`: Hy4 Flash Free, reads the source and reports findings, no edits.

You can also use Actions → Free AI agents (Gen1) → Run workflow (main). Each run checks current input/output and cache prices and runs without credentials. If models.dev is unreachable, the gate verifies exact model IDs and price rows in the official OpenCode Console documentation. A paid, missing or ambiguous price stops the run. The offline gate tests run before CLI installation. The result artifact includes model discovery output to diagnose CLI errors. If a free model is not available, review the error artifact and update the allowlist only after checking free pricing.

The runner uses a filtered snapshot of `libre2-gen1-kotlin`, with no screenshots, logs, medical records, release signing keys or repository Git credentials. Shell and network tools are denied. Reports and proposed diffs are artifacts; they do not execute or publish changes. Review against base.txt, then create a separate task branch and PR to libre2-gen1-kotlin. Tests and APK build are performed by normal CI after reviewed changes. No auto-merge.

## Coordinated batch

Use an owner-created issue titled `[ai-free batch] Short task`, an owner comment
`/ai-free batch Public task description`, or select the batch profile in Actions.
The coordinator freezes the current `libre2-gen1-kotlin` commit once and starts
three independent workers (up to three standard runners in parallel):

| Role | Model | Allowed edits |
| --- | --- | --- |
| migration | DeepSeek V4.1 Flash Free | Existing Gen1 Kotlin and allowlisted native production files; no test edits |
| tests | Nemotron 3.5 Lightning Free | Existing Gen1 Kotlin test files only |
| audit | Hy4 Flash Free | None; report only |

The coordinator is deterministic trusted Python, not an additional paid model.
The worker configuration and post-run checks enforce disjoint file assignments
within a batch. All workers receive the same public task and same base commit;
they do not read one another's proposals. Single-role requests keep their
existing scope. Independent batches may overlap, so review their bases and
proposals before integration; prefer one batch per migration area.

Artifacts now have role-specific names `free-agent-result-migration`,
`free-agent-result-tests`, `free-agent-result-audit` or `free-agent-result-smoke`.
Each includes assignment.json, base.txt, diagnostics, and (on successful
validation) result.json and proposal.patch. The runner checks the actual
changed paths, whitespace, and patch applicability against a clean Git index;
no agent-generated code is executed. A single early transient CLI/network
failure may be retried on the same verified-free model only if the workspace
is unchanged, within the original time budget. Unknown errors, modified
workspaces, timeouts and price-check failures do not trigger this retry.

A separate trusted reporting job (no model, no proposed code execution)
publishes the worker outcomes and links to artifacts in the Actions summary
and, for issue-triggered jobs, a comment on the issue. It alone receives the
limited issues-write token. A successful worker is not a successful application
build; review the patches, create a task branch/PR, and run normal CI before
integration. Failed or missing results remain unresolved; use rerun failed
jobs or a new scoped request. GitHub Actions usage limits still apply.

## One-day queue: 1 December 2026

The scheduled workflow checks the queue every ten minutes on December 1
(Warsaw time). GitHub cron is UTC, does not support a year field, and may be
delayed; trusted Python checks the precise 2026 date and deadline. To allow
workers to finish before midnight, new scheduled batches stop 25 minutes
before midnight, and queued workers stop 18 minutes before midnight.
No scheduled model request is allowed on a later date. A delayed or
cancelled runner may still finalize infrastructure/reporting after the deadline.

Create owner issues titled `[ai-queue batch] Short scope`. Unlike
`[ai-free batch]`, they do not start an immediate run. The queue checks all
open owner issues, waits for unresolved manual migration/test/audit tasks
and active manual workers, then selects the oldest queued issue. It records
a unique claim artifact `free-agent-claim-<issue>` BEFORE the agent jobs
start, and never starts that issue again automatically. The oldest claimed
issue blocks later work until ChatGPT/owner reviews and closes it. A failure
or missing result requires explicit review, not automatic repeat.

Scheduled ticks are serialized without cancelling active workers. The
planner has read-only GitHub permissions, no token is sent to model
processes, and the trusted reporter posts the result to the queue issue.
The hourly ChatGPT task integrates the existing results and closes resolved
issues; it does not submit competing direct tasks. Avoid starting manual
agent tasks during this queue, as independent manual requests are not
covered by the scheduled concurrency lock. Free model checks, disjoint
role scopes, patch verification and no auto-merge remain unchanged.
The date guard prevents model calls next year even if the annual cron
event remains configured. This is a bounded queue, not autonomous
unreviewed code publication.

## Other providers

- Google Jules: disabled for now (unavailable). Do not assign tasks to Jules.
- GitHub Copilot Free: https://github.com/settings/copilot — use the free IDE plan; the cloud coding agent is not assumed to be free.
- Meta Llama or Gemini: no external keys configured. They can be used via a locally hosted model or a verified free-only provider account in a separate setup. No billable endpoint is configured.
- Anthropic Claude Code: not enabled. Do not configure paid API credentials. Revisit only if the owner obtains genuinely free entitlement.

## Coordination

Use AGENTS.md on the Kotlin branch. Never auto-merge, force push, alter unrelated drivers, expose private data or claim hardware parity from unit tests. Do not run multiple agents on the same files at the same time. Results are reviewed by the owner/coordinator before any integration.

## External provider qualification

The owner-only workflow `Free external agent qualification` runs separately
from the serial OpenCode Gen1 queue. The assignment scopes do not overlap:

| Tool | Exclusive assignment | Activation |
| --- | --- | --- |
| Kilo | Read-only APK packaging/resource-size audit | Anonymous fixed kilo-auto/free Gateway, explicit current zero price check; smoke first |
| Cline | Build/CI failure reproduction and test diagnostics, not Gen1 algorithms | CLI version/help probe; blocked until isolated verified free provider configured |
| Qodo | Review completed PRs only, no implementation or auto-approval | Owner installs eligible free plan; OSS Marketplace requires 200+ stars |
| Snyk | Dependency and static security scan only | CLI probe; owner-confirmed Free organization and token required |

Kilo is invoked through its documented OpenAI-compatible Gateway directly,
not through autonomous CLI execution. No tools are offered, no credentials,
and only the two allowlisted public packaging documents are sent. Auto Free
may route to providers that retain inputs; never send private or medical
data. Any missing, ambiguous or nonzero price stops the worker. Results
are artifacts for human/coordinator review, never executable. CLI availability
does not establish model access or scan entitlement. No paid trials enabled.
No external provider runs automatically every ten minutes; the existing
OpenCode schedule remains unchanged, and the owner may invoke qualification
manually on main. Check existing reports before repeating a packaging audit.

Official setup:
- https://kilo.ai/docs/gateway/authentication
- https://kilo.ai/docs/getting-started/using-kilo-for-free
- https://github.com/cline/cline/tree/main/apps/cli
- https://github.com/marketplace/qodo-merge-pro-for-open-source
- https://snyk.io/plans/
- https://docs.snyk.io/developer-tools/snyk-cli/authenticate-to-use-the-cli
