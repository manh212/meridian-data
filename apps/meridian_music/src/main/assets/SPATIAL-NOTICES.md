# Spatial companion notice for Meridian Music

The five-mode editor and its new audio resources are shipped in the paired Meridian host, not in this plugin bridge. The older four impulse responses keep their existing rights. The new ASH recordings are adapted under CC BY-NC-SA 4.0 for noncommercial distribution only. Other assets and software have separate licenses; do not infer the rights to one component from the terms of another. See the matching APK assets/spatial-notices.txt, assets/licenses/ and assets/spatial-assets.tsv, and the companion source downloads for the same build. Retain the original notices and make these materials available alongside every mirrored APK.

https://github.com/manh212/pkg-7f3c9a2e/blob/master/meridian-spatial/SPATIAL-NOTICES.md
https://github.com/manh212/pkg-7f3c9a2e/blob/master/meridian-spatial/SPATIAL-RELINK.md
https://github.com/ShanonPearce/ASH-Listening-Set
https://creativecommons.org/licenses/by-nc-sa/4.0/

## Existing MPK runtime components

The Android plugin and the host have separate native library sets. The plugin's FFmpeg 4.2.2 binaries are not the modified or repackaged host FFmpegKit 8.1.7. Use the plugin's JNI rebuild instructions and check the notices shipped with the existing FFmpeg codec package independently.

- FFmpegMediaPlayer 1.0.5, copyright 2016 William Seemann. Licensed under Apache License 2.0, https://www.apache.org/licenses/LICENSE-2.0. Meridian rebuilds the JNI wrapper; changes for Android compatibility are not upstream modifications by the original author. Source: https://github.com/wseemann/FFmpegMediaPlayer/tree/788ca8bbd30c0d6dfcd05b7b00c5f72219318366
- SDL 2.0.4 in the same source tree, zlib license. The notice is reproduced in SDL-zlib.txt.
- Microsoft ONNX Runtime for Android 1.29.0: MIT, https://github.com/microsoft/onnxruntime/tree/v1.29.0 ; retain its third-party notices too.

The accompanying src/main/assets/spatial-licenses directory holds the texts. Neither this plugin code nor these notices transfer ownership of the measured responses.

## Original SDL notice

Simple DirectMedia Layer
  Copyright (C) 1997-2016 Sam Lantinga <slouken@libsdl.org>

  This software is provided 'as-is', without any express or implied
  warranty.  In no event will the authors be held liable for any damages
  arising from the use of this software.

  Permission is granted to anyone to use this software for any purpose,
  including commercial applications, and to alter it and redistribute it
  freely, subject to the following restrictions:

  1. The origin of this software must not be misrepresented; you must not
     claim that you wrote the original software. If you use this software
     in a product, an acknowledgment in the product documentation would be
     appreciated but is not required.
  2. Altered source versions must be plainly marked as such, and must not be
     misrepresented as being the original software.
  3. This notice may not be removed or altered from any source distribution.
