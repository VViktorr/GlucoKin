// Compiles the exact Gen1 NFC timestamp and glucose-validity expressions from production sources.
#include <array>
#include <cstdint>
#include <cstdio>
#include <ctime>

/* GEN1_SCAN_TIMESTAMP_METHODS */

struct ScanCase {
    time_t now;
    int currentId;
    int id;
    std::uint32_t expected;
    bool valid;
};

int main() {
    const std::array<ScanCase, 7> cases{{
        {1700000000, 5000, 5002, 1700000120u, true},
        {1598911201, 5000, 5000, 1598911201u, true},
        {1598911200, 5000, 5000, 1598911200u, false},
        {2145909599, 5000, 5000, 2145909599u, true},
        {2145909600, 5000, 5000, 2145909600u, false},
        {1700000000, 65534, 65535, 1700000060u, true},
        {1700000000, 65535, 0, 1696067900u, true},
    }};
    for (const auto &test : cases) {
        const auto actual = productionGen1ScanTimestamp(test.now, test.currentId, test.id);
        if (actual != test.expected) {
            std::fprintf(stderr,
                "timestamp mismatch: now=%lld currentId=%d id=%d expected=%u actual=%u\n",
                static_cast<long long>(test.now), test.currentId, test.id, test.expected, actual);
            return 1;
        }
        if (productionGen1GlucoseValid(actual, test.id, 1000) != test.valid) {
            std::fprintf(stderr, "validity mismatch: timestamp=%u id=%d\n", actual, test.id);
            return 1;
        }
    }
    std::puts("PASS: Gen1 NFC scan timestamps match the native reference and validity boundaries");
    return 0;
}
