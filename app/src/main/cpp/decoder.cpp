#include <jni.h>
#include <algorithm>
#include <cstdint>
#include <memory>
#include <string>
#include <sidplayfp/SidConfig.h>
#include <sidplayfp/SidTune.h>
#include <sidplayfp/SidInfo.h>
#include <sidplayfp/SidTuneInfo.h>
#include <sidplayfp/builders/residfp.h>
#include <sidplayfp/sidplayfp.h>
#include <xmp.h>

namespace {
constexpr int sampleRate = 48000;

struct Decoder {
    xmp_context module = nullptr;
    bool moduleLoaded = false;
    bool moduleStarted = false;
    std::unique_ptr<ReSIDfpBuilder> chips;
    std::unique_ptr<SidTune> tune;
    std::unique_ptr<sidplayfp> sid;
    int song = 0;

    ~Decoder() {
        if (moduleStarted) xmp_end_player(module);
        if (moduleLoaded) xmp_release_module(module);
        if (module) xmp_free_context(module);
    }
};

void fail(JNIEnv* env, const char* message) {
    env->ThrowNew(env->FindClass("java/io/IOException"), message);
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_roymnel_stereovu_NativeDeck_open(JNIEnv* env, jclass, jstring filename, jboolean isSid, jint song) {
    const char* rawPath = env->GetStringUTFChars(filename, nullptr);
    if (!rawPath) return 0;
    std::string path(rawPath);
    env->ReleaseStringUTFChars(filename, rawPath);
    auto decoder = std::make_unique<Decoder>();
    if (isSid) {
        decoder->tune = std::make_unique<SidTune>(path.c_str());
        if (!decoder->tune->getStatus()) {
            fail(env, decoder->tune->statusString());
            return 0;
        }
        decoder->song = static_cast<int>(decoder->tune->selectSong(song));
        decoder->chips = std::make_unique<ReSIDfpBuilder>("Studio Rack");
        decoder->sid = std::make_unique<sidplayfp>();
        decoder->chips->create(decoder->sid->info().maxsids());
        auto config = decoder->sid->config();
        config.sidEmulation = decoder->chips.get();
        config.frequency = sampleRate;
        config.playback = SidConfig::STEREO;
        if (!decoder->chips->getStatus() || !decoder->sid->config(config)
                || !decoder->sid->load(decoder->tune.get())) {
            fail(env, "This SID could not be started. Some RSID tunes require C64 ROMs.");
            return 0;
        }
    } else {
        decoder->module = xmp_create_context();
        decoder->moduleLoaded = decoder->module && xmp_load_module(decoder->module, path.c_str()) == 0;
        decoder->moduleStarted = decoder->moduleLoaded && xmp_start_player(decoder->module, sampleRate, 0) == 0;
        if (!decoder->moduleStarted) {
            fail(env, "Could not load this tracker module.");
            return 0;
        }
    }
    return reinterpret_cast<jlong>(decoder.release());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_roymnel_stereovu_NativeDeck_info(JNIEnv*, jclass, jlong handle, jboolean count) {
    auto& decoder = *reinterpret_cast<Decoder*>(handle);
    if (!decoder.sid) return 0;
    return count ? decoder.tune->getInfo()->songs() : decoder.song;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_roymnel_stereovu_NativeDeck_render(JNIEnv* env, jclass, jlong handle, jshortArray buffer) {
    auto& decoder = *reinterpret_cast<Decoder*>(handle);
    const int length = env->GetArrayLength(buffer);
    jshort* pcm = env->GetShortArrayElements(buffer, nullptr);
    if (!pcm) return -1;
    int written;
    if (decoder.sid) {
        written = decoder.sid->play(pcm, length);
        if (written != length && !decoder.sid->isPlaying()) written = -1;
    } else {
        const int result = xmp_play_buffer(decoder.module, pcm, length * sizeof(jshort), 1);
        written = result == 0 ? length : result == -XMP_END ? 0 : -1;
    }
    env->ReleaseShortArrayElements(buffer, pcm, 0);
    return written;
}

extern "C" JNIEXPORT void JNICALL
Java_com_roymnel_stereovu_NativeDeck_close(JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<Decoder*>(handle);
}
