# Kokerqualizer documentation

Index of everything in `docs/`, plus the repository-root documents that are part of the same set. Each
page links to the others, and all technical claims trace back to
[the 2026-12-04 audit](AUDIT-2026-12-04.md). Work added after that snapshot is labelled post-audit
in the [audit's additions section](AUDIT-2026-12-04.md#post-audit-additions), the
[architecture](ARCHITECTURE.md#measurement-assistant) and the
[roadmap](ROADMAP.md#beyond-the-audit).

## Start here

| If you are… | Read |
|---|---|
| a user | [README](../README.md) → [Privacy](PRIVACY.md) → [CHANGELOG](../CHANGELOG.md) |
| a new contributor | [Architecture](ARCHITECTURE.md) → [Building](BUILDING.md) → [Testing](TESTING.md) → [CONTRIBUTING](../CONTRIBUTING.md) |
| fixing a bug | [Audit](AUDIT-2026-12-04.md) (find the ID) → [Roadmap](ROADMAP.md) (find the milestone) → [Architecture](ARCHITECTURE.md) (find the file) |
| reporting a vulnerability | [SECURITY](../SECURITY.md) |
| reviewing a PR | [PR template](../.github/PULL_REQUEST_TEMPLATE.md) → [Testing](TESTING.md#manual-test-matrix) |
| preparing a release | [Building § Release](BUILDING.md#release-build) → [CHANGELOG](../CHANGELOG.md) → [Release notes](RELEASE-2.0.3.md) |

## Documents

### `docs/`

| Document | Answers |
|---|---|
| [ARCHITECTURE.md](ARCHITECTURE.md) | What are the pieces, who owns state, what may depend on what, where do I change X? |
| [BUILDING.md](BUILDING.md) | How do I compile, sign, verify and release without Gradle? |
| [RELEASE-2.0.3.md](RELEASE-2.0.3.md) | What shipped in 2.0.3, how to install or upgrade, what is not verified? |
| [TESTING.md](TESTING.md) | What is tested, what is not, how do I run and extend it? |
| [PRIVACY.md](PRIVACY.md) | What does the app collect, store, and send? |
| [ROADMAP.md](ROADMAP.md) | What shipped in each milestone, and what is planned beyond the audit? |
| [AUDIT-2026-12-04.md](AUDIT-2026-12-04.md) | What was wrong on 2026-12-04, with evidence, and what changed since? |
| [AUDIT-2026-12-05.md](AUDIT-2026-12-05.md) | Follow-up audit (session broadcasts, WebView intents/hosts, preset lock, backup errors, short mic reads, CI pinning) — all closed |
| [AUDIT-2026-12-28.md](AUDIT-2026-12-28.md) | Full-repository v2.0.18 audit (110 findings across DSP, targetSdk 36, UI/a11y, sync, store, CI & docs) — all closed |

### Repository root and `.github/`

| Document | Answers |
|---|---|
| [README.md](../README.md) | What is this app, what does it do, how do I install it? |
| [CONTRIBUTING.md](../CONTRIBUTING.md) | How do I contribute, what are the coding rules? |
| [CODE_OF_CONDUCT.md](../CODE_OF_CONDUCT.md) | What behaviour is expected? |
| [SECURITY.md](../SECURITY.md) | Privacy design and how to report a vulnerability privately |
| [CHANGELOG.md](../CHANGELOG.md) | What changed in each release? |
| [LICENSE](../LICENSE) · [NOTICE](../NOTICE) | Licence and attribution |
| [.github/PULL_REQUEST_TEMPLATE.md](../.github/PULL_REQUEST_TEMPLATE.md) | The checklist every PR must satisfy |
| [.github/ISSUE_TEMPLATE/](../.github/ISSUE_TEMPLATE/) | Bug report and feature request forms |

## The audit at a glance

[The report](AUDIT-2026-12-04.md) holds 40 findings. Jump directly to a severity:

| Severity | Count | Sections |
|---|---|---|
| **P0** shipping blockers | 5 | [P0-1](AUDIT-2026-12-04.md#p0-1) targetSdk · [P0-2](AUDIT-2026-12-04.md#p0-2) Mono · [P0-3](AUDIT-2026-12-04.md#p0-3) sleep timer · [P0-4](AUDIT-2026-12-04.md#p0-4) drag reapply · [P0-5](AUDIT-2026-12-04.md#p0-5) save on caller thread |
| **P1** security | 6 | [P1-1](AUDIT-2026-12-04.md#p1-1) exported receiver · [P1-2](AUDIT-2026-12-04.md#p1-2) audio focus · [P1-3](AUDIT-2026-12-04.md#p1-3) WebView popups · [P1-4](AUDIT-2026-12-04.md#p1-4) cookies · [P1-5](AUDIT-2026-12-04.md#p1-5) unused permission · [P1-6](AUDIT-2026-12-04.md#p1-6) forced visibility |
| **P2** correctness | 8 | [P2-1](AUDIT-2026-12-04.md#p2-1) swallowed exceptions · [P2-2](AUDIT-2026-12-04.md#p2-2) import · [P2-3](AUDIT-2026-12-04.md#p2-3) settings race · [P2-4](AUDIT-2026-12-04.md#p2-4) A/B drift · [P2-5](AUDIT-2026-12-04.md#p2-5) visualiser · [P2-6](AUDIT-2026-12-04.md#p2-6) dead polling · [P2-7](AUDIT-2026-12-04.md#p2-7) band mapping · [P2-8](AUDIT-2026-12-04.md#p2-8) untestable math |
| **P3** accessibility | 6 | [P3-1](AUDIT-2026-12-04.md#p3-1) descriptions · [P3-2](AUDIT-2026-12-04.md#p3-2) 34 dp targets · [P3-3](AUDIT-2026-12-04.md#p3-3) mini text · [P3-4](AUDIT-2026-12-04.md#p3-4) no strings.xml · [P3-5](AUDIT-2026-12-04.md#p3-5) icon · [P3-6](AUDIT-2026-12-04.md#p3-6) contrast |
| **P4** build/docs | 7 | [P4-1](AUDIT-2026-12-04.md#p4-1) no build script · [P4-2](AUDIT-2026-12-04.md#p4-2) no CI · [P4-3](AUDIT-2026-12-04.md#p4-3) harness · [P4-4](AUDIT-2026-12-04.md#p4-4) stale security policy · [P4-5](AUDIT-2026-12-04.md#p4-5) version claims · [P4-6](AUDIT-2026-12-04.md#p4-6) NOTICE · [P4-7](AUDIT-2026-12-04.md#p4-7) gitignore |
| **P5** polish | 8 | [P5-1](AUDIT-2026-12-04.md#p5-1) … [P5-8](AUDIT-2026-12-04.md#p5-8) |

Also in the report: [what is already good and must be preserved](AUDIT-2026-12-04.md#what-is-already-good--preserve-it)
and [the suggested fix order](AUDIT-2026-12-04.md#suggested-fix-order), which mirrors
[the roadmap](ROADMAP.md).

## Documentation rules

1. **One fact, one home.** Version numbers come from `app.properties`; permissions from
   `README.md`; data handling from `PRIVACY.md`; findings from the audit. Everything else links here
   rather than restating.
2. **Findings keep their IDs forever.** Link `#p0-1`, never "the third P0".
3. **Claims are checkable.** If a statement about behaviour cannot be verified from source, it says
   so — the audit carries an explicit [verification-limits](AUDIT-2026-12-04.md#verification-limits--read-before-acting)
   section for that reason.
4. **A shipped fix updates three places:** the code, the [CHANGELOG](../CHANGELOG.md), and the
   [roadmap](ROADMAP.md). The audit stays as the historical record.
