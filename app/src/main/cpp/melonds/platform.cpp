#include <Platform.h>

#include <chrono>
#include <condition_variable>
#include <cstdarg>
#include <cstdio>
#include <dlfcn.h>
#include <mutex>
#include <string>
#include <sys/stat.h>
#include <thread>
#include <unistd.h>

#include "omega_melonds.h"

namespace melonDS::Platform {

struct FileHandle {
    FILE* file;
};

struct Thread {
    std::thread thread;
};

struct Semaphore {
    std::mutex mutex;
    std::condition_variable condition;
    int count = 0;
};

struct Mutex {
    std::mutex mutex;
};

void SignalStop(StopReason, void*) {}

std::string GetLocalFilePath(const std::string& filename) {
    if (!filename.empty() && filename[0] == '/') {
        return filename;
    }
    return OmegaMelonDS::systemDirectory() + "/" + filename;
}

static const char* modeString(FileMode mode) {
    bool read = mode & FileMode::Read;
    bool write = mode & FileMode::Write;
    bool preserve = mode & FileMode::Preserve;
    bool append = mode & FileMode::Append;
    bool text = mode & FileMode::Text;
    if (append) {
        return text ? (read ? "a+" : "a") : (read ? "a+b" : "ab");
    }
    if (read && write) {
        return preserve ? (text ? "r+" : "r+b") : (text ? "w+" : "w+b");
    }
    if (write) {
        return preserve ? (text ? "r+" : "r+b") : (text ? "w" : "wb");
    }
    return text ? "r" : "rb";
}

FileHandle* OpenFile(const std::string& path, FileMode mode) {
    if ((mode & FileMode::NoCreate) && !FileExists(path)) {
        return nullptr;
    }
    if ((mode & FileMode::Preserve) && (mode & FileMode::Write) && !FileExists(path)) {
        FILE* created = fopen(path.c_str(), "wb");
        if (created == nullptr) {
            return nullptr;
        }
        fclose(created);
    }
    FILE* file = fopen(path.c_str(), modeString(mode));
    if (file == nullptr) {
        return nullptr;
    }
    return new FileHandle{file};
}

FileHandle* OpenLocalFile(const std::string& path, FileMode mode) {
    return OpenFile(GetLocalFilePath(path), mode);
}

bool FileExists(const std::string& name) {
    struct stat info {};
    return stat(name.c_str(), &info) == 0;
}

bool LocalFileExists(const std::string& name) {
    return FileExists(GetLocalFilePath(name));
}

bool CheckFileWritable(const std::string& filepath) {
    return access(filepath.c_str(), W_OK) == 0 || !FileExists(filepath);
}

bool CheckLocalFileWritable(const std::string& filepath) {
    return CheckFileWritable(GetLocalFilePath(filepath));
}

bool CloseFile(FileHandle* file) {
    if (file == nullptr) {
        return false;
    }
    bool ok = fclose(file->file) == 0;
    delete file;
    return ok;
}

bool IsEndOfFile(FileHandle* file) {
    return file == nullptr || feof(file->file) != 0;
}

bool FileReadLine(char* str, int count, FileHandle* file) {
    return file != nullptr && fgets(str, count, file->file) != nullptr;
}

bool FileSeek(FileHandle* file, s64 offset, FileSeekOrigin origin) {
    if (file == nullptr) {
        return false;
    }
    int whence = origin == FileSeekOrigin::Start ? SEEK_SET : (origin == FileSeekOrigin::Current ? SEEK_CUR : SEEK_END);
    return fseeko(file->file, static_cast<off_t>(offset), whence) == 0;
}

u64 FilePosition(FileHandle* file) {
    if (file == nullptr) {
        return 0;
    }
    off_t position = ftello(file->file);
    return position > 0 ? static_cast<u64>(position) : 0;
}

void FileRewind(FileHandle* file) {
    if (file != nullptr) {
        rewind(file->file);
    }
}

u64 FileRead(void* data, u64 size, u64 count, FileHandle* file) {
    return file != nullptr ? fread(data, size, count, file->file) : 0;
}

bool FileFlush(FileHandle* file) {
    return file != nullptr && fflush(file->file) == 0;
}

u64 FileWrite(const void* data, u64 size, u64 count, FileHandle* file) {
    return file != nullptr ? fwrite(data, size, count, file->file) : 0;
}

u64 FileWriteFormatted(FileHandle* file, const char* fmt, ...) {
    if (file == nullptr) {
        return 0;
    }
    va_list args;
    va_start(args, fmt);
    int written = vfprintf(file->file, fmt, args);
    va_end(args);
    return written > 0 ? static_cast<u64>(written) : 0;
}

u64 FileLength(FileHandle* file) {
    if (file == nullptr) {
        return 0;
    }
    off_t position = ftello(file->file);
    fseeko(file->file, 0, SEEK_END);
    off_t length = ftello(file->file);
    fseeko(file->file, position, SEEK_SET);
    return length > 0 ? static_cast<u64>(length) : 0;
}

void Log(LogLevel level, const char* fmt, ...) {
    char message[1024];
    va_list args;
    va_start(args, fmt);
    vsnprintf(message, sizeof(message), fmt, args);
    va_end(args);
    OmegaMelonDS::log(static_cast<int>(level), message);
}

Thread* Thread_Create(std::function<void()> func) {
    return new Thread{std::thread(std::move(func))};
}

void Thread_Free(Thread* thread) {
    if (thread != nullptr && thread->thread.joinable()) {
        thread->thread.detach();
    }
    delete thread;
}

void Thread_Wait(Thread* thread) {
    if (thread != nullptr && thread->thread.joinable()) {
        thread->thread.join();
    }
}

Semaphore* Semaphore_Create() {
    return new Semaphore();
}

void Semaphore_Free(Semaphore* sema) {
    delete sema;
}

void Semaphore_Reset(Semaphore* sema) {
    std::lock_guard<std::mutex> lock(sema->mutex);
    sema->count = 0;
}

void Semaphore_Wait(Semaphore* sema) {
    std::unique_lock<std::mutex> lock(sema->mutex);
    sema->condition.wait(lock, [sema] { return sema->count > 0; });
    sema->count--;
}

bool Semaphore_TryWait(Semaphore* sema, int timeout_ms) {
    std::unique_lock<std::mutex> lock(sema->mutex);
    if (timeout_ms <= 0) {
        if (sema->count <= 0) {
            return false;
        }
        sema->count--;
        return true;
    }
    if (!sema->condition.wait_for(lock, std::chrono::milliseconds(timeout_ms), [sema] { return sema->count > 0; })) {
        return false;
    }
    sema->count--;
    return true;
}

void Semaphore_Post(Semaphore* sema, int count) {
    {
        std::lock_guard<std::mutex> lock(sema->mutex);
        sema->count += count;
    }
    sema->condition.notify_all();
}

Mutex* Mutex_Create() {
    return new Mutex();
}

void Mutex_Free(Mutex* mutex) {
    delete mutex;
}

void Mutex_Lock(Mutex* mutex) {
    mutex->mutex.lock();
}

void Mutex_Unlock(Mutex* mutex) {
    mutex->mutex.unlock();
}

bool Mutex_TryLock(Mutex* mutex) {
    return mutex->mutex.try_lock();
}

void Sleep(u64 usecs) {
    std::this_thread::sleep_for(std::chrono::microseconds(usecs));
}

u64 GetMSCount() {
    return static_cast<u64>(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count());
}

u64 GetUSCount() {
    return static_cast<u64>(std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now().time_since_epoch()).count());
}

