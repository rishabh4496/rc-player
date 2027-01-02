#!/usr/bin/env bash
# Builds the FFmpeg libraries librcffmpeg links against.
#
# usage: build-ffmpeg.sh <ffmpeg-source-dir> <ndk-dir> <output-dir> <abi>...
#
# Decoders and demuxers only: no encoders, no muxers, no network, no programs. The player reads
# every byte through its own data sources, so FFmpeg never opens a file or a socket itself.
# Runs on Linux, macOS and Windows (Git Bash). On Windows the NDK's own make and yasm are used.
set -euo pipefail

source_dir=$1
ndk=$2
output=$3
shift 3

api=26
video="h264 hevc vp8 vp9 mpeg1video mpeg2video mpegvideo mpeg4 h261 h263 h263i msmpeg4v1 msmpeg4v2 msmpeg4v3 \
flv wmv1 wmv2 wmv3 wmv3image vc1 vc1image rv10 rv20 rv30 rv40 vp3 vp4 vp5 vp6 vp6a vp6f theora mjpeg mjpegb \
prores dnxhd dvvideo cinepak indeo2 indeo3 indeo4 indeo5 svq1 svq3 huffyuv ffvhuff utvideo qtrle rpza \
msvideo1 msrle"
audio="aac aac_latm mp1 mp2 mp3 mp3adu ac3 eac3 dca mlp truehd flac alac opus vorbis amrnb amrwb \
wmav1 wmav2 wmapro wmalossless wmavoice cook ra_144 ra_288 sipr atrac3 ralf nellymoser gsm gsm_ms tta wavpack ape \
adpcm_ima_qt adpcm_ima_wav adpcm_ms adpcm_swf adpcm_g726 pcm_alaw pcm_mulaw pcm_u8 pcm_s16le pcm_s16be \
pcm_s24le pcm_s24be pcm_s32le pcm_f32le pcm_bluray pcm_dvd"
demuxers="aac ac3 asf avi dts dv eac3 flac flv h264 hevc ivf m4v matroska mov mp3 mpegps mpegts mpegvideo mxf nsv nuv \
ogg rm vc1 wav"

host_tag() {
  case "$(uname -s)" in
    Linux) echo linux-x86_64 ;;
    Darwin) echo darwin-x86_64 ;;
    *) echo windows-x86_64 ;;
  esac
}
host=$(host_tag)
exe=""
make_tool=make
if [ "$host" = windows-x86_64 ]; then
  exe=.exe
  # Native programs need drive-letter paths, which cygpath writes with forward slashes.
  ndk=$(cygpath -m "$ndk")
  make_tool="$ndk/prebuilt/$host/bin/make.exe"
fi
toolchain="$ndk/toolchains/llvm/prebuilt/$host/bin"
jobs=$(nproc 2>/dev/null || echo 4)

for abi in "$@"; do
  extra=()
  case "$abi" in
    arm64-v8a) arch=aarch64; cpu=armv8-a; triple=aarch64-linux-android$api ;;
    armeabi-v7a) arch=arm; cpu=armv7-a; triple=armv7a-linux-androideabi$api ;;
    # The x86 builds only serve emulators, so they go without an assembler.
    x86) arch=x86; cpu=i686; triple=i686-linux-android$api; extra=(--disable-asm) ;;
    x86_64) arch=x86_64; cpu=x86-64; triple=x86_64-linux-android$api; extra=(--disable-asm) ;;
    *) echo "Unsupported ABI: $abi" >&2; exit 1 ;;
  esac

  # No host program is built, so the "host" compiler only has to satisfy configure's syntax checks.
  # Configured inside the source tree so every path make sees is relative.
  build="$output/build/$abi"
  rm -rf "$build"
  mkdir -p "$build"
  cp -R "$source_dir/." "$build/"

  enabled=()
  for name in $video $audio; do enabled+=("--enable-decoder=$name"); done
  for name in $demuxers; do enabled+=("--enable-demuxer=$name"); done

  mkdir -p "$build/tmp"

  # FFmpeg 9.0.1 defines ff_sws_chroma_pos, which swscale always calls, inside a block that
  # --disable-unstable leaves out. Move the block's edges around it.
  awk '/^void ff_sws_chroma_pos/ { print "#endif"; moving = 1 }
       { print }
       moving && /^}/ { print "#if CONFIG_UNSTABLE"; moving = 0 }' \
    "$source_dir/libswscale/format.c" > "$build/libswscale/format.c"

  (
    cd "$build"
    # A Windows TMPDIR with backslashes breaks configure's own test scripts.
    export TMPDIR="$PWD/tmp"
    ./configure \
      --prefix=install \
      --target-os=android --arch="$arch" --cpu="$cpu" --enable-cross-compile \
      --cc="$toolchain/clang$exe --target=$triple" \
      --cxx="$toolchain/clang++$exe --target=$triple" \
      --host-cc="$toolchain/clang$exe --target=$triple" \
      --ar="$toolchain/llvm-ar$exe" --nm="$toolchain/llvm-nm$exe" \
      --ranlib="$toolchain/llvm-ranlib$exe" --strip="$toolchain/llvm-strip$exe" \
      --extra-cflags="-O3 -fPIC" \
      --extra-ldflags="-Wl,-z,max-page-size=16384 -Wl,--no-undefined" \
      --enable-shared --disable-static --enable-version3 \
      --disable-everything --disable-autodetect --disable-programs --disable-doc \
      --disable-network --disable-avdevice --disable-symver --disable-debug --disable-unstable \
      --enable-swresample --enable-swscale --enable-avfilter \
      --enable-filter=buffer --enable-filter=buffersink --enable-filter=bwdif \
      --enable-parsers \
      "${enabled[@]}" "${extra[@]+"${extra[@]}"}" > configure.log 2>&1 || {
        tail -30 ffbuild/config.log >&2
        exit 1
      }
    "$make_tool" -j"$jobs" > make.log 2>&1 || { grep -iE -B3 "error" make.log | head -40 >&2; exit 1; }
    "$make_tool" install > install.log 2>&1 || { tail -20 install.log >&2; exit 1; }
  )

  mkdir -p "$output/lib/$abi" "$output/include/$abi"
  cp "$build"/install/lib/*.so "$output/lib/$abi/"
  cp -R "$build"/install/include/. "$output/include/$abi/"
  rm -rf "$build"
  echo "Built FFmpeg for $abi"
done
