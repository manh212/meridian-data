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

The existing AUTO source tries voice recognition, then voice communication, then
microphone only when opening fails. It does not detect one-sided audio. A
nonzero peak from the local person's microphone cannot safely trigger or validate
a two-party fallback. Native and ADB sources remain device-dependent; neither is
a universal workaround. Do not change the live call's mode, route or source
automatically based on a quiet window: silence may be normal and a route change
can disrupt the call.

On the affected phone, compare short recordings with the same selected source:
earpiece, speakerphone, then headset if available. Have each person speak alone
in turn and export the host log. A separate playback stream that stays zero while
the mic has a signal supports investigating playback restrictions; a true
`silenced` flag identifies input-sharing policy. Neither false silencing nor a
nonzero playback peak proves the remote person is present. Speakerphone may let
the microphone pick up remote speech acoustically, depending on routing and echo
processing, and must be checked by listening. This is not direct downlink capture.

## Validation

GitHub Actions runs `RecorderDiagnosticsTest` only when Recorder is selected. It
covers disabled logging, retained export history, bounded and redacted events,
PCM statistics, independent input statistics and unchanged PCM bytes. The plugin
build checks Android and host ABI compilation. These checks do not emulate
Samsung audio policy or prove two-party call capture; those require device tests.
