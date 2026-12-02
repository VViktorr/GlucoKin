#include "NfcRawHistory.hpp"

#include <algorithm>
#include <cassert>
#include <cstdint>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <string>
#include <vector>
#include <bit>
#include <iostream>

static_assert(std::endian::native == std::endian::little,
              "NFR1 is a little-endian archive on supported Android ABIs");

namespace {
std::filesystem::path makeTempDirectory() {
    auto pattern = (std::filesystem::temp_directory_path() / "glucokin-nfr1-XXXXXX").string();
    std::vector<char> writable(pattern.begin(), pattern.end());
    writable.push_back('\0');
    char *created = ::mkdtemp(writable.data());
    if (!created) std::abort();
    return created;
}

void appendLe32(std::vector<std::uint8_t> &bytes, std::uint32_t value) {
    for (unsigned shift = 0; shift < 32; shift += 8)
        bytes.push_back(static_cast<std::uint8_t>(value >> shift));
}

std::vector<std::uint8_t> encodeArchive(
        const std::vector<NfcRawSample> &rows,
        std::uint32_t magic = 0x3152464e,
        std::uint32_t version = 1,
        std::uint32_t declaredCount = UINT32_MAX) {
    if (declaredCount == UINT32_MAX)
        declaredCount = static_cast<std::uint32_t>(rows.size());
    std::vector<std::uint8_t> bytes;
    bytes.reserve(12 + rows.size() * sizeof(NfcRawSample));
    appendLe32(bytes, magic);
    appendLe32(bytes, version);
    appendLe32(bytes, declaredCount);
    for (const auto &row : rows) {
        appendLe32(bytes, row.time);
        appendLe32(bytes, static_cast<std::uint32_t>(row.id));
        appendLe32(bytes, row.rawMgdlTimes10);
    }
    return bytes;
}

void writeBytes(const std::filesystem::path &path, const std::vector<std::uint8_t> &bytes) {
    std::ofstream output(path, std::ios::binary | std::ios::trunc);
    output.write(reinterpret_cast<const char *>(bytes.data()),
                 static_cast<std::streamsize>(bytes.size()));
    if (!output) std::abort();
}

std::vector<std::uint8_t> readBytes(const std::filesystem::path &path) {
    std::ifstream input(path, std::ios::binary);
    return {std::istreambuf_iterator<char>(input), std::istreambuf_iterator<char>()};
}
}

