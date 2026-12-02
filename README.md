# meridian-data
Meridian distribution data, build downloads, and the source for optional keyboard modules.

The Braille and Vietnamese keyboard sources are in `keyboard-modules/`. The Meridian application repository builds and signs them against a specific base release.

## Optional feature modules

`feature-modules/` contains independently buildable runtime source for on-device AI, the ZXing native barcode reader, and the Tesseract Vietnamese OCR engine. GitHub Actions compiles changed features against the published compile-only host API, then publishes one versioned Meridian Store package (.mpk) per feature. AI and barcode require host API 3. Tesseract requires host API 4 and reuses the ONNX Runtime and OpenCV libraries provided by that host. These packages are installed by Meridian Store into Meridian's private storage.
