# meridian-data
Meridian distribution data, build downloads, and the source for optional keyboard modules.

The Braille and Vietnamese keyboard sources are in `keyboard-modules/`. The Meridian application repository builds and signs them against a specific base release.

## Optional feature modules

`feature-modules/` contains independently buildable runtime source for on-device AI and the ZXing native barcode reader. GitHub Actions compiles changed features against the published compile-only host API, then publishes one versioned Meridian Store package (.mpk) per feature. An API 3 host is required. These packages are installed by Meridian Store into Meridian's private storage.
