# Live descriptions, translation and dictation

These features run in the Meridian host. No microphone permission or independent cloud client is needed in a recognition plugin for either visual assistant.

## Assignable commands

| User-facing command | Persistent action value | Entry point |
| --- | --- | --- |
| Bật hoặc tắt trợ lý mô tả màn hình | `EXTENDED_SCREEN_ASSISTANT` | Nhận dạng màn hình |
| Bật hoặc tắt trợ lý mô tả camera | `EXTENDED_LIVE_RECOGNITION_MODE:CAMERA_ASSISTANT` | Nhận dạng trực tiếp |

Use the same action again to stop its session. The screen assistant needs Android 11 or later. Confirm the screen-sharing prompt before starting. The session spans apps, so stop it before opening private content. Locking the device or pausing Meridian stops screen descriptions. Leaving the camera activity stops camera recognition. The host filters static frames and speaks the generated text through the reader.

## Model routing

| Task | Model |
| --- | --- |
| Camera, point-and-speak with Gemini and screen descriptions | `gemini-live-1` |
| Internal audio translation | `gemini-4-live-translate` |
| Rambler streaming input | `gemini-transcribe-live-1` |
| Rambler completed recording and fallback | `gemini-transcribe-1` |

Offline dictation and Android speech engines keep their existing routing. The host sends the optional glossary when a translation session starts. Restart translation after editing its settings. A preset AI voice can be auditioned with a fixed Vietnamese sample. The default follows the original speaker. The option to lower media volume requests temporary audio focus and defaults to off. Source players may respond differently to the focus request.

## Device acceptance checks

1. Assign both commands to gestures. Start and stop each twice. Verify the microphone indicator stays off and no old results arrive after stopping.
2. Play a video, pause it and change scenes. Verify repeated descriptions are suppressed while static. Lock the phone and confirm descriptions stop.
3. Test camera permission denial and a missing API key. Verify no active capture remains after dismissing an error.
4. In Gemini subtitles, select a voice, preview it and leave the page during playback. Confirm playback stops. Try a glossary entry such as “Giữ nguyên tên Meridian”.
5. Test both reader speech and Gemini audio. With ducking on, interrupt translation and verify the original player recovers and the system volume slider stays unchanged.
6. Dictate in Vietnamese using Rambler with streaming enabled and disabled. Confirm the existing offline dictation options remain available.
