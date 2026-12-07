# Meridian Store feature source

Each feature directory contains its implementation and store entry metadata. The feature build uses the application repository's published compile-only ABI. The GitHub Actions workflow packages a versioned MPK for each selected feature and updates the Store catalog after uploading the corresponding file.

Guided Photo, Object Finder, and Currency Reader each carry their own inference library and model. Offline OCR, Document Labels, and QR each package the OCR implementation from the same source directory and carry the models needed by that feature. ONNX Runtime and OpenCV are part of the host and do not require a Store package. Guided Photo and Offline Translation load their own ML Kit registrations and assets.

The Offline Dictation package includes the verified Vietnamese Zipformer model. The host uses its installed assets directly; no separate model download is needed after package installation or update. Optional SODA data, local AI models, and translation languages are managed inside Meridian. The old vision runtime remains available for previously installed API 6 packages.
