# Seven-tool Gen1 Kotlin coordination

Application changes target `libre2-gen1-kotlin`. ChatGPT coordinates GitHub issues, reviews proposals against the exact base SHA and complete source, and closes only independently verified scopes. The existing trusted owner-triggered OpenCode workflow on main freezes the Kotlin branch; main is not an application migration target.

| Worker | Exclusive scope | Invocation / evidence |
| --- | --- | --- |
| DeepSeek | Gen1-specific production migration | Owner issue `[ai-free batch]`; validated proposal artifact |
| Nemotron | Regression tests | Same batch; independent test proposal |
| Hy4 | Read-only parity audit | Same batch; report |
| Qodo | Review existing PRs | GitHub App; review of exact head SHA |
| Kilo | APK packaging and resources | `free-external-agents.yml`; live zero-price check and packaging report |
| Cline Cloud | Build/CI diagnostics and documentation | Owner starts free-model browser session on Kotlin; actual `cline-cloud[bot]` issue comment |
| Snyk | Scoped static security analysis | `free-snyk-qualification.yml`; owner-confirmed Free and token, SARIF-derived summary |

## Queue and review

- Before dispatching, inspect open scopes, current source SHA, running jobs and existing artifacts. Do not duplicate work or use a green workflow as proof of production migration.
- Record each assignment on a GitHub issue with bounded scope, exclusions, source SHA, expected evidence and review criteria. Workers report in that issue (or linked artifacts/PRs).
- For Cline Cloud prepare one explicit issue prompt and let the owner launch it in the browser with a FREE model. No documented, verified cloud dispatch through this connector; do not treat an issue comment or mention as starting a cloud session. The failed loopback CLI experiment is retired.
- Kilo sends only the two allowlisted public packaging documents, uses a fixed anonymous free model with live zero-price checks, never executes output and stops on quota or pricing failures.
- Snyk runs a read-only scan of the Gen1 Kotlin driver directory after explicit Free confirmation and token presence. No monitor, raw finding publication or credentials in logs. A zero-finding result is not proof of whole-app security.
- Review actual patch contents and tests against the exact SHA; request corrections or keep issues open when verification is incomplete. Never auto-merge, alter CI permissions, signing, glucose/calibration logic, storage/wire formats, other sensors, or remove safeguards without demonstrated parity and explicit authorization as required by AGENTS.md.
- Use only free verified providers, no paid fallback or private/medical logs. Do not repeat external scans or inference solely because an hourly check ran; require changed relevant source, unresolved concrete scope or an explicit retry.

## Historical qualification evidence (2026-12-02)

- OpenCode three roles: [46830274533](https://github.com/VViktorr/JugglucoNG-personal/actions/runs/46830274533) used Kotlin source `0d305160b67944b0cf5cf0164dd5d5954dbffc12`. Verify each later run separately.
- Qodo: [PR 40 findings](https://github.com/VViktorr/JugglucoNG-personal/pull/40#issuecomment-7338219973). Read the bot's result for the head SHA under review before recording approval.
- Kilo: [packaging audit](https://github.com/VViktorr/JugglucoNG-personal/actions/runs/46845515597/artifacts/15587190923) used Kotlin source `0d305160b67944b0cf5cf0164dd5d5954dbffc12`.
- Cline Cloud: [bot README review](https://github.com/VViktorr/JugglucoNG-personal/issues/41#issuecomment-7339951514) examined README at `0d305160b67944b0cf5cf0164dd5d5954dbffc12`.
- Snyk: [run 46840489431 attempt 2](https://github.com/VViktorr/JugglucoNG-personal/actions/runs/46840489431) reported zero findings in its scoped scan of `0d305160b67944b0cf5cf0164dd5d5954dbffc12`.
- Qualification #41 is closed. Verified capability does not mean all workers are automatically dispatched. PR #40 requires review and CI before integration.
