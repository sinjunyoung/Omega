#include "libretro_lazy_pkg.h"

#include "libretro_state.h"
#include "libretro_text.h"

#include <io/filesystem.h>
#include <io/util.h>
#include <io/vfs.h>
#include <packages/pkg.h>
#include <miniz.h>
#include <packages/sfo.h>
#include <util/bytes.h>
#include <fmt/format.h>
#include <util/string_utils.h>

#include <CryptoOperationsFactory.h>
#include <F00DKeyEncryptorFactory.h>
#include <FilesDbParser.h>
#include <FlagOperations.h>
#include <PfsCryptEngine.h>
#include <PfsKeyGenerator.h>
#include <MerkleTree.hpp>
#include <PfsPageMapper.h>
#include <SecretGenerator.h>
#include <UnicvDbParser.h>
#include <zRIF/licdec.h>

#include <openssl/evp.h>

#ifdef _WIN32
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <winioctl.h>
#else
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>
#ifdef __APPLE__
#include <sys/mount.h>
#else
#include <sys/vfs.h>
#include <linux/falloc.h>
#endif
#endif

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <functional>
#include <list>
#include <map>
#include <memory>
#include <optional>
#include <mutex>
#include <set>
#include <fstream>
#include <sstream>
#include <thread>
#include <tuple>
#include <vector>

namespace lazy_pkg {

namespace {

void lr_log(enum retro_log_level level, const char *fmt, ...) {
    if (!libretro.log_cb)
        return;
    va_list ap;
    va_start(ap, fmt);
    char buf[4096];
    vsnprintf(buf, sizeof(buf), fmt, ap);
    va_end(ap);
    libretro.log_cb(level, "[Vita3K] %s", buf);
}

// Blocks read out of a source, decrypted, kept in memory across the files
// opened and their mounts, the least recently used given up first: a small
// file the game opens again and again is read out of the source and decrypted
// once, with nothing written to the disk. Only blocks up to MAX_BLOCK are kept
constexpr std::size_t BLOCK_CACHE_BUDGET = 32u << 20;
constexpr std::size_t BLOCK_CACHE_MAX_BLOCK = 1u << 20;

class BlockCache {
public:
    using Data = std::shared_ptr<const std::vector<std::uint8_t>>;

    Data get(std::uint64_t mount_id, const void *entry, std::uint32_t index) {
        std::lock_guard lock(mutex_);
        const auto it = map_.find(Key{ mount_id, entry, index });
        if (it == map_.end())
            return nullptr;
        lru_.splice(lru_.end(), lru_, it->second.at);
        return it->second.data;
    }

