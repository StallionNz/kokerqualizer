## What this changes

<!-- One or two sentences. Link the audit finding if this fixes one. -->

Fixes / relates to:

- Audit finding: <!-- e.g. docs/AUDIT-2026-12-04.md#p0-4 -->
- Roadmap item: <!-- e.g. M1 #2 -->

## Type

- [ ] Bug fix
- [ ] DSP / audio behaviour
- [ ] UI / visual
- [ ] Automation, widgets, service
- [ ] Security or privacy
- [ ] Documentation only
- [ ] Build or CI

## Checklist

- [ ] Compiles with zero warnings (`javac --release 8 -Xlint:all -Xlint:-options -Xlint:-deprecation`)
- [ ] Test harness passes (`java … com.buddyapps.kokerqualizer.KokerUnitTests`, exit 0) — see
      [docs/TESTING.md](../docs/TESTING.md)
- [ ] New pure logic has a `check(...)` case in `tests/KokerUnitTests.java`
- [ ] Tested in portrait **and** landscape (both activities handle configuration manually — see
      [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md#deliberate-constraints))
- [ ] No `Paint`, `Path`, `RectF` or `Shader` allocation added inside `onDraw()`
- [ ] No new third-party dependency, no AndroidX, no Gradle
- [ ] No strings hardcoded where a resource already exists; no new hardcoded copy without a
      [P3-4](../docs/AUDIT-2026-12-04.md#p3-4) note
- [ ] Any new `Intent` extra is validated before use
- [ ] No keystore, token, personal path or build artifact committed
- [ ] `CHANGELOG.md` updated if user-facing behaviour changed
- [ ] Docs updated if behaviour, permissions, storage or build steps changed
      ([docs index](../docs/README.md))

## Testing notes

<!-- Device(s), Android version, audio route (speaker / BT / USB-C / wired), and what you actually
     heard or saw. "Works" is not a test result; "no clipping on +12 dB at 60 Hz through BT" is. -->

| Device | Android | Route | Result |
|---|---|---|---|
| | | | |

## Screenshots

<!-- Only for visual changes. -->
