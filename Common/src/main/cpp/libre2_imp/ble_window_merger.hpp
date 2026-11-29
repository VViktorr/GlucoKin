#pragma once
#include <array>
#include <cstdint>
#include <functional>
#include <span>

namespace libre2_imp {
// The last three words carry the previous sensor minute, thermistor reference and cache reuse flag.
using BleWindow = std::array<std::int16_t, 243>;
using BleWindowMerger = std::function<bool(std::span<std::int16_t>)>;
}