    void put(std::uint64_t mount_id, const void *entry, std::uint32_t index, Data data) {
        if (!data || data->size() > BLOCK_CACHE_MAX_BLOCK)
            return;
        std::lock_guard lock(mutex_);
        const Key key{ mount_id, entry, index };
        if (map_.contains(key))
            return;
        bytes_ += data->size();
        lru_.push_back(key);
        map_.emplace(key, Slot{ std::move(data), std::prev(lru_.end()) });
        while (bytes_ > BLOCK_CACHE_BUDGET && !lru_.empty()) {
            const auto old = map_.find(lru_.front());
            bytes_ -= old->second.data->size();
            map_.erase(old);
            lru_.pop_front();
        }
    }

private:
    struct Key {
        std::uint64_t mount_id;
        const void *entry;
        std::uint32_t index;
        bool operator<(const Key &o) const {
            return std::tie(mount_id, entry, index) < std::tie(o.mount_id, o.entry, o.index);
        }
    };
    struct Slot {
        Data data;
        std::list<Key>::iterator at;
    };
    std::mutex mutex_;
    std::list<Key> lru_;
    std::map<Key, Slot> map_;
    std::size_t bytes_ = 0;
};

BlockCache s_block_cache;
// Each mount its own id in the cache: an address a freed mount had may be
// taken again by a new one
std::atomic<std::uint64_t> s_next_mount_id{ 1 };

std::string upper(std::string s) {
    std::transform(s.begin(), s.end(), s.begin(), [](unsigned char c) { return static_cast<char>(std::toupper(c)); });
    return s;
}

// NTFS leaves holes only in a file marked sparse; elsewhere every file can
// have them
bool mark_sparse(const fs::path &path) {
#ifdef _WIN32
    HANDLE h = CreateFileW(path.wstring().c_str(), GENERIC_READ | GENERIC_WRITE, FILE_SHARE_READ | FILE_SHARE_WRITE, nullptr,
        OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (h == INVALID_HANDLE_VALUE) {
        lr_log(RETRO_LOG_WARN, "sparse: cannot open %s (error %lu)\n", path.string().c_str(), GetLastError());
        return false;
    }
    DWORD returned = 0;
    const BOOL ok = DeviceIoControl(h, FSCTL_SET_SPARSE, nullptr, 0, nullptr, 0, &returned, nullptr);
    if (!ok)
        lr_log(RETRO_LOG_WARN, "sparse: %s not marked sparse (error %lu)\n", path.string().c_str(), GetLastError());
    CloseHandle(h);
    return ok != 0;
#else
    (void)path;
    return true;
#endif
}

// The ranges of a file outside the ones listed given back to the disk, in
// a file whose holes the system keeps (NTFS: marked sparse first): a cache
// file that once took all its size, as a Windows one did whose sparse flag
// was gone (nanitaro, issue #6), shrinks to the blocks it holds
void release_gaps(const fs::path &path, std::uint64_t size, const std::vector<std::pair<std::uint64_t, std::uint64_t>> &kept) {
    std::vector<std::pair<std::uint64_t, std::uint64_t>> gaps;
    std::uint64_t at = 0;
    for (const auto &[from, to] : kept) {
        if (from > at)
            gaps.emplace_back(at, from);
        at = std::max(at, to);
    }
    if (size > at)
        gaps.emplace_back(at, size);
    if (gaps.empty())
        return;
#ifdef _WIN32
    HANDLE h = CreateFileW(path.wstring().c_str(), GENERIC_READ | GENERIC_WRITE, FILE_SHARE_READ | FILE_SHARE_WRITE, nullptr,
        OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (h == INVALID_HANDLE_VALUE)
        return;
    for (const auto &[from, to] : gaps) {
        FILE_ZERO_DATA_INFORMATION zero{};
        zero.FileOffset.QuadPart = static_cast<LONGLONG>(from);
        zero.BeyondFinalZero.QuadPart = static_cast<LONGLONG>(to);
        DWORD returned = 0;
        DeviceIoControl(h, FSCTL_SET_ZERO_DATA, &zero, sizeof(zero), nullptr, 0, &returned, nullptr);
    }
    CloseHandle(h);
#elif defined(__linux__)
    const int fd = ::open(path.string().c_str(), O_RDWR);
    if (fd < 0)
        return;
    for (const auto &[from, to] : gaps)
        ::fallocate(fd, FALLOC_FL_PUNCH_HOLE | FALLOC_FL_KEEP_SIZE, static_cast<off_t>(from), static_cast<off_t>(to - from));
    ::close(fd);
#else
    (void)path;
#endif
}

// fseek past 2 GB on every host
int seek_file(FILE *file, std::uint64_t at) {
#ifdef _WIN32
    return _fseeki64(file, static_cast<__int64>(at), SEEK_SET);
#else
    return fseeko(file, static_cast<off_t>(at), SEEK_SET);
#endif
}

// What a game's files are read out of: a PKG (PkgReader), a VPK/ZIP
// (ArchiveReader) or a folder (FolderReader). Each entry's bytes are at its
// offset, as the console has them: still PFS-encrypted where the game is.
class Source {
public:
    struct Entry {
        std::string name;
        std::uint64_t offset = 0;
        std::uint64_t size = 0;
        bool directory = false;
    };

    virtual ~Source() = default;
    // How long opening it took, for the log (a VPK/ZIP's central directory read through)
    double open_ms = 0;
    virtual bool read(std::uint64_t offset, void *out, std::size_t size) = 0;
    // What it is, for the log: "PKG", "VPK/ZIP" or "folder"
    virtual const char *kind() const = 0;

    // An entry's bytes, as they are on the console: still PFS-encrypted where the game is
    bool write_entry(const Entry &e, const fs::path &to, std::uint64_t length) {
        fs::ofstream out(to, std::ios::binary | std::ios::trunc);
        if (!out)
            return false;
        std::vector<std::uint8_t> buf(1024 * 1024);
        for (std::uint64_t done = 0; done < length;) {
            const std::size_t n = static_cast<std::size_t>(std::min<std::uint64_t>(buf.size(), length - done));
            if (!read(e.offset + done, buf.data(), n))
                return false;
            out.write(reinterpret_cast<const char *>(buf.data()), n);
            done += n;
        }
        out.close();
        // A placeholder holds only what is written of it (nothing, or the first
        // sector an icv.db PFS's page mapper reads): no holes are needed, so it
        // takes next to no space on any file system. Its size, the entry's, is
        // given out by served_size (vfs::host_size_hook)
        return true;
    }

    const std::vector<Entry> &entries() const { return m_entries; }

protected:
    std::vector<Entry> m_entries;
};

// The outer layer: the PKG's own AES-128-CTR, which can start at any offset
class PkgReader final : public Source {
public:
    ~PkgReader() {
        if (m_file)
            fclose(m_file);
    }

    // Also a DLC's PKG (content type 0x16), for mount_dlc and pkg_info
    bool allow_dlc = false;

    bool open(const fs::path &path, std::string &error) {
        m_file = FOPEN(path.c_str(), "rb");
        if (!m_file) {
            error = "cannot open the PKG";
            return false;
        }
        PkgHeader header{};
        PkgExtHeader ext{};
        if (fread(&header, sizeof(header), 1, m_file) != 1 || fread(&ext, sizeof(ext), 1, m_file) != 1
            || byte_swap(header.magic) != 0x7F504b47) {
            error = "not a PKG";
            return false;
        }
        memcpy(m_iv, header.pkg_data_iv, sizeof(m_iv));
        m_data_offset = byte_swap(header.data_offset);

        std::uint32_t content_type = 0, items_offset = 0, sfo_offset = 0, sfo_size = 0;
        std::uint32_t info_offset = byte_swap(header.info_offset);
        for (std::uint32_t i = 0; i < byte_swap(header.info_count); i++) {
            std::uint32_t block[4];
            fseek(m_file, info_offset, SEEK_SET);
            if (fread(block, sizeof(block), 1, m_file) != 1)
                break;
            const auto type = byte_swap(block[0]);
            const auto size = byte_swap(block[1]);
            if (type == 2)
                content_type = byte_swap(block[2]);
            else if (type == 13)
                items_offset = byte_swap(block[2]);
            else if (type == 14) {
                sfo_offset = byte_swap(block[2]);
                sfo_size = byte_swap(block[3]);
            }
            info_offset += 2 * sizeof(std::uint32_t) + size;
        }
        if (content_type != 0x15 && !(allow_dlc && content_type == 0x16)) {
            error = "not a game's PKG (an update, DLC or theme is installed)";
            return false;
        }
        m_sfo.resize(sfo_size);
        fseek(m_file, sfo_offset, SEEK_SET);
        if (sfo_size && fread(m_sfo.data(), sfo_size, 1, m_file) != 1) {
            error = "cannot read the PKG's param.sfo";
            return false;
        }

        const uint8_t *key = nullptr;
        switch (byte_swap(ext.data_type2) & 7) {
        case 2: key = pkg_vita_2; break;
        case 3: key = pkg_vita_3; break;
        case 4: key = pkg_vita_4; break;
        default:
            error = "unknown PKG key";
            return false;
        }
        EVP_CIPHER_CTX *ctx = EVP_CIPHER_CTX_new();
        int len = 0;
        EVP_EncryptInit_ex(ctx, EVP_aes_128_ecb(), nullptr, key, nullptr);
        EVP_CIPHER_CTX_set_padding(ctx, 0);
        EVP_EncryptUpdate(ctx, m_key, &len, m_iv, 16);
        EVP_CIPHER_CTX_free(ctx);

        for (std::uint32_t i = 0; i < byte_swap(header.file_count); i++) {
            PkgEntry raw{};
            const std::uint64_t at = items_offset + i * sizeof(PkgEntry);
            if (!read(at, &raw, sizeof(raw))) {
                error = "cannot read the PKG's file table";
                return false;
            }
            Entry e;
            std::vector<char> name(byte_swap(raw.name_size));
            if (!read(byte_swap(raw.name_offset), name.data(), name.size())) {
                error = "cannot read the PKG's file names";
                return false;
            }
            e.name.assign(name.begin(), name.end());
            e.offset = byte_swap(raw.data_offset);
            e.size = byte_swap(raw.data_size);
            const auto kind = byte_swap(raw.type) & 0xFF;
            e.directory = kind == 4 || kind == 18;
            m_entries.push_back(std::move(e));
        }
        return true;
    }

    const char *kind() const override { return "PKG"; }

    // Decrypted bytes of the data area, from offset
    bool read(std::uint64_t offset, void *out, std::size_t size) override {
        std::lock_guard lock(m_mutex);
        const std::uint64_t aligned = offset & ~std::uint64_t(15);
        const std::size_t skip = static_cast<std::size_t>(offset - aligned);
        std::vector<std::uint8_t> buf(skip + size);
        if (seek_file(m_file, m_data_offset + aligned) != 0
            || fread(buf.data(), buf.size(), 1, m_file) != 1)
            return false;
        std::uint8_t counter[16];
        std::uint64_t n = aligned / 16;
        for (int i = 15; i >= 0; i--) {
            n += m_iv[i];
            counter[i] = static_cast<std::uint8_t>(n);
            n >>= 8;
        }
        EVP_CIPHER_CTX *ctx = EVP_CIPHER_CTX_new();
        int len = 0;
        EVP_DecryptInit_ex(ctx, EVP_aes_128_ctr(), nullptr, m_key, counter);
        EVP_DecryptUpdate(ctx, buf.data(), &len, buf.data(), static_cast<int>(buf.size()));
        EVP_CIPHER_CTX_free(ctx);
        memcpy(out, buf.data() + skip, size);
        return true;
    }

    const std::vector<std::uint8_t> &sfo() const { return m_sfo; }

private:
    FILE *m_file = nullptr;
    std::uint64_t m_data_offset = 0;
    std::uint8_t m_iv[16]{};
    std::uint8_t m_key[16]{};
    std::vector<std::uint8_t> m_sfo;
    std::mutex m_mutex;
};

// A VPK/ZIP's files under one folder of it (the game's), read where they lie:
// a stored file straight out of the archive, a compressed one inflated as it
// is read, from its start again only when an earlier part is asked for
class ArchiveReader final : public Source {
public:
    ~ArchiveReader() override {
        for (auto &s : m_streams)
            mz_zip_reader_extract_iter_free(s.state);
        if (m_open)
            mz_zip_reader_end(&m_zip);
        if (m_file)
            fclose(m_file);
    }

    // prefix: the game's folder in the archive, "" or ending in '/'
    bool open(const fs::path &path, const std::string &prefix, std::string &error) {
        const auto started = std::chrono::steady_clock::now();
        m_file = FOPEN(path.c_str(), "rb");
        if (!m_file) {
            error = "cannot open the archive";
            return false;
        }
        memset(&m_zip, 0, sizeof(m_zip));
        if (!mz_zip_reader_init_cfile(&m_zip, m_file, 0, 0)) {
            error = "not a ZIP";
            return false;
        }
        m_open = true;
        std::uint64_t offset = 0;
        const mz_uint count = mz_zip_reader_get_num_files(&m_zip);
        for (mz_uint i = 0; i < count; i++) {
            mz_zip_archive_file_stat st;
            if (!mz_zip_reader_file_stat(&m_zip, i, &st))
                continue;
            std::string name = st.m_filename;
            if (!name.starts_with(prefix) || name.size() == prefix.size())
                continue;
            name.erase(0, prefix.size());
            Entry e;
            e.directory = st.m_is_directory;
            if (e.directory && !name.empty() && name.back() == '/')
                name.pop_back();
            if (!e.directory && (st.m_is_encrypted || !st.m_is_supported)) {
                error = "cannot read " + name + " out of the archive";
                return false;
            }
            e.name = name;
            e.offset = offset;
            e.size = e.directory ? 0 : st.m_uncomp_size;
            offset += e.size;
            if (e.size)
                m_with_data.push_back(m_entries.size());
            m_entries.push_back(std::move(e));
            m_files.push_back({ i, st.m_method == 0 ? data_start(st) : 0, st.m_method == 0 });
        }
        if (m_entries.empty()) {
            error = "nothing of the game in the archive";
            return false;
        }
        open_ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - started).count();
        return true;
    }

    const char *kind() const override { return "VPK/ZIP"; }

    bool read(std::uint64_t offset, void *out, std::size_t size) override {
        std::lock_guard lock(m_mutex);
        // The file with bytes at offset: the last one starting at or before it
        const auto it = std::upper_bound(m_with_data.begin(), m_with_data.end(), offset,
            [&](std::uint64_t at, std::size_t i) { return at < m_entries[i].offset; });
        if (it == m_with_data.begin())
            return false;
        const Entry *e = &m_entries[*std::prev(it)];
        if (offset + size > e->offset + e->size)
            return false;
        const File &f = m_files[*std::prev(it)];
        const std::uint64_t at = offset - e->offset;
        if (f.stored) {
            if (seek_file(m_file, f.data + at) != 0)
                return false;
            return size == 0 || fread(out, size, 1, m_file) == 1;
        }
        return inflate_at(f.index, at, static_cast<std::uint8_t *>(out), size);
    }

private:
    struct File {
        mz_uint index;
        std::uint64_t data; // where a stored file's bytes start
        bool stored;
    };
    struct Inflating {
        mz_uint index;
        mz_zip_reader_extract_iter_state *state;
        std::uint64_t position;
    };

    // After the local header: its 30 bytes, the name and the extra field
    std::uint64_t data_start(const mz_zip_archive_file_stat &st) {
        std::uint8_t header[30];
        if (seek_file(m_file, st.m_local_header_ofs) != 0 || fread(header, sizeof(header), 1, m_file) != 1)
            return 0;
        const std::uint32_t name_length = header[26] | (header[27] << 8);
        const std::uint32_t extra_length = header[28] | (header[29] << 8);
        return st.m_local_header_ofs + sizeof(header) + name_length + extra_length;
    }

    bool inflate_at(mz_uint index, std::uint64_t at, std::uint8_t *out, std::size_t size) {
        auto s = std::find_if(m_streams.begin(), m_streams.end(), [&](const Inflating &i) { return i.index == index; });
        if (s != m_streams.end() && s->position > at) {
            mz_zip_reader_extract_iter_free(s->state);
            m_streams.erase(s);
            s = m_streams.end();
        }
        if (s == m_streams.end()) {
            // A few files at a time, each with its own inflate state
            if (m_streams.size() >= 4) {
                mz_zip_reader_extract_iter_free(m_streams.front().state);
                m_streams.erase(m_streams.begin());
            }
            mz_zip_reader_extract_iter_state *state = mz_zip_reader_extract_iter_new(&m_zip, index, 0);
            if (!state)
                return false;
            m_streams.push_back({ index, state, 0 });
            s = std::prev(m_streams.end());
        }
        std::vector<std::uint8_t> skip;
        while (s->position < at) {
            skip.resize(static_cast<std::size_t>(std::min<std::uint64_t>(at - s->position, 1 << 20)));
            const std::size_t n = mz_zip_reader_extract_iter_read(s->state, skip.data(), skip.size());
            if (n == 0)
                return false;
            s->position += n;
        }
        std::size_t done = 0;
        while (done < size) {
            const std::size_t n = mz_zip_reader_extract_iter_read(s->state, out + done, size - done);
            if (n == 0)
                return false;
            done += n;
            s->position += n;
        }
        return true;
    }

    FILE *m_file = nullptr;
    mz_zip_archive m_zip{};
    bool m_open = false;
    std::vector<File> m_files; // beside m_entries
    std::vector<std::size_t> m_with_data; // the entries with bytes, in offset order
    std::vector<Inflating> m_streams;
    std::mutex m_mutex;
};

// A game folder's files (an extracted VPK or a NoNpDrm dump), read where they lie
class FolderReader final : public Source {
public:
    ~FolderReader() override {
        if (m_file)
            fclose(m_file);
    }

    bool open(const fs::path &dir, std::string &error) {
        boost::system::error_code ec;
        std::uint64_t offset = 0;
        for (fs::recursive_directory_iterator it(dir, ec), end; !ec && it != end; it.increment(ec)) {
            Entry e;
            e.name = fs::relative(it->path(), dir, ec).generic_string();
            e.directory = fs::is_directory(it->path(), ec);
            e.offset = offset;
            e.size = e.directory ? 0 : fs::file_size(it->path(), ec);
            offset += e.size;
            if (e.size)
                m_with_data.push_back(m_entries.size());
            m_entries.push_back(std::move(e));
            m_paths.push_back(it->path());
        }
        if (ec || m_entries.empty()) {
            error = "cannot read the game's directory";
            return false;
        }
        return true;
    }

    const char *kind() const override { return "folder"; }

    bool read(std::uint64_t offset, void *out, std::size_t size) override {
        std::lock_guard lock(m_mutex);
        const auto it = std::upper_bound(m_with_data.begin(), m_with_data.end(), offset,
            [&](std::uint64_t at, std::size_t i) { return at < m_entries[i].offset; });
        if (it == m_with_data.begin())
            return false;
        const std::size_t index = *std::prev(it);
        const Entry &e = m_entries[index];
        if (offset + size > e.offset + e.size)
            return false;
        if (index != m_open) {
            if (m_file)
                fclose(m_file);
            m_file = FOPEN(m_paths[index].c_str(), "rb");
            m_open = m_file ? index : SIZE_MAX;
            if (!m_file)
                return false;
        }
        if (seek_file(m_file, offset - e.offset) != 0)
            return false;
        return size == 0 || fread(out, size, 1, m_file) == 1;
    }

private:
    std::vector<fs::path> m_paths; // beside m_entries
    std::vector<std::size_t> m_with_data;
    FILE *m_file = nullptr;
    std::size_t m_open = SIZE_MAX;
    std::mutex m_mutex;
};

bool is_archive_path(const fs::path &path) {
    const std::string ext = string_utils::tolower(path.extension().string());
    return ext == ".vpk" || ext == ".zip";
}

// A folder of an archive under rePatch/ or reAddcont/: files laid over a
// content, never a content of its own, even with a param.sfo of its own
bool override_folder(const std::string &prefix) {
    const std::string lower = "/" + string_utils::tolower(prefix);
    return lower.find("/repatch/") != std::string::npos || lower.find("/readdcont/") != std::string::npos;
}

// The folder of an archive that holds the content ("" or ending in '/'): the one
// with sce_sys/param.sfo nearest the top. Empty optional when it has none.
std::optional<std::string> archive_prefix(const fs::path &path) {
    FILE *file = FOPEN(path.c_str(), "rb");
    if (!file)
        return std::nullopt;
    mz_zip_archive zip{};
    std::optional<std::string> best;
    if (mz_zip_reader_init_cfile(&zip, file, 0, 0)) {
        const std::string marker = "sce_sys/param.sfo";
        const mz_uint count = mz_zip_reader_get_num_files(&zip);
        for (mz_uint i = 0; i < count; i++) {
            mz_zip_archive_file_stat st;
            if (!mz_zip_reader_file_stat(&zip, i, &st))
                continue;
            const std::string name = st.m_filename;
            if (name.size() < marker.size() || name.compare(name.size() - marker.size(), marker.size(), marker) != 0)
                continue;
            const std::string prefix = name.substr(0, name.size() - marker.size());
            if (!prefix.empty() && prefix.back() != '/')
                continue;
            if (override_folder(prefix))
                continue;
            if (!best || prefix.size() < best->size())
                best = prefix;
        }
        mz_zip_reader_end(&zip);
    }
    fclose(file);
    return best;
}

// A PKG, VPK or ZIP opened as a source of a content's files
std::unique_ptr<Source> open_source(const fs::path &path, bool allow_dlc, std::string &error) {
    boost::system::error_code ec;
    if (fs::is_directory(path, ec)) {
        auto reader = std::make_unique<FolderReader>();
        if (!reader->open(path, error))
            return nullptr;
        return reader;
    }
    if (is_archive_path(path)) {
        const auto prefix = archive_prefix(path);
        if (!prefix) {
            error = "no sce_sys/param.sfo in the archive";
            return nullptr;
        }
        auto reader = std::make_unique<ArchiveReader>();
        if (!reader->open(path, *prefix, error))
            return nullptr;
        return reader;
    }
    auto reader = std::make_unique<PkgReader>();
    reader->allow_dlc = allow_dlc;
    if (!reader->open(path, error))
        return nullptr;
    return reader;
}

// The crypto of a thread of decrypt_at_start: psvpfstools' OpenSSL contexts and
// its F00D key cache (a std::map filled as sectors are decrypted) are not to be
// shared between threads, so each has its own; null elsewhere, where the
// mount's own are used
thread_local std::shared_ptr<ICryptoOperations> t_cryptops;
thread_local std::shared_ptr<IF00DKeyEncryptor> t_f00d;

// The inner layer: the PFS, mounted over the placeholders with psvpfstools'
// own parsers, and decrypted one block at a time out of the source
struct Mount {
    std::unique_ptr<Source> source;
    // Its blocks' key in s_block_cache
    const std::uint64_t cache_id = s_next_mount_id.fetch_add(1);
    // The same directory as Vita3K's path and as psvpfstools' own
    fs::path app_host;
    psvpfs::path app_dir;
    std::ostringstream log;
    std::shared_ptr<ICryptoOperations> cryptops;
    std::shared_ptr<IF00DKeyEncryptor> f00d;
    // the ones the calling thread decrypts with (t_cryptops, t_f00d)
    const std::shared_ptr<ICryptoOperations> &ops() const { return t_cryptops ? t_cryptops : cryptops; }
    const std::shared_ptr<IF00DKeyEncryptor> &keygen() const { return t_f00d ? t_f00d : f00d; }
    unsigned char klicensee[0x10]{};
    std::unique_ptr<FilesDbParser> files_db;
    std::unique_ptr<UnicvDbParser> unicv_db;
    std::unique_ptr<PfsPageMapper> pages;

    struct Pending {
        const Source::Entry *entry = nullptr;
        const sce_ng_pfs_file_t *file = nullptr;
        std::shared_ptr<sce_iftbl_base_t> table;
    };
    // Placeholders still to be decrypted, by upper-case host path
    std::map<std::string, Pending> pending;
    // Placeholders whose file an update replaces, by upper-case host path:
    // read from the update's own file in ux0/patch, never copied
    std::map<std::string, fs::path> redirects;
    bool take_redirect(const std::string &key, const fs::path &host);
    std::recursive_mutex mutex;

    // A file decrypted out of the PKG whole, in memory (an icv file, or one
    // the PFS keeps unencrypted), written beside its place and renamed into it
    bool materialize(Pending &p);
    // A streamable file decrypted out of the PKG a block at a time, written
    // beside its place and renamed into it: written once
    bool stream_to_place(const Pending &p);
    // The keys a pending file is decrypted with, as PfsFile::init_crypt_ctx
    // derives them
    void crypt_keys(const Pending &p, CryptEngineData &data, derive_keys_ctx &drv);

    // Persistent Cache (set_cache_root): one sparse file per entry of the source
    // with the blocks decrypted so far at their place, and a list of which,
    // kept in memory and written when the mount goes (disk_flush): after a
    // crash the blocks of that run are only decrypted again (sco8487)
    fs::path cache_dir;
    // A DLC's: says its folder in ux0/addcont is laid out, not an install
    fs::path marker;
    // The note of this folder kept laid out for the next run (save_keep), and
    // which content it is for; empty for an install
    fs::path keep_file;
    std::string keep_id;
    // Which entry each unicv.db table is (its salt): kept in the note, so that
    // the next run need not tell the files apart by their first sectors again
    std::map<std::uint32_t, std::string> salt_names;
    struct DiskFile {
        bool loaded = false;
        bool dirty = false;
        // its .bin made sparse, and what it does not hold given back, once a run
        bool sparse_checked = false;
        std::set<std::uint32_t> blocks;
    };
    // How many bytes a block of the file covers in its cache (decrypt_block's
    // blocks)
    std::uint64_t block_bytes_of(const Pending &p) const;
    std::map<std::string, DiskFile> disk;
    // disk, for the threads of decrypt_at_start
    std::mutex disk_mutex;
    fs::path disk_path(const Pending &p, const char *ext) const;
    fs::path disk_path(const std::string &name, const char *ext) const;
    // Every list a block was added to, written out whole
    void disk_flush();
    ~Mount() { disk_flush(); }
    DiskFile &disk_file(const Pending &p);
    bool disk_read(const Pending &p, std::uint32_t index, std::uint64_t at, std::vector<std::uint8_t> &out);
    void disk_write(const Pending &p, std::uint32_t index, std::uint64_t at, const std::vector<std::uint8_t> &data);

    // Whether a pending file can be read straight out of the PKG, decrypted a
    // signature block at a time: a unicv (game data) file or one the PFS
    // keeps unencrypted. An icv file has one hash tree over all of it, and is
    // decrypted whole on first open as before.
    bool streamable(const Pending &p) const;
    // Signature block `index` of a pending file, decrypted
    bool decrypt_block(const Pending &p, std::uint32_t index, std::vector<std::uint8_t> &out);

    // The game's files that are read where they lie (virtual_files): nothing
    // of them is on the disk, not even an empty placeholder, until one is
    // decrypted whole. Vita3K is told of them through vfs::host_stat_hook and
    // vfs::host_list_hook, psvpfstools through getFileListNoPfs_hook: on a
    // FUSE storage each file made cost ~10 ms, and each looked at again on the
    // next run cost as much (PCSG00264: 2 s of every start)
    bool virtual_files = false;
    struct Child {
        std::string name;
        bool directory = false;
    };
    // The folders of the content: each one's children by upper-case name, by
    // the folder's upper-case host path (tree_key)
    std::map<std::string, std::map<std::string, Child>> folders;
    // What of it is on the disk (upper-case host paths): written there (the
    // PFS metadata, what the game starts with, a file decrypted whole) or kept
    // from the last run, and the folders made for them
    std::set<std::string> on_disk;
    // on_disk, for the threads of decrypt_at_start
    std::mutex on_disk_mutex;
    // A file or folder of the content noted in folders, with the folders above it
    void add_virtual(const fs::path &host, bool directory);
    // A file about to be written at host: the folders above it made on the
    // disk, and noted there
    void place_on_disk(const fs::path &host);
    // A file or folder that is on the disk already, noted (nothing made)
    void note_on_disk(const fs::path &host);
    // Whether a folder of the content is on the disk; one made there by
    // Vita3K itself (a file the game created in it) is found and noted
    bool folder_on_disk(const std::string &key, const fs::path &host);
};

// The key of a host path in Mount::folders and on_disk: upper-case, as the
// pending files' keys, with no separator at its end (a folder Vita3K opens is
// asked for with one)
std::string tree_key(const fs::path &host) {
    std::string key = upper(host.lexically_normal().generic_string());
    while (key.size() > 1 && key.back() == '/')
        key.pop_back();
    if (key.size() > 1 && key.ends_with("/."))
        key.resize(key.size() - 2);
    return key;
}

void Mount::add_virtual(const fs::path &host, bool directory) {
    const fs::path rel = host.lexically_normal().lexically_relative(app_host);
    if (rel.empty() || *rel.begin() == "..")
        return;
    fs::path at = app_host;
    folders[tree_key(at)];
    std::vector<fs::path> parts(rel.begin(), rel.end());
    while (!parts.empty() && (parts.back().empty() || parts.back() == "."))
        parts.pop_back();
    for (std::size_t i = 0; i < parts.size(); i++) {
        const std::string name = parts[i].string();
        const bool is_dir = i + 1 < parts.size() || directory;
        auto &children = folders[tree_key(at)];
        children.try_emplace(upper(name), Child{ name, is_dir });
        at /= name;
        if (is_dir)
            folders[tree_key(at)];
    }
}

// host and the folders above it, up to the content's own, noted in on_disk
// (on_disk_mutex held); a folder noted already has its own noted too
static void note_up(Mount &m, const fs::path &host) {
    const fs::path normal = host.lexically_normal();
    for (fs::path at = normal; !at.empty(); at = at.parent_path()) {
        const fs::path rel = at.lexically_relative(m.app_host);
        if (rel.empty() || *rel.begin() == "..")
            break;
        const bool added = m.on_disk.insert(tree_key(at)).second;
        if (rel == "." || (!added && at != normal))
            break;
    }
}

void Mount::place_on_disk(const fs::path &host) {
    if (!virtual_files)
        return;
    std::lock_guard lock(on_disk_mutex);
    const fs::path parent = host.parent_path();
    if (!on_disk.contains(tree_key(parent))) {
        boost::system::error_code ec;
        fs::create_directories(parent, ec);
    }
    note_up(*this, host);
}

void Mount::note_on_disk(const fs::path &host) {
    if (!virtual_files)
        return;
    std::lock_guard lock(on_disk_mutex);
    note_up(*this, host);
}

bool Mount::folder_on_disk(const std::string &key, const fs::path &host) {
    std::lock_guard lock(on_disk_mutex);
    if (on_disk.contains(key))
        return true;
    boost::system::error_code ec;
    if (!fs::is_directory(host, ec))
        return false;
    on_disk.insert(key);
    return true;
}

// The mount whose files psvpfstools is listing (getFileListNoPfs_hook), while
// it reads files.db on this thread
thread_local const Mount *t_listing = nullptr;

// getFileListNoPfs_hook: a game's files and folders as getFileListNoPfs finds
// them on the disk (sce_pfs and sce_sys/package left out, and a DLC's own
// sce_sys with its keystone), out of its source, for the one being mounted
bool list_for_pfs(const psvpfs::path &root, std::set<psvpfs::path> &files, std::set<psvpfs::path> &directories) {
    const Mount *m = t_listing;
    if (!m || fs::path(root.generic_string()).lexically_normal() != m->app_host)
        return false;
    const auto &entries = m->source->entries();
    // sce_sys folders below the top one that have a keystone (an add-on's own)
    std::set<std::string> skipped_sys;
    for (const auto &e : entries) {
        const fs::path name(e.name);
        if (!e.directory && name.filename() == "keystone" && name.parent_path().filename() == "sce_sys" && name.parent_path() != "sce_sys")
            skipped_sys.insert(name.parent_path().generic_string());
    }
    const auto skipped = [&](const fs::path &rel) {
        if (rel.filename() == "sce_pfs" || rel == fs::path("sce_sys/package"))
            return true;
        return rel.filename() == "sce_sys" && skipped_sys.contains(rel.generic_string());
    };
    for (const auto &e : entries) {
        const fs::path name = fs::path(e.name).lexically_normal();
        // nothing under a folder left out, nor that folder
        bool out = false;
        for (fs::path at = name; !at.empty() && !out; at = at.parent_path())
            out = skipped(at);
        if (out)
            continue;
        const auto add = [&](std::set<psvpfs::path> &to, const fs::path &rel) {
            to.insert(psvpfs::path((root / psvpfs::path(rel.generic_string())).generic_string()));
        };
        if (e.directory)
            add(directories, name);
        else
            add(files, name);
        for (fs::path at = name.parent_path(); !at.empty(); at = at.parent_path())
            add(directories, at);
    }
    return true;
}

// While psvpfstools reads a virtual mount's files.db on this thread, it is
// given the files out of the source
struct PfsListing {
    explicit PfsListing(const Mount &m) {
        if (!m.virtual_files)
            return;
        static std::once_flag hooked;
        std::call_once(hooked, [] { getFileListNoPfs_hook = list_for_pfs; });
        t_listing = &m;
    }
    ~PfsListing() { t_listing = nullptr; }
};

std::shared_ptr<Mount> s_mount;
// Updates laid over the game (mount_update), each read out of its own PKG
std::vector<std::shared_ptr<Mount>> s_layers;
// DLC laid out lazily in ux0/addcont (mount_dlc), read where they lie; laid
// out while the game runs too (s_deferred), so behind s_dlcs_mutex
std::vector<std::shared_ptr<Mount>> s_dlcs;
std::mutex s_dlcs_mutex;

// A DLC or reAddcont not laid out yet: laid out the first time the game looks
// in ux0/addcont/<title id>/<DLC id> (lay_out_deferred, through the path
// translation every guest path goes through), not before the game starts — a
// game with 30 DLC spent seconds of its first start on DLC it had not opened
struct Deferred {
    // the upper-case host path the game reaches it by
    std::string trigger;
    // what it is, for the log
    std::string what;
    // its folder and marker, taken away when it cannot be laid out
    fs::path dir, marker;
    std::function<std::shared_ptr<Mount>(std::string &error)> build;
};
std::vector<Deferred> s_deferred;
// held while one is laid out: a thread looking in the same folder waits for it
std::mutex s_deferred_mutex;
std::atomic<bool> s_any_deferred{ false };

// Persistent Cache's folder (set_cache_root), empty for none
fs::path s_cache_root;

// The notes of the folders kept laid out (set_keep_root), empty for none
fs::path s_keep_root;

// The mount of `mounts` with a placeholder at key still to be read out of its source
std::shared_ptr<Mount> with_pending(const std::vector<std::shared_ptr<Mount>> &mounts, const std::string &key) {
    for (const auto &m : mounts) {
        std::lock_guard lock(m->mutex);
        if (m->pending.contains(key))
            return m;
    }
    return nullptr;
}
std::shared_ptr<Mount> dlc_pending(const std::string &key) {
    std::vector<std::shared_ptr<Mount>> dlcs;
    {
        std::lock_guard lock(s_dlcs_mutex);
        dlcs = s_dlcs;
    }
    return with_pending(dlcs, key);
}

void add_dlc(std::shared_ptr<Mount> dlc) {
    std::lock_guard lock(s_dlcs_mutex);
    s_dlcs.push_back(std::move(dlc));
}

// Laid out when the game first looks in ux0/addcont/<title id>/<DLC id>: its
// folder is made now (empty), so that the game lists it there
void defer(fs::path trigger, std::string what, fs::path dir, fs::path marker, std::function<std::shared_ptr<Mount>(std::string &)> build) {
    boost::system::error_code ec;
    fs::create_directories(dir, ec);
    std::lock_guard lock(s_deferred_mutex);
    s_deferred.push_back({ upper(trigger.lexically_normal().generic_string()), std::move(what), std::move(dir), std::move(marker), std::move(build) });
    s_any_deferred = true;
}

std::uint32_t fnv1a(const std::string &text) {
    std::uint32_t h = 2166136261u;
    for (unsigned char c : text) {
        h ^= c;
        h *= 16777619u;
    }
    return h;
}

// What is kept laid out between runs (sco: every start laid the whole game
// out again, 30 seconds on a phone, though it had not changed): each folder's
// note says which content it is for, which entries are on the disk in full and
// which table each entry is. An entry is taken as in full only when its file
// has the entry's size: a placeholder is an empty file, and a file an update
// was laid over was emptied again, so a note left by a run that crashed (it is
// written once the folder is laid out, again when it is closed) only ever has
// too few, whose files are then read out of the content again.
constexpr const char *KEEP_MAGIC = "omega-keep 1";

fs::path keep_path(const fs::path &app_dir) {
    char name[32];
    snprintf(name, sizeof(name), "%08x.txt", fnv1a(app_dir.lexically_normal().generic_string()));
    return s_keep_root / name;
}

// The content a folder is laid out from, told by the source's own id (its size
// and folder), its entries (names, places, sizes) and the license
std::string keep_id_of(const Source &source, const std::string &source_id, const std::string &zrif) {
    std::string all;
    for (const auto &e : source.entries())
        all += fmt::format("{}\n{}\n{}\n{}\n", e.name, e.offset, e.size, e.directory ? 1 : 0);
    return fmt::format("{} {} {:08x} {:08x}", source_id, source.entries().size(), fnv1a(all), fnv1a(zrif));
}

bool in_full(const fs::path &host, std::uint64_t size) {
    boost::system::error_code ec;
    return fs::is_regular_file(host, ec) && fs::file_size(host, ec) == size && !ec;
}

std::string key_of(const fs::path &app_dir, const std::string &name) {
    return upper((app_dir / name).lexically_normal().generic_string());
}

// The note of a mount, written beside and renamed over the last one
void save_keep(Mount &m) {
    if (m.keep_file.empty())
        return;
    std::lock_guard lock(m.mutex);
    boost::system::error_code ec;
    fs::create_directories(m.keep_file.parent_path(), ec);
    const fs::path tmp = fs_utils::path_concat(m.keep_file, ".tmp");
    {
        fs::ofstream out(tmp.string(), std::ios::trunc);
        out << KEEP_MAGIC << "\n" << "id " << m.keep_id << "\n";
        for (const auto &[salt, name] : m.salt_names)
            out << "map " << salt << " " << name << "\n";
        for (const auto &e : m.source->entries()) {
            if (e.directory)
                continue;
            const std::string key = key_of(m.app_host, e.name);
            if (m.redirects.contains(key))
                out << "over " << e.name << "\n";
            else if (!m.pending.contains(key) && in_full(m.app_host / e.name, e.size))
                out << "real " << e.name << "\n";
        }
        if (!out.flush())
            return;
    }
    fs::rename(tmp, m.keep_file, ec);
    if (ec)
        fs::remove(tmp, ec);
}

bool read_keep(const fs::path &file, const std::string &id, std::set<std::string> &real, std::set<std::string> &over,
    std::map<std::uint32_t, std::string> &salts) {
    fs::ifstream in(file.string());
    std::string line;
    if (!std::getline(in, line) || line != KEEP_MAGIC || !std::getline(in, line) || line != "id " + id)
        return false;
    while (std::getline(in, line)) {
        if (line.starts_with("real "))
            real.insert(line.substr(5));
        else if (line.starts_with("over "))
            over.insert(line.substr(5));
        else if (line.starts_with("map ")) {
            const std::size_t space = line.find(' ', 4);
            if (space == std::string::npos)
                return false;
            salts[static_cast<std::uint32_t>(std::strtoul(line.c_str() + 4, nullptr, 10))] = line.substr(space + 1);
        }
    }
    return true;
}

// The files the game is started with, decrypted before it runs: what the core
// reads itself (param.sfo, the executable, its modules). Every other file,
// small ones too, is read out of the source as the game opens it (a file
// apiece written on the disk cost more than reading it later, on a FUSE
// storage most of all), its blocks kept in memory (BlockCache)
bool at_start_entry(const std::string &lower_name, std::uint64_t size) {
    (void)size;
    return lower_name.starts_with("sce_sys/") || lower_name.starts_with("sce_module/") || lower_name == "eboot.bin";
}

fs::path Mount::disk_path(const Pending &p, const char *ext) const {
    return disk_path(p.entry->name, ext);
}

fs::path Mount::disk_path(const std::string &entry, const char *ext) const {
    char name[32];
    snprintf(name, sizeof(name), "%08x%s", fnv1a(entry), ext);
    return cache_dir / name;
}

// A file's data on the disk, not only in the system's cache, before the list
// that names its blocks goes in: a power cut right after the game closed left
// a new list over blocks not yet written (sco8487)
static void sync_to_disk(const fs::path &path) {
#ifdef _WIN32
    HANDLE h = CreateFileW(path.wstring().c_str(), GENERIC_WRITE, FILE_SHARE_READ | FILE_SHARE_WRITE, nullptr, OPEN_EXISTING,
        FILE_ATTRIBUTE_NORMAL, nullptr);
    if (h != INVALID_HANDLE_VALUE) {
        FlushFileBuffers(h);
        CloseHandle(h);
    }
#else
    const int fd = ::open(path.string().c_str(), O_RDONLY);
    if (fd >= 0) {
        ::fsync(fd);
        ::close(fd);
    }
#endif
}

void Mount::disk_flush() {
    if (cache_dir.empty())
        return;
    std::lock_guard lock(disk_mutex);
    for (auto &[name, f] : disk) {
        if (!f.dirty)
            continue;
        // Runs of blocks, a line each, written beside the list and renamed
        // over it: a crash leaves the old list or the new one, never half of
        // one; the blocks' data and the new list are on the disk before the
        // rename (sco8487)
        sync_to_disk(disk_path(name, ".bin"));
        const fs::path idx = disk_path(name, ".idx");
        const fs::path tmp = disk_path(name, ".idx.tmp");
        {
            fs::ofstream out(tmp.string(), std::ios::trunc);
            for (auto it = f.blocks.begin(); it != f.blocks.end();) {
                const std::uint32_t first = *it;
                std::uint32_t last = first;
                for (++it; it != f.blocks.end() && *it == last + 1; ++it)
                    last = *it;
                if (first == last)
                    out << first << "\n";
                else
                    out << first << "-" << last << "\n";
            }
            if (!out.flush())
                continue;
        }
        sync_to_disk(tmp);
        boost::system::error_code ec;
        fs::rename(tmp, idx, ec);
        if (ec)
            fs::remove(tmp, ec);
        else
            f.dirty = false;
    }
#ifndef _WIN32
    // and the renames themselves, which live in the directory
    const int dir = ::open(cache_dir.string().c_str(), O_RDONLY);
    if (dir >= 0) {
        ::fsync(dir);
        ::close(dir);
    }
#endif
}

Mount::DiskFile &Mount::disk_file(const Pending &p) {
    DiskFile &f = disk[p.entry->name];
    if (!f.loaded) {
        f.loaded = true;
        // A line a run of blocks, "first-last", or one block alone (as
        // the lists of the builds that wrote a line per block have them)
        fs::ifstream in(disk_path(p, ".idx").string());
        std::string line;
        while (std::getline(in, line)) {
            char *end = nullptr;
            const unsigned long first = std::strtoul(line.c_str(), &end, 10);
            if (end == line.c_str())
                continue;
            unsigned long last = first;
            if (*end == '-')
                last = std::strtoul(end + 1, nullptr, 10);
            for (unsigned long i = first; i <= last && i - first < (1u << 24); i++)
                f.blocks.insert(static_cast<std::uint32_t>(i));
        }
    }
    return f;
}

std::uint64_t Mount::block_bytes_of(const Pending &p) const {
    if (!p.file || !is_encrypted(p.file->file.m_info.header.type) || !p.table)
        return 1 << 20;
    const auto header = p.table->get_header();
    const std::uint64_t per_block = header->get_binTreeNumMaxAvail();
    if (header->get_numSectors() <= per_block)
        return std::max<std::uint64_t>(p.entry->size, 1);
    return per_block * header->get_fileSectorSize();
}

bool Mount::disk_read(const Pending &p, std::uint32_t index, std::uint64_t at, std::vector<std::uint8_t> &out) {
    if (cache_dir.empty())
        return false;
    std::lock_guard lock(disk_mutex);
    if (!disk_file(p).blocks.count(index))
        return false;
    fs::ifstream in(disk_path(p, ".bin").string(), std::ios::binary);
    in.seekg(static_cast<std::streamoff>(at));
    in.read(reinterpret_cast<char *>(out.data()), static_cast<std::streamsize>(out.size()));
    return static_cast<std::size_t>(in.gcount()) == out.size();
}

void Mount::disk_write(const Pending &p, std::uint32_t index, std::uint64_t at, const std::vector<std::uint8_t> &data) {
    if (cache_dir.empty())
        return;
    std::lock_guard lock(disk_mutex);
    DiskFile &f = disk_file(p);
    if (f.blocks.count(index))
        return;
    const fs::path bin = disk_path(p, ".bin");
    boost::system::error_code ec;
    if (!fs::exists(bin, ec)) {
        { fs::ofstream create(bin.string(), std::ios::binary); }
        mark_sparse(bin);
        f.sparse_checked = true;
    } else if (!f.sparse_checked) {
        // a cache of an earlier run: sparse again, its unlisted parts released
        f.sparse_checked = true;
        if (mark_sparse(bin)) {
            const std::uint64_t bytes = block_bytes_of(p);
            const std::uint64_t size = fs::file_size(bin, ec);
            std::vector<std::pair<std::uint64_t, std::uint64_t>> kept;
            for (const std::uint32_t block : f.blocks)
                kept.emplace_back(std::uint64_t(block) * bytes, std::min<std::uint64_t>(std::uint64_t(block + 1) * bytes, p.entry->size));
            if (!ec)
                release_gaps(bin, size, kept);
            lr_log(RETRO_LOG_INFO, "PKG: cache of %s sparse, %zu blocks kept\n", p.entry->name.c_str(), f.blocks.size());
        }
    }
    {
        fs::fstream out(bin.string(), std::ios::binary | std::ios::in | std::ios::out);
        if (!out)
            return;
        out.seekp(static_cast<std::streamoff>(at));
        out.write(reinterpret_cast<const char *>(data.data()), static_cast<std::streamsize>(data.size()));
        if (!out)
            return;
    }
    f.blocks.insert(index);
    f.dirty = true;
}

void Mount::crypt_keys(const Pending &p, CryptEngineData &data, derive_keys_ctx &drv) {
    const sce_ng_pfs_header_t &ngpfs = files_db->get_header();
    const auto header = p.table->get_header();
    memset(&data, 0, sizeof(data));
    data.klicensee = klicensee;
    data.files_salt = ngpfs.files_salt;
    data.icv_salt = p.table->get_icv_salt();
    data.mode_index = img_spec_to_mode_index(ngpfs.image_spec);
    data.crypto_engine_flag = img_spec_to_crypto_engine_flag(ngpfs.image_spec) | CRYPTO_ENGINE_THROW_ERROR;
    data.key_id = ngpfs.key_id;
    data.fs_attr = p.file->file.m_info.get_original_type();
    data.block_size = header->get_fileSectorSize();
    memset(&drv, 0, sizeof(drv));
    drv.db_type = settings_to_db_type(data.mode_index, data.fs_attr);
    drv.icv_version = header->get_version();
    if (is_gamedata(data.mode_index) && has_dbseed(drv.db_type, drv.icv_version))
        memcpy(drv.dbseed, header->get_dbseed(), 0x14);
    setup_crypt_packet_keys(ops(), keygen(), &data, &drv);
}

// Collects a merkle tree's leaves (as PfsFile.cpp's collect_leaf)
int collect_leaf_node(std::shared_ptr<merkle_tree_node<icv>> node, void *ctx) {
    if (node->isLeaf())
        static_cast<std::vector<std::shared_ptr<merkle_tree_node<icv>>> *>(ctx)->push_back(node);
    return 0;
}

// What PfsFile::decrypt_icv_file does, with the file read out of the PKG into
// memory rather than from disk: an icv file has its sectors' hashes in one
// signature page, so it is a few sectors at most (psvpfstools refuses one with
// more), and those hashes are the leaves of a merkle tree, put back into the
// order of the sectors here
bool Mount::materialize(Pending &p) {
    std::vector<std::uint8_t> data(static_cast<std::size_t>(p.entry->size));
    if (!source->read(p.entry->offset, data.data(), data.size()))
        return false;
    std::size_t length = data.size();
    if (p.file && is_encrypted(p.file->file.m_info.header.type)) {
        if (!p.table || p.table->m_blocks.empty())
            return false;
        const auto header = p.table->get_header();
        if (header->get_numHashes() > header->get_binTreeNumMaxAvail())
            return false;
        CryptEngineData keys;
        derive_keys_ctx drv;
        crypt_keys(p, keys, drv);
        const std::uint32_t sector_size = header->get_fileSectorSize();
        std::uint32_t tail = static_cast<std::uint32_t>(data.size() % sector_size);
        if (tail == 0)
            tail = sector_size;

        sig_tbl_t &block = p.table->m_blocks.front();
        const std::uint32_t sig_size = block.get_header()->get_sigSize();
        std::vector<std::uint8_t> signatures;
        const bool unicv = db_type_to_is_unicv(drv.db_type);
        if (unicv) {
            for (const auto &sig : block.m_signatures)
                signatures.insert(signatures.end(), sig.m_data.begin(), sig.m_data.begin() + sig_size);
        } else {
            std::shared_ptr<merkle_tree<icv>> tree = generate_merkle_tree<icv>(header->get_numSectors());
            index_merkle_tree(tree);
            std::vector<std::shared_ptr<merkle_tree_node<icv>>> leaves;
            walk_tree(tree, collect_leaf_node, &leaves);
            if (tree->nLeaves != leaves.size())
                return false;
            std::map<std::uint32_t, const icv *> by_sector;
            for (std::uint32_t i = tree->nNodes - tree->nLeaves, j = 0; i < block.m_signatures.size() && j < leaves.size(); i++, j++)
                by_sector.emplace(leaves[j]->m_index, &block.m_signatures[i]);
            for (const auto &[sector, sig] : by_sector)
                signatures.insert(signatures.end(), sig->m_data.begin(), sig->m_data.begin() + sig_size);
        }

        CryptEngineSubctx sub;
        memset(&sub, 0, sizeof(sub));
        sub.opt_code = CRYPT_ENGINE_READ;
        sub.data = &keys;
        sub.nBlocks = unicv ? block.get_header()->get_nSignatures() : header->get_numSectors();
        sub.sector_base = 0;
        sub.tail_size = tail;
        sub.signature_table = signatures.data();
        sub.work_buffer0 = data.data();
        sub.work_buffer1 = data.data();
        CryptEngineWorkCtx work;
        work.subctx = &sub;
        work.error = 0;
        try {
            pfs_decrypt(ops(), keygen(), &work);
        } catch (const std::exception &e) {
            lr_log(RETRO_LOG_ERROR, "PKG: %s: %s\n", p.entry->name.c_str(), e.what());
            return false;
        }
        if (work.error < 0)
            return false;
        // the PFS pads an icv file to a whole sector; files.db has its size
        length = static_cast<std::size_t>(std::min<std::uint64_t>(p.file->file.m_info.header.size, data.size()));
    }
    const fs::path host = app_host / p.entry->name;
    place_on_disk(host);
    const fs::path part = fs_utils::path_concat(host, ".part");
    {
        fs::ofstream out(part, std::ios::binary | std::ios::trunc);
        out.write(reinterpret_cast<const char *>(data.data()), static_cast<std::streamsize>(length));
        if (!out)
            return false;
    }
    boost::system::error_code ec;
    fs::rename(part, host, ec);
    return !ec;
}

bool Mount::stream_to_place(const Pending &p) {
    const fs::path host = app_host / p.entry->name;
    place_on_disk(host);
    const fs::path part = fs_utils::path_concat(host, ".part");
    std::uint64_t written = 0;
    {
        fs::ofstream out(part, std::ios::binary | std::ios::trunc);
        std::vector<std::uint8_t> block;
        for (std::uint32_t index = 0; out && decrypt_block(p, index, block); index++) {
            out.write(reinterpret_cast<const char *>(block.data()), static_cast<std::streamsize>(block.size()));
            written += block.size();
        }
        if (!out)
            written = 0;
    }
    boost::system::error_code ec;
    if (written != p.entry->size) {
        fs::remove(part, ec);
        return false;
    }
    fs::rename(part, host, ec);
    return !ec;
}

bool Mount::streamable(const Pending &p) const {
    if (!p.file || !is_encrypted(p.file->file.m_info.header.type))
        return true;
    if (!p.table)
        return false;
    const sce_ng_pfs_header_t &ngpfs = files_db->get_header();
    const auto mode_index = img_spec_to_mode_index(ngpfs.image_spec);
    const auto db_type = settings_to_db_type(mode_index, p.file->file.m_info.get_original_type());
    return db_type_to_is_unicv(db_type);
}

// What PfsFile::decrypt_unicv_file does for each block of a file, for one
// block: block `index` covers sectors index * binTreeNumMaxAvail on, has its
// own signature table, and the last one may end in a part sector
bool Mount::decrypt_block(const Pending &p, std::uint32_t index, std::vector<std::uint8_t> &out) {
    const std::uint64_t size = p.entry->size;
    if (!p.file || !is_encrypted(p.file->file.m_info.header.type)) {
        // The PKG's bytes are the file; blocks of 1 MB
        const std::uint64_t at = std::uint64_t(index) << 20;
        if (at >= size)
            return false;
        out.resize(static_cast<std::size_t>(std::min<std::uint64_t>(1 << 20, size - at)));
        if (disk_read(p, index, at, out))
            return true;
        if (!source->read(p.entry->offset + at, out.data(), out.size()))
            return false;
        disk_write(p, index, at, out);
        return true;
    }
    const auto header = p.table->get_header();
    const std::uint64_t sector_size = header->get_fileSectorSize();
    const std::uint64_t per_block = header->get_binTreeNumMaxAvail();
    const std::uint64_t block_bytes = per_block * sector_size;
    const bool single = header->get_numSectors() <= per_block;
    const std::uint64_t at = single ? 0 : index * block_bytes;
    if (at >= size || (single && index != 0) || index >= p.table->m_blocks.size())
        return false;
    const std::uint64_t length = single ? size : std::min(block_bytes, size - at);
    out.resize(static_cast<std::size_t>(length));
    if (disk_read(p, index, at, out))
        return true;
    if (!source->read(p.entry->offset + at, out.data(), out.size()))
        return false;
    std::uint32_t tail = static_cast<std::uint32_t>(length % sector_size);
    if (tail == 0)
        tail = static_cast<std::uint32_t>(sector_size);

    // PfsFile::init_crypt_ctx for a unicv file
    sig_tbl_t &block = p.table->m_blocks[index];
    CryptEngineData data;
    derive_keys_ctx drv;
    crypt_keys(p, data, drv);

    std::vector<std::uint8_t> signatures(block.m_signatures.size() * block.get_header()->get_sigSize());
    std::size_t sig_at = 0;
    for (const auto &sig : block.m_signatures) {
        memcpy(signatures.data() + sig_at, sig.m_data.data(), block.get_header()->get_sigSize());
        sig_at += block.get_header()->get_sigSize();
    }
    CryptEngineSubctx sub;
    memset(&sub, 0, sizeof(sub));
    sub.opt_code = CRYPT_ENGINE_READ;
    sub.data = &data;
    sub.nBlocks = block.get_header()->get_nSignatures();
    sub.sector_base = static_cast<std::uint32_t>(single ? 0 : index * per_block);
    sub.tail_size = tail;
    sub.signature_table = signatures.data();
    sub.work_buffer0 = out.data();
    sub.work_buffer1 = out.data();
    CryptEngineWorkCtx work;
    work.subctx = &sub;
    work.error = 0;
    try {
        pfs_decrypt(ops(), keygen(), &work);
    } catch (const std::exception &e) {
        lr_log(RETRO_LOG_ERROR, "PKG: %s, block %u: %s\n", p.entry->name.c_str(), index, e.what());
        return false;
    }
    if (work.error < 0)
        return false;
    disk_write(p, index, at, out);
    return true;
}

// A pending file read straight out of the PKG: what FileStats reads through
// in place of the file on disk (open_file_hook), decrypting the blocks it is
// asked for and keeping the last few. Holds the mount, so a file the game
// still has open outlives unmount().
struct Stream final : ServedFile {
    std::shared_ptr<Mount> mount;
    Mount::Pending pending;
    std::uint64_t position = 0;
    std::uint64_t block_bytes = 0;
    struct Cached {
        std::uint32_t index;
        BlockCache::Data data;
    };
    std::vector<Cached> cache; // most recent last

    const std::vector<std::uint8_t> *block(std::uint32_t index) {
        for (std::size_t i = 0; i < cache.size(); i++) {
            if (cache[i].index == index) {
                if (i + 1 != cache.size())
                    std::rotate(cache.begin() + i, cache.begin() + i + 1, cache.end());
                return cache.back().data.get();
            }
        }
        // decrypted already, for this file opened before or another handle on it
        BlockCache::Data data = s_block_cache.get(mount->cache_id, pending.entry, index);
        if (!data) {
            auto decrypted = std::make_shared<std::vector<std::uint8_t>>();
            {
                std::lock_guard lock(mount->mutex);
                if (!mount->decrypt_block(pending, index, *decrypted))
                    return nullptr;
            }
            data = std::move(decrypted);
            s_block_cache.put(mount->cache_id, pending.entry, index, data);
        }
        if (cache.size() >= 4)
            cache.erase(cache.begin());
        cache.push_back(Cached{ index, std::move(data) });
        return cache.back().data.get();
    }

    std::int64_t read(void *data, std::size_t size) override {
        char *buf = static_cast<char *>(data);
        const std::uint64_t file_size = pending.entry->size;
        std::size_t done = 0;
        while (done < size && position < file_size) {
            const std::uint32_t index = static_cast<std::uint32_t>(position / block_bytes);
            const std::vector<std::uint8_t> *bytes = block(index);
            if (!bytes)
                return done ? static_cast<std::int64_t>(done) : -1;
            const std::uint64_t in_block = position - std::uint64_t(index) * block_bytes;
            if (in_block >= bytes->size())
                break;
            const std::size_t n = static_cast<std::size_t>(std::min<std::uint64_t>(size - done, bytes->size() - in_block));
            memcpy(buf + done, bytes->data() + in_block, n);
            done += n;
            position += n;
        }
        return static_cast<std::int64_t>(done);
    }

    std::int64_t seek(std::int64_t offset, int whence) override {
        const std::int64_t base = whence == SEEK_SET ? 0
            : whence == SEEK_CUR                     ? static_cast<std::int64_t>(position)
                                                     : static_cast<std::int64_t>(pending.entry->size);
        if (base + offset < 0)
            return -1;
        position = static_cast<std::uint64_t>(base + offset);
        return static_cast<std::int64_t>(position);
    }
};

// An update's file in ux0/patch, served for the game's placeholder
struct PlainFile final : ServedFile {
    FILE *file = nullptr;
    ~PlainFile() override {
        if (file)
            fclose(file);
    }
    std::int64_t read(void *data, std::size_t size) override {
        const std::size_t n = fread(data, 1, size, file);
        return n == 0 && ferror(file) ? -1 : static_cast<std::int64_t>(n);
    }
    std::int64_t seek(std::int64_t offset, int whence) override {
        // seek_file is SEEK_SET only
#ifdef _WIN32
        if (_fseeki64(file, offset, whence) != 0)
            return -1;
        return _ftelli64(file);
#else
        if (fseeko(file, static_cast<off_t>(offset), whence) != 0)
            return -1;
        return static_cast<std::int64_t>(ftello(file));
#endif
    }
};

std::shared_ptr<ServedFile> make_stream(const std::shared_ptr<Mount> &m, const Mount::Pending &pending) {
    auto s = std::make_shared<Stream>();
    s->mount = m;
    s->pending = pending;
    if (!s->pending.file || !is_encrypted(s->pending.file->file.m_info.header.type))
        s->block_bytes = 1 << 20;
    else {
        const auto header = s->pending.table->get_header();
        s->block_bytes = header->get_numSectors() <= header->get_binTreeNumMaxAvail()
            ? std::max<std::uint64_t>(s->pending.entry->size, 1)
            : std::uint64_t(header->get_binTreeNumMaxAvail()) * header->get_fileSectorSize();
    }
    return s;
}

// The update layer whose not yet decrypted file a redirect points to
std::shared_ptr<Mount> layer_pending(const std::string &key) {
    return with_pending(s_layers, key);
}

// An update layer's file decrypted in full where its layer laid it out
void materialize_in_layer(const fs::path &target) {
    const std::string key = upper(target.lexically_normal().generic_string());
    std::shared_ptr<Mount> layer = layer_pending(key);
    if (!layer)
        return;
    std::lock_guard lock(layer->mutex);
    auto it = layer->pending.find(key);
    if (it == layer->pending.end())
        return;
    Mount::Pending p = it->second;
    layer->pending.erase(it);
    if (!layer->materialize(p))
        lr_log(RETRO_LOG_ERROR, "PKG: could not decrypt the update's %s\n", p.entry->name.c_str());
}

// A file opened to write, or read whole (read_file): the update's copy put in
// the placeholder's place, and no longer redirected
bool Mount::take_redirect(const std::string &key, const fs::path &host) {
    auto it = redirects.find(key);
    if (it == redirects.end())
        return false;
    const fs::path target = it->second;
    redirects.erase(it);
    materialize_in_layer(target);
    place_on_disk(host);
    boost::system::error_code ec;
    fs::copy_file(target, host, fs::copy_options::overwrite_existing, ec);
    return true;
}

// open_file_hook: a pending file opened to read is served out of its source
std::shared_ptr<ServedFile> on_open_file(const fs::path &host, int open_mode) {
    std::shared_ptr<Mount> m = s_mount;
    if (!m || can_write(open_mode))
        return nullptr;
    std::lock_guard lock(m->mutex);
    const std::string key = upper(host.lexically_normal().generic_string());
    if (auto r = m->redirects.find(key); r != m->redirects.end()) {
        // An update's file: out of the update's PKG while it is not decrypted,
        // from where it lies once it is
        const fs::path target = r->second;
        const std::string target_key = upper(target.lexically_normal().generic_string());
        if (std::shared_ptr<Mount> layer = layer_pending(target_key)) {
            std::lock_guard layer_lock(layer->mutex);
            auto lp = layer->pending.find(target_key);
            if (lp != layer->pending.end() && layer->streamable(lp->second))
                return make_stream(layer, lp->second);
        }
        materialize_in_layer(target);
        auto f = std::make_shared<PlainFile>();
        f->file = FOPEN(target.c_str(), "rb");
        return f->file ? f : nullptr;
    }
    auto it = m->pending.find(key);
    if (it != m->pending.end())
        return m->streamable(it->second) ? make_stream(m, it->second) : nullptr;
    if (std::shared_ptr<Mount> dlc = dlc_pending(key)) {
        std::lock_guard dlc_lock(dlc->mutex);
        auto d = dlc->pending.find(key);
        if (d != dlc->pending.end() && dlc->streamable(d->second))
            return make_stream(dlc, d->second);
    }
    return nullptr;
}

// A DLC's file decrypted in full where it lies
void materialize_dlc(const std::string &key) {
    std::shared_ptr<Mount> dlc = dlc_pending(key);
    if (!dlc)
        return;
    std::lock_guard lock(dlc->mutex);
    auto it = dlc->pending.find(key);
    if (it == dlc->pending.end())
        return;
    Mount::Pending p = it->second;
    dlc->pending.erase(it);
    if (!dlc->materialize(p))
        lr_log(RETRO_LOG_ERROR, "PKG: could not decrypt the DLC's %s\n", p.entry->name.c_str());
}

void on_host_file(const fs::path &host) {
    Mount *m = s_mount.get();
    if (!m)
        return;
    std::lock_guard lock(m->mutex);
    const std::string key = upper(host.lexically_normal().generic_string());
    if (m->take_redirect(key, host))
        return;
    auto it = m->pending.find(key);
    if (it == m->pending.end()) {
        materialize_dlc(key);
        return;
    }
    Mount::Pending p = it->second;
    m->pending.erase(it);
    if (m->materialize(p))
        lr_log(RETRO_LOG_DEBUG, "PKG: decrypted %s on first read\n", p.entry->name.c_str());
    else
        lr_log(RETRO_LOG_ERROR, "PKG: could not decrypt %s\n", p.entry->name.c_str());
}

// host_open_hook: a file opened to write, or one that cannot be read out of
// the PKG as it goes, is decrypted whole first, as before
void on_host_open(const fs::path &host, int open_mode) {
    Mount *m = s_mount.get();
    if (!m)
        return;
    {
        std::lock_guard lock(m->mutex);
        const std::string key = upper(host.lexically_normal().generic_string());
        if (m->redirects.count(key)) {
            if (can_write(open_mode))
                m->take_redirect(key, host);
            return;
        }
        auto it = m->pending.find(key);
        if (it == m->pending.end()) {
            if (std::shared_ptr<Mount> dlc = dlc_pending(key)) {
                bool stream = false;
                {
                    std::lock_guard dlc_lock(dlc->mutex);
                    auto d = dlc->pending.find(key);
                    stream = d != dlc->pending.end() && !can_write(open_mode) && dlc->streamable(d->second);
                }
                if (!stream)
                    materialize_dlc(key);
            }
            return;
        }
        if (!can_write(open_mode) && m->streamable(it->second))
            return;
    }
    on_host_file(host);
}

// Which file each unicv.db table is, as psvpfstools' bruteforce_map finds it -
// the HMAC of a file's first sector against the table's first signature - but
// with the first sectors read out of the PKG into memory rather than from the
// files on disk
bool map_by_first_sector(Mount &m, const std::vector<const Source::Entry *> &candidates, std::uint64_t sector,
    std::map<std::uint32_t, sce_junction> &map) {
    const sce_ng_pfs_header_t &ngpfs = m.files_db->get_header();
    std::vector<std::pair<const Source::Entry *, std::vector<std::uint8_t>>> firsts;
    for (const Source::Entry *e : candidates) {
        if (e->size == 0)
            continue;
        std::vector<std::uint8_t> data(static_cast<std::size_t>(std::min(sector, e->size)));
        if (!m.source->read(e->offset, data.data(), data.size()))
            return false;
        firsts.emplace_back(e, std::move(data));
    }
    for (const auto &t : m.unicv_db->get_idatabase()->m_tables) {
        if (t->get_header()->get_numSectors() == 0)
            continue;
        unsigned char secret[0x14];
        scePfsUtilGetSecret(m.cryptops, m.f00d, secret, m.klicensee, ngpfs.files_salt,
            img_spec_to_crypto_engine_flag(ngpfs.image_spec), t->get_icv_salt(), 0);
        // the sector number, 0, is the salt
        unsigned char key[0x14];
        int sector_salt = 0;
        m.cryptops->hmac_sha1(reinterpret_cast<unsigned char *>(&sector_salt), key, 4, secret, 0x14);
        const unsigned char *zero_sector = t->m_blocks.front().m_signatures.front().m_data.data();
        auto it = firsts.begin();
        for (; it != firsts.end(); ++it) {
            unsigned char signature[0x14];
            m.cryptops->hmac_sha1(it->second.data(), signature, static_cast<int>(it->second.size()), key, 0x14);
            if (memcmp(signature, zero_sector, 0x14) == 0)
                break;
        }
        if (it == firsts.end()) {
            m.log << "No file for unicv.db table " << std::hex << t->get_icv_salt() << std::endl;
            return false;
        }
        const psvpfs::path real((m.app_host / it->first->name).lexically_normal().native());
        sce_junction junction(real);
        junction.link_to_real(real);
        map.emplace(t->get_icv_salt(), junction);
        firsts.erase(it);
    }
    return true;
}

// The files the game starts with, decrypted into their place before it starts,
// on several threads: each file is read out of the source (one at a time, the
// source's lock) and decrypted on its own thread with its own crypto. Taken out
// of pending; false, with error saying which, when one cannot be.
bool decrypt_at_start(Mount &m, const fs::path &app_dir, const std::vector<const Source::Entry *> &at_start, std::string &error) {
    if (at_start.empty())
        return true;
    const auto started = std::chrono::steady_clock::now();
    std::vector<Mount::Pending> work;
    work.reserve(at_start.size());
    std::uint64_t bytes = 0;
    for (const Source::Entry *e : at_start) {
        const std::string key = key_of(app_dir, e->name);
        work.push_back(m.pending[key]);
        m.pending.erase(key);
        bytes += e->size;
    }
    const unsigned threads = static_cast<unsigned>(std::min<std::size_t>(
        std::clamp(std::thread::hardware_concurrency(), 1u, 6u), work.size()));
    std::atomic<std::size_t> next{ 0 };
    std::atomic<bool> failed{ false };
    std::mutex failed_mutex;
    std::string failed_name;
    const bool has_pfs = m.cryptops != nullptr;
    const auto run = [&] {
        if (has_pfs) {
            t_cryptops = CryptoOperationsFactory::create(CryptoOperationsTypes::openssl);
            t_f00d = F00DKeyEncryptorFactory::create(F00DEncryptorTypes::native, t_cryptops);
        }
        for (std::size_t i; !failed && (i = next++) < work.size();) {
            Mount::Pending &p = work[i];
            if (!(m.streamable(p) ? m.stream_to_place(p) : m.materialize(p))) {
                std::lock_guard lock(failed_mutex);
                if (!failed.exchange(true))
                    failed_name = p.entry->name;
            }
        }
        t_cryptops.reset();
        t_f00d.reset();
    };
    std::vector<std::thread> pool;
    for (unsigned i = 1; i < threads; i++)
        pool.emplace_back(run);
    run();
    for (std::thread &t : pool)
        t.join();
    if (failed) {
        error = "cannot decrypt " + failed_name;
        return false;
    }
    lr_log(RETRO_LOG_INFO, "%s: %zu files (%.1f MiB) of %s decrypted at start in %.0f ms on %u threads\n", m.source->kind(),
        work.size(), bytes / 1048576.0, app_dir.generic_string().c_str(),
        std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - started).count(), threads);
    return true;
}

// A folder kept laid out by an earlier run of the same content (its note,
// read_keep, says so) made a mount again: its files in full are used as they
// are, the rest are placeholders again, and only what the game starts with and
// is not there in full is decrypted. False, with the folder untouched, when it
// cannot be: the caller then lays the content out anew.
bool reuse_kept(Mount &m, const fs::path &app_dir, const fs::path &keep_file, const std::string &id, bool has_pfs, bool unicv_image) {
    const auto started = std::chrono::steady_clock::now();
    // why the folder is laid out anew, in the log: a start that stays slow says why (sco)
    const auto not_kept = [&](const std::string &why) {
        lr_log(RETRO_LOG_INFO, "%s: %s is laid out anew: %s\n", m.source->kind(), app_dir.generic_string().c_str(), why.c_str());
        return false;
    };
    if (has_pfs && !unicv_image)
        return not_kept("an icv.db PFS, whose page mapper reads the first sectors off the disk");
    // (over: files an update or rePatch was laid over last time, which it is
    // again after this: not decrypted at start, only read out of the content if
    // nothing lies over them any more)
    std::set<std::string> real, over;
    std::map<std::uint32_t, std::string> salts;
    boost::system::error_code ec;
    if (!fs::is_directory(app_dir, ec))
        return not_kept("not laid out before");
    if (!read_keep(keep_file, id, real, over, salts))
        return not_kept(fs::exists(keep_file, ec) ? "its note is for another content (" + keep_file.generic_string() + ")"
                                                  : "no note of it (" + keep_file.generic_string() + ")");
    m.app_host = app_dir.lexically_normal();
    m.app_dir = psvpfs::path(m.app_host.native());
    m.note_on_disk(m.app_host);
    // what was there in full, by lower-case name: with virtual_files, any
    // other file of the content on the disk is an old placeholder or a file
    // whose decrypting a crash cut short, and goes
    std::set<std::string> real_lower;
    for (const std::string &name : real)
        real_lower.insert(string_utils::tolower(fs::path(name).lexically_normal().generic_string()));

    // What an update or rePatch laid over the folder that the content itself
    // does not have (an update's sce_sys/changeinfo, say) goes before files.db
    // is read, which fails on a file it does not list ("Mismatch in number of
    // files + directories"); laying them over again after puts it back
    {
        std::set<std::string> own;
        for (const auto &e : m.source->entries()) {
            for (fs::path at(e.name); !at.empty(); at = at.parent_path())
                own.insert(string_utils::tolower(at.lexically_normal().generic_string()));
        }
        std::vector<fs::path> extra;
        for (fs::recursive_directory_iterator it(app_dir, ec), end; !ec && it != end; it.increment(ec)) {
            const std::string rel = string_utils::tolower(it->path().lexically_relative(app_dir).lexically_normal().generic_string());
            if (!own.contains(rel) || (m.virtual_files && !real_lower.contains(rel) && fs::is_regular_file(it->path(), ec))) {
                extra.push_back(it->path());
                if (fs::is_directory(it->path(), ec))
                    it.disable_recursion_pending();
            }
        }
        ec.clear();
        for (const fs::path &path : extra)
            fs::remove_all(path, ec);
    }

    std::vector<const Source::Entry *> rest, at_start;
    unsigned kept = 0;
    for (const auto &e : m.source->entries()) {
        const fs::path host = app_dir / e.name;
        if (m.virtual_files)
            m.add_virtual(host, e.directory);
        if (e.directory) {
            if (!m.virtual_files)
                fs::create_directories(host, ec);
            continue;
        }
        const std::string name = string_utils::tolower(e.name);
        if (real.contains(e.name) && in_full(host, e.size)) {
            m.note_on_disk(host);
            kept++;
            continue;
        }
        // the PFS metadata is needed whole to mount the rest
        if (name.starts_with("sce_pfs/"))
            return not_kept(e.name + " not there in full");
        if (!m.virtual_files)
            fs::create_directories(host.parent_path(), ec);
        const bool start = at_start_entry(name, e.size) && !over.contains(e.name);
        // unencrypted, what the game starts with is written as it is (as build_from does)
        if (!has_pfs && start) {
            m.place_on_disk(host);
            if (!m.source->write_entry(e, host, e.size))
                return not_kept("cannot write " + e.name);
            kept++;
            continue;
        }
        // a placeholder is an empty file: one there already is left as it is
        // (none with virtual_files)
        if (!m.virtual_files && !(fs::is_regular_file(host, ec) && fs::file_size(host, ec) == 0 && !ec) && !m.source->write_entry(e, host, 0))
            return not_kept("cannot write " + e.name);
        rest.push_back(&e);
        if (start)
            at_start.push_back(&e);
    }

    if (has_pfs) {
        m.cryptops = CryptoOperationsFactory::create(CryptoOperationsTypes::openssl);
        m.f00d = F00DKeyEncryptorFactory::create(F00DEncryptorTypes::native, m.cryptops);
        m.unicv_db = std::make_unique<UnicvDbParser>(m.app_dir, m.log);
        if (m.unicv_db->parse() < 0)
            return not_kept("cannot read its unicv.db");
        // (the files that are not on the disk listed for it out of the source)
        PfsListing listing(m);
        m.files_db = std::make_unique<FilesDbParser>(m.cryptops, m.f00d, m.log, m.klicensee, m.app_dir);
        if (m.files_db->parse() < 0) {
            // psvpfstools says why in its log: the last lines of it
            const std::string said = m.log.str();
            return not_kept("cannot read its files.db: " + said.substr(said.size() > 600 ? said.size() - 600 : 0));
        }
        std::map<std::string, const sce_ng_pfs_file_t *> files;
        for (const auto &f : m.files_db->get_files())
            files[upper(f.path().get_value().lexically_normal().generic_string())] = &f;
        std::map<std::string, const Source::Entry *> entries;
        for (const auto &e : m.source->entries())
            if (!e.directory)
                entries[key_of(app_dir, e.name)] = &e;
        std::set<const Source::Entry *> waiting(rest.begin(), rest.end());
        for (const auto &t : m.unicv_db->get_idatabase()->m_tables) {
            if (t->get_header()->get_numSectors() == 0)
                continue;
            // a table build_from found no file for has no map line either: skipped as there
            const auto salt = salts.find(t->get_icv_salt());
            if (salt == salts.end())
                continue;
            const std::string key = key_of(app_dir, salt->second);
            const auto file = files.find(key);
            const auto entry = entries.find(key);
            if (file == files.end() || entry == entries.end())
                continue;
            m.salt_names[t->get_icv_salt()] = salt->second;
            if (!waiting.contains(entry->second))
                continue;
            Mount::Pending p;
            p.entry = entry->second;
            p.file = file->second;
            p.table = t;
            m.pending[key] = p;
        }
    }
    for (const Source::Entry *e : rest) {
        const std::string key = key_of(app_dir, e->name);
        if (!m.pending.contains(key)) {
            Mount::Pending p;
            p.entry = e;
            m.pending[key] = p;
        }
    }
    if (std::string failed; !decrypt_at_start(m, app_dir, at_start, failed))
        return not_kept(failed);
    // the time of each part of a start, for the log: opening the source, and checking what was kept
    lr_log(RETRO_LOG_INFO, "%s: kept from the last run in %s: %u files used as they are, %zu decrypted at start (opened in %.0f ms, checked in %.0f ms)\n",
        m.source->kind(), app_dir.generic_string().c_str(), kept, at_start.size(), m.source->open_ms,
        std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - started).count());
    return true;
}

// A content's folder (app_dir) laid out from a source: its PFS metadata and
// what is needed at start written, the rest placeholders of their size read
// out of the source as the game goes. A source with no PFS (an unencrypted
// VPK/ZIP or folder) has its files as they are. cache_name names its
// Persistent Cache folder, and source_id tells this source's cache from
// another's under the same name. For an install (for_install) there is no
// cache, only the PFS metadata is written out in full, and install() decrypts
// every other file straight out of the source afterwards.
std::shared_ptr<Mount> build_from(std::unique_ptr<Source> source, const std::string &source_id, const fs::path &app_dir,
    const std::string &zrif, const std::string &cache_name, std::string &error, bool for_install, bool lay_virtual = false) {
    const auto started = std::chrono::steady_clock::now();
    auto m = std::make_shared<Mount>();
    m->source = std::move(source);

    boost::system::error_code ec;
    const bool has_pfs = std::any_of(m->source->entries().begin(), m->source->entries().end(),
        [](const Source::Entry &e) { return string_utils::tolower(e.name).starts_with("sce_pfs/"); });
    if (has_pfs) {
        const auto lic = decode_license_np(zrif);
        if (!lic) {
            error = "no license (zRIF) for the game";
            return nullptr;
        }
        memcpy(m->klicensee, lic->key, sizeof(m->klicensee));
    }

    // Persistent Cache: set before anything is decrypted, so that the files the game starts
    // with are read out of it too on the next run (sco8487)
    if (!for_install && !s_cache_root.empty()) {
        // Kept across sessions for this source only: another file under the same
        // name (a re-dump) starts the cache over
        m->cache_dir = s_cache_root / cache_name;
        const fs::path id_file = m->cache_dir / "pkg.id";
        const std::string id = source_id + " " + std::to_string(m->source->entries().size());
        std::string had;
        {
            fs::ifstream in(id_file.string());
            std::getline(in, had);
        }
        if (had != id) {
            fs::remove_all(m->cache_dir, ec);
            fs::create_directories(m->cache_dir, ec);
            fs::ofstream out(id_file.string());
            out << id << "\n";
        }
        lr_log(RETRO_LOG_INFO, "PKG: persistent cache in %s\n", m->cache_dir.string().c_str());
    }

    // Room for all of it that is not in the cache yet, the worst case, in both modes, or
    // the game is not started, as an install is not (sco8487): Run Without Installing
    // fills its placeholders in app_dir as the game reads them, the cache keeps them too
    if (!for_install) {
        std::uint64_t total = 0, cached = 0;
        for (const auto &e : m->source->entries())
            total += e.size;
        if (!m->cache_dir.empty()) {
            for (fs::directory_iterator it(m->cache_dir, ec), end; !ec && it != end; it.increment(ec))
                cached += fs::file_size(it->path(), ec);
        }
        const fs::path where = m->cache_dir.empty() ? app_dir.parent_path() : s_cache_root;
        fs::create_directories(where, ec);
        const fs::space_info space = fs::space(where, ec);
        if (!ec && total > cached && space.available < total - cached) {
            error = fmt::format("{} {:.1f} GiB needed, {:.1f} GiB free", NO_ROOM, (total - cached) / 1073741824.0,
                space.available / 1073741824.0);
            return nullptr;
        }
    }

    // A PFS with one hash per block (unicv.db, as every game's has) has its
    // files told apart here, by their first sectors read out of the PKG
    // (map_by_first_sector), so nothing of them is written before it is
    // decrypted. One with icv.db goes to psvpfstools' page mapper, which reads
    // the first sectors from disk.
    const bool unicv_image = std::any_of(m->source->entries().begin(), m->source->entries().end(),
        [](const Source::Entry &e) { return string_utils::tolower(e.name) == "sce_pfs/unicv.db"; });
    // The files of a game, its update or rePatch read out of the game's VPK/ZIP,
    // or a DLC, read where they lie, have nothing on the disk; an icv.db PFS's
    // page mapper reads them there, and reAddcont is looked in on the disk (the
    // addcont overlays)
    m->virtual_files = lay_virtual && !for_install && (!has_pfs || unicv_image);

    // Laid out already by a run of the same content: used as it is
    if (!for_install && !s_keep_root.empty()) {
        m->keep_file = keep_path(app_dir);
        // a folder laid out with placeholders is laid out anew, once, without
        m->keep_id = keep_id_of(*m->source, source_id, zrif) + (m->virtual_files ? " virtual" : "");
        if (reuse_kept(*m, app_dir, m->keep_file, m->keep_id, has_pfs, unicv_image)) {
            save_keep(*m);
            return m;
        }
        m->pending.clear();
        m->salt_names.clear();
        m->folders.clear();
        m->on_disk.clear();
    }

    fs::remove_all(app_dir, ec);
    fs::create_directories(app_dir);
    m->app_host = app_dir.lexically_normal();
    m->app_dir = psvpfs::path(m->app_host.native());
    m->note_on_disk(m->app_host);

    // Directories, and the PFS metadata in full: it is needed to mount the
    // rest. The files read before or as the game starts are decrypted once the
    // PFS is mounted (for an icv.db PFS they are written out in full first).
    // The game's other files and folders are only noted (virtual_files).
    std::vector<const Source::Entry *> rest, at_start;
    for (const auto &e : m->source->entries()) {
        const fs::path host = app_dir / e.name;
        if (m->virtual_files)
            m->add_virtual(host, e.directory);
        if (e.directory) {
            if (!m->virtual_files)
                fs::create_directories(host);
            continue;
        }
        if (!m->virtual_files)
            fs::create_directories(host.parent_path());
        const std::string name = string_utils::tolower(e.name);
        const bool metadata = name.starts_with("sce_pfs/");
        const bool start = !for_install && !metadata && at_start_entry(name, e.size);
        if (metadata || (start && !unicv_image)) {
            m->place_on_disk(host);
            if (!m->source->write_entry(e, host, e.size)) {
                error = "cannot write " + e.name;
                return nullptr;
            }
        } else {
            rest.push_back(&e);
            if (start)
                at_start.push_back(&e);
        }
    }

    if (!has_pfs) {
        // Unencrypted: each placeholder is read out of the source as it is
        for (const Source::Entry *e : rest) {
            if (!m->virtual_files && !m->source->write_entry(*e, app_dir / e->name, 0)) {
                error = "cannot write " + e->name;
                return nullptr;
            }
            Mount::Pending p;
            p.entry = e;
            m->pending[upper((app_dir / e->name).lexically_normal().generic_string())] = p;
        }
    } else {
        m->cryptops = CryptoOperationsFactory::create(CryptoOperationsTypes::openssl);
        m->f00d = F00DKeyEncryptorFactory::create(F00DEncryptorTypes::native, m->cryptops);
        m->unicv_db = std::make_unique<UnicvDbParser>(m->app_dir, m->log);
        if (m->unicv_db->parse() < 0) {
            error = "cannot read the PFS (unicv.db)";
            return nullptr;
        }

        // The rest as placeholders of their size, which files.db is checked
        // against: holes, no data, for a unicv.db PFS; for an icv.db one the page
        // mapper reads the first sector from each, so that much is written
        std::uint64_t sector = 0;
        for (const auto &t : m->unicv_db->get_idatabase()->m_tables)
            sector = std::max<std::uint64_t>(sector, t->get_header()->get_fileSectorSize());
        if (sector == 0)
            sector = 0x8000;
        for (const Source::Entry *e : rest) {
            if (m->virtual_files)
                break;
            if (!m->source->write_entry(*e, app_dir / e->name, unicv_image ? 0 : std::min(sector, e->size))) {
                error = "cannot write " + e->name;
                return nullptr;
            }
        }

        // (the files that are not on the disk listed for it out of the source)
        PfsListing listing(*m);
        m->files_db = std::make_unique<FilesDbParser>(m->cryptops, m->f00d, m->log, m->klicensee, m->app_dir);
        std::map<std::uint32_t, sce_junction> first_sector_map;
        const std::map<std::uint32_t, sce_junction> *page_map_ptr = &first_sector_map;
        bool mapped = m->files_db->parse() >= 0;
        if (mapped && unicv_image)
            mapped = map_by_first_sector(*m, rest, sector, first_sector_map);
        else if (mapped) {
            m->pages = std::make_unique<PfsPageMapper>(m->cryptops, m->f00d, m->log, m->klicensee, m->app_dir);
            mapped = m->pages->bruteforce_map(m->files_db, m->unicv_db) >= 0;
            page_map_ptr = &m->pages->get_pageMap();
        }
        if (!mapped) {
            lr_log(RETRO_LOG_ERROR, "PKG: PFS mount failed:\n%s\n", m->log.str().c_str());
            error = "cannot mount the PFS (a wrong license?)";
            return nullptr;
        }

        // Which PFS file and table each placeholder is
        std::map<std::string, const sce_ng_pfs_file_t *> files;
        for (const auto &f : m->files_db->get_files())
            files[upper(f.path().get_value().lexically_normal().generic_string())] = &f;
        std::map<std::string, const Source::Entry *> entries;
        for (const auto &e : m->source->entries())
            if (!e.directory)
                entries[upper((app_dir / e.name).lexically_normal().generic_string())] = &e;
        const auto &page_map = *page_map_ptr;
        std::vector<std::string> eager_now;
        for (const auto &t : m->unicv_db->get_idatabase()->m_tables) {
            if (t->get_header()->get_numSectors() == 0)
                continue;
            const auto page = page_map.find(t->get_icv_salt());
            if (page == page_map.end())
                continue;
            const std::string key = upper(page->second.get_value().lexically_normal().generic_string());
            const auto file = files.find(key);
            const auto entry = entries.find(key);
            if (file == files.end() || entry == entries.end())
                continue;
            Mount::Pending p;
            p.entry = entry->second;
            p.file = file->second;
            p.table = t;
            m->pending[key] = p;
            m->salt_names[t->get_icv_salt()] = entry->second->name;
            if (std::find(rest.begin(), rest.end(), entry->second) == rest.end())
                eager_now.push_back(key);
        }

        // An icv.db PFS: the files written in full are still PFS-encrypted, and are
        // decrypted now
        for (const std::string &key : eager_now) {
            Mount::Pending p = m->pending[key];
            m->pending.erase(key);
            if (!m->materialize(p)) {
                error = "cannot decrypt " + p.entry->name;
                return nullptr;
            }
        }
        // Files the PFS lists without data are only what the PKG holds; anything
        // still pending that the PFS did not map is copied as it is
        for (const Source::Entry *e : rest) {
            const std::string key = upper((app_dir / e->name).lexically_normal().generic_string());
            if (!m->pending.contains(key)) {
                Mount::Pending p;
                p.entry = e;
                m->pending[key] = p;
            }
        }
        // A unicv.db PFS: the files the game starts with are decrypted into their
        // place now, each written once (an icv file whole, in memory)
        if (!decrypt_at_start(*m, app_dir, at_start, error))
            return nullptr;
    }

    // and noted, for the next run of the same content
    save_keep(*m);
    if (!for_install)
        lr_log(RETRO_LOG_INFO, "%s: %s laid out in %.0f ms (opened in %.0f ms)\n", m->source->kind(), app_dir.generic_string().c_str(),
            std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - started).count(), m->source->open_ms);
    return m;
}

