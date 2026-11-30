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
#include "nfc_payload.hpp"
#include "decoded_inputs.hpp"
namespace libre2_processing {
inline void write_processing_u32(std::uint8_t*p,std::uint32_t value){write_state_u16(p,std::uint16_t(value));write_state_u16(p+2,std::uint16_t(value>>16));}
inline void write_processing_float(std::uint8_t*p,float value){write_processing_u32(p,std::bit_cast<std::uint32_t>(value));}
inline Configuration configuration_from_state(std::span<const std::uint8_t,state_size>state){
    Configuration c;std::copy_n(state.begin()+state_header_size,configuration_size,c.begin());return c;
}
// Gen1 owns the configuration checksum decision; keep native validation for
// Libre 1/Gen2 and when the JNI callback cannot complete.
inline bool valid_active_configuration(std::span<const std::uint8_t,configuration_size> c,
        const libre2_imp::BleWindowMerger *processor) {
    if (processor) {
        static_assert(configuration_size == 1248);
        std::array<std::int16_t,632> words{};
        for (unsigned i=0;i<624;++i) words[i]=std::int16_t(read_state_u16(c.data()+2*i));
        if ((*processor)(words) && words[625]==1) return words[624]==1;
    }
    return valid_configuration(c);
}
// The checked callback distinguishes an invalid configuration from an unavailable bridge.
enum class ManagedConfigurationUpdate { unavailable, rejected, applied };

template<std::size_t MessageWords>
inline ManagedConfigurationUpdate checked_gen1_configuration(Configuration &c,std::uint32_t timestamp,
        const libre2_imp::BleWindowMerger &processor) {
    static_assert(configuration_size==1248 && MessageWords>627);
    std::array<std::int16_t,MessageWords> words{};
    for (unsigned i=0;i<624;++i) words[i]=std::int16_t(read_state_u16(c.data()+2*i));
    words[624]=std::int16_t(timestamp);
    words[625]=std::int16_t(timestamp>>16);
    if (!processor(words) || words[627]!=1) return ManagedConfigurationUpdate::unavailable;
    if (words[626]!=1) return ManagedConfigurationUpdate::rejected;
    for (unsigned i=0;i<624;++i) write_state_u16(c.data()+2*i,std::uint16_t(words[i]));
    return ManagedConfigurationUpdate::applied;
}

inline bool apply_gen1_nfc_configuration(Configuration &c, std::uint32_t timestamp,
        const libre2_imp::BleWindowMerger &processor) {
    static_assert(configuration_size == 1248);
    // The NFC callback already owns the unpacked FRAM records and factory divisors.
    std::array<std::int16_t,627> words{};
    for (unsigned i=0;i<624;++i) words[i]=std::int16_t(read_state_u16(c.data()+2*i));
    words[624]=std::int16_t(timestamp);
    words[625]=std::int16_t(timestamp>>16);
    if (!processor(words) || words[626]!=1) return false;
    for (unsigned i=0;i<624;++i) write_state_u16(c.data()+2*i,std::uint16_t(words[i]));
    return true;
}
inline Configuration apply_nfc_payload(Configuration c,const NfcPayload& payload,std::uint32_t algorithm_timestamp,
        std::span<const float> gen1_divisors={}){
    const auto minute=nfc_payload_minute(payload);const auto raw=nfc_raw_cache(payload);
    write_processing_u32(c.data()+4,algorithm_timestamp);write_state_u16(c.data()+0xe,payload.fram_age);write_state_u16(c.data()+0x10,minute);
    write_state_u16(c.data()+0x180,std::uint16_t(payload.factory.references.upper));write_state_u16(c.data()+0x182,std::uint16_t(payload.factory.references.lower));
    const auto adjustment = read_state_u16(c.data()+12);
    auto coefficients = payload.prepared_cache ? payload.prepared_coefficients :
        calculate_factory_coefficients(payload.factory.index,adjustment,payload.factory.correction_code);
    if (payload.prepared_cache) {
        if (gen1_divisors.empty()) {
            coefficients.divisor = adjust_factory_divisor(coefficients.divisor,adjustment,payload.factory.correction_code);
        } else {
            const auto slot = std::size_t(std::max(0, int(adjustment) - 180));
            coefficients.divisor = gen1_divisors[std::min(slot, gen1_divisors.size() - 1)];
        }
    }
    write_processing_float(c.data()+0x188,coefficients.offset);write_processing_float(c.data()+0x18c,coefficients.divisor);
    c[0x190]=payload.factory.correction_code;c[0x191]=payload.factory.average_delta;c[0x192]=payload.factory.peak_delta;
    for(unsigned i=0;i<80;++i)write_state_u16(c.data()+0x194+2*i,raw.trend[i]);
    for(unsigned i=0;i<160;++i)write_state_u16(c.data()+0x234+2*i,raw.history[i]);
    return c;
}
inline bool write_gen1_numeric_configuration(Configuration &configuration,
        const NumericParameters &parameters,const NumericResult &numeric,
        const libre2_imp::BleWindowMerger *processor) {
    if (!processor) return false;
    static_assert(configuration_size == 1248);
    // Configuration, reference anchors, factory history, reported history, and result fields.
    std::array<std::int16_t,899> words;
    for(unsigned i=0;i<624;++i) words[i]=std::int16_t(read_state_u16(configuration.data()+2*i));
    const auto store=[&](unsigned index,float value) {
        const auto bits=std::bit_cast<std::uint32_t>(value);
        words[index]=std::int16_t(bits);
        words[index+1]=std::int16_t(bits>>16);
    };
    for(unsigned i=0;i<3;++i) store(624+2*i,numeric.reference[i]);
    for(unsigned i=0;i<32;++i) {
        store(630+3*i,numeric.history_glucose[i]);
        words[632+3*i]=std::int16_t(numeric.history_source_status[i]);
    }
    for(unsigned i=0;i<31;++i) {
        const auto &entry=numeric.state.history[i];
        const unsigned slot=726+5*i;
        words[slot]=std::int16_t(entry.glucose);
        words[slot+1]=std::int16_t(entry.quality);
        words[slot+2]=std::int16_t(entry.minute);
        store(slot+3,entry.filtered_glucose);
    }
    words[881]=std::int16_t(parameters.age);
    words[882]=std::int16_t(numeric.glucose);
    words[883]=std::int16_t(numeric.quality);
    words[884]=std::int16_t(numeric.secondary_glucose);
    words[885]=numeric.rate_hundredths;
    words[886]=std::int16_t(numeric.history_count);
    words[887]=std::int16_t(numeric.rate_quality);
    words[888]=std::int16_t(numeric.temperature_tenths);
    words[889]=numeric.input_rejected;
    words[890]=parameters.is_scan;
    words[891]=std::int16_t(parameters.history_first_index);
    words[892]=std::int16_t(parameters.history_last_valid_index);
    words[893]=std::int16_t(numeric.arrow);
    words[894]=std::int16_t(numeric.range_category);
    store(895,numeric.current.filtered_glucose);
    store(897,numeric.current.filtered_rate);
    if (!(*processor)(words)) return false;
    for(unsigned i=0;i<624;++i) write_state_u16(configuration.data()+2*i,std::uint16_t(words[i]));
    return true;
}
inline void write_numeric_configuration(Configuration &configuration,
        const NumericParameters &parameters, const NumericResult &numeric,
        const libre2_imp::BleWindowMerger *processor=nullptr) {
    if (write_gen1_numeric_configuration(configuration,parameters,numeric,processor)) return;
    for (unsigned i = 0; i < 3; ++i) {
        write_processing_float(configuration.data() + 0x34 + 4 * i, numeric.reference[i]);
    }
    if (!numeric.input_rejected) {
        cache_new_factory_history(configuration, numeric.history_glucose.data(),
                numeric.history_source_status.data(), parameters.history_first_index,
                parameters.history_last_valid_index);
    }

    // Persist the result directly instead of building the native work area.
    auto *result = configuration.data() + configuration_result_offset;
    std::fill_n(result, persisted_result_size, 0);
    const auto word = [result](unsigned offset, std::uint16_t value) {
        write_state_u16(result + offset, value);
    };
    word(0, parameters.age);
    word(2, numeric.glucose);
    word(4, numeric.quality);
    word(6, numeric.secondary_glucose);
    word(8, std::uint16_t(numeric.rate_hundredths));
    word(10, numeric.history_count);
    if(parameters.is_scan) {
        const auto footer_age=read_state_u16(configuration.data()+0x184);
        const auto fram_age=read_state_u16(configuration.data()+0xe);
        if(footer_age&&fram_age>footer_age)word(12,fram_age-footer_age);
    }
    word(14, numeric.rate_quality);
    write_processing_float(result + 16, numeric.current.filtered_glucose);
    write_processing_float(result + 20, numeric.current.filtered_rate);
    write_processing_u32(result + 24, numeric.input_rejected ? 1u : 0u);
    write_processing_u32(result + 32, numeric.arrow);
    write_processing_u32(result + 36, numeric.range_category);
    write_processing_u32(result + 40, 1);
    word(46, numeric.temperature_tenths);
    for (unsigned i = 0; i < 31; ++i) {
        const auto &entry = numeric.state.history[i];
        const unsigned offset = 48 + 10 * i;
        word(offset, entry.glucose);
        word(offset + 2, entry.quality);
        word(offset + 4, entry.minute);
        write_processing_float(result + offset + 6, entry.filtered_glucose);
    }
    update_configuration_checksum(configuration);
}
// The complete managed numeric pipeline prepares, evaluates and serializes the
// configuration in one exchange; native processing remains the fallback.
inline bool process_gen1_numeric_configuration(Configuration &configuration,NumericResult &numeric,
        bool is_scan,bool final_scan,InputDisposition &disposition,
        const libre2_imp::BleWindowMerger *processor) {
    if (!processor) return false;
    std::array<std::int16_t,1830> words{};
    for (unsigned i=0;i<624;++i) words[i]=std::int16_t(read_state_u16(configuration.data()+2*i));
    words[624]=std::int16_t((unsigned(final_scan)<<1)|unsigned(is_scan));
    if (!(*processor)(words) || words[1825]!=1 || words[1824]<0 || words[1824]>3) return false;
    disposition=static_cast<InputDisposition>(words[1824]);
    if (disposition==InputDisposition::accepted) {
        read_gen1_numeric_result(numeric,std::span<const std::int16_t,1200>(words.data()+624,1200),
            std::uint16_t(words[1826]));
        for (unsigned i=0;i<624;++i) write_state_u16(configuration.data()+2*i,std::uint16_t(words[i]));
    }
    return true;
}
// Verified Gen1 samples are already owned by the managed callback. No partial
// update is published when the checksum or numeric input window is rejected.
struct Gen1ResultProjection {
    std::array<std::int16_t,138> words{};
    bool available{};
};
inline ManagedConfigurationUpdate process_gen1_frame(Configuration &configuration,NumericResult &numeric,
        std::uint32_t timestamp,bool is_scan,bool final_scan,InputDisposition &disposition,
        const libre2_imp::BleWindowMerger *processor,Gen1ResultProjection *projection=nullptr) {
    if (!processor) return ManagedConfigurationUpdate::unavailable;
    std::array<std::int16_t,1980> words{};
    if (projection) projection->available=false;
    for (unsigned i=0;i<624;++i) words[i]=std::int16_t(read_state_u16(configuration.data()+2*i));
    words[624]=std::int16_t(timestamp);
    words[625]=std::int16_t(timestamp>>16);
    words[626]=std::int16_t((unsigned(final_scan)<<1)|unsigned(is_scan));
    if (!(*processor)(words) || words[1825]!=1 || words[1824]<0 || words[1824]>4)
        return ManagedConfigurationUpdate::unavailable;
    if (words[1824]==4) return ManagedConfigurationUpdate::rejected;
    disposition=static_cast<InputDisposition>(words[1824]);
    if (disposition!=InputDisposition::accepted) return ManagedConfigurationUpdate::rejected;
    read_gen1_numeric_result(numeric,std::span<const std::int16_t,1200>(words.data()+624,1200),
        std::uint16_t(words[1826]));
    for (unsigned i=0;i<624;++i) write_state_u16(configuration.data()+2*i,std::uint16_t(words[i]));
    if (projection && words[1978]==1 && words[1840]>=0 && words[1840]<=32) {
        std::copy_n(words.begin()+1840,projection->words.size(),projection->words.begin());
        projection->available=true;
    }
    return ManagedConfigurationUpdate::applied;
}
struct NfcProcessingResult {
    bool accepted{};
    // JugglucoNG: a BLE frame refused because the sensor is past its wear and the grace.
    bool past_wear{};
    NumericResult numeric{};
    PersistentState state{};
    Gen1ResultProjection projection{};
};
// Active EU decrypted NFC path with an initialized state for this same sensor.
// Timestamp is the native algorithm's seconds since 2010-01-01.
inline NfcProcessingResult process_active_nfc(std::span<const std::uint8_t,344>fram,
        std::span<const std::uint8_t,state_size>previous,std::uint32_t algorithm_timestamp,NfcRecordFormat format=NfcRecordFormat::libre2, const std::int16_t *gen1_records=nullptr, std::span<const float> gen1_divisors={}, const libre2_imp::BleWindowMerger *processor=nullptr){
    NfcProcessingResult out{};const auto payload=decode_nfc_payload(fram,format,gen1_records);
    if(!has_state_header(previous) ||
        !payload.checksums_valid||!payload.pointers_valid||!payload.readable())return out;
    auto c=configuration_from_state(previous);
    InputDisposition frame_disposition{};
    if (payload.prepared_cache && processor && !gen1_divisors.empty()) {
        const auto frame=process_gen1_frame(c,out.numeric,algorithm_timestamp,true,
            payload.final_readings(),frame_disposition,processor,&out.projection);
        if (frame==ManagedConfigurationUpdate::rejected) return out;
        if (frame==ManagedConfigurationUpdate::applied) {
            out.state=replace_configuration(previous,c);
            out.accepted=true;
            return out;
        }
    }
    const auto managed=payload.prepared_cache && processor && !gen1_divisors.empty() ?
        checked_gen1_configuration<640>(c,algorithm_timestamp,*processor) :
        ManagedConfigurationUpdate::unavailable;
    if (managed==ManagedConfigurationUpdate::rejected) return out;
    if (managed==ManagedConfigurationUpdate::unavailable) {
        if (!valid_active_configuration(previous.subspan<state_header_size,configuration_size>(),
                payload.prepared_cache ? processor : nullptr)) return out;
        if (!payload.prepared_cache || !processor || gen1_divisors.empty() ||
                !apply_gen1_nfc_configuration(c,algorithm_timestamp,*processor)) {
            c=apply_nfc_payload(c,payload,algorithm_timestamp,gen1_divisors);
        }
    }
    InputDisposition disposition{};
    if (payload.prepared_cache && process_gen1_numeric_configuration(c,out.numeric,true,
            payload.final_readings(),disposition,processor)) {
        if (disposition!=InputDisposition::accepted) return out;
        out.state=replace_configuration(previous,c);
        out.accepted=true;
        return out;
    }
    const auto inputs=prepare_decoded_inputs(c,true,payload.prepared_cache ? processor : nullptr,
        payload.final_readings());
    if(inputs.disposition!=InputDisposition::accepted)return out;
    out.numeric=evaluate_numeric(inputs.trend,inputs.history,inputs.parameters,inputs.previous,payload.prepared_cache ? processor : nullptr);
    write_numeric_configuration(c, inputs.parameters, out.numeric,payload.prepared_cache ? processor : nullptr);
    out.state = replace_configuration(previous, c);
    out.accepted = true;
    return out;
}
} // namespace libre2_processing
