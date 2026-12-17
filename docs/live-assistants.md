# Live descriptions, translation and dictation

These features run in the Meridian host. The host handles cloud sessions, camera access and optional microphone permission.

## Assignable commands

| User-facing command | Persistent action value | Entry point |
| --- | --- | --- |
| Bật hoặc tắt trợ lý mô tả màn hình | `EXTENDED_SCREEN_ASSISTANT` | Nhận dạng màn hình |
| Bật hoặc tắt trợ lý mô tả camera | `EXTENDED_LIVE_RECOGNITION_MODE:CAMERA_ASSISTANT` | Nhận dạng trực tiếp |

Use the same action again to stop its session. The screen assistant needs Android 11 or later. Confirm the screen-sharing prompt before starting. The session spans apps, so stop it before opening private content. Locking the device or pausing Meridian stops screen descriptions. Leaving the camera activity stops camera recognition. Reader speech is the default. With the microphone off, the screen assistant filters static images before sending them.

## Microphone controls

Each assistant starts muted unless the user checks its microphone control for that session. The controls are next to the start and stop commands. The screen sharing dialog also includes this choice. No microphone state is saved to preferences. Choosing the microphone alone does not start capture. The host requests recording permission only after explicit opt-in. The microphone sends audio to Google while enabled. Stop it using the same control or, for screen narration, the notification action. Android notification settings can hide the notification.

Each assistant uses one continuous connection. Both send at most one image per second and use synthetic silence while muted. Silent time can still incur charges. Changing the screen microphone keeps the same conversation. Screen capture pauses during the permission prompt. Both assistants close audio capture when stopped. No model selector is displayed.

## Independent description voices

Open **Nhận dạng màn hình → Cài đặt trợ lý mô tả màn hình** or **Nhận dạng trực tiếp → Cài đặt trợ lý mô tả camera**. Editing settings stops an active screen description session before the form opens. Editing camera settings also stops the camera assistant. Select **Lưu** to save and use the corresponding command to start again. Cancelling discards edits.

Each assistant has independent settings. **Giọng Meridian** reads the transcript through the existing speech engine. **Giọng AI** lets the user preview a fixed Vietnamese sample, select a preset, set volume from 0 to 100 percent and choose accessibility or media output. Defaults are Kore, 100 percent and accessibility output. Zero mutes the description. The AI voice uses a dedicated 24 kHz mono playback thread. A short reserve of about 200 ms smooths uneven arrivals. The queue is limited by audio duration so small network packets do not cause earlier syllables to be discarded. Reader mode uses finalized model captions. Neither profile changes subtitle translation or normal screen reader speech.

Optional audio ducking requests temporary focus while speaking and defaults to off. Brief descriptions use one short sentence, with a second only when essential. Detailed and custom descriptions request up to three sentences. Only custom mode includes the saved guidance in the Gemini session. Avoid entering private details in this field.

## What the assistants describe

Both assistants follow the [original live video narration approach](https://github.com/tvhuy99-web/GeminiLiveTranslate_GitHubReady_v1.2./blob/e6298edbc97038ac680012b851697a35340e5073/app/src/main/java/com/oai/geminilivetranslate/network/GeminiScreenDescriptionLiveClient.kt). They treat frames as a sequence, favor the latest significant action, skip repetitions and avoid inferring dialogue from images.

Screen narration follows the video through scene changes and ignores playback controls. Outside video it describes meaningful interface changes. Camera narration follows the surroundings and relative movement. Background lettering is incidental. When a price board fills the view, the assistant should read clear item and price pairs and flag uncertain digits. These instructions do not affect still images or dedicated text recognition.

## Model routing

| Task | Model |
| --- | --- |
| Camera and screen assistants | `gemini-live-duplex-1` |
| Other Gemini camera modes including point-and-speak | `gemini-live-1` |
| Internal audio translation | `gemini-4-live-translate` |
| Rambler streaming input | `gemini-transcribe-live-1` |
| Rambler completed recording and fallback | `gemini-transcribe-1` |

Offline dictation and Android speech engines keep their existing routing. The host sends the optional glossary when a translation session starts. Restart translation after editing its settings. A preset AI voice can be auditioned with a fixed Vietnamese sample. The default follows the original speaker. The option to lower media volume requests temporary audio focus and defaults to off. Source players may respond differently to the focus request.

## Device acceptance checks

1. Assign both commands to gestures. With the microphone unchecked, start and stop each twice. Verify the microphone indicator stays off and no old results arrive after stopping.
2. Play a video, pause it and change scenes. Verify repeated descriptions are suppressed while static. Lock the phone and confirm descriptions stop.
3. Test camera permission denial and a missing API key. Verify no active capture remains after dismissing an error.
4. In Gemini subtitles, select a voice, preview it and leave the page during playback. Confirm playback stops. Try a glossary entry such as “Giữ nguyên tên Meridian”.
5. Test both reader speech and Gemini audio. With ducking on, interrupt translation and verify the original player recovers and the system volume slider stays unchanged.
6. Dictate in Vietnamese using Rambler with streaming enabled and disabled. Confirm the existing offline dictation options remain available.
7. Save different voices for screen, camera and subtitles. Reopen all three pages, cancel an edit and confirm the original choices remain. Preview each voice and close the dialog during playback.
8. Test both audio channels and zero volume. Stop a spoken description during playback and confirm the previous audio level returns. Verify a static scene produces no spoken “NONE”.
9. Test short, detailed and custom descriptions. Confirm the assistant stays off after editing until started explicitly.
10. Compare a moving subject in front of a sign with a close-up of the same sign. Check that the camera prioritizes the action first, then reads visible prices without mixing rows.
11. Play a video with controls visible, then pause it. Check that progress changes alone do not trigger narration and that a subsequent scene change is described.
12. Select the microphone before starting each assistant, deny permission and check that no audio is recorded. Allow access on the next attempt. Ask a question in Vietnamese during speech and then a follow-up without changing the scene.
13. Toggle the microphone during a session. Check that muting preserves the screen conversation. Verify that muting, switching assistants, locking, pausing the reader and ending a session release the recorder. Verify both controls reset after stopping, including after a permission dialog or connection failure.
14. Switch apps during screen narration and mute from the notification. Test with both reader and AI speech, on speaker and with headphones. Recheck that still-image and text recognition do not open the microphone.
15. Listen to both assistants with AI speech over variable Wi-Fi and Bluetooth. Check the first syllable, long phrases, very short replies and the end of each phrase. Stop during speech and verify that no buffered speech plays after stopping.