std::shared_ptr<Mount> build(const fs::path &path, const fs::path &app_dir, const std::string &zrif,
    const std::string &cache_name, std::string &error, bool allow_dlc = false, bool for_install = false, bool lay_virtual = false) {
    auto reader = open_source(path, allow_dlc, error);
    if (!reader)
        return nullptr;
    boost::system::error_code ec;
    const std::string id = std::to_string(fs::file_size(path, ec));
    return build_from(std::move(reader), id, app_dir, zrif, cache_name, error, for_install, lay_virtual);
}

// rel under base with each part spelled as base already has it, whatever
// the case (the Vita's file systems ignore case; a rePatch folder made by hand
// often writes it otherwise): a part base has not is kept as written
fs::path match_case(const fs::path &base, const fs::path &rel) {
    fs::path at = base;
    boost::system::error_code ec;
    for (const fs::path &part : rel) {
        fs::path next = at / part;
        if (!fs::exists(next, ec) && fs::is_directory(at, ec)) {
            const std::string want = string_utils::tolower(part.string());
            for (fs::directory_iterator it(at, ec), end; !ec && it != end; it.increment(ec)) {
                if (string_utils::tolower(it->path().filename().string()) == want) {
                    next = it->path();
                    break;
                }
            }
        }
        at = next;
    }
    return at;
}

