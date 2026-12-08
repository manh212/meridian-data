# Assistant speech turns

Assistant 23 requires host API 16 and bundles the pinned Silero VAD model and MIT
license alongside the existing Vietnamese recognizer. Host audio capture feeds
512-sample frames at 16 kHz, retaining 64 context samples and the recurrent state
for each listening session. The model is loaded off the UI thread and closed
when the audio worker has actually stopped.

Speech probability is combined with a continuously adapted noise estimate and
separate start/continuation confidence thresholds. Three consecutive candidate
frames are required, so a short impulse does not keep the microphone open.
High-confidence quiet speech remains eligible regardless of absolute volume.
The endpoint waits two seconds after the last detected speech activity. Before
any speech is detected, the existing eight-second wait remains. Long speech has
no arbitrary twenty-second cutoff; the recording storage limit remains.

The shared diagnostic export includes a bounded speech-input trace with model
status, probability, level, noise estimate, elapsed time and stop/cancel reason.
It does not add audio samples or transcribed words to that trace. Cancelling by
user interaction still discards the request rather than sending it.

CI checks the pinned model on silence, the upstream public speech fixture, and
trailing silence, then runs the host Assistant integration tests. Phone tests
remain necessary for actual microphones, noise, soft speech and speakers in the
background. VAD detects speech and cannot guarantee that speech from a television
or another person belongs to the user.

## Important-action confirmations

The existing `pref_assistant_confirm_before_send` preference now controls all action
confirmations and keeps its stored value across updates. Its UI label is
"Xác nhận trước khi làm việc quan trọng". When disabled, known actions and the best
resolved screen target execute directly. Missing essential information still prompts
for clarification. Network lookups receive one automatic recovery attempt before reporting
the error. Screen actions never receive blind retry consent when disabled. Screen freshness, lock state, user
cancellation and bounded retry checks remain active. Host speech routes Assistant
responses through the separately selected Assistant audio stream, including TTS fallback.


## Native tool planning

Host API 17 supplies an installed-capability catalog and structured tool results. The planner can call native tools in a sequence and pass the previous successful result to the next call using `$result.text`, `$result.value`, or a named result reference. Failed dependencies stop the remaining sequence, and recovery preserves earlier results.

Basic arithmetic is handled locally in the host before AI planning. It supports mixed addition, subtraction, multiplication and division, parentheses, signs and decimal values without requiring the optional Casio package. Exact intermediate fractions prevent avoidable rounding errors. Casio supplies all its existing scientific functions and 17 advanced modes when installed.

Launcher and keyboard tools expose their actual settings and actions; recognition returns captured content rather than only launching a screen. Document workflows can read, extract, translate and save a new document. The important-action confirmation preference continues to apply, and missing essential information still requires a question.

Local prompts prioritize the requested tool family and the newest result. A capability search remains available when the bounded prompt cannot include every tool schema. Custom accessibility actions retain their current IDs and labels and are revalidated on the target node before execution.
