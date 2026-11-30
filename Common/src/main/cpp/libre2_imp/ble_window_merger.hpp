#pragma once
#include <array>
#include <bit>
#include <cstdint>
#include <functional>
#include <span>

namespace libre2_imp {
// The last three words carry the previous sensor minute, thermistor reference and cache reuse flag.
using BleWindow = std::array<std::int16_t, 243>;
struct BleWindowMerger : std::function<bool(std::span<std::int16_t>)> {
    using std::function<bool(std::span<std::int16_t>)>::function;
    using std::function<bool(std::span<std::int16_t>)>::operator=;

    std::function<bool(std::span<const std::int16_t>,std::span<std::uint8_t>)> writeRecord;
    std::function<std::int64_t(std::span<const std::int16_t>,std::span<std::uint8_t>)> writeHistoryResolved;
};

// The ABI has adjacent uint16_t timing fields. On the managed path a single
// Kotlin record write publishes the pair; no other field is in the view.
// The native fallback is also used for older/non-managed sensors.
template <typename Field>
inline bool writeManagedPatchTiming(const BleWindowMerger &processor,Field &warmup,Field &wear,
        std::uint16_t warmupMinutes,std::uint16_t wearMinutes) {
    if constexpr (sizeof(Field)==2) {
        auto *first=reinterpret_cast<std::uint8_t *>(&warmup);
        auto *second=reinterpret_cast<std::uint8_t *>(&wear);
        if (processor.writeRecord &&
                reinterpret_cast<std::uintptr_t>(second)==reinterpret_cast<std::uintptr_t>(first)+2) {
            const std::array<std::int16_t,2> words{std::int16_t(warmupMinutes),std::int16_t(wearMinutes)};
            return processor.writeRecord(words,{first,4});
        }
    }
    return false;
}

template <typename Field>
inline void writePatchTiming(const BleWindowMerger *processor,Field &warmup,Field &wear,
        std::uint16_t warmupMinutes,std::uint16_t wearMinutes) {
    if (processor && writeManagedPatchTiming(*processor,warmup,wear,warmupMinutes,wearMinutes)) return;
    warmup=warmupMinutes;
    wear=wearMinutes;
}

// Call only after the corresponding record write has completed.
template <typename Field>
inline bool writeManagedRecordIndex(const BleWindowMerger &processor,Field &field,Field value) {
    static_assert(sizeof(Field)==1 || sizeof(Field)==2 || sizeof(Field)==4);
    std::array<std::int16_t,(sizeof(Field)+1)/2> words{};
    for (unsigned i=0;i<words.size();++i) words[i]=std::int16_t(std::uint32_t(value)>>(16*i));
    // Stage scalar writes: a failed callback must not alter the published value.
    Field staged=field;
    if (!processor.writeRecord || !processor.writeRecord(words,
            std::span<std::uint8_t>(reinterpret_cast<std::uint8_t *>(&staged),sizeof(staged))) ||
            staged!=value) return false;
    field=staged;
    return true;
}

template <typename Field>
inline void writeRecordIndex(const BleWindowMerger &processor,Field &field,Field value) {
    // Recovery only: callers with already committed rows must preserve visibility.
    if (!writeManagedRecordIndex(processor,field,value)) field=value;
}
}
