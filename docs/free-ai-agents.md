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

## Other providers

- Google Jules: https://jules.google.com/ — the owner connects the GitHub App to this repo, selects its no-cost plan and explicitly chooses libre2-gen1-kotlin. Do not label an issue 'jules' until branch selection and plan limits are verified.
- GitHub Copilot Free: https://github.com/settings/copilot — use the free IDE plan; the cloud coding agent is not assumed to be free.
- Meta Llama or Gemini: no external keys configured. They can be used via a locally hosted model or a verified free-only provider account in a separate setup. No billable endpoint is configured.
- Anthropic Claude Code: not enabled. Do not configure paid API credentials. Revisit only if the owner obtains genuinely free entitlement.

## Coordination

Use AGENTS.md on the Kotlin branch. Never auto-merge, force push, alter unrelated drivers, expose private data or claim hardware parity from unit tests. Do not run multiple agents on the same files at the same time. Results are reviewed by the owner/coordinator before any integration.
