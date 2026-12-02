# External free-agent coordination (Gen1 Kotlin)

All application work targets `libre2-gen1-kotlin`. The existing owner-triggered OpenCode workflow on main freezes that branch for DeepSeek (migration), Nemotron (tests), Hy4 (audit). This separate read-only qualification does not replace the coordinator or modify the main schedule.

| Worker | Non-overlapping scope | Evidence required before marking active |
| --- | --- | --- |
| Kilo | APK packaging and resources | Anonymous smoke and completed zero-cost report artifact with base.txt |
| Cline | Build/test/CI diagnostics | Successful CLI probe plus independently verified free-only inference; no auto-approval |
| Qodo | Review changes and PRs | Actual Qodo review for the relevant Kotlin PR; PR #31 has prior review evidence |
| Snyk | Dependency and static security scan | Owner-confirmed Free organization and actual scan/check report; installation alone is not evidence |

The qualification runs on a dedicated task branch push and on changes to these qualification files on Kotlin, with the same serialized concurrency group as the earlier experiment. It checks out the latest Kotlin source for Kilo only, records its exact SHA, and sends only the two existing public packaging files after the fixed anonymous model's price is checked. A single smoke timeout can be retried with a fresh price check, never a paid fallback. The other CLI probes use an empty workspace. The entitlement job checks configuration presence without exposing or using credentials; it does not run scans. Qodo and Snyk GitHub App access and provider quotas are managed separately by the owner.

The coordinator records actual jobs, findings and artifact links on GitHub Issues, requests fixes as necessary, and closes only independently verified completed scopes. Do not equate CLI availability, successful CI, or a review with completed migration. Never auto-merge or duplicate an active scope. No changes to application algorithms, signing, or CI token permissions.

Prior evidence: PR #31; run 46649133199; PR CI run 46727378358. Consult the current provider documentation for free entitlement before any inference or scan.
