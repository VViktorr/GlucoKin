#include <cassert>
#include <cstdio>
#include <cstring>
#include "libre2_imp/ble_window_merger.hpp"

#define LOGSTRING(...)

// Model only the fields and rewind operation consumed by finishGen1ScanHistory.
// This fixture does not instantiate the real store or verify its Info layout.
struct SensorGlucoseData {
    struct Info {
        std::int32_t endhistory = 7;
        std::uint16_t endStreamhistory = 13;
        std::uint16_t startedwithStreamhistory = 6;
        std::uint16_t libreviewnotsendHistory = 5;
        struct Peer { std::uint32_t histstart; } update[3] = {{2}, {3}, {19}};
    } info;
    int recoveries = 0;

    Info *getinfo() { return &info; }
    int maxpos() const { return 64; }
    int getStreamendhistory() const { return info.endStreamhistory; }
    void setstarthistback(int peers, std::uint32_t first) {
        ++recoveries;
        for (int i = 0; i < peers; ++i)
            info.update[i].histstart = std::min(info.update[i].histstart, first);
    }
};

struct Backup {
    struct UpdateData { int sendnr = 2; } data;
    UpdateData *getupdatedata() { return &data; }
};
static Backup configured;
static Backup *backup = &configured;

/* GEN1_SCAN_PUBLICATION */

template <typename T>
static T read(std::span<const std::uint8_t> bytes, std::size_t offset) {
    assert(offset + sizeof(T) <= bytes.size());
    T value;
    std::memcpy(&value, bytes.data() + offset, sizeof(value));
    return value;
}

template <typename T>
static void put(std::span<std::uint8_t> bytes, std::size_t offset, T value) {
    assert(offset + sizeof(T) <= bytes.size());
    std::memcpy(bytes.data() + offset, &value, sizeof(value));
}

int main() {
    constexpr std::array<std::uint16_t, 2> committed{9, 4};
    SensorGlucoseData sensor;
    auto &info = sensor.info;
    libre2_imp::BleWindowMerger processor;
    processor.writeRecord = [&](auto words, auto staged) {
        assert(words.size() == 48 && words[5] == 2 && words[7] == 2);
        assert(words[8] == 12 && words[10] == 64 && words[12] == 9 && words[13] == 4);
        assert(staged.size() == 18 && read<std::int32_t>(staged, 0) == 7);
        assert(read<std::uint16_t>(staged, 8) == UINT16_MAX);
        assert(read<std::uint32_t>(staged, 10) == UINT32_MAX);
        assert(read<std::uint32_t>(staged, 14) == UINT32_MAX);

        // The sender advances after snapshot capture. Merge against its live cursor.
        info.update[0].histstart = 11;
        info.libreviewnotsendHistory = 10;
        info.endhistory = 14;
        put(staged, 0, std::int32_t{12});
        put(staged, 8, std::uint16_t{6});
        put(staged, 10, std::uint32_t{4});
        put(staged, 14, std::uint32_t{4});
        return true;
    };
    finishGen1ScanHistory(sensor, 12, committed, processor);
    assert(info.endhistory == 14 && info.libreviewnotsendHistory == 6);
    assert(info.update[0].histstart == 4 && info.update[1].histstart == 3);
    assert(info.update[2].histstart == 19 && sensor.recoveries == 0);

    // A changed stream boundary or a malformed result must use native recovery.
    for (const bool stale : {false, true}) {
        sensor = {};
        processor.writeRecord = [&](auto, auto staged) {
            info.update[0].histstart = 11;
            info.libreviewnotsendHistory = 12;
            if (stale) info.startedwithStreamhistory = 8;
            put(staged, 0, std::int32_t{12});
            put(staged, 8, std::uint16_t(stale ? 6 : 1));
            put(staged, 10, std::uint32_t{4});
            put(staged, 14, std::uint32_t{4});
            return true;
        };
        finishGen1ScanHistory(sensor, 12, committed, processor);
        assert(info.endhistory == 12 && info.libreviewnotsendHistory == (stale ? 8 : 6));
        assert(info.update[0].histstart == 4 && info.update[1].histstart == 3);
        assert(info.update[2].histstart == 19 && sensor.recoveries == 1);
    }

    sensor = {};
    processor.writeRecord = [&](auto, auto staged) {
        info.update[0].histstart = 11;
        info.libreviewnotsendHistory = 12;
        put(staged, 0, std::int32_t{60});
        return false;
    };
    finishGen1ScanHistory(sensor, 12, committed, processor);
    assert(info.endhistory == 12 && info.libreviewnotsendHistory == 6);
    assert(info.update[0].histstart == 4 && info.update[1].histstart == 3);
    assert(info.update[2].histstart == 19 && sensor.recoveries == 1);

    // Empty commits may advance the scan cursor but leave all peer cursors alone.
    for (auto *peers : {&configured, static_cast<Backup *>(nullptr)}) {
        sensor = {};
        backup = peers;
        info.libreviewnotsendHistory = 12;
        processor.writeRecord = [peers](auto words, auto staged) {
            assert(words[5] == (peers ? 2 : 0) && words[7] == 0);
            assert(staged.size() == (peers ? 18 : 10));
            put(staged, 0, std::int32_t{12});
            return true;
        };
        finishGen1ScanHistory(sensor, 12, {}, processor);
        assert(info.endhistory == 12 && info.libreviewnotsendHistory == 12);
        assert(info.update[0].histstart == 2 && info.update[1].histstart == 3);
        assert(info.update[2].histstart == 19 && sensor.recoveries == 0);
    }

    std::puts("PASS: Gen1 NFC scan publication rechecks cursors and recovers after staged rejection");
}
