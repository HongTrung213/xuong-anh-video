#!/bin/bash
# Dựng thư viện nghe tiếng nói từ whisper.cpp. Cách dùng: dung.sh <thư mục NDK> <thư mục mã nguồn whisper.cpp>
set -e
here=$(cd "$(dirname "$0")" && pwd); ndk=$1; src=$2; tmp=$(mktemp -d)
one() { # abi, tên, cờ biên dịch, tùy chọn thêm cho cmake
  cmake -S "$here" -B "$tmp/$2-$1" -G Ninja -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=$1 -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release -DWHISPER_DIR="$src" -DLIB_NAME=$2 -DCMAKE_C_FLAGS="$3" -DCMAKE_CXX_FLAGS="$3" ${4:+"$4"} > "$tmp/log" 2>&1 || { tail -30 "$tmp/log"; exit 1; }
  cmake --build "$tmp/$2-$1" --target nghe >> "$tmp/log" 2>&1 || { grep -A5 error "$tmp/log" | head -40; exit 1; }
  mkdir -p "$here/../../app/src/main/jniLibs/$1"; cp "$tmp/$2-$1/lib$2.so" "$here/../../app/src/main/jniLibs/$1/"
}
one arm64-v8a nghe ""
# Bản nhanh cho chip từ khoảng 2018: phép nhân số nguyên theo cụm và số thực 16 bit
one arm64-v8a nghe_nhanh "-march=armv8.2-a+fp16+dotprod" -DGGML_CPU_ARM_ARCH=armv8.2-a+fp16+dotprod
one armeabi-v7a nghe "-mfpu=neon-vfpv4 -mfloat-abi=softfp"
# Chỉ dùng cho máy ảo. Trình giả lập đọc lố ở lệnh cvtps2pd nên sập khi vùng nhớ hết đúng mép trang; tắt tự gộp phép tính thì tránh được.
one x86_64 nghe "-msse4.2" "-DTHEM=-fno-vectorize;-fno-slp-vectorize"
rm -rf "$tmp"
