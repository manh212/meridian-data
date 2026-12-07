# Meridian Store feature source

Each feature directory contains its implementation and store entry metadata. The feature build uses the application repository's published compile-only ABI. The GitHub Actions workflow packages a versioned MPK for each selected feature and updates the Store catalog after uploading the corresponding file.

Guided Photo, Object Finder, and Currency Reader each carry their own inference library and model. Offline OCR, Document Labels, and QR each package the OCR implementation from the same source directory and carry the models needed by that feature. ONNX Runtime and OpenCV are part of the host and do not require a Store package. Guided Photo and Offline Translation load their own ML Kit registrations and assets.

The Assistant and Offline Dictation packages each include the shared Vietnamese Zipformer implementation and verified model. Assistant recognition uses only the Assistant package and does not depend on Offline Dictation. The host uses its installed assets directly; no separate model download is needed after package installation or update. Optional SODA data, local AI models, and translation languages are managed inside Meridian. The old vision runtime remains available for previously installed API 6 packages.