// Lays src_dir's files over the game's: an empty placeholder in the game's
// folder (its size given by served_size), its reads redirected to the file in
// src_dir (an update, kept or read out of its own PKG, or a rePatch folder).
// Nothing is copied. Returns the count.
// rel under a virtual game's folder, each part spelled as its source has it
// (match_case, out of Mount::folders rather than the disk)
fs::path match_case_virtual(const Mount &game, const fs::path &rel) {
    fs::path at = game.app_host;
    for (const fs::path &part : rel) {
        const std::string name = part.string();
        if (const auto f = game.folders.find(tree_key(at)); f != game.folders.end()) {
            if (const auto c = f->second.find(upper(name)); c != f->second.end()) {
                at /= c->second.name;
                continue;
            }
        }
        at /= name;
    }
    return at;
}

// One file of an update or rePatch (target) laid over the game's at rel: read
// from there in place of the game's
void overlay_file(Mount &game, const fs::path &rel, const fs::path &target) {
    fs::path to;
    if (game.virtual_files) {
        // nothing on the disk for it: noted, served from where it lies
        to = match_case_virtual(game, rel);
        game.add_virtual(to, false);
    } else {
        boost::system::error_code ec;
        to = match_case(game.app_host, rel);
        fs::create_directories(to.parent_path(), ec);
        // an empty placeholder there already (laid over by the last run, kept)
        // is left as it is: opening hundreds of files again cost seconds (sco)
        if (!(fs::is_regular_file(to, ec) && fs::file_size(to, ec) == 0 && !ec)) {
            fs::ofstream create(to, std::ios::binary | std::ios::trunc);
        }
    }
    const std::string key = upper(to.lexically_normal().generic_string());
    game.pending.erase(key);
    game.redirects[key] = target;
}