int main() {
    const auto directory = makeTempDirectory();
    const auto path = directory / "nfc-raw-history.dat";

    // Match the Kotlin fixture: NFR1 header, sorted unique IDs, first row wins.
    NfcRawHistory history(path.string());
    const std::vector<NfcRawSample> incoming{
        {1700000010u, 10, 410u},
        {1700000000u, 2, 400u},
        {1700000020u, 10, 420u},
        {1700000030u, 3, 500u},
    };
    const auto merged = history.append(incoming);
    assert(merged.added == 3 && merged.known == 1 && merged.persisted);

    const std::vector<NfcRawSample> expectedRows{
        {1700000000u, 2, 400u},
        {1700000030u, 3, 500u},
        {1700000010u, 10, 410u},
    };
    assert(history.snapshot().size() == expectedRows.size());
    const auto expectedBytes = encodeArchive(expectedRows);
    assert(readBytes(path) == expectedBytes);

    // Repeated sensor-minute IDs are known even when scan time/raw differs;
    // a no-op must not rewrite the archive.
    const auto beforeDuplicate = readBytes(path);
    const auto duplicate = history.append({
        {1700000100u, 10, 420u},
        {1700000200u, 10, 430u},
    });
    assert(duplicate.added == 0 && duplicate.known == 2 && duplicate.persisted);
    assert(readBytes(path) == beforeDuplicate);

    // The exclusive native validity limits are identical to the Kotlin checks.
    const auto boundsPath = directory / "bounds.dat";
    NfcRawHistory bounds(boundsPath.string());
    const auto boundary = bounds.append({
        {1598911201u, 0, 381u},
        {2145909599u, 99999, 5019u},
        {1598911200u, 1, 400u},
        {2145909600u, 2, 400u},
        {1700000000u, -1, 400u},
        {1700000000u, 100000, 400u},
        {1700000000u, 3, 380u},
        {1700000000u, 4, 5020u},
    });
    assert(boundary.added == 2 && boundary.known == 0 && boundary.persisted);
    assert(bounds.snapshot().size() == 2);

    // Corrupt archives are rejected without replacing the user's existing bytes.
    const auto corruptPath = directory / "corrupt.dat";
    NfcRawHistory corrupt(corruptPath.string());
    const NfcRawSample valid{1700000100u, 10, 410u};
    auto truncated = encodeArchive({valid});
    truncated.pop_back();
    const std::vector<std::vector<std::uint8_t>> malformed{
        encodeArchive({valid}, 0),
        encodeArchive({valid}, 0x3152464e, 2),
        encodeArchive({valid}, 0x3152464e, 1, 2),
        encodeArchive({{1700000000u, 2, 400u}, {1700000001u, 1, 401u}}),
        encodeArchive({{1598911200u, 1, 400u}}),
        encodeArchive({{1700000000u, -1, 400u}}),
        encodeArchive({{1700000000u, 1, 380u}}),
        encodeArchive({}, 0x3152464e, 1, 100001),
        truncated,
    };
    for (const auto &bytes : malformed) {
        writeBytes(corruptPath, bytes);
        const auto result = corrupt.append({valid});
        assert(result.added == 0 && result.known == 0 && !result.persisted);
        assert(readBytes(corruptPath) == bytes);
    }

    // A failed atomic write must not create missing parent directories.
    const auto missingParent = directory / "missing";
    NfcRawHistory failed((missingParent / "archive.dat").string());
    const auto failedWrite = failed.append({valid});
    assert(failedWrite.added == 0 && !failedWrite.persisted);
    assert(!std::filesystem::exists(missingParent));

    // The managed Gen1 writer must be invoked under the native append boundary.
    // Its result is returned unchanged and the native fallback serializer must not run.
    const auto managedPath = directory / "managed.dat";
    NfcRawHistory managed(managedPath.string());
    const std::vector<NfcRawSample> managedIncoming{
        valid,
        {1700000160u, 11, 420u},
    };
    bool writerCalled = false;
    std::string receivedPath;
    std::vector<NfcRawSample> receivedRows;
    NfcRawHistory::Writer managedWriter = [&](const std::string &writerPath,
                                               const std::vector<NfcRawSample> &rows) {
        writerCalled = true;
        receivedPath = writerPath;
        receivedRows = rows;
        return NfcRawHistory::Result{2, 3, true};
    };
    const auto managedResult = managed.append(managedIncoming, &managedWriter);
    assert(writerCalled);
    assert(receivedPath == managedPath.string());
    assert(receivedRows.size() == managedIncoming.size());
    for (size_t i = 0; i < managedIncoming.size(); ++i) {
        assert(receivedRows[i].time == managedIncoming[i].time);
        assert(receivedRows[i].id == managedIncoming[i].id);
        assert(receivedRows[i].rawMgdlTimes10 == managedIncoming[i].rawMgdlTimes10);
    }
    assert(managedResult.added == 2 && managedResult.known == 3 && managedResult.persisted);
    assert(!std::filesystem::exists(managedPath));
    assert(!std::filesystem::exists(managedPath.string() + ".tmp"));

    NfcRawHistory::Writer failedManagedWriter = [](const std::string &,
                                                    const std::vector<NfcRawSample> &) {
        return NfcRawHistory::Result{0, 2, false};
    };
    const auto failedManagedResult = managed.append(managedIncoming, &failedManagedWriter);
    assert(failedManagedResult.added == 0 && failedManagedResult.known == 2 &&
           !failedManagedResult.persisted);
    assert(!std::filesystem::exists(managedPath));

    std::filesystem::remove_all(directory);
    std::cout << "PASS: native NFR1 header, merge, validity, corruption preservation and write failure\n";
    return 0;
}
