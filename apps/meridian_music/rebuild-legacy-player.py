#!/usr/bin/env python3
"""Rebuild only the ARM64 SDL2 and MediaPlayer JNI wrappers from pinned upstream sources.
Keep the plugin's FFmpeg 4.2.2 ABI. Never link against MediaTool FFmpegKit.
"""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import subprocess as sp
import sys
NDK,LIB,OUT,REPO=map(lambda s: Path(s).resolve(),sys.argv[1:])
SRC=REPO/'native/src/main/jni'
if sp.check_output(['git','-C',REPO,'rev-parse','HEAD'],text=True).strip()!='788ca8bbd30c0d6dfcd05b7b00c5f72219318366':
    raise ValueError('Unexpected FFmpegMediaPlayer revision')
if sp.check_output(['git','-C',REPO,'status','--porcelain','--untracked-files=all','--','native/src/main/jni']):
    raise ValueError('Expected a pristine upstream source tree')
BIN=NDK/'toolchains/llvm/prebuilt/linux-x86_64/bin'
CC=BIN/'aarch64-linux-android23-clang'
CXX=BIN/'aarch64-linux-android23-clang++'
OUT.mkdir(parents=True,exist_ok=True)
opts=['-O2','-fPIC','-ffunction-sections','-fdata-sections',f'-ffile-prefix-map={REPO}=.',
      '-fno-exceptions','-fno-strict-aliasing','-DANDROID','-DGL_GLEXT_PROTOTYPES',
      '-ISDL/include','-ISDL/src/video/android','-Iplayer','-Iffmpeg/ffmpeg/arm64-v8a/include']
link=['-shared','-Wl,-z,max-page-size=16384','-Wl,-z,common-page-size=16384','-Wl,--gc-sections',
      '-Wl,--no-undefined','-Wl,--build-id=sha1','-Wl,-s']
def compile_source(src):
    obj=OUT/(src.replace('/','_')+'.o')
    cmd=[CXX,'-std=gnu++14','-fno-rtti'] if src.endswith('.cpp') else [CC,'-std=gnu11']
    if src.endswith('SDL_egl.c'):
        cmd.extend(['-include','android/native_window.h'])
    sp.run([*cmd,*opts,*(["-O0"] if src.startswith("player/") else []),'-c',src,'-o',obj],cwd=SRC,check=True)
    return obj
# Mirror the source groups in SDL/Android.mk and player/Android.mk, excluding static-only targets.
dirs='. audio audio/android audio/dummy core/android cpuinfo dynapi events file haptic haptic/dummy joystick joystick/android loadso/dlopen power power/android filesystem/android render render/* stdlib thread thread/pthread timer timer/unix video video/android test'.split()
sdl=sorted(str(p.relative_to(SRC)) for group in dirs for p in (SRC/'SDL/src').glob(group+'/*.c'))
sdl+=['SDL/src/atomic/SDL_atomic.c','SDL/src/atomic/SDL_spinlock.c']
player=['SDL/src/main/android/SDL_android_main.c']+['player/'+f for f in 'ffmpeg_mediaplayer.c audioplayer.c videoplayer.c ffmpeg_utils.c wseemann_media_MediaPlayer.cpp mediaplayer.cpp'.split()]
with ThreadPoolExecutor(4) as pool:
    objs=list(pool.map(compile_source,sdl))
    sp.run([CC,*link,'-Wl,-soname,libSDL2.so',*objs,'-ldl','-lGLESv1_CM','-lGLESv2','-llog','-landroid','-lm','-o',OUT/'libSDL2.so'],check=True)
    objs=list(pool.map(compile_source,player))
    sp.run([CXX,*link,'-nostdlib++','-Wl,-soname,libffmpeg_mediaplayer_jni.so',*objs,
            '-L'+str(OUT),'-L'+str(LIB),'-lSDL2','-lswresample','-lswscale','-lavcodec','-lavformat','-lavutil',
            '-lOpenSLES','-lGLESv1_CM','-lGLESv2','-llog','-landroid','-ljnigraphics','-lm','-lstdc++','-ldl',
            '-o',OUT/'libffmpeg_mediaplayer_jni.so'],check=True)