// The files of a folder on the disk (ux0/patch, ux0/rePatch) laid over the game
unsigned overlay_dir(Mount &game, const fs::path &src_dir, bool skip_pfs) {
    boost::system::error_code ec;
    unsigned replaced = 0;
    for (fs::recursive_directory_iterator it(src_dir, ec), end; it != end; it.increment(ec)) {
        if (ec)
            break;
        const fs::path rel = it->path().lexically_relative(src_dir);
        const std::string first = string_utils::tolower(rel.begin()->string());
        // Each package's own PFS metadata stays its own
        if (skip_pfs && first == "sce_pfs") {
            if (fs::is_directory(it->path(), ec))
                it.disable_recursion_pending();
            continue;
        }
        if (!fs::is_regular_file(it->path(), ec))
            continue;
        overlay_file(game, rel, it->path());
        replaced++;
    }
    return replaced;
}

// A layer's files laid over the game: out of its source, as most of them are
// not on the disk (virtual_files), or walked there as laid out
unsigned overlay_layer(Mount &game, const Mount &layer, bool skip_pfs) {
    if (!layer.virtual_files)
        return overlay_dir(game, layer.app_host, skip_pfs);
    unsigned replaced = 0;
    for (const auto &e : layer.source->entries()) {
        if (e.directory)
            continue;
        const fs::path rel = fs::path(e.name).lexically_normal();
        if (skip_pfs && string_utils::tolower(rel.begin()->string()) == "sce_pfs")
            continue;
        overlay_file(game, rel, layer.app_host / e.name);
        replaced++;
    }
    return replaced;
}

