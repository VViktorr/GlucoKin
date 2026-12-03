// Built by tools/test-libre2-processing.py: the production backend around the end of a sensor's wear.
#include <algorithm>
#include <cstdio>
#include <memory>
#include <vector>
#include "libre2_imp/backend.cpp"

namespace ar = libre2_processing;
#define CHECK(c, ...) do { if(!(c)) { std::fprintf(stderr, __VA_ARGS__); std::fputc('\n', stderr); return 1; } } while(0)

struct Bytes {
    std::vector<unsigned char> memory;
    Bytes(const void *from, int len) : memory(len + 16) { get()->len = len; std::memcpy(get()->data(), from, len); }
    data_t *get() { return reinterpret_cast<data_t *>(memory.data()); }
};
static void crc(unsigned char *at, const unsigned char *from, unsigned len) {
    ar::write_state_u16(at, ar::state_crc(std::span<const std::uint8_t>(from, len)));
}
constexpr unsigned start = 500000000;
constexpr unsigned adc = 600, thermistor = 1500;  // about 100 mg/dL at 32 degrees
static unsigned char uid[8]{1, 2, 3, 4, 5, 6, 7, 0xe0};

// A made-up sensor of the second generation, whose frames reach the backend decrypted.
struct Sensor {
    unsigned char patch[6]{0x76, 0, 0, 0, 0, 0};
    unsigned wear;
    explicit Sensor(unsigned char type) { patch[2] = type; wear = ar::nominal_wear_minutes(type); }
    std::array<unsigned char, 344> fram(unsigned age, unsigned footer) const {
        std::array<unsigned char, 344> f{};
        ar::write_state_u16(f.data() + 2, 1 | 100 << 3);
        f[4] = 3;
        f[26] = age % 16; f[27] = ((age - 2) / 15) % 32;
        for(unsigned i = 0; i < 48; ++i) {
            const std::uint64_t record = adc | std::uint64_t(thermistor) << 26;
            for(unsigned j = 0; j < 6; ++j) f[28 + 6 * i + j] = (record >> (8 * j)) & 0xff;
        }
        ar::write_state_u16(f.data() + 316, age);
        f[0x142] = patch[2];
        ar::write_state_u16(f.data() + 0x146, footer);
        ar::write_state_u16(f.data() + 0x144, 200);
        // Factory footer: no baseline, a full scale of 10000 and the thermistor reference.
        ar::write_state_u16(f.data() + 0x151, 10000);
        f[0x156] = (thermistor & 15) << 4; f[0x157] = thermistor >> 4;
        crc(f.data(), f.data() + 2, 22);
        crc(f.data() + 24, f.data() + 26, 294);
        crc(f.data() + 320, f.data() + 322, 22);
        return f;
    }
    std::array<unsigned char, 46> frame(unsigned age) const {
        std::array<unsigned char, 46> p{};
        for(unsigned i = 0; i < 10; ++i) ar::write_processing_u32(p.data() + 2 + 4 * i, adc | thermistor << 14);
        ar::write_state_u16(p.data() + 42, age);
        crc(p.data() + 44, p.data() + 2, 42);
        return p;
    }
    // The state of a running sensor, as activation left it.
    std::unique_ptr<scanstate> state(unsigned stored_start = start, int owner = libre2_imp::open_backend_state) const {
        ar::ActivationOptions options{};
        options.wear_minutes = wear;
        const auto initial = ar::make_initial_state_eu(fram(100, 0), options);
        const auto active = ar::activation_complete_eu(initial.state, ar::activation_day_from_start(stored_start), stored_start);
        auto s = std::make_unique<scanstate>();
        auto *d = s->alloc(active.state.size());
        std::memcpy(d->data(), active.state.data(), active.state.size());
        s->setpos(MESS, d);
        s->datpos(FAKE) = owner;
        return initial.accepted && active.accepted ? std::move(s) : nullptr;
    }
};
static const unsigned char *config(scanstate &s) {
    return reinterpret_cast<const unsigned char *>(s.get(MESS)->data()) + ar::state_header_size;
}
static bool glucose(const AlgorithmResults &r) {
    return !r.glu->getQuality() && r.glu->getValue() > 90 && r.glu->getValue() < 110;
}
struct Outcome { bool read, past_wear; };
// One frame at a phone clock and sensor age; an accepted one leaves its state in s.
static Outcome stream(const Sensor &sensor, std::unique_ptr<scanstate> &s, unsigned elapsed_seconds, unsigned age) {
    Bytes u(uid, 8), p(sensor.patch, 6), f(sensor.frame(age).data(), 46);
    auto next = std::make_unique<scanstate>();
    bool past = false;
    std::unique_ptr<AlgorithmResults> r(libre2_imp::stream(u.get(), p.get(), f.get(), s.get(), next.get(),
        start + elapsed_seconds, start, true, nullptr, &past));
    if(r) s = std::move(next);
    return {r && glucose(*r), past};
}
static bool kept(scanstate &s, const Sensor &sensor, unsigned seen) {
    Bytes p(sensor.patch, 6);
    return ar::read_state_u32(config(s)) == seen && ar::read_state_u16(config(s) + 0x14) == sensor.wear &&
        libre2_imp::usable_state(&s, p.get());
}
static int bluetooth() {
    constexpr unsigned half = 720;
    for(unsigned char type : {0x39, 0x3a, 0x3b, 0x3c, 0x79}) {
        const Sensor sensor(type);
        auto s = sensor.state();
        CHECK(s && kept(*s, sensor, start), "%02x: no state to start from", type);
        const unsigned w = sensor.wear;
        // Every boundary in one run, so a state saved past the nominal wear is read again.
        for(unsigned m : {w - 61, w - 60, w - 1, w, w + 1, w + half / 2, w + half - 1, w + half}) {
            const auto r = stream(sensor, s, m * 60, m);
            CHECK(r.read && !r.past_wear, "%02x: frame at nominal %+d min refused", type, int(m - w));
            CHECK(kept(*s, sensor, start), "%02x: start or nominal wear changed at %+d min", type, int(m - w));
        }
        // The last minute counts to its end; the next one is past the wear.
        // Bluetooth ends 12 hours past the nominal wear.
        auto last = stream(sensor, s, (w + half) * 60 + 59, w + half);
        CHECK(last.read, "%02x: the last minute is cut short", type);
        for(unsigned m : {w + half + 1, w + half + 2, w + 2 * half, w + 4 * half}) {
            const auto r = stream(sensor, s, m * 60, m);
            CHECK(!r.read && r.past_wear, "%02x: frame at nominal %+d min not past the wear", type, int(m - w));
        }
        // A wrong phone clock is not the end of the sensor.
        for(unsigned seconds : {(w + 60 * half) * 60, 0u - 3600u}) {
            auto young = sensor.state();
            const auto r = stream(sensor, young, seconds, w / 2);
            CHECK(!r.read && !r.past_wear, "%02x: a wrong clock ended the sensor", type);
        }
    }
    return 0;
}
static int moved_start() {
    // The vendor path's last-day state has its start a day late; the saved start comes back.
    const Sensor sensor(0x39);
    for(unsigned m : {sensor.wear - 30, sensor.wear + 720}) {
        auto s = sensor.state(start + 86400, 1);
        const auto r = stream(sensor, s, m * 60, m);
        CHECK(r.read && kept(*s, sensor, start), "a moved start was kept at minute %u", m);
    }
    auto s = sensor.state(start + 86400, 1);
    const unsigned after = sensor.wear + 721;
    const auto r = stream(sensor, s, after * 60, after);
    CHECK(!r.read && r.past_wear, "a moved start gave more than 12 hours");
    return 0;
}
static int scans() {
    for(unsigned char type : {0x39, 0x3a}) {
        const Sensor sensor(type);
        const unsigned w = sensor.wear;
        // With the sensor still recording (12 hours past the nominal wear), and with its records
        // capped at the end it stores (a final scan: 24 hours).
        for(unsigned footer : {0u, w + 720})
            for(unsigned m : {w - 60, w, w + 1, w + 720, w + 721, w + 1440, w + 1441}) {
                auto s = sensor.state();
                const auto f = sensor.fram(m, footer);
                const unsigned age = footer && m >= footer ? footer : m;
                auto image = f;
                image[26] = age % 16;
                crc(image.data() + 24, image.data() + 26, 294);
                Bytes u(uid, 8), p(sensor.patch, 6), data(image.data(), 344);
                auto next = std::make_unique<scanstate>();
                outobj from, to;
                std::unique_ptr<AlgorithmResults> r(libre2_imp::scan(u.get(), p.get(), data.get(), s.get(), next.get(),
                    start + m * 60, &from, &to, 60, start));
                const bool final_scan = footer && m >= footer;
                CHECK(bool(r) == (m <= w + (final_scan ? 1440 : 720)), "%02x: scan at nominal %+d min (footer %u): %s", type, int(m - w), footer,
                    r ? "read" : "refused");
                CHECK(!r || footer || glucose(*r), "%02x: scan at nominal %+d min has no glucose", type, int(m - w));
                CHECK(!r || kept(*next, sensor, start), "%02x: a scan changed the start or nominal wear", type);
            }
    }
    return 0;
}
static int managed_fallback() {
    const Sensor sensor(0x30);
    auto saved=sensor.state();
    CHECK(saved,"missing Gen1 test state");
    const auto *data=reinterpret_cast<const std::uint8_t *>(saved->get(MESS)->data());
    const std::span<const std::uint8_t,ar::state_size> state(data,ar::state_size);
    const auto frame=sensor.frame(120);
    std::array<int,45> samples{};
    samples[30]=120;
    std::array<std::int16_t,258> records{};
    records[240]=records[254]=120;
    records[253]=records[256]=1;
    const auto fram=sensor.fram(120,0);
    const std::array<float,1> divisors{1.0f};
    const libre2_imp::BleWindowMerger unavailable=[](std::span<std::int16_t>) { return false; };
    CHECK(!ar::process_active_ble_plain(frame,state,start+120*60,samples.data(),nullptr).accepted &&
        !ar::process_active_ble_plain(frame,state,start+120*60,nullptr,&unavailable).accepted,
        "incomplete managed BLE input used native calibration");
    CHECK(!ar::process_active_nfc(fram,state,start+120*60,ar::NfcRecordFormat::libre2,
            records.data(),divisors,nullptr).accepted &&
        !ar::process_active_nfc(fram,state,start+120*60,ar::NfcRecordFormat::libre2,
            nullptr,divisors,&unavailable).accepted &&
        !ar::process_active_nfc(fram,state,start+120*60,ar::NfcRecordFormat::libre2,
            records.data(),{},&unavailable).accepted,
        "incomplete managed NFC input used native calibration");
    for (bool numericReady : {false,true}) {
        unsigned full=0, staged=0;
        const libre2_imp::BleWindowMerger processor=[&](std::span<std::int16_t> words) {
            if (words.size()==1980) ++full;
            if (words.size()==638 || words.size()==640) {
                words[626]=words[627]=1;
                return true;
            }
            if (words.size()==1830) {
                ++staged;
                if (numericReady) {
                    words[1824]=0;
                    words[1825]=1;
                    return true;
                }
            }
            return false;
        };
        const auto ble=ar::process_active_ble_plain(frame,state,start+120*60,samples.data(),&processor);
        const auto nfc=ar::process_active_nfc(fram,state,start+120*60,ar::NfcRecordFormat::libre2,
            records.data(),divisors,&processor);
        CHECK(full==2 && staged==2,"Gen1 did not try the combined and staged Kotlin paths");
        CHECK(ble.accepted==numericReady && nfc.accepted==numericReady && !ble.past_wear,
            "Gen1 fallback did not preserve the Kotlin numeric result");
    }
    return 0;
}
static int managed_projection() {
    const Sensor sensor(0x30);
    auto saved = sensor.state();
    const auto frame = sensor.frame(120);
    Bytes air(frame.data(), frame.size()), identity(uid, sizeof uid), patch(sensor.patch, sizeof sensor.patch);
    std::array<int,45> samples{};
    samples[30]=120;
    bool projection_ready=false;
    const libre2_imp::BleWindowMerger processor=[&](std::span<std::int16_t> words) {
        if (words.size()==636) {
            words[625]=words[626]=1;
            return true;
        }
        if (words.size()==638) {
            words[626]=words[627]=1;
            return true;
        }
        if (words.size()==1830) {
            words[1824]=0;
            words[1825]=1;
            return true;
        }
        if (words.size()==182 && projection_ready) {
            std::fill(words.begin(), words.end(), 0);
            words[181]=1;
            return true;
        }
        return false;
    };
    scanstate next;
    const char *reason=nullptr;
    auto run=[&] {
        return std::unique_ptr<const AlgorithmResults>(libre2_imp::stream(identity.get(),patch.get(),
            air.get(),saved.get(),&next,start+120*60,start,true,&reason,nullptr,samples.data(),&processor));
    };
    CHECK(!run() && reason && std::strcmp(reason,"managed result projection unavailable")==0 &&
        !next.get(MESS), "failed Kotlin projection replaced the previous state");
    projection_ready=true;
    auto result=run();
    CHECK(result && !glucose(*result) && next.get(MESS),
        "successful Kotlin projection without a current reading did not advance the state");

    const auto fram=sensor.fram(120,0);
    const auto initial=ar::make_initial_state_eu(fram);
    const libre2_imp::BleWindowMerger unavailable=[](std::span<std::int16_t>) { return false; };
    CHECK(initial.accepted && !ar::make_initial_state_eu(fram,{},nullptr,&unavailable).accepted &&
        !ar::estimate_activation_start_eu(fram,start+120*60,&unavailable) &&
        !ar::activation_complete_eu(initial.state,ar::activation_day_from_start(start),start,&unavailable).accepted,
        "managed activation silently fell back to native processing");
    return 0;
}
int main() {
    if(bluetooth() || moved_start() || scans() || managed_fallback() || managed_projection()) return 1;
    std::puts("PASS: Libre 2 frames and scans at the end of wear: 12 h over Bluetooth, 24 h for a final scan");
}
