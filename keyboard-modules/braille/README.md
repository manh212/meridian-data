# Braille keyboard Assistant controls

Host API 17 exposes native Assistant tools for listing and selecting all existing Braille table modes, reading settings across the current tabs, changing switches and sliders, and opening the existing detailed editors and calibration controls.

Settings changes run through the existing controls and callbacks. Speed sliders report actual units and limits and use the existing settings persistence. Deferred activity requests verify a private authorization token and the live request before executing, so cancellation cannot leave a queued settings mutation active. Password fields are excluded from setting inspection.

Complex gesture, alphabet, emoji, audio and calibration editors retain their current interface. Opening an editor returns `requires_ui`, not a claim that configuration is finished. The Assistant can then use the actual screen and its available accessibility actions.