void start(std::shared_ptr<Mount> m, const fs::path &app_dir);

// rePatch, as on the console: ux0/rePatch/<title id> laid over the game last,
// over its update too, each of its files read in place of the game's
void overlay_repatch(Mount &game) {
    const fs::path dir = game.app_host.parent_path().parent_path() / "rePatch" / game.app_host.filename();
    boost::system::error_code ec;
    if (!fs::is_directory(dir, ec))
        return;
    const unsigned replaced = overlay_dir(game, dir, false);
    lr_log(RETRO_LOG_INFO, "rePatch: %s laid over the game, %u files read from there\n", dir.generic_string().c_str(), replaced);
}

// vfs::host_size_hook: the size of a placeholder, which holds nothing of its
// file on the disk - the entry's in its source, or its redirect's (an update's
// or rePatch's file); none for a file that is on the disk whole
std::optional<std::uint64_t> served_size(const fs::path &host) {
    std::shared_ptr<Mount> m = s_mount;
    if (!m)
        return std::nullopt;
    const std::string key = upper(host.lexically_normal().generic_string());
    fs::path target;
    {
        std::lock_guard lock(m->mutex);
        if (auto r = m->redirects.find(key); r != m->redirects.end())
            target = r->second;
        else if (auto p = m->pending.find(key); p != m->pending.end())
            return p->second.entry ? std::optional<std::uint64_t>(p->second.entry->size) : std::nullopt;
    }
    if (!target.empty()) {
        const std::string target_key = upper(target.lexically_normal().generic_string());
        if (std::shared_ptr<Mount> layer = with_pending(s_layers, target_key)) {
            std::lock_guard lock(layer->mutex);
            if (auto p = layer->pending.find(target_key); p != layer->pending.end() && p->second.entry)
                return p->second.entry->size;
        }
        boost::system::error_code ec;
        const std::uint64_t size = fs::file_size(target, ec);
        return ec ? std::nullopt : std::optional<std::uint64_t>(size);
    }
    if (std::shared_ptr<Mount> dlc = dlc_pending(key)) {
        std::lock_guard lock(dlc->mutex);
        if (auto p = dlc->pending.find(key); p != dlc->pending.end() && p->second.entry)
            return p->second.entry->size;
    }
    return std::nullopt;
}

