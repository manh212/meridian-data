# Recorder diagnostics and VoIP capture

Recorder uses Meridian's debug-log switch and log export. There is no separate
Recorder logging switch or export screen. The legacy Recorder preference is
ignored and removed on initialization. Events go through the host's `LogUtils`
writer under `MeridianRecorder`, so they are part of the screen reader's log file.
A bounded 32 KiB in-memory tail is also included in the existing Recorder section
of the host diagnostic export, including when logging has since been switched off.
Process restart clears that tail; the host log file remains the persistent record.

Enabling the host switch during an existing recording starts input diagnostics on
the next read. Each input reports at most once every five seconds while enabled.
Disabling it stops new events without stopping recording. Diagnostics contain
source IDs, sample counts, peak amplitude, input and communication-device types,
audio mode and the framework's silenced flag where available. They do not contain
PCM data, file titles, contact names, device names or exception messages. Microphone
and playback-capture signal statistics are measured separately before mixing or
DSP. Signal presence cannot establish whether both people were recorded.

## One-sided Zalo or Messenger recordings

A recording that contains the local person only establishes that at least one
input works. It does not establish that the remote call audio is capturable.
The supplied SM-A566B / Android 17 / Recorder 7 host log shows playback of a
57-second Zalo recording but contains no Recorder input diagnostics. It cannot
identify the selected source, output route, framework silencing or the missing
playback signal for that recording.

