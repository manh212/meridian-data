# meridian-data
Meridian distribution data, build downloads, and the source for optional keyboard modules.

The Braille and Vietnamese keyboard sources are in `keyboard-modules/`. The Meridian application repository builds and signs them against a specific base release.

## Development

Read the [working agreements](AGENTS.md) and [shared work templates](https://github.com/manh212/pkg-7f3c9a2e/blob/master/docs/work-templates.md).
The [Data tests workflow](.github/workflows/test-suite.yml) validates source without uploading Store packages. See [test coverage](docs/testing.md).

## Optional feature modules

`feature-modules/` contains independently buildable runtime source for on-device AI, recognition, accessibility integrations, and the voice assistant. GitHub Actions compiles changed features against the published compile-only host API, then publishes one versioned Meridian Store package (.mpk) per feature. Each package declares its minimum host API in its manifest and the Store catalog. API 13 introduced Assistant lifecycle feedback. The current Assistant package build requires host API 17. Verify the manifest and Store catalog for each release. ONNX Runtime and OpenCV are provided by the host. These packages are installed by Meridian Store into Meridian's private storage.

Feature selection includes shared-source consumers. Changes in `speech-common/` build and test both Assistant and Offline Dictation. GitHub Actions runs the selector regression tests before selecting packages, and runs the selected feature tests before publication. Keep builds, tests, and packaging in GitHub Actions.

See [Live descriptions, translation and dictation](docs/live-assistants.md) for host command values, model routing and device checks.