// The mount with virtual_files a host path (its tree_key) is in: the game's or
// a DLC's laid out in ux0/addcont
std::shared_ptr<Mount> virtual_owner(const std::string &key) {
    const auto in = [&key](const Mount &m) {
        if (!m.virtual_files)
            return false;
        const std::string root = tree_key(m.app_host);
        return key == root || (key.size() > root.size() && key.starts_with(root) && key[root.size()] == '/');
    };
    if (std::shared_ptr<Mount> m = s_mount; m && in(*m))
        return m;
    std::lock_guard lock(s_dlcs_mutex);
    for (const auto &dlc : s_dlcs)
        if (in(*dlc))
            return dlc;
    return nullptr;
}

// vfs::host_stat_hook: a file of the game or a DLC read where it lies, or a
// folder of it, that is not on the disk (virtual_files)
std::optional<vfs::HostEntry> virtual_stat(const fs::path &host) {
    const std::string key = tree_key(host);
    std::shared_ptr<Mount> m = virtual_owner(key);
    if (!m)
        return std::nullopt;
    std::lock_guard lock(m->mutex);
    if (const auto p = m->pending.find(key); p != m->pending.end())
        return vfs::HostEntry{ false, p->second.entry ? p->second.entry->size : 0 };
    // an update's or rePatch's file over the game's: its size
    if (m->redirects.contains(key))
        return vfs::HostEntry{ false, served_size(host).value_or(0) };
    if (!m->folders.contains(key) || m->folder_on_disk(key, host))
        return std::nullopt;
    return vfs::HostEntry{ true, 0 };
}

// vfs::host_list_hook: what of a folder of the game or a DLC is not on the disk
std::vector<std::string> virtual_list(const fs::path &dir) {
    std::vector<std::string> names;
    const std::string key = tree_key(dir);
    std::shared_ptr<Mount> m = virtual_owner(key);
    if (!m)
        return names;
    std::lock_guard lock(m->mutex);
    const auto folder = m->folders.find(key);
    if (folder == m->folders.end())
        return names;
    for (const auto &[upper_name, child] : folder->second) {
        const std::string child_key = key + "/" + upper_name;
        if (child.directory) {
            if (!m->folder_on_disk(child_key, dir / child.name))
                names.push_back(child.name);
        } else if (m->pending.contains(child_key)) {
            names.push_back(child.name);
        } else if (m->redirects.contains(child_key)) {
            // an update's file over one the game has on the disk is listed there
            std::lock_guard disk_lock(m->on_disk_mutex);
            if (!m->on_disk.contains(child_key))
                names.push_back(child.name);
        }
    }
    return names;
}

} // namespace

bool mount(const fs::path &pkg_path, const fs::path &app_dir, const std::string &zrif, std::string &error) {
    unmount();
    {
        // An update's PKG is installed, not run (an update loaded on its own)
        PkgReader probe;
        if (!probe.open(pkg_path, error))
            return false;
        sfo::SfoAppInfo info;
        sfo::get_param_info(info, probe.sfo(), 1);
        if (info.app_category.find("gp") != std::string::npos) {
            error = "an update, not a game";
            return false;
        }
    }
    std::shared_ptr<Mount> m = build(pkg_path, app_dir, zrif, app_dir.filename().string(), error, false, false, true);
    if (!m)
        return false;
    start(std::move(m), app_dir);
    return true;
}

bool mount_folder(const fs::path &dir, const fs::path &app_dir, const std::string &zrif, std::string &error) {
    unmount();
    auto reader = std::make_unique<FolderReader>();
    if (!reader->open(dir, error))
        return false;
    // the folder's file count and size of its entries tell one dump from another under the name
    std::uint64_t total = 0;
    for (const auto &e : reader->entries())
        total += e.size;
    const std::string id = std::to_string(total);
    std::shared_ptr<Mount> m = build_from(std::move(reader), id, app_dir, zrif, app_dir.filename().string(), error, false, true);
    if (!m)
        return false;
    start(std::move(m), app_dir);
    return true;
}

bool mount_archive(const fs::path &archive_path, const std::string &prefix, const fs::path &app_dir,
    const std::string &zrif, std::string &error) {
    unmount();
    auto reader = std::make_unique<ArchiveReader>();
    if (!reader->open(archive_path, prefix, error))
        return false;
    boost::system::error_code ec;
    const std::string id = std::to_string(fs::file_size(archive_path, ec)) + " " + prefix;
    std::shared_ptr<Mount> m = build_from(std::move(reader), id, app_dir, zrif, app_dir.filename().string(), error, false, true);
    if (!m)
        return false;
    start(std::move(m), app_dir);
    return true;
}

namespace {

// The game's folder served from its mount from now on: an update kept for it
// laid over it, and the file system hooks set
void start(std::shared_ptr<Mount> m, const fs::path &app_dir) {
    boost::system::error_code ec;

    // An update kept for this game (ux0/patch/<title id>, see the installer):
    // its files over the game's, and those are no longer read from the PKG
    const fs::path patch_dir = app_dir.parent_path().parent_path() / "patch" / app_dir.filename();
    if (fs::is_directory(patch_dir, ec)) {
        const unsigned replaced = overlay_dir(*m, patch_dir, false);
        lr_log(RETRO_LOG_INFO, "PKG: update from %s laid over the game, %u files read from there\n", patch_dir.generic_string().c_str(), replaced);
    }
    overlay_repatch(*m);

    // And how much of the game that is, by size: what is written out at start
    // against what is read out of the source as the game goes (sco8487). The
    // sizes are the source's own entries, nothing is read for them.
    std::uint64_t total_bytes = 0, pending_bytes = 0;
    for (const auto &e : m->source->entries())
        if (!e.directory)
            total_bytes += e.size;
    for (const auto &p : m->pending)
        pending_bytes += p.second.entry ? p.second.entry->size : 0;
    const std::uint64_t start_bytes = total_bytes - pending_bytes;
    lr_log(RETRO_LOG_INFO, "%s: running without installing, %u of %u files decrypted at start: %.1f MiB of %.1f MiB (%.0f%%), the other %.1f MiB read out of the %s as the game goes\n",
        m->source->kind(), static_cast<unsigned>(m->source->entries().size() - m->pending.size()), static_cast<unsigned>(m->source->entries().size()),
        start_bytes / 1048576.0, total_bytes / 1048576.0, total_bytes ? 100.0 * start_bytes / total_bytes : 0.0,
        pending_bytes / 1048576.0, m->source->kind());
    s_mount = std::move(m);
    vfs::host_file_hook = on_host_file;
    vfs::host_open_hook = on_host_open;
    vfs::host_size_hook = served_size;
    vfs::host_stat_hook = virtual_stat;
    vfs::host_list_hook = virtual_list;
    open_file_hook = on_open_file;
}

} // namespace

bool install(const fs::path &pkg_path, const fs::path &dir, const std::string &zrif, std::string &error) {
    std::shared_ptr<Mount> m = build(pkg_path, dir, zrif, {}, error, true, true);
    boost::system::error_code ec;
    const auto fail = [&](const std::string &why) {
        error = why;
        fs::remove_all(dir, ec);
        return false;
    };
    if (!m)
        return fail(error);

    std::uint64_t total = 0, done = 0;
    for (const auto &p : m->pending)
        total += p.second.entry->size;
    // Room for it all, or nothing is written (sco8487)
    const fs::space_info space = fs::space(dir, ec);
    if (!ec && space.available < total)
        return fail(fmt::format("{} {:.1f} GiB needed, {:.1f} GiB free", NO_ROOM, total / 1073741824.0,
            space.available / 1073741824.0));
    int reported = -1;
    // (the step, "Installing the title", is set by the caller: no file name,
    // which can be any length, and no percent, which goes by files of very
    // unequal sizes; sco8487)
    for (auto &pending : m->pending) {
        // the content closed meanwhile: the install is left as one never made
        if (lr_load_cancelled())
            return fail("cancelled");
        Mount::Pending &p = pending.second;
        // An icv file has one hash tree over all of it and is decrypted whole
        if (!(m->streamable(p) ? m->stream_to_place(p) : m->materialize(p)))
            return fail("cannot decrypt " + p.entry->name);
        done += p.entry->size;
        const int percent = total ? static_cast<int>(100 * done / total) : 100;
        if (percent / 10 != reported / 10) {
            reported = percent;
            lr_log(RETRO_LOG_INFO, "PKG install: %d%% (%.1f of %.1f MiB)\n", percent, done / 1048576.0, total / 1048576.0);
        }
    }
    // Decrypted, as upstream's install leaves a package: its PFS metadata goes,
    // and with it what marks a folder as an install left encrypted
    fs::remove_all(m->app_host / "sce_pfs", ec);
    return true;
}

bool is_archive(const fs::path &path) {
    return is_archive_path(path);
}

bool pkg_sfo(const fs::path &pkg_path, std::vector<std::uint8_t> &sfo) {
    std::string error;
    boost::system::error_code ec;
    if (fs::is_directory(pkg_path, ec)) {
        return fs_utils::read_data(pkg_path / "sce_sys" / "param.sfo", sfo) && !sfo.empty();
    }
    if (is_archive_path(pkg_path)) {
        auto reader = open_source(pkg_path, true, error);
        if (!reader)
            return false;
        for (const auto &e : reader->entries()) {
            if (!e.directory && string_utils::tolower(e.name) == "sce_sys/param.sfo") {
                sfo.resize(static_cast<std::size_t>(e.size));
                return !sfo.empty() && reader->read(e.offset, sfo.data(), sfo.size());
            }
        }
        return false;
    }
    PkgReader reader;
    reader.allow_dlc = true;
    if (!reader.open(pkg_path, error))
        return false;
    sfo = reader.sfo();
    return !sfo.empty();
}

bool pkg_info(const fs::path &pkg_path, PkgInfo &info) {
    std::vector<std::uint8_t> sfo;
    if (!pkg_sfo(pkg_path, sfo))
        return false;
    sfo::SfoAppInfo sfo_info;
    sfo::get_param_info(sfo_info, sfo, 1);
    info.title_id = sfo_info.app_title_id;
    info.category = sfo_info.app_category;
    info.version = sfo_info.app_version;
    info.content_id = sfo_info.app_content_id;
    info.title = sfo_info.app_title;
    return !info.title_id.empty();
}

