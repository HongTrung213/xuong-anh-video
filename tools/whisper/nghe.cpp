// Cầu nối giữa app và whisper.cpp: nghe chữ và tìm đoạn có tiếng nói.
#include <jni.h>
#include <algorithm>
#include <cstring>
#include <string>
#include <vector>
#include "whisper.h"

static std::vector<float> floats(JNIEnv* e, jfloatArray a) {
    std::vector<float> v(e->GetArrayLength(a));
    e->GetFloatArrayRegion(a, 0, (jsize) v.size(), v.data());
    return v;
}

extern "C" JNIEXPORT jlong JNICALL Java_vn_xuong_app_ai_Ear_open(JNIEnv* e, jobject, jobject buf) {
    whisper_context_params p = whisper_context_default_params();
    p.use_gpu = false;
    return (jlong) whisper_init_from_buffer_with_params(e->GetDirectBufferAddress(buf), (size_t) e->GetDirectBufferCapacity(buf), p);
}

extern "C" JNIEXPORT void JNICALL Java_vn_xuong_app_ai_Ear_close(JNIEnv*, jobject, jlong h) { whisper_free((whisper_context*) h); }

// Trả về lời nghe được dạng UTF-8. Không dùng mốc thời gian của mô hình: PhoWhisper không được dạy phần đó.
extern "C" JNIEXPORT jbyteArray JNICALL Java_vn_xuong_app_ai_Ear_listen(JNIEnv* e, jobject, jlong h, jfloatArray pcm, jint threads) {
    auto* c = (whisper_context*) h;
    auto v = floats(e, pcm);
    whisper_full_params p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.language = "vi"; p.n_threads = threads; p.no_context = true; p.no_timestamps = true; p.single_segment = true;
    p.suppress_blank = true; p.suppress_nst = true;
    p.print_progress = p.print_realtime = p.print_special = p.print_timestamps = false;
    if (whisper_full(c, p, v.data(), (int) v.size()) != 0) return nullptr;
    std::string out;
    for (int s = 0; s < whisper_full_n_segments(c); s++) out += whisper_full_get_segment_text(c, s);
    auto r = e->NewByteArray((jsize) out.size());
    e->SetByteArrayRegion(r, 0, (jsize) out.size(), (const jbyte*) out.data());
    return r;
}

// Trả về các cặp bắt đầu, kết thúc (mili giây) của những đoạn có tiếng nói.
extern "C" JNIEXPORT jlongArray JNICALL Java_vn_xuong_app_ai_Ear_speech(JNIEnv* e, jobject, jobject buf, jfloatArray pcm, jint threads, jint gapMs) {
    struct Src { const char* p; size_t n, at; } src { (const char*) e->GetDirectBufferAddress(buf), (size_t) e->GetDirectBufferCapacity(buf), 0 };
    whisper_model_loader l {};
    l.context = &src;
    l.read = [](void* c, void* o, size_t n) -> size_t { auto* s = (Src*) c; n = std::min(n, s->n - s->at); memcpy(o, s->p + s->at, n); s->at += n; return n; };
    l.eof = [](void* c) { auto* s = (Src*) c; return s->at >= s->n; };
    l.close = [](void*) {};
    auto cp = whisper_vad_default_context_params(); cp.n_threads = threads; cp.use_gpu = false;
    auto* c = whisper_vad_init_with_params(&l, cp);
    if (!c) return nullptr;
    auto v = floats(e, pcm);
    auto p = whisper_vad_default_params(); p.min_silence_duration_ms = gapMs; p.speech_pad_ms = 60; p.min_speech_duration_ms = 150;
    auto* s = whisper_vad_segments_from_samples(c, p, v.data(), (int) v.size());
    std::vector<jlong> out;
    if (s) { for (int i = 0; i < whisper_vad_segments_n_segments(s); i++) { out.push_back((jlong) (whisper_vad_segments_get_segment_t0(s, i) * 10)); out.push_back((jlong) (whisper_vad_segments_get_segment_t1(s, i) * 10)); } whisper_vad_free_segments(s); }
    whisper_vad_free(c);
    auto r = e->NewLongArray((jsize) out.size());
    e->SetLongArrayRegion(r, 0, (jsize) out.size(), out.data());
    return r;
}
