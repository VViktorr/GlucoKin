/*      This file is part of Juggluco, an Android app to receive and display         */
/*      glucose values from Freestyle Libre 2(+), Libre 3(+), Dexcom G7/ONE+,        */
/*      Sibionics GS1Sb and GS3, Accu-Chek SmartGuide, CareSens Air and              */
/*      Aidex X sensors.                                                             */
/*                                                                                   */
/*      Copyright (C) 2021 Jaap Korthals Altes <jaapkorthalsaltes@gmail.com>         */
/*                                                                                   */
/*      Juggluco is free software: you can redistribute it and/or modify             */
/*      it under the terms of the GNU General Public License as published            */
/*      by the Free Software Foundation, either version 3 of the License, or         */
/*      (at your option) any later version.                                          */
/*                                                                                   */
/*      Juggluco is distributed in the hope that it will be useful, but              */
/*      WITHOUT ANY WARRANTY; without even the implied warranty of                   */
/*      MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.                         */
/*      See the GNU General Public License for more details.                         */
/*                                                                                   */
/*      You should have received a copy of the GNU General Public License            */
/*      along with Juggluco. If not, see <https://www.gnu.org/licenses/>.            */
/*                                                                                   */
/*      Sun Nov 15 13:57:27 CET 2026                                                 */

#pragma once
// Decrypted 344-byte NFC payload and raw-cache ordering. Encryption and the
// activation protocol are separate. See the cross-sensor verification.
#include "recovered_components.hpp"
#include "persistent_state.hpp"
namespace libre2_processing {
enum class NfcRecordFormat { libre2, libre1 };
struct NfcPayload {
    std::array<std::uint16_t,80> trend{};
    std::array<std::uint16_t,160> history{};
    FactoryMetadata factory{};
    std::uint16_t fram_age{},footer_age{};
    std::uint8_t trend_pointer{},history_pointer{};
    bool readable_phase{};
    bool checksums_valid{},pointers_valid{};
    bool prepared_cache{};
    std::uint16_t prepared_minute{};
    FactoryCoefficients prepared_coefficients{};

    std::uint16_t prepared_reading_delay_minutes{};

