# Assistant runtime and independent updates

Assistant task sequencing, local command parsing, target matching, confirmation rules, AI protocols, prompt generation and speech endpoint timing live in `feature-modules/meridian_assistant/src/main/java/com/google/android/accessibility/talkback/plugins/runtime`.

Host API 14 exposes typed task data and platform callbacks. The host retains Android service registration, default-assistant role detection, microphone capture, network transport, accessibility node execution and UI presentation. An initial host update is required to install this bridge. Subsequent policy changes are delivered by the assistant MPK, which initially required host API 14. The current build requires host API 17 for the tool-result bridge. Check the manifest on older artifacts. Old hosts reject that package rather than loading incompatible classes.

The feature workflow selects affected consumers, runs their tests, and compares the actual candidate payload with the published package. Package versions and ZIP timestamps do not count as payload changes. It increments a public version only when code, assets, manifest capabilities or required host API change. Tests and documentation cannot force unrelated package updates. Per-feature source fingerprints preserve unpublished changes across later pushes. Packages without a fingerprint use the verified last full publication at `fec30d2` as their initial source baseline, so a failed or superseded first migration cannot lose pending changes. Manual builds require feature IDs or an explicit `all`.

Packages are uploaded after all selected builds and integration tests pass; the catalog is published last. The dedicated Launcher workflow is its only publisher. The general app workflow excludes Launcher and compares the full push range.

Assistant changes also run the host task-assistant and voice confirmation tests against the current Data runtime through `MERIDIAN_ASSISTANT_RUNTIME_SOURCES`. Host CI pins the Data revision used for its own tests. No second copy of the policy implementation is shipped in the host APK.

Failed data requests also keep a retry dialogue: confirmation retries the original request once, rejection asks for a revised request, and explanation questions retain the pending choice. Timeouts invalidate the old fetch before offering recovery. Manual cancellation clears recovery before late callbacks can run.
