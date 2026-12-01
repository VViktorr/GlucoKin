# GlucoKin contributor and coding-agent instructions

## Scope and safety
- For Gen1 migration, use libre2-gen1-kotlin as the base. Create a separate task branch and open a PR against that branch; never force-push or auto-merge.
- Limit sensor changes to Libre 2 Gen1 unless the task explicitly asks otherwise. Preserve existing Gen2, Libre 1 and other sensor behavior.
- Preserve the database and Clone/LibreView wire formats. Do not invent calibration, glucose, alarm, or protocol behavior. Keep the existing safety checks and defensive fallbacks until reference fixtures and real-device parity justify removal.
- Keep the dashboard/notification/widget trend consistent with the displayed snapshot; historical rows retain their historical trend policy.
- Never access, print or commit credentials, private logs, real glucose records, sensor identifiers or signing keys. Do not modify secrets, CI permissions, or release signing without explicit approval.

## Workflow
- Read docs/libre2-managed-driver.md and relevant tests first.
- Make a focused change with regression tests. Distinguish algorithm migration from shared JNI storage/transport, and report any remaining fallbacks.
- Run tools/test-libre2-gen1-host.sh with its required test jars (see .github/workflows/libre2-gen1-debug.yml); run the native host fixture job commands and the Android debug build if the environment supports them.
- Report actual results and failures; never mark hardware parity as verified by unit tests or change expected values just to pass CI.
- Use small independent PRs, no automated merging, and wait for owner review before merging. Never edit unrelated files or change the README gallery unnecessarily.
