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
};

inline std::array<std::int16_t,10> readingWords(std::uint32_t time,int id,int glucose,int trend,float rate) {
    const std::array<std::uint32_t,5> fields{time,std::uint32_t(id),std::uint32_t(glucose),
        std::uint32_t(trend),std::bit_cast<std::uint32_t>(rate)};
    std::array<std::int16_t,10> words{};
    for (unsigned i=0;i<fields.size();++i) {
        words[2*i]=std::int16_t(fields[i]);
        words[2*i+1]=std::int16_t(fields[i]>>16);
    }
    return words;
}
}
