# Metrolist for Meridian Music

The YouTube Music engine is a modified FOSS build of [Metrolist 14.2.0](https://github.com/MetrolistGroup/Metrolist/tree/837bf3e981fe672fa0f6a0a839017936b5235d6e) by the Metrolist contributors. Metrolist and the added MeridianEngine adapter are distributed under GPL-3.0. See LICENSE in the packaged assets.

[Upstream source archive](https://github.com/MetrolistGroup/Metrolist/archive/837bf3e981fe672fa0f6a0a839017936b5235d6e.tar.gz) and [Meridian source and build instructions](https://github.com/manh212/meridian-data/tree/master/apps/meridian_music) are available alongside the plugin. The package includes the adapter and the complete build script that retrieves the exact Git revision and its pinned submodules, isolates the preferences file, adds the R8 entry rule and compiles the FOSS variant.

Run `bash apps/meridian_music/metrolist/build.sh` in the Android CI environment with JDK 25 and the Android SDK. The resulting private runtime archive is loaded from verified plugin assets. The host never installs or launches the upstream application. Its application manifest, services, activities and startup providers are inactive. MeridianEngine initializes the network monitor, settings, repository and player explicitly. Meridian retains audio focus and controls the queue. The plugin passes only stable IDs and metadata across the class loader boundary. A complete local audio file can be used for spatial playback or explicit offline saving.

The FOSS runtime needs a working network connection for online catalog and playback. Account-only or unavailable tracks can fail. A successful host compatibility check does not exercise live playback.
