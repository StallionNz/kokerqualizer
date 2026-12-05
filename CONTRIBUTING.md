# Contributing to Kokerqualizer

Thank you for your interest in improving **Kokerqualizer**!

## Read This First

| Document | Why |
|---|---|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Module map, state ownership, and the constraints that are intentional (no Gradle, no strings.xml, manual config handling) |
| [docs/BUILDING.md](docs/BUILDING.md) | The `aapt2` → `javac` → `d8` → `apksigner` pipeline, signing and release steps |
| [docs/TESTING.md](docs/TESTING.md) | The plain-Java harness, how to run it, and what is not covered yet |
| [docs/ROADMAP.md](docs/ROADMAP.md) | What is planned — pick work from here so effort is not duplicated |
| [docs/AUDIT-2026-12-04.md](docs/AUDIT-2026-12-04.md) | Known issues with IDs; reference one in your PR if you fix it |

The [documentation index](docs/README.md) lists the whole set.

## Ways to Contribute

- **Bug Reports**: Use the Bug Report template in `.github/ISSUE_TEMPLATE/bug_report.md` and include your Android version, device model (e.g., Samsung One UI version), audio output route (Bluetooth, USB-C, Speaker), and steps to reproduce.
- **Feature Requests**: Open an issue describing the audio or UX improvement and how you'd use it.
- **Pull Requests**: Fork the repo, make focused changes on a feature branch, and open a PR with a clear description.

## Coding Guidelines

- **Pure Java 8 + Android Framework only**: Keep zero external libraries, zero AndroidX dependencies, and zero Gradle requirements so the APK stays lightweight and builds cleanly with `aapt2`, `javac --release 8`, and `d8`.
- **Target & Min SDK**: Maintain compatibility from `minSdk=28` (Android 9) through `targetSdk=36` (Android 16), including edge-to-edge system bar insets, predictive back (`OnBackInvokedCallback`), and Android 14–16 foreground service rules.
- **Zero-Allocation Rendering**: Never allocate `Paint`, `Path`, `RectF`, or `Shader` objects inside `onDraw()` loops; cache shaders on size/color changes.
- **Compiler Cleanliness**: Ensure `javac --release 8 -Xlint:all -Xlint:-options -Xlint:-deprecation` passes with zero warnings.
- **Versioning**: Bump `versionCode` and `versionName` in `app.properties` and update `CHANGELOG.md` for release PRs. `app.properties` is the single source of truth — never hardcode a version elsewhere.
- **Testability**: Keep pure logic (gain math, band mapping, parsing) in static methods that do not touch Android objects, so it can be covered by `tests/KokerUnitTests.java`. See [docs/TESTING.md](docs/TESTING.md#adding-a-test).

<a id="pull-request-checklist"></a>
## Pull Request Checklist

The template in [.github/PULL_REQUEST_TEMPLATE.md](.github/PULL_REQUEST_TEMPLATE.md) is the
authoritative list; a PR that does not tick it will be asked to. In short:

- [ ] Code compiles cleanly with zero lint warnings.
- [ ] Test harness passes (`KokerUnitTests` exits `0`) — see [docs/TESTING.md](docs/TESTING.md).
- [ ] Tested on portrait and landscape orientations (including Car Mode and Floating Orb if touched).
- [ ] No secrets, keystores, personal tokens, or build artifacts committed.
  **Note:** `.gitignore` does not yet cover `*.jks`/`*.keystore` — double-check before committing
  ([audit P4-7](docs/AUDIT-2026-12-04.md#p4-7)).
- [ ] Documentation updated if user-facing behavior changed: `README.md` for features and permissions,
      `CHANGELOG.md` for releases, [docs/PRIVACY.md](docs/PRIVACY.md) if storage or network behavior changed.