    bool readable() const {return readable_phase;}
    bool final_readings() const {return footer_age&&fram_age>=footer_age;}
    std::uint16_t reading_age() const {return final_readings()?footer_age:fram_age;}
    std::uint32_t reading_time(std::uint32_t now) const {
        const unsigned delay = prepared_cache ? prepared_reading_delay_minutes : fram_age-reading_age();
        return now-std::min(now,60u*delay);
    }
};
// The ring points to the next write slot. The age word can lead it by a
// minute while NFC reads span an update. Retain the latest matching minute.
inline std::uint16_t nfc_processing_minute(std::uint16_t fram_age,std::uint8_t trend_pointer){
    return std::uint16_t(fram_age-((unsigned(fram_age)-unsigned(trend_pointer))&15u));
}
struct NfcRawCache {std::array<std::uint16_t,80>trend{};std::array<std::uint16_t,160>history{};};
// Serialized native raw cache: young rings contain only completed records at
// the beginning, with zero-filled unused tail. Working-window shifts happen
// afterwards. This operates on an active decrypted payload, before expiry.
inline std::uint16_t nfc_payload_minute(const NfcPayload& payload) {
    return payload.prepared_cache ? payload.prepared_minute :
        nfc_processing_minute(payload.reading_age(), payload.trend_pointer);
}
inline NfcRawCache nfc_raw_cache(const NfcPayload& payload){
    if (payload.prepared_cache) return {payload.trend, payload.history};
    NfcRawCache out{};const unsigned minute=nfc_processing_minute(payload.reading_age(),payload.trend_pointer);
    const unsigned nt=std::min(minute,16u),nh=std::min(minute<2?0u:(minute-2)/15u,32u);
    const unsigned tstart=minute<16?(16u-payload.trend_pointer)%16u:0u;
    const unsigned hstart=minute<482?(32u-payload.history_pointer)%32u:0u;
    for(unsigned i=0;i<nt;++i)for(unsigned j=0;j<5;++j)out.trend[5*i+j]=payload.trend[5*((tstart+i)%16)+j];
    for(unsigned i=0;i<nh;++i)for(unsigned j=0;j<5;++j)out.history[5*i+j]=payload.history[5*((hstart+i)%32)+j];
    return out;
}
inline std::array<std::uint16_t,5> unpack_nfc_record(
        std::span<const std::uint8_t,6> bytes,std::uint16_t thermistor_reference,NfcRecordFormat format=NfcRecordFormat::libre2){
    std::uint64_t bits=0;
    for(unsigned i=0;i<6;++i)bits|=std::uint64_t(bytes[i])<<(8*i);
    const int delta=int((bits>>38)&0x1ff);
    const int denominator=int(thermistor_reference)+((bits>>47)?-delta:delta);
    const auto high=std::uint16_t((bits>>14)&0xc00),low=std::uint16_t((bits>>14)&0x3ff);
    const bool legacy=format==NfcRecordFormat::libre1;
    return {std::uint16_t(bits&0x3fff),std::uint16_t((bits>>26)&0xfff),
        std::uint16_t(legacy?(high?high:low):high),std::uint16_t(denominator),
        std::uint16_t(legacy?(high?low&0x1ff:0):low)};
}
inline NfcPayload decode_nfc_payload(std::span<const std::uint8_t,344> fram,NfcRecordFormat format=NfcRecordFormat::libre2, const std::int16_t *gen1_records=nullptr){
    NfcPayload out{};
    const bool prepared = gen1_records && format == NfcRecordFormat::libre2;
    if (prepared) {
        const auto *factory = gen1_records + 241;
        out.factory = {{factory[0], factory[1], std::uint16_t(factory[2])},
            std::uint16_t(factory[3]), std::uint16_t(factory[4]), std::uint8_t(factory[5]),
            std::uint8_t(factory[6]), std::uint8_t(factory[7])};
    } else {
        out.factory = decode_factory_metadata(fram);
    }

    out.trend_pointer=fram[26];out.history_pointer=fram[27];
    // The footer caps the age of the records even while the sensor clock
    // continues. Align the trend ring against that cap after wear ends.
    if (prepared) {
        // Kotlin only supplies the prepared window after validating the ring positions.
        out.pointers_valid = true;
        out.checksums_valid = gen1_records[253] == 1;
        out.fram_age = std::uint16_t(gen1_records[254]);
        out.footer_age = std::uint16_t(gen1_records[255]);
        out.readable_phase = gen1_records[256] == 1;
        out.prepared_reading_delay_minutes = std::uint16_t(gen1_records[257]);
    } else {
        out.fram_age=read_state_u16(fram.data()+316);
        out.footer_age=read_state_u16(fram.data()+0x146);
        out.readable_phase=fram[4]>=2&&fram[4]<=4;
        const unsigned age=out.reading_age();
        const unsigned lag=(age-out.trend_pointer)&15u;
        out.pointers_valid=out.trend_pointer<16&&out.history_pointer<32&&lag<=std::min(age,5u);
        out.checksums_valid=true;
        constexpr unsigned starts[]{0,24,320},ends[]{24,320,344};
        for(unsigned i=0;i<3;++i)out.checksums_valid&=
            state_crc(fram.subspan(starts[i]+2,ends[i]-starts[i]-2))==read_state_u16(fram.data()+starts[i]);
    }
    if(!out.pointers_valid)return out;
    if (prepared) {
        out.prepared_cache = true;
        const auto coefficient = [gen1_records](unsigned index) {
            const auto low = std::uint32_t(std::uint16_t(gen1_records[index]));
            const auto high = std::uint32_t(std::uint16_t(gen1_records[index + 1]));
            return std::bit_cast<float>(low | (high << 16));
        };
        out.prepared_coefficients = {coefficient(249), coefficient(251)};
        out.prepared_minute = std::uint16_t(gen1_records[240]);
        std::copy_n(gen1_records, out.trend.size(), out.trend.begin());
        std::copy_n(gen1_records + out.trend.size(), out.history.size(), out.history.begin());
        return out;
    }
    auto unpack=[&](unsigned start,unsigned count,unsigned pointer,auto& records){
        for(unsigned i=0;i<count;++i){
            const auto offset=start+6*((pointer+i)%count);
            const auto record=unpack_nfc_record(std::span<const std::uint8_t,6>(fram.data()+offset,6),out.factory.references.temperature_reference,format);
            std::copy(record.begin(),record.end(),records.begin()+5*i);
        }
    };
    unpack(28,16,out.trend_pointer,out.trend);
    unpack(124,32,out.history_pointer,out.history);
    return out;
}
} // namespace libre2_processing
