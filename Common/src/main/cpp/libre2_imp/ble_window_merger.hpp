#pragma once
#include <array>
#include <algorithm>
#include <vector>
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

// Validate Kotlin's serialized bytes in a private buffer before a caller
// publishes any part of a mapped record.
inline bool stageRecordWords(const BleWindowMerger &processor,
        std::span<const std::int16_t> words,std::span<std::uint8_t> staged) {
    if (!processor.writeRecord || staged.empty() ||
        words.size()!=(staged.size()+1)/2 || !processor.writeRecord(words,staged)) return false;
    for (std::size_t i=0;i<staged.size();++i)
        if (staged[i]!=std::uint8_t(std::uint16_t(words[i/2])>>(8*(i%2)))) return false;
    return true;
}

// Gen1 scan batch ABI: 4 header words, up to 32 entries of 7 words.
// Resolve the conflicts in Kotlin on a private copy, then verify every byte
// against the returned commit mask before publishing any mapped row.
inline std::int64_t stageHistoryBatch(const BleWindowMerger &processor,
        std::span<const std::int16_t> words,std::span<std::uint8_t> destination) {
    if (words.size()!=228 || destination.empty()) return -1;
    const auto count=std::uint16_t(words[0]);
    const auto stride=std::uint16_t(words[2]);
    const auto first=std::uint16_t(words[3]);
    if (!count || count>32 || stride<12 || destination.size()%stride ||
        destination.size()/stride>65535) return -1;
    std::array<std::size_t,32> offsets{};
    for (unsigned i=0;i<count;++i) {
        const auto position=std::uint16_t(words[4+7*i]);
        if (position<first || std::size_t(position-first)>=destination.size()/stride) return -1;
        offsets[i]=std::size_t(position-first)*stride;
    }
    const std::vector<std::uint8_t> original(destination.begin(),destination.end());
    auto staged=original;
    std::int64_t mask=-1;
    if (processor.writeHistoryResolved) mask=processor.writeHistoryResolved(words,staged);
    else if (processor.writeRecord && processor.writeRecord(words,staged))
        mask=std::int64_t((std::uint64_t(1)<<count)-1);
    if (mask<0 || (std::uint64_t(mask)>>count)) return -1;
    auto expected=original;
    for (unsigned i=0;i<count;++i) {
        if (!(std::uint64_t(mask)&(std::uint64_t(1)<<i))) continue;
        for (unsigned j=0;j<12;++j)
            expected[offsets[i]+j]=std::uint8_t(std::uint16_t(words[5+7*i+j/2])>>(8*(j%2)));
    }
    if (staged!=expected || !std::equal(original.begin(),original.end(),destination.begin())) return -1;
    for (unsigned i=0;i<count;++i) {
        if (std::uint64_t(mask)&(std::uint64_t(1)<<i))
            std::copy_n(staged.data()+offsets[i],12,destination.data()+offsets[i]);
    }
    return mask;
}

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
            std::array<std::uint8_t,4> staged{};
            if (!stageRecordWords(processor,words,staged)) return false;
            warmup=warmupMinutes;
            wear=wearMinutes;
            return true;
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
    std::array<std::uint8_t,sizeof(Field)> staged{};
    if (!stageRecordWords(processor,words,staged)) return false;
    field=std::bit_cast<Field>(staged);
    return true;
}

template <typename Field>
inline void writeRecordIndex(const BleWindowMerger &processor,Field &field,Field value) {
    // Recovery only: callers with already committed rows must preserve visibility.
    if (!writeManagedRecordIndex(processor,field,value)) field=value;
}
}
