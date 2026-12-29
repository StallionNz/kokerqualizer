# Emulator testing (audit batch 4)

`tools/emulator-smoke.sh` installs the built APK, launches `MainActivity`,
fails on crash/missing process, and relaunches under an Afrikaans per-app
locale where the image supports it. It needs `adb` and one booted emulator.

## CI wiring (needs a workflow edit — GitHub App cannot push workflows)

Add after the existing build/test steps in `.github/workflows/ci.yml`.
GitHub-hosted Ubuntu runners provide KVM; enable it and boot an AVD:

```yaml
      - name: Enable KVM
        run: |
          echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm4all.rules
          sudo udevadm control --reload-rules
          sudo udevadm trigger --name-match=kvm
      - name: Emulator smoke test
        uses: reactivecircus/android-emulator-runner@<pin-to-reviewed-sha>
        with:
          api-level: 35
          target: google_apis
          arch: x86_64
          script: bash tools/emulator-smoke.sh
```

Pin `android-emulator-runner` to a reviewed commit SHA before merging
(the repo pins all other actions by SHA; do not merge the placeholder).
Alternatively boot the emulator manually with `avdmanager`/`emulator`
from the SDK already installed for lint, then run the same script —
no third-party action needed, at the cost of ~30 lines of YAML.

## Coverage this adds

First on-device execution in CI: manifest/resource inflation (including
`values-af` and `supportsRtl`), activity launch, and crash-on-start
regression. It does not exercise audio-effect sessions — emulator HALs
do not faithfully implement DynamicsProcessing, so DSP stays unit-tested.
