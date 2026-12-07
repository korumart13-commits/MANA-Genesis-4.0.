# Hermes Agent source and Android feasibility audit (H0/H1)

**Audit date:** 2026-12-07  
**Upstream:** https://github.com/NousResearch/hermes-agent  
**Current upstream main snapshot checked:** `61898f28d33599c47e98aa9bb4c9e54019256bad`  
**Previous candidate:** `a15aacf7a06a9fc6a8b9519ef55ba07f21433aea`

## Source integrity and license

- The exact `LICENSE` file at the previous candidate snapshot declares MIT and carries the Nous Research 2025 copyright notice.
- The previous candidate commit and the checked current-main commit both report GitHub commit verification as **unsigned** (`verification.verified=false`). A pinned SHA is reproducible, but it is not a cryptographically signed author identity.
- Do not silently vendor source from a moving branch. Before importing code, pin a reviewed commit, preserve the complete MIT license, record local patches and produce a dependency inventory/SBOM.
- The upstream APT guide publishes a Termux repository signing-key fingerprint, but package-repository signatures do not retroactively sign Git commits.

## Python/runtime requirements

The checked `pyproject.toml` declares Python `>=3.11,<3.15`; its comments and dependency markers indicate Python 3.14 is the primary current wheel target. The Android package path is not a pure Kotlin library: it includes a packaged Python runtime and associated native wheels, plus Node.js/npm, uv, ripgrep, ffmpeg and runtime libraries. A complete embedded APK would therefore need a reproducible ARM64 packaging strategy for the Python runtime and native dependency closure, not just copied Python source files.

## Android / Termux status at the pinned and current-main documentation

The Termux guide at both the pinned candidate and the checked current-main snapshot still begins with a **“Termux is currently broken”** warning. It states:
- only the prerelease `canary` APT suite is published; the stable suite returns 404;
- package target is standard Termux on aarch64, standard prefix `/data/data/com.termux/files/usr`, wheels target Android API 24;
- the package uses Python 3.14 and includes Node.js/npm/uv/ripgrep/ffmpeg;
- the CLI/TUI package does not provide Termux:API microphone/clipboard adapters;
- no bundled Electron/Chromium or local Docker daemon is provided;
- Android may suspend or terminate Termux background processes; battery exemptions/wake locks do not guarantee persistence.

The guide instructs users to verify the APT key fingerprint before installation and never bypass signature errors. This is a useful manual/experimental route, not evidence that an embedded runtime is production-ready.

## Consequence for MANA on RMX5566 / Android 16

The device is ARM64 and its Android API level is newer than the guide's stated API 24 wheel target, but that alone does not prove ABI/runtime compatibility. The remaining blockers are package reliability, Python/native dependency closure, app sandbox ownership, process lifecycle, background execution, and integration transport.

**Decision:** keep Hermes as the target agent execution foundation, but do not package the current canary/broken Termux runtime inside MANA or treat a Termux subprocess as a durable Android service. Continue with the MANA-owned adapter contract and fake-runtime tests. The next feasibility spike must test a pinned, signed package on the actual device and measure install footprint, cold start, tool round-trip, process death/restart and battery/background behavior.

## Verified source references

- MIT license at pinned source: https://raw.githubusercontent.com/NousResearch/hermes-agent/a15aacf7a06a9fc6a8b9519ef55ba07f21433aea/LICENSE
- Python metadata at pinned source: https://raw.githubusercontent.com/NousResearch/hermes-agent/a15aacf7a06a9fc6a8b9519ef55ba07f21433aea/pyproject.toml
- Termux guide at pinned source: https://raw.githubusercontent.com/NousResearch/hermes-agent/a15aacf7a06a9fc6a8b9519ef55ba07f21433aea/website/docs/getting-started/termux.md
- Current-main commit metadata: https://api.github.com/repos/NousResearch/hermes-agent/commits/main
- Current-main Termux guide: https://raw.githubusercontent.com/NousResearch/hermes-agent/main/website/docs/getting-started/termux.md
