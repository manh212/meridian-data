# Meridian Store feature source

Each feature directory contains its implementation and store entry metadata. The feature build uses the application repository's published compile-only ABI. The GitHub Actions workflow packages a versioned MPK for each selected feature and updates the Store catalog after uploading the corresponding file.

The shared vision runtime is installed once for Guided Photo, Object Finder, and Currency Reader. Guided Photo and Offline Translation load their own ML Kit registrations and assets. Offline OCR and Offline Dictation use ONNX Runtime already provided by Meridian. The host application supplies Android entry points, user settings, and model downloads.
