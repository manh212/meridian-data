# Meridian Launcher

The optional `meridian_launcher` MPK runs through Meridian's `MeridianLauncherActivity` and requires host API 17. GitHub Actions builds, validates and publishes it through the dedicated Launcher workflow, using the published host SDK. Keep builds and tests in CI.

## Store app discovery

Set the independent boolean fields `showOnHome` and `showInTools` in an app's `store-meta.json`. The packager copies them into the installed manifest. A native app needs an entry class. Web apps can also opt in. Features, keyboards, scripts, the Launcher and the speech engine are excluded. Undeclared flags default to false except for legacy Phone, Messages, File Manager, Radio, Calculator and Recorder packages.

Home placement runs once per installation, respects hidden items, auto-add and layout locking, and does not move an icon already in a folder, dock or page. Removing a package clears its placement marker. A package update retains it. Tools refreshes when settings resumes.

## Native Assistant tools

The installed module publishes tools for reading actual application and layout state, managing Home and dock pages, creating and renaming folders, placing applications and widgets, changing existing Launcher settings, and removing layout entries. Removing a layout entry never uninstalls an application.

Commands execute inside the Launcher process and return the resulting state. Layout mutations respect the existing layout lock; reading widgets and selecting another page remain available while locked. Deferred commands verify a private authorization token and a live request before changing state. Cancelled requests cannot apply a queued layout mutation.

Built-in widget actions reuse their existing handlers and configuration dialogs. Backup, file selection and the system default-Home choice keep their current interfaces. Opening a configuration dialog returns `requires_ui`, so the Assistant must complete or hand off the remaining interaction rather than announce success prematurely. Android widgets from other applications remain unsupported by the current Launcher.

CI covers layout placement and existing unread/focus refresh behavior and compiles the full command implementation. The owner verifies real-device focus, widget dialogs and system selection behavior after updating the main dev APK and Launcher package.