bool mount_dlc(const fs::path &pkg_path, const std::string &content_id, const std::string &zrif, std::string &error) {
    if (!s_mount) {
        error = "no game mounted";
        return false;
    }
    const std::string title = s_mount->app_host.filename().string();
    const std::string dlc_id = content_id.size() > 20 ? content_id.substr(20) : content_id;
    const fs::path dir = s_mount->app_host.parent_path().parent_path() / "addcont" / title / dlc_id;
    boost::system::error_code ec;
    // Laid out by an earlier run (its marker there): no installation, used
    // again or laid out anew by build
    const fs::path marker = s_mount->app_host.parent_path().parent_path() / "libretro_pkg" / ("dlc_" + title + "_" + dlc_id);
    const bool kept = fs::exists(marker, ec);
    // Installed already: that installation is used
    if (!kept && fs::exists(dir, ec)) {
        error = "installed already";
        return false;
    }
    // marked before anything is laid out: a run cut short leaves no folder
    // that looks installed
    fs::create_directories(marker.parent_path(), ec);
    fs::ofstream(marker.string()).put('\n');
    // laid out when the game first looks in it
    defer(dir, "PKG: DLC " + pkg_path.generic_string(), dir, marker,
        [pkg_path, dir, zrif, cache = title + "_" + dlc_id, marker](std::string &error) -> std::shared_ptr<Mount> {
            std::shared_ptr<Mount> dlc = build(pkg_path, dir, zrif, cache, error, true, false, true);
            if (dlc)
                dlc->marker = marker;
            return dlc;
        });
    return true;
}

bool mount_update(const fs::path &pkg_path, const std::string &zrif, std::string &error) {
    if (!s_mount) {
        error = "no game mounted";
        return false;
    }
    const std::string title = s_mount->app_host.filename().string();
    // Laid out next to the game's lazy marker, removed with the game
    const fs::path dir = s_mount->app_host.parent_path().parent_path() / "libretro_pkg" / ("update_" + title);
    std::shared_ptr<Mount> layer = build(pkg_path, dir, zrif, title + "_update", error, false, false, true);
    if (!layer)
        return false;
    unsigned replaced;
    {
        std::lock_guard lock(s_mount->mutex);
        replaced = overlay_layer(*s_mount, *layer, true);
    }
    lr_log(RETRO_LOG_INFO, "PKG: update %s laid over the game, %u files read out of it\n",
        pkg_path.generic_string().c_str(), replaced);
    s_layers.push_back(std::move(layer));
    // rePatch stays over the update, as on the console
    {
        std::lock_guard lock(s_mount->mutex);
        overlay_repatch(*s_mount);
    }
    return true;
}

// An update or DLC bundled in the game's own VPK/ZIP (patch/<title id>/,
// addcont/<title id>/<DLC>/ beside app/<title id>/): laid out as mount_update
// and mount_dlc do, read out of the archive's folder (prefix) where they lie
namespace {

// A folder of the game's VPK/ZIP laid over the game as a layer of its own
// (ux0/libretro_pkg/<name>_<title id>), read out of the archive where it lies;
// rePatch's on disk laid over it again after, as it stays on top
bool mount_archive_layer(const fs::path &archive_path, const std::string &prefix, const std::string &zrif,
    const std::string &name, const char *what, std::string &error) {
    if (!s_mount) {
        error = "no game mounted";
        return false;
    }
    auto reader = std::make_unique<ArchiveReader>();
    if (!reader->open(archive_path, prefix, error))
        return false;
    const std::string title = s_mount->app_host.filename().string();
    const fs::path dir = s_mount->app_host.parent_path().parent_path() / "libretro_pkg" / (name + "_" + title);
    boost::system::error_code ec;
    const std::string id = std::to_string(fs::file_size(archive_path, ec)) + " " + prefix;
    std::shared_ptr<Mount> layer = build_from(std::move(reader), id, dir, zrif, title + "_" + name, error, false, true);
    if (!layer)
        return false;
    unsigned replaced;
    {
        std::lock_guard lock(s_mount->mutex);
        replaced = overlay_layer(*s_mount, *layer, true);
    }
    lr_log(RETRO_LOG_INFO, "VPK/ZIP: %s %s in %s laid over the game, %u files read out of it\n", what,
        prefix.c_str(), archive_path.generic_string().c_str(), replaced);
    s_layers.push_back(std::move(layer));
    // rePatch on disk stays over it all, as on the console
    {
        std::lock_guard lock(s_mount->mutex);
        overlay_repatch(*s_mount);
    }
    return true;
}

} // namespace

bool is_override_folder(const std::string &prefix) {
    return override_folder(prefix);
}

bool mount_archive_update(const fs::path &archive_path, const std::string &prefix, const std::string &zrif, std::string &error) {
    return mount_archive_layer(archive_path, prefix, zrif, "update", "update", error);
}

bool mount_archive_repatch(const fs::path &archive_path, const std::string &prefix, std::string &error) {
    return mount_archive_layer(archive_path, prefix, std::string(), "rePatch", "rePatch", error);
}

bool mount_archive_readdcont(const fs::path &archive_path, const std::string &prefix, const std::string &dlc_id, std::string &error) {
    if (!s_mount) {
        error = "no game mounted";
        return false;
    }
    const std::string title = s_mount->app_host.filename().string();
    const fs::path dir = s_mount->app_host.parent_path().parent_path() / "libretro_pkg" / "reAddcont" / title / dlc_id;
    boost::system::error_code ec;
    const std::string id = std::to_string(fs::file_size(archive_path, ec)) + " " + prefix;
    // laid out when the game first looks in the DLC it lies over (the archive
    // opened then: what is wrong with it is said then)
    const fs::path trigger = s_mount->app_host.parent_path().parent_path() / "addcont" / title / dlc_id;
    defer(trigger, "VPK/ZIP: reAddcont " + prefix, dir, fs::path(),
        [archive_path, prefix, id, dir, cache = title + "_reAddcont_" + dlc_id](std::string &error) -> std::shared_ptr<Mount> {
            auto reader = std::make_unique<ArchiveReader>();
            if (!reader->open(archive_path, prefix, error))
                return nullptr;
            return build_from(std::move(reader), id, dir, std::string(), cache, error, false);
        });
    return true;
}

bool mount_archive_dlc(const fs::path &archive_path, const std::string &prefix, const std::string &content_id, const std::string &zrif, std::string &error) {
    if (!s_mount) {
        error = "no game mounted";
        return false;
    }
    const std::string title = s_mount->app_host.filename().string();
    const std::string dlc_id = content_id.size() > 20 ? content_id.substr(20) : content_id;
    const fs::path dir = s_mount->app_host.parent_path().parent_path() / "addcont" / title / dlc_id;
    boost::system::error_code ec;
    const fs::path marker = s_mount->app_host.parent_path().parent_path() / "libretro_pkg" / ("dlc_" + title + "_" + dlc_id);
    // laid out by an earlier run (its marker there): used again, or laid out anew
    const bool kept = fs::exists(marker, ec);
    if (!kept && fs::exists(dir, ec)) {
        error = "installed already";
        return false;
    }
    const std::string id = std::to_string(fs::file_size(archive_path, ec)) + " " + prefix;
    // marked before anything is laid out: a run cut short leaves no folder
    // that looks installed
    fs::create_directories(marker.parent_path(), ec);
    fs::ofstream(marker.string()).put('\n');
    // laid out when the game first looks in it
    defer(dir, "VPK/ZIP: DLC " + prefix, dir, marker,
        [archive_path, prefix, id, dir, zrif, marker, cache = title + "_" + dlc_id](std::string &error) -> std::shared_ptr<Mount> {
            auto reader = std::make_unique<ArchiveReader>();
            if (!reader->open(archive_path, prefix, error))
                return nullptr;
            std::shared_ptr<Mount> dlc = build_from(std::move(reader), id, dir, zrif, cache, error, false, true);
            if (dlc)
                dlc->marker = marker;
            return dlc;
        });
    return true;
}

void unmount() {
    vfs::host_file_hook = nullptr;
    vfs::host_open_hook = nullptr;
    vfs::host_size_hook = nullptr;
    vfs::host_stat_hook = nullptr;
    vfs::host_list_hook = nullptr;
    open_file_hook = nullptr;
    // kept laid out, each with its note as it is now (the files decrypted
    // whole while the game ran are in it), and with a DLC's its marker
    for (const auto &layer : s_layers)
        save_keep(*layer);
    s_layers.clear();
    {
        // what the game never looked in stays as the last run left it
        std::lock_guard lock(s_deferred_mutex);
        s_deferred.clear();
        s_any_deferred = false;
    }
    {
        std::lock_guard lock(s_dlcs_mutex);
        for (const auto &dlc : s_dlcs)
            save_keep(*dlc);
        s_dlcs.clear();
    }
    if (!s_mount)
        return;
    save_keep(*s_mount);
    s_mount.reset();
}

void discard() {
    vfs::host_file_hook = nullptr;
    vfs::host_open_hook = nullptr;
    vfs::host_size_hook = nullptr;
    vfs::host_stat_hook = nullptr;
    vfs::host_list_hook = nullptr;
    open_file_hook = nullptr;
    boost::system::error_code ec;
    const auto drop = [&](const Mount &m) {
        fs::remove_all(m.app_host, ec);
        if (!m.keep_file.empty())
            fs::remove(m.keep_file, ec);
        if (!m.marker.empty())
            fs::remove(m.marker, ec);
    };
    for (const auto &layer : s_layers)
        drop(*layer);
    s_layers.clear();
    {
        std::lock_guard lock(s_dlcs_mutex);
        for (const auto &dlc : s_dlcs)
            drop(*dlc);
        s_dlcs.clear();
    }
    {
        std::lock_guard lock(s_deferred_mutex);
        for (const Deferred &d : s_deferred) {
            fs::remove_all(d.dir, ec);
            if (!s_keep_root.empty())
                fs::remove(keep_path(d.dir), ec);
            if (!d.marker.empty())
                fs::remove(d.marker, ec);
        }
        s_deferred.clear();
        s_any_deferred = false;
    }
    if (!s_mount)
        return;
    drop(*s_mount);
    s_mount.reset();
}

void set_keep_root(const fs::path &keep_root) {
    s_keep_root = keep_root;
}

void set_cache_root(const fs::path &cache_root) {
    s_cache_root = cache_root;
}

// What tells one file system from another under dir: the volume's serial
// number and file system name (Windows), or the device and file system type;
// empty when it cannot be told
static std::string fs_signature(const fs::path &dir) {
#ifdef _WIN32
    wchar_t root[MAX_PATH] = {};
    if (!GetVolumePathNameW(dir.wstring().c_str(), root, MAX_PATH))
        return {};
    DWORD serial = 0;
    wchar_t name[MAX_PATH + 1] = {};
    if (!GetVolumeInformationW(root, nullptr, 0, &serial, nullptr, nullptr, name, MAX_PATH + 1))
        return {};
    return fmt::format("{:08x} {}", serial, fs::path(name).string());
#else
    struct stat st {};
    struct statfs sf {};
    if (stat(dir.string().c_str(), &st) != 0 || statfs(dir.string().c_str(), &sf) != 0)
        return {};
#ifdef __APPLE__
    return fmt::format("{:x} {}", static_cast<unsigned long long>(st.st_dev), sf.f_fstypename);
#else
    return fmt::format("{:x} {:x}", static_cast<unsigned long long>(st.st_dev), static_cast<unsigned long long>(sf.f_type));
#endif
#endif
}

// A file extended without a byte written: with holes, next to nothing of it is
// on the disk. Holes come in whole blocks (4 KiB; on NTFS, 64 KiB units), so
// one sector would not tell; 256 KiB is several of them on every file system,
// and where there are no holes it is little to write once (sco8487)
static bool probe_holes(const fs::path &dir) {
    constexpr std::uint64_t size = 256 * 1024;
    boost::system::error_code ec;
    const fs::path probe = dir / "libretro_holes_probe.tmp";
    { fs::ofstream create(probe, std::ios::binary | std::ios::trunc); }
    mark_sparse(probe);
    fs::resize_file(probe, size, ec);
    // Unknown counts as supported: the modes keep working either way, they only
    // save less
    bool holes = true;
    if (!ec) {
#ifdef _WIN32
        DWORD high = 0;
        const DWORD low = GetCompressedFileSizeW(probe.wstring().c_str(), &high);
        if (low != INVALID_FILE_SIZE || GetLastError() == NO_ERROR)
            holes = ((static_cast<std::uint64_t>(high) << 32) | low) < size / 2;
#else
        struct stat st {};
        if (stat(probe.string().c_str(), &st) == 0)
            holes = static_cast<std::uint64_t>(st.st_blocks) * 512 < size / 2;
#endif
    }
    fs::remove(probe, ec);
    return holes;
}

bool holes_supported(const fs::path &dir) {
    boost::system::error_code ec;
    fs::create_directories(dir / "libretro_pkg", ec);
    // The answer is kept in ux0/libretro_pkg/holes with what file system it is
    // for, and tried again only when that changes (another drive, a copy onto
    // another file system) - once per system otherwise (sco8487)
    const fs::path note = dir / "libretro_pkg" / "holes";
    const std::string signature = fs_signature(dir);
    if (!signature.empty()) {
        fs::ifstream in(note.string());
        std::string had, answer;
        std::getline(in, had);
        std::getline(in, answer);
        if (had == signature && (answer == "yes" || answer == "no"))
            return answer == "yes";
    }
    const bool holes = probe_holes(dir);
    if (!signature.empty()) {
        fs::ofstream out(note.string(), std::ios::trunc);
        out << signature << "\n" << (holes ? "yes" : "no") << "\n";
    }
    lr_log(RETRO_LOG_INFO, "Sparse files on %s: %s\n", dir.string().c_str(), holes ? "yes" : "no");
    return holes;
}

bool has_cache_root() {
    return !s_cache_root.empty();
}

std::uint64_t disk_size(const fs::path &file) {
    boost::system::error_code ec;
#ifdef _WIN32
    DWORD high = 0;
    const DWORD low = GetCompressedFileSizeW(file.wstring().c_str(), &high);
    if (low != INVALID_FILE_SIZE || GetLastError() == NO_ERROR)
        return (static_cast<std::uint64_t>(high) << 32) | low;
#else
    struct stat st {};
    if (stat(file.string().c_str(), &st) == 0)
        return static_cast<std::uint64_t>(st.st_blocks) * 512;
#endif
    const std::uint64_t size = fs::file_size(file, ec);
    return ec ? 0 : size;
}

bool has_deferred() {
    return s_any_deferred;
}

void lay_out_deferred(const fs::path &host) {
    if (!s_any_deferred)
        return;
    const std::string key = upper(host.lexically_normal().generic_string());
    std::lock_guard lock(s_deferred_mutex);
    for (auto it = s_deferred.begin(); it != s_deferred.end();) {
        if (key != it->trigger && !(key.starts_with(it->trigger) && key.size() > it->trigger.size() && key[it->trigger.size()] == '/')) {
            ++it;
            continue;
        }
        Deferred d = std::move(*it);
        it = s_deferred.erase(it);
        const auto started = std::chrono::steady_clock::now();
        std::string error;
        std::shared_ptr<Mount> m = d.build(error);
        if (!m) {
            lr_log(RETRO_LOG_ERROR, "%s not laid out in %s: %s\n", d.what.c_str(), d.dir.generic_string().c_str(), error.c_str());
            boost::system::error_code ec;
            fs::remove_all(d.dir, ec);
            if (!d.marker.empty())
                fs::remove(d.marker, ec);
            continue;
        }
        lr_log(RETRO_LOG_INFO, "%s laid out in %s when the game first looked in it (%.0f ms)\n", d.what.c_str(), d.dir.generic_string().c_str(),
            std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - started).count());
        add_dlc(std::move(m));
    }
    s_any_deferred = !s_deferred.empty();
}

bool mounted() {
    return s_mount != nullptr;
}

// A file made ready to keep holes (NTFS: marked sparse; elsewhere a no-op)
bool make_sparse(const fs::path &path) {
    return mark_sparse(path);
}

} // namespace lazy_pkg
