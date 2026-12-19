# Data test coverage

The [Data tests workflow](../.github/workflows/test-suite.yml) runs independent jobs with read-only repository access. It uses checked-out sources and the published host SDK. Executable test contracts come from a pinned host revision. The standalone Launcher has an empty Store, the SMS host declines speech and the File Manager URI test supplies a shadow. These tests do not validate a live Store, a speech engine or installed packages. It never updates releases or the Store catalog.

Use the manual run for all 19 targets. Shared test infrastructure changes run the full matrix. Test-only pushes within an app or keyboard select the affected checks. The publishing workflows have separate path rules. Launcher changes still require checking its publisher before pushing. Test results and HTML reports are attached by job index when available. Check standalone Java, native and Python output in the job logs. A failure in one matrix entry leaves the others running.

| Area | Checks |
| --- | --- |
| Launcher and File Manager | Android views under Robolectric, including drawer search, scrolling, Back, focus recovery and undo. Standalone Java checks run separately. |
| DocBao | All checked-in JUnit classes including the settings menu's six exact names in order. No repeated description, hint, tooltip or redundant state on these buttons. Check the actual voice output on a phone. |
| Other apps | Java entry points, JUnit, Recorder contracts, Radio Gradle tests with both checked-in channel playlists, Lyrics script, Studio audio and SMS insets. |
| Feature packages | Release unit tests for Assistant, Offline Dictation and the three live features with tests. Shared speech tests run through both consumers. Feature selection and payload tests run under Python. |
| Keyboards | The standalone scope covers Braille geometry and chord validation, Vietnamese tokenization, Telex, lexicon and spelling. The keyboards-host job runs all keyboard test classes in a disposable host checkout using TalkBack resources and the module assets. It checks the voice key and every key exposed by the Vietnamese layout, including duplicate hints and descriptions. The tokenizer comparison uses SentencePiece and two vocabulary files verified against the pinned model catalog. |

Use the [delivery record](https://github.com/manh212/pkg-7f3c9a2e/blob/master/docs/work-templates.md#6-delivery-record). Record the exact commit and which checks actually ran. Keep phone observations separate from simulated accessibility nodes.
