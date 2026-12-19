# Data test coverage

The [Data tests workflow](../.github/workflows/test-suite.yml) runs independent jobs with read-only repository access. It uses checked-out sources and the published host SDK. It never updates releases or the Store catalog.

Use the manual run for a complete matrix. Test results and HTML reports are attached by job index when available. Check standalone Java, native and Python output in the job logs. A failure in one matrix entry leaves the others running.

| Area | Checks |
| --- | --- |
| Launcher and File Manager | Android views under Robolectric, including drawer search, scrolling, Back, focus recovery and undo. Standalone Java checks run separately. |
| DocBao | All checked-in JUnit classes including the settings menu's six exact names in order. No repeated description, hint, tooltip or redundant state on these buttons. Check the actual voice output on a phone. |
| Other apps | Java entry points, JUnit, Recorder contracts, Radio Gradle tests, Lyrics script, Studio audio and SMS insets. |
| Feature packages | Release unit tests for Assistant, Offline Dictation and the three live features with tests. Shared speech tests run through both consumers. Feature selection and payload tests run under Python. |
| Keyboards | The standalone scope covers Braille geometry and chord validation, Vietnamese tokenization, Telex, lexicon and spelling. Host-dependent Android tests require the host resources, compatible classes and any model fixtures. Do not count them as executed in this scope. |

Use the [delivery record](https://github.com/manh212/pkg-7f3c9a2e/blob/master/docs/work-templates.md#6-delivery-record). Record the exact commit and which checks actually ran. Keep phone observations separate from simulated accessibility nodes.