void WriteNDSSave(const u8* savedata, u32 savelen, u32 writeoffset, u32 writelen, void*) {
    OmegaMelonDS::writeSave(savedata, savelen, writeoffset, writelen);
}

void WriteGBASave(const u8*, u32, u32, u32, void*) {}

void WriteFirmware(const Firmware&, u32, u32, void*) {}

void WriteDateTime(int, int, int, int, int, int, void*) {}

void MP_Begin(void*) {}

void MP_End(void*) {}

int MP_SendPacket(u8*, int, u64, void*) { return 0; }

int MP_RecvPacket(u8*, u64*, void*) { return 0; }

int MP_SendCmd(u8*, int, u64, void*) { return 0; }

int MP_SendReply(u8*, int, u64, u16, void*) { return 0; }

int MP_SendAck(u8*, int, u64, void*) { return 0; }

int MP_RecvHostPacket(u8*, u64*, void*) { return 0; }

u16 MP_RecvReplies(u8*, u64, u16, void*) { return 0; }

int Net_SendPacket(u8*, int, void*) { return 0; }

int Net_RecvPacket(u8*, void*) { return 0; }

void Camera_Start(int, void*) {}

void Camera_Stop(int, void*) {}

void Camera_CaptureFrame(int, u32* frame, int width, int height, bool, void*) {
    for (int i = 0; i < width * height; ++i) {
        frame[i] = 0;
    }
}

void Mic_Start(void*) {}

void Mic_Stop(void*) {}

int Mic_ReadInput(s16*, int, void*) { return 0; }

AACDecoder* AAC_Init() { return nullptr; }

void AAC_DeInit(AACDecoder*) {}

bool AAC_Configure(AACDecoder*, int, int) { return false; }

bool AAC_DecodeFrame(AACDecoder*, const void*, int, void*, int) { return false; }

bool Addon_KeyDown(KeyType, void*) { return false; }

void Addon_RumbleStart(u32, void*) {}

void Addon_RumbleStop(void*) {}

float Addon_MotionQuery(MotionQueryType, void*) { return 0.0f; }

DynamicLibrary* DynamicLibrary_Load(const char* lib) {
    return reinterpret_cast<DynamicLibrary*>(dlopen(lib, RTLD_NOW | RTLD_LOCAL));
}

void DynamicLibrary_Unload(DynamicLibrary* lib) {
    if (lib != nullptr) {
        dlclose(lib);
    }
}

void* DynamicLibrary_LoadFunction(DynamicLibrary* lib, const char* name) {
    return lib != nullptr ? dlsym(lib, name) : nullptr;
}

}