Android's [playback capture contract](https://developer.android.com/reference/android/media/AudioPlaybackCaptureConfiguration)
allows media, game and unknown usage when the producing app also permits capture.
Voice-communication usage is excluded. Adding that usage to a filter cannot
override platform policy. Screen/audio-sharing consent alone does not unlock a
VoIP downlink. The [audio-input sharing rules](https://developer.android.com/media/platform/sharing-audio-input)
also distinguish accessibility microphone capture from privileged capture of a
call stream. A successfully started AudioRecord may receive silence.

AUTO checks the Android call capture permission and call type first. On an
eligible cellular call it tries VOICE_CALL and then downlink with a microphone.
It otherwise checks voice recognition, microphone, voice communication and finally
the native microphone. Platform probes keep the first buffer and reject failed,
unresponsive or framework-silenced sources. Quiet PCM alone never changes routing.
Projection and shell sources still require explicit setup and selection.

When AUTO falls back to a microphone it requests 48 kHz mono PCM16, then
44.1 kHz and 16 kHz if needed. The first working rate stays fixed for the WAV.
The capture worker checks the actual communication route at startup and during
capture, including manual speaker changes. On speakerphone it opens only MIC,
prefers the built-in microphone and skips call speech processing except for
manual gain. Switching away restores automatic microphone selection. A switch
can briefly interrupt capture. If the new source fails at the session rate,
the worker tries to restore the previous source once, without a retry loop.
The call.mic diagnostic records the route, profile, sample rate and rollback.
Android may still process or silence the microphone. The requested rate does
not guarantee the bandwidth of the far-end voice. Direct call sources and
explicit source choices keep their existing audio paths.

After the first microphone frame, an active call on the earpiece can offer
speakerphone once. Recorder saves either answer in its call settings. An overlay
or a session-bound notification asks for consent. Headsets, explicit recording
sources and direct call inputs do not request speakerphone. The phone plugin
handles cellular routing when it owns the active call. Otherwise Android may
deny routing. A missing route or a failed change never establishes that both
voices are present. Check actual recordings with both parties' consent.

On the affected phone, compare short recordings with the same selected source:
earpiece, speakerphone, then headset if available. Have each person speak alone
in turn and export the host log. A separate playback stream that stays zero while
the mic has a signal supports investigating playback restrictions; a true
`silenced` flag identifies input-sharing policy. Neither false silencing nor a
nonzero playback peak proves the remote person is present. Speakerphone may let
the microphone pick up remote speech acoustically, depending on routing and echo
processing, and must be checked by listening. This is not direct downlink capture.

## Call inputs and consent

Recorder 10 requires host API 15. That host changes the consent parent activity
from singleInstance to singleTop so system permission results stay attached to
the caller. It also replaces idle Recorder services and monitor instances after
a plugin update, deferring replacement while recording or consent is active.
Repeated integration syncs no longer create duplicate monitor tickers. The host
also starts the newly loaded monitor directly, without waiting for another
accessibility window event.

The pending recording notification opens the current consent request directly.
Detector state and each consent stage are recorded in the shared host log,
without caller names or projection tokens. Source preferences are preserved
during an update; automatic consent requires selecting PROJECTION and enabling
automatic call recording.

The call input selector includes `PROJECTION`, `ADB`, `ADB_SPLIT` and `ADB_VOIP`.
Projection replaces the former one-off call-settings button. On call detection,
Recorder requests a fresh system capture consent for that call. Android 14+ uses
`MediaProjectionConfig.createConfigForDefaultDisplay()` to opt out of the
single-app picker. OEM compatibility policy may still override this configuration.
The consent dialog belongs to Android. Recorder never clicks it automatically.
Only audio is saved; this call input does not create or save video frames.

One ticket is pending at a time. Cancellation suppresses further automatic
attempts for the current call. Call end, disarming, stopping or a replaced ticket
invalidates the request. The service verifies live audio mode when consent comes
back and never reuses a token for a later call. Detection depends on the existing
call monitor; Android does not provide a universal pre-dial event for every
third-party app. The prompt opens when that monitor first detects an eligible
call, rather than guaranteeing it appears before the call is placed.

## Standalone shell capture

CI compiles the isolated `shell/` sources against android.jar and creates a DEX
JAR in `src/main/assets/recorder-shell.jar` before packaging the MPK. The helper
does not load classes or native libraries from the host APK or private plugin
directory. The setup screen exports that helper to Download and creates a
single-use pairing token valid for five minutes.

The ADB command copies the exported JAR to a unique `/data/local/tmp/` path, makes
it read-only, and launches it with `app_process`. The alternate terminal command
does the same through a Shizuku-enabled shell such as rish. This is terminal
integration, not a direct Shizuku service binding: enabling Shizuku alone does not
start or authorize the helper. The code must actually run as shell UID 2000.
There is no root or system-app installation requirement. Runtime permissions and
OEM policies are still checked by Android.

The helper verifies exactly two arguments, the owner package UID, and the
existing token-protected provider registration. Binder commands accept only the
owner UID. They clear incoming identity and work-source attribution while opening
audio. The helper shuts down on host death, revoked registration, disarming while
idle or a two-hour deadline. Disconnect stops the input and revokes its binder.

Automatic shell input selects VOICE_CALL for telephony and AudioPolicy playback
plus a non-private VOICE_COMMUNICATION microphone for communication mode. Explicit
inputs also support VOICE_UPLINK plus VOICE_DOWNLINK and forced VoIP playback plus
microphone. Both component streams have separate signal diagnostics; mixed output
is 16 kHz mono. ADB capture needs Android 12+, and VoIP policy capture needs Android
14+. AudioPolicy uses LOOP_BACK_RENDER to retain local playback, requests privileged
voice/media playback capture and unregisters its policy on close or setup failure.
It cannot guarantee capture when the producing app or OEM rejects that policy.

## Validation

GitHub Actions runs `RecorderDiagnosticsTest` only when Recorder is selected. It
covers disabled logging, retained export history, bounded and redacted events,
PCM statistics, independent input statistics and unchanged PCM bytes. The plugin
build checks Android and host ABI compilation. These checks do not emulate
Samsung audio policy or prove two-party call capture; those require device tests.
`CallInputFlowTest` additionally checks single-use consent, stale responses,
cancellation, ended calls, disarming, service-instance replacement, shell source
selection and strict helper argument validation. CI compiles the standalone
helper separately so accidental dependencies on host classes fail the build.

## Review after call completion

Recorder 11 opens the post-recording activity through the host accessibility
service, using the same launch bridge as call consent. Starting that activity
directly from the recording service can be blocked when no Recorder window is
visible. Host API 15 remains sufficient; this fix is distributed in the Recorder
package only.

Every saved recording first gets a review notification, including when the main
window is visible but locked or occupied by a player or another dialog. Pending
review state and that notification are acknowledged only after a review dialog
has actually appeared. Dismissing the dialog keeps the already finalized files;
only the explicit delete action removes them. Shared diagnostics now trace stop
requests, finalized-file counts, notification delivery and the displayed review
surface without recording file IDs or caller names.

## Projection input startup failures (Recorder 12)

The Xiaomi Android 17 diagnostic export from 19:00 on 2026-12-07 shows three
successful system-consent results followed by UnsupportedOperationException in
PlaybackInput, before Capture is created. Each attempt ends with saved=0. These
sessions never produced a recording to review; a missing review dialog alone
must not be diagnosed as a UI launch failure.

The public projection input now matches only MEDIA, GAME and UNKNOWN. Explicit
VOICE_COMMUNICATION matching requests CAPTURE_VOICE_COMMUNICATION_OUTPUT in
AudioService and can reject the entire audio policy on an ordinary installation.
Removing it fixes that invalid privilege request; it does not make protected
SIM or VoIP downlink audio capturable. The separately authorized shell capture
path is unchanged. Diagnostics split configuration, format, record-build and
record-start failures without logging exception messages or projection tokens.

RecordService also admits at most one automatic attempt per continuous call.
The latch survives service recreation, clears after three seconds of idle audio
mode, and can be cleared by explicitly re-arming. Duplicate or stale monitor
requests cannot reopen consent after an input failure. Manual starts remain
explicit retries. An opening failure is spoken and posted as a failure
notification; Recorder does not present an empty file as a successful recording.
CI exercises duplicate requests, service recreation, routing transitions, the
next call, explicit re-arming, and a busy recorder without consuming an attempt.

References: [AudioService policy permission checks](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/audio/AudioService.java)
and [public playback-capture contract](https://developer.android.com/reference/android/media/AudioPlaybackCaptureConfiguration).


## Recorder workspace and accessibility

The workspace has three bottom tabs: capture, recordings and settings. The
capture picker reuses the existing five recorder choices and stored source,
quality, countdown and automatic-call preferences. Automatic-call scheduling
remains a daily window for call recording; it is not a general media timer.
All settings remain in the Recorder tool. Audio playback has a compact entry
above the tabs; video and the expanded audio player keep the existing editing,
seeking and A/B controls.

Each recording is one focusable button. There is no separate options button
between recordings. The long-press menu and node accessibility actions are both
created from `RecorderFileActions`, including export, information, editor-note
transfer and output routing. The accessibility delegate omits the generic
long-click action on recording rows while preserving physical long press. It
exposes each command directly without intercepting screen reader gestures.
Favorite and PIN labels follow the current file state. Refreshes preserve the
focused file when present, select a neighbor after deletion and clamp pagination.

Opening Recorder no longer starts a blanket permission setup. Existing host
permissions are reused and the selected capture path asks for missing permissions.
Screen/audio projection continues to request fresh Android consent per session.
Post-record review identifies files as already saved; editing creates a copy.

When Recorder is selected, GitHub Actions runs `RecorderFileActionsTest` against
small Android node/delegate contracts. It checks command completeness across
favorite/PIN states, command dispatch to the intended file, and isolation of the
long-click behavior from unrelated controls. It also runs the existing diagnostic
and call-input flow checks, compiles the Android plugin, packages it and publishes
only the selected Recorder package. Contract tests do not emulate Android focus
or swipe gestures. On-device review must verify horizontal traversal through
recording rows, vertical action selection and activation, focus after rename,
favorite filtering/deletion, large text and light/dark appearance, playback,
permissions and all five capture modes.

## Screen-off audio playback

Audio recordings are played by the Recorder plugin's foreground media-playback service,
not by the visible Activity. The service owns MediaPlayer, the wake lock, audio focus,
the MediaSession and the private playback notification. Locking the screen or opening
another application leaves a normal, unprotected recording playing. The notification,
lock-screen media controls and headset media buttons can pause, resume, skip tracks or
stop playback. The existing player remains available when the Activity is reopened;
video playback still belongs to the visible Activity and pauses in the background.

The background playlist never opens a PIN-protected entry, including when a temporary
unlock session is still active. Changing a file PIN or enabling the application PIN
stops the corresponding playback before private audio files are locked or encrypted.

The onStop security policy does not allow background playback for an individual file
protected with a PIN or when the Recorder app PIN is enabled. In these cases playback
is stopped before the temporary decrypted cache is locked or removed. An incoming
recording session also stops audio playback so it cannot interfere with microphone
capture. The foreground service uses mediaPlayback only and does not acquire a
microphone, camera or media-projection permission. The host API 19 manifest contains
the service declaration and must be installed before this Recorder package.

GitHub Actions runs PlaybackBackgroundPolicyTest whenever Recorder changes and checks
normal audio, video, per-file PIN and app-level PIN cases. Source-level checks and
Android compilation cannot substitute for testing lock-screen playback, notification
controls, headset buttons, audio-focus interruptions and vendor battery management
on a real phone.
