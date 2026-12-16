#include "state_file.h"

#include <jni.h>

#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <vector>

#include <zlib.h>

#include "log.h"

namespace {

constexpr char kMagic[8] = {'O', 'M', 'G', 'S', 'T', 'A', 'T', '1'};
constexpr size_t kHeaderSize = sizeof(kMagic) + sizeof(uint64_t) * 2;
constexpr int kCompressionLevel = 1;
constexpr size_t kChunkSize = 1 << 20;

struct FileCloser {
    void operator()(FILE* file) const {
        if (file != nullptr) {
            std::fclose(file);
        }
    }
};

using File = std::unique_ptr<FILE, FileCloser>;

bool writeAll(FILE* file, const void* data, size_t size) {
    return std::fwrite(data, 1, size, file) == size;
}

bool compressTo(FILE* file, const uint8_t* data, size_t size) {
    z_stream stream{};
    if (deflateInit(&stream, kCompressionLevel) != Z_OK) {
        return false;
    }
    std::vector<uint8_t> output(kChunkSize);
    size_t offset = 0;
    bool ok = true;
    int flush;
    do {
        size_t take = std::min(size - offset, kChunkSize);
        stream.next_in = const_cast<Bytef*>(data + offset);
        stream.avail_in = static_cast<uInt>(take);
        offset += take;
        flush = offset == size ? Z_FINISH : Z_NO_FLUSH;
        do {
            stream.next_out = output.data();
            stream.avail_out = static_cast<uInt>(output.size());
            if (deflate(&stream, flush) == Z_STREAM_ERROR) {
                ok = false;
                break;
            }
            if (!writeAll(file, output.data(), output.size() - stream.avail_out)) {
                ok = false;
                break;
            }
        } while (stream.avail_out == 0);
    } while (ok && flush != Z_FINISH);
    deflateEnd(&stream);
    if (!ok) {
        LOGE("State compression failed");
    }
    return ok;
}

bool decompressFrom(FILE* file, uint8_t* data, size_t size) {
    z_stream stream{};
    if (inflateInit(&stream) != Z_OK) {
        return false;
    }
    std::vector<uint8_t> input(kChunkSize);
    size_t produced = 0;
    int result = Z_OK;
    while (result != Z_STREAM_END) {
        size_t read = std::fread(input.data(), 1, input.size(), file);
        if (read == 0) {
            break;
        }
        stream.next_in = input.data();
        stream.avail_in = static_cast<uInt>(read);
        while (stream.avail_in > 0 && result != Z_STREAM_END) {
            size_t room = std::min(size - produced, kChunkSize);
            uint8_t overflow;
            stream.next_out = room > 0 ? data + produced : &overflow;
            stream.avail_out = room > 0 ? static_cast<uInt>(room) : 1;
            result = inflate(&stream, Z_NO_FLUSH);
            if (result != Z_OK && result != Z_STREAM_END) {
                break;
            }
            if (room == 0) {
                if (stream.avail_out == 0) {
                    result = Z_DATA_ERROR;
                    break;
                }
                continue;
            }
            produced += room - stream.avail_out;
        }
        if (result != Z_OK && result != Z_STREAM_END) {
            break;
        }
    }
    inflateEnd(&stream);
    if (result != Z_STREAM_END || produced != size) {
        LOGE("State decompression failed (%d, %zu of %zu bytes)", result, produced, size);
        return false;
    }
    return true;
}

StateBuffer* readLegacy(FILE* file) {
    if (std::fseek(file, 0, SEEK_END) != 0) {
        return nullptr;
    }
    long length = std::ftell(file);
    if (length <= 0 || std::fseek(file, 0, SEEK_SET) != 0) {
        return nullptr;
    }
    StateBuffer* state = allocateStateBuffer(static_cast<size_t>(length));
    if (state == nullptr) {
        return nullptr;
    }
    if (std::fread(state->data, 1, state->size, file) != state->size) {
        freeStateBuffer(state);
        return nullptr;
    }
    state->used = state->size;
    return state;
}

}

StateBuffer* allocateStateBuffer(size_t size) {
    if (size == 0) {
        return nullptr;
    }
    auto* data = static_cast<uint8_t*>(std::calloc(size, 1));
    if (data == nullptr) {
        LOGE("Cannot allocate %zu bytes for a save state", size);
        return nullptr;
    }
    auto* state = new StateBuffer();
    state->data = data;
    state->size = size;
    state->used = size;
    return state;
}

void trimStateBuffer(StateBuffer* state) {
    size_t end = state->size;
    while (end >= sizeof(uint64_t)) {
        uint64_t word;
        std::memcpy(&word, state->data + end - sizeof(uint64_t), sizeof(word));
        if (word != 0) {
            break;
        }
        end -= sizeof(uint64_t);
    }
    while (end > 0 && state->data[end - 1] == 0) {
        --end;
    }
    state->used = end;
}

void freeStateBuffer(StateBuffer* state) {
    if (state == nullptr) {
        return;
    }
    std::free(state->data);
    delete state;
}

bool writeStateFile(const StateBuffer* state, const std::string& path) {
    File file(std::fopen(path.c_str(), "wb"));
    if (!file) {
        LOGE("Cannot open %s for writing", path.c_str());
        return false;
    }
    uint64_t size = state->size;
    uint64_t used = state->used;
    bool ok = writeAll(file.get(), kMagic, sizeof(kMagic))
        && writeAll(file.get(), &size, sizeof(size))
        && writeAll(file.get(), &used, sizeof(used))
        && compressTo(file.get(), state->data, state->used);
    ok = std::fflush(file.get()) == 0 && ok;
    return ok;
}

StateBuffer* readStateFile(const std::string& path) {
    File file(std::fopen(path.c_str(), "rb"));
    if (!file) {
        return nullptr;
    }
    uint8_t header[kHeaderSize];
    size_t headerRead = std::fread(header, 1, sizeof(header), file.get());
    if (headerRead < sizeof(header) || std::memcmp(header, kMagic, sizeof(kMagic)) != 0) {
        return readLegacy(file.get());
    }
    uint64_t size;
    uint64_t used;
    std::memcpy(&size, header + sizeof(kMagic), sizeof(size));
    std::memcpy(&used, header + sizeof(kMagic) + sizeof(size), sizeof(used));
    if (used > size) {
        LOGE("Corrupt state header in %s", path.c_str());
        return nullptr;
    }
    StateBuffer* state = allocateStateBuffer(static_cast<size_t>(size));
    if (state == nullptr) {
        return nullptr;
    }
    if (!decompressFrom(file.get(), state->data, static_cast<size_t>(used))) {
        LOGE("Cannot read state %s", path.c_str());
        freeStateBuffer(state);
        return nullptr;
    }
    return state;
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_writeState(JNIEnv* env, jobject, jlong handle, jstring path) {
    auto* state = reinterpret_cast<StateBuffer*>(handle);
    if (state == nullptr || path == nullptr) {
        return JNI_FALSE;
    }
    const char* chars = env->GetStringUTFChars(path, nullptr);
    std::string target(chars);
    env->ReleaseStringUTFChars(path, chars);
    return writeStateFile(state, target) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_readState(JNIEnv* env, jobject, jstring path) {
    if (path == nullptr) {
        return 0;
    }
    const char* chars = env->GetStringUTFChars(path, nullptr);
    std::string source(chars);
    env->ReleaseStringUTFChars(path, chars);
    return reinterpret_cast<jlong>(readStateFile(source));
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_freeState(JNIEnv*, jobject, jlong handle) {
    freeStateBuffer(reinterpret_cast<StateBuffer*>(handle));
}

}
