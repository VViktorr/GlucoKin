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
#include "temporal_current.hpp"
#include "temporal_history.hpp"
#include "reference_cache.hpp"
#include "input_window.hpp"
#include "../ble_window_merger.hpp"
namespace libre2_processing {
// Inputs are unpacked/decrypted native records. nfc_payload.hpp unpacks a
// decrypted NFC ring; decoded_inputs.hpp supplies the recovered input windows.
// Encryption, activation protocol and lifecycle/JNI error wrappers remain
// separate layers. Reference-anchor refresh and compact factory-history cache
// updates are implemented below.
// Indices are the preprocessor's absolute 15-minute history indices.
struct NumericParameters {
    CalibrationParameters calibration;
    std::uint16_t age{},history_first_index{},history_last_valid_index{};
    std::uint16_t new_history_first_index{},history_source_offset{};
    std::uint8_t current_trend_index=15,current_history_index=31,feature_bits=14;
    bool is_scan=true;
    // Legacy version-0 states report history on the sensor's quarter hour.
    std::uint8_t history_output_delay_minutes=2;
    std::uint16_t maximum=500,minimum=40,low=70,high=240;
    // Elapsed minutes use the activation/system clock, distinct from age.
    // ffffffff retains the age-based assumption used by the old mature corpus.
    std::uint32_t elapsed_minutes=0xffffffffu;
    std::uint16_t wear_minutes=20160;
    std::uint16_t warmup_minutes=60;
    std::array<float,3>reference{4294967296.f,4294967296.f,4294967296.f};
    bool blend_previous_current=true;
};
struct NumericState {
    std::uint16_t minute{};
    float filtered_glucose{},filtered_rate{};
    std::uint16_t rate_quality{};
    std::array<PersistedHistory,31>history{};
};
struct NumericResult {
    std::array<std::uint16_t,80>trend_raw;
    std::array<std::uint16_t,160>history_raw;
    std::array<float,80>trend_temperature{};
    std::array<float,160>history_temperature{};
    std::array<float,16>trend_glucose{};
    std::array<float,32>history_glucose{},history_correction{};
    std::array<std::uint16_t,32>history_source_status{};
    std::array<TemporalSample,32>filtered_history{};
    std::array<float,3>reference{};
    float current_correction{};
    CurrentEstimates current{};
    float reported_glucose{},reported_rate{};
    std::uint16_t glucose{},secondary_glucose{};
    std::uint16_t history_count{};
    std::uint16_t quality{},rate_quality{};
    std::uint16_t temperature_tenths=999;
    bool input_rejected{};
    bool display_range_valid{};
    unsigned arrow{},range_category{};
    std::int16_t rate_hundredths{};
    NumericState state;
};
inline void calibrate_gen1_ble_records(unsigned count, unsigned radius, float *output,
        std::uint16_t *raw, float *glucose, const CalibrationParameters &p,
        const libre2_imp::BleWindowMerger *processor) {
    if (processor) {
        // Raw words, temperature outputs, glucose outputs, then calibration parameters.
        std::array<std::int16_t,552> words{};
        std::copy_n(raw,count*5,words.begin());
        words[544]=count;
        words[545]=p.adc_upper;
        words[546]=p.adc_lower;
        words[547]=std::int16_t(p.temperature_coefficient_milli);
        const auto store=[&](unsigned index,float value) {
            const auto bits=std::bit_cast<std::uint32_t>(value);
            words[index]=std::int16_t(bits);
            words[index+1]=std::int16_t(bits>>16);
        };
        store(548,p.glucose.divisor);
        store(550,p.glucose.offset);
        if ((*processor)(words)) {
            const auto load=[&](unsigned index) {
                const auto low=std::uint32_t(std::uint16_t(words[index]));
                const auto high=std::uint32_t(std::uint16_t(words[index+1]));
                return std::bit_cast<float>(low | (high<<16));
            };
            for (unsigned i=0;i<count*5;++i) {
                raw[i]=std::uint16_t(words[i]);
                output[i]=load(160+2*i);
            }
            for (unsigned i=0;i<count;++i) glucose[i]=load(480+2*i);
            return;
        }
    }
    calibrate_raw_records(count,radius,output,raw,glucose,p);
}
inline std::array<TemporalSample,32> filter_gen1_ble_history(const float *glucose,
        const std::uint16_t *status, const libre2_imp::BleWindowMerger *processor) {
    if (processor) {
        std::array<std::int16_t,96> words;
        for (unsigned i=0;i<32;++i) {
            const auto bits = std::bit_cast<std::uint32_t>(glucose[i]);
            words[3*i] = std::int16_t(bits);
            words[3*i+1] = std::int16_t(bits >> 16);
            words[3*i+2] = std::int16_t(status[i]);
        }
        if ((*processor)(words)) {
            std::array<TemporalSample,32> result{};
            for (unsigned i=0;i<32;++i) {
                const auto low = std::uint32_t(std::uint16_t(words[3*i]));
                const auto high = std::uint32_t(std::uint16_t(words[3*i+1]));
                result[i] = {std::bit_cast<float>(low | (high << 16)), std::uint16_t(words[3*i+2]), 0};
            }
            return result;
        }
    }
    return filter_calibrated_history(glucose,status);
}
inline std::pair<CurrentEstimates,CurrentQuality> project_gen1_ble_current(const float *trend,
        const std::uint16_t *status, const TemporalSample *history, unsigned age,
        unsigned ti, unsigned hi, float previous_glucose, float previous_rate, std::uint16_t gap,
        float correction, std::uint16_t previous_quality, bool require_history,
        const libre2_imp::BleWindowMerger *processor) {
    if (processor) {
        std::array<std::int16_t,156> words;
        const auto store=[&](unsigned index,float value) {
            const auto bits = std::bit_cast<std::uint32_t>(value);
            words[index]=std::int16_t(bits);
            words[index+1]=std::int16_t(bits>>16);
        };
        for (unsigned i=0;i<16;++i) {
            store(3*i,trend[i]);
            words[3*i+2]=std::int16_t(status[i]);
        }
        for (unsigned i=0;i<32;++i) {
            store(48+3*i,history[i].glucose);
            words[50+3*i]=std::int16_t(history[i].status);
        }
        words[144]=std::int16_t(age);
        words[145]=std::int16_t(ti);
        words[146]=std::int16_t(hi);
        words[147]=std::int16_t(gap);
        words[148]=std::int16_t(previous_quality);
        words[149]=require_history;
        store(150,previous_glucose);
        store(152,previous_rate);
        store(154,correction);
        if ((*processor)(words)) {
            const auto load=[&](unsigned index) {
                return std::bit_cast<float>(std::uint32_t(std::uint16_t(words[index])) |
                    (std::uint32_t(std::uint16_t(words[index+1]))<<16));
            };
            CurrentQuality quality{};
            for(unsigned i=0;i<4;++i) quality.rate_status[i]=std::uint16_t(words[10+i]);
            quality.rate_disagreement=std::uint16_t(words[14]);
            quality.context_status=std::uint16_t(words[15]);
            return {{load(0),load(2),load(4),load(6),load(8)},quality};
        }
    }
    return {combine_current_projections(trend,status,history,age,ti,hi,previous_glucose,
                previous_rate,gap,correction,previous_quality),
        current_quality(trend,status,history,age,ti,hi,require_history)};
}
inline bool format_gen1_ble_reading(NumericResult &r, const NumericParameters &p,
        std::uint16_t trend_status,std::uint16_t record_status,const CurrentQuality &quality,
        bool require_history,const libre2_imp::BleWindowMerger *processor) {
    if (!processor) return false;
    std::array<std::int16_t,24> words;
    const auto store=[&](unsigned index,float value) {
        const auto bits=std::bit_cast<std::uint32_t>(value);
        words[index]=std::int16_t(bits);
        words[index+1]=std::int16_t(bits>>16);
    };
    store(0,r.current.filtered_glucose);
    store(2,r.current.filtered_rate);
    store(4,r.current.reported_rate);
    store(6,r.trend_temperature[p.current_trend_index*5+1]);
    words[8]=std::int16_t(p.minimum);
    words[9]=std::int16_t(p.maximum);
    words[10]=std::int16_t(p.low);
    words[11]=std::int16_t(p.high);
    words[12]=std::int16_t(p.warmup_minutes);
    const auto elapsed=p.elapsed_minutes==0xffffffffu?p.age:p.elapsed_minutes;
    words[13]=std::int16_t(elapsed);
    words[14]=std::int16_t(elapsed>>16);
    words[15]=std::int16_t(trend_status);
    words[16]=std::int16_t(record_status);
    words[17]=std::int16_t(quality.rate_disagreement);
    words[18]=std::int16_t(quality.context_status);
    for (unsigned i=0;i<4;++i) words[19+i]=std::int16_t(quality.rate_status[i]);
    words[23]=require_history;
    if (!(*processor)(words)) return false;
    const auto load=[&](unsigned index) {
        return std::bit_cast<float>(std::uint32_t(std::uint16_t(words[index])) |
            (std::uint32_t(std::uint16_t(words[index+1]))<<16));
    };
    r.current.filtered_glucose=load(0);
    r.current.filtered_rate=load(2);
    r.current.reported_rate=r.reported_rate=load(4);
    r.reported_glucose=load(6);
    r.quality=std::uint16_t(words[8]);
    r.trend_raw[5*p.current_trend_index+4]|=std::uint16_t(words[9]);
    r.rate_quality=std::uint16_t(words[10]);
    r.glucose=std::uint16_t(words[11]);
    r.secondary_glucose=std::uint16_t(words[12]);
    r.rate_hundredths=words[13];
    r.arrow=std::uint16_t(words[14]);
    r.range_category=std::uint16_t(words[15]);
    r.temperature_tenths=std::uint16_t(words[16]);
    r.display_range_valid=words[17]!=0;
    return true;
}
inline bool correct_gen1_signal(NumericResult &result, const NumericParameters &p,
        const std::uint16_t *status,unsigned prepared_first,
        const libre2_imp::BleWindowMerger *processor) {
    if (!processor) return false;
    std::array<std::int16_t,108> words;
    const auto store=[&](unsigned index,float value) {
        const auto bits=std::bit_cast<std::uint32_t>(value);
        words[index]=std::int16_t(bits);
        words[index+1]=std::int16_t(bits>>16);
    };
    for(unsigned i=0;i<32;++i) {
        store(3*i,result.history_glucose[i]);
        words[3*i+2]=std::int16_t(status[i]);
    }
    for(unsigned i=0;i<3;++i) store(96+2*i,p.reference[i]);
    words[102]=std::int16_t(p.age);
    words[103]=std::int16_t(p.history_first_index);
    words[104]=std::int16_t(p.history_last_valid_index);
    words[105]=std::int16_t(prepared_first);
    words[106]=std::int16_t(p.history_source_offset);
    words[107]=p.feature_bits;
    if (!(*processor)(words)) return false;
    const auto load=[&](unsigned index) {
        return std::bit_cast<float>(std::uint32_t(std::uint16_t(words[index])) |
            (std::uint32_t(std::uint16_t(words[index+1]))<<16));
    };
    for(unsigned i=0;i<3;++i) result.reference[i]=load(2*i);
    for(unsigned i=0;i<32;++i) result.history_correction[i]=load(6+2*i);
    result.current_correction=load(70);
    return true;
}
struct CurrentInputQuality {
    std::uint16_t record_status;
    bool require_history;
};
inline CurrentInputQuality qualify_current_input(std::span<const std::uint16_t,80> trend,
        const NumericParameters &p, const libre2_imp::BleWindowMerger *processor) {
    const auto offset=5*p.current_trend_index;
    const auto elapsed=p.elapsed_minutes==0xffffffffu?p.age:p.elapsed_minutes;
    const auto status=trend[offset+4];
    const auto adc=std::int16_t(trend[offset]);
    if (processor) {
        std::array<std::int16_t,8> words{
            std::int16_t(status),adc,p.calibration.adc_lower,std::int16_t(p.current_history_index),
            std::int16_t(p.age),std::int16_t(elapsed),std::int16_t(elapsed>>16),std::int16_t(p.wear_minutes),
        };
        if ((*processor)(words)) return {std::uint16_t(words[0]),words[1]!=0};
    }
    const auto eligible=eligible_input_window(true,p.current_history_index,p.age,elapsed,p.wear_minutes);
    return {std::uint16_t(status | (adc<=p.calibration.adc_lower ? 0x8000 : 0)),eligible.last>eligible.first};
}
// The Gen1 callback returns a complete NumericResult. This exchange does not change
// the on-disk configuration or the packed glucose result used by Java.
inline void read_gen1_numeric_result(NumericResult &r,std::span<const std::int16_t,1200> words,
        std::uint16_t age) {
    const auto word=[&](unsigned i) { return std::uint16_t(words[i]); };
    const auto load=[&](unsigned i) {
        return std::bit_cast<float>(std::uint32_t(word(i)) | (std::uint32_t(word(i+1))<<16));
    };
    std::copy_n(words.begin(),80,r.trend_raw.begin());
    std::copy_n(words.begin()+80,160,r.history_raw.begin());
    for(unsigned i=0;i<80;++i) r.trend_temperature[i]=load(240+2*i);
    for(unsigned i=0;i<160;++i) r.history_temperature[i]=load(400+2*i);
    for(unsigned i=0;i<16;++i) r.trend_glucose[i]=load(720+2*i);
    for(unsigned i=0;i<32;++i) {
        r.history_glucose[i]=load(752+2*i);
        r.history_correction[i]=load(816+2*i);
        r.history_source_status[i]=word(880+i);
        r.filtered_history[i]={load(912+3*i),word(914+3*i),0};
    }
    for(unsigned i=0;i<3;++i) r.reference[i]=load(1008+2*i);
    r.current_correction=load(1014);
    r.current={load(1016),load(1018),load(1020),load(1022),load(1024)};
    r.reported_rate=r.current.reported_rate;
    r.reported_glucose=load(1026);
    r.quality=word(1028);
    r.rate_quality=word(1030);
    r.glucose=word(1031);
    r.secondary_glucose=word(1032);
    r.rate_hundredths=words[1033];
    r.arrow=word(1034);
    r.range_category=word(1035);
    r.temperature_tenths=word(1036);
    r.display_range_valid=words[1037]!=0;
    r.history_count=word(1038);
    r.state.minute=age;
    r.state.filtered_glucose=r.current.filtered_glucose;
    r.state.filtered_rate=r.current.filtered_rate;
    r.state.rate_quality=r.rate_quality;
    for(unsigned i=0;i<31;++i) {
        const auto offset=1039+5*i;
        r.state.history[i]={word(offset),word(offset+1),word(offset+2),load(offset+3)};
    }
}
inline bool evaluate_gen1_numeric(NumericResult &r, std::span<const std::uint16_t,80> trend,
        std::span<const std::uint16_t,160> history, const NumericParameters &p,
        const NumericState &previous, const libre2_imp::BleWindowMerger &processor) {
    std::array<std::int16_t,1200> words{};
    const auto store=[&](unsigned i,float value) {
        const auto bits=std::bit_cast<std::uint32_t>(value);
        words[i]=std::int16_t(bits);
        words[i+1]=std::int16_t(bits>>16);
    };
    std::copy(trend.begin(),trend.end(),words.begin());
    std::copy(history.begin(),history.end(),words.begin()+80);
    for(unsigned i=0;i<31;++i) {
        const auto &entry=previous.history[i];
        const auto offset=240+5*i;
        words[offset]=entry.glucose;
        words[offset+1]=entry.quality;
        words[offset+2]=entry.minute;
        store(offset+3,entry.filtered_glucose);
    }
    const auto elapsed=p.elapsed_minutes==0xffffffffu?p.age:p.elapsed_minutes;
    words[395]=p.age;
    words[396]=std::int16_t(elapsed);
    words[397]=std::int16_t(elapsed>>16);
    words[398]=p.wear_minutes;
    words[399]=p.warmup_minutes;
    words[400]=p.current_trend_index;
    words[401]=p.current_history_index;
    words[402]=p.history_first_index;
    words[403]=p.history_last_valid_index;
    words[404]=p.new_history_first_index;
    words[405]=p.history_source_offset;
    words[406]=p.feature_bits;
    words[407]=p.minimum;
    words[408]=p.maximum;
    words[409]=p.low;
    words[410]=p.high;
    words[411]=p.blend_previous_current;
    words[412]=p.calibration.adc_upper;
    words[413]=p.calibration.adc_lower;
    words[414]=p.calibration.temperature_coefficient_milli;
    words[416]=p.history_output_delay_minutes;
    words[417]=previous.minute;
    words[418]=previous.rate_quality;
    store(419,previous.filtered_glucose);
    store(421,previous.filtered_rate);
    for(unsigned i=0;i<3;++i) store(423+2*i,p.reference[i]);
    words[429]=p.is_scan;
    store(430,p.calibration.glucose.divisor);
    store(432,p.calibration.glucose.offset);
    if (!processor(words)) return false;

    read_gen1_numeric_result(r,words,p.age);
    return true;
}
inline NumericResult evaluate_numeric(std::span<const std::uint16_t,80>trend,
        std::span<const std::uint16_t,160>history,const NumericParameters&p,const NumericState&previous,
        const libre2_imp::BleWindowMerger *processor=nullptr){
    NumericResult r{};
    if (processor && evaluate_gen1_numeric(r,trend,history,p,previous,*processor)) return r;
    processor=nullptr;
    r.reference=p.reference;std::copy(trend.begin(),trend.end(),r.trend_raw.begin());
    // The trend preprocessor fills a flagged record from its neighbours' mean. The newest record
    // keeps its own flags: a minute without a usable measurement is not shown.
    // Its ADC must also lie above the baseline on its own; the baseline check below runs on the
    // smoothed signal, which neighbours can lift.
    const auto [current_record_status, require_history]=qualify_current_input(trend,p,processor);
    r.history_count=std::uint16_t(std::min(31u,p.history_last_valid_index>1?unsigned(p.history_last_valid_index-1):0u));
    std::copy(history.begin(),history.end(),r.history_raw.begin());
    calibrate_gen1_ble_records(16,3,r.trend_temperature.data(),r.trend_raw.data(),r.trend_glucose.data(),p.calibration,processor);
    calibrate_gen1_ble_records(32,1,r.history_temperature.data(),r.history_raw.data(),r.history_glucose.data(),p.calibration,processor);
    std::array<std::uint16_t,16>tq{};std::array<std::uint16_t,32>hq{};
    for(int i=0;i<16;++i)tq[i]=r.trend_raw[5*i+4];
    for(int i=0;i<32;++i)hq[i]=r.history_source_status[i]=r.history_raw[5*i+4];
    // The native code rejected the whole result, history included, when the history moved more
    // than 10 mg/dL/min on average over the last hour (reject_history_changes). JugglucoNG keeps
    // it.
    const unsigned new_first=p.new_history_first_index?p.new_history_first_index:p.history_first_index;
    if (!correct_gen1_signal(r,p,hq.data(),new_first,processor)) {
        r.reference=refresh_reference_anchors(r.history_glucose.data(),hq.data(),new_first,p.history_source_offset,p.reference);
        const float reference=reference_glucose(r.reference);const bool early=(p.feature_bits&4)!=0,late=(p.feature_bits&8)!=0;
        for(unsigned i=0;i<32&&p.history_first_index+i<=p.history_last_valid_index;++i){
            const auto index=static_cast<std::uint16_t>(p.history_first_index+i);const auto age=static_cast<std::uint16_t>(15*index);
            float correction=hq[i]?0.f:early_signal_correction(index,reference,r.history_glucose[i],early);
            correction=age_correction(age,early)+correction;
            r.history_correction[i]=late_age_correction(age,late)+correction;
        }
        const unsigned latest=p.history_last_valid_index>=p.history_first_index?p.history_last_valid_index-p.history_first_index:0;
        float correction=0.f;
        if(latest<32&&!hq[latest])correction=early_signal_correction(p.history_last_valid_index,reference,r.history_glucose[latest],early);
        correction=age_correction(p.age,early)+correction;r.current_correction=late_age_correction(p.age,late)+correction;
    }
    r.filtered_history=filter_gen1_ble_history(r.history_glucose.data(),hq.data(),processor);
    for(unsigned i=p.current_history_index+1;i<32;++i)r.filtered_history[i]={0.f,0x8000,0};
    // A successful historical fit consumes the temporary raw-record error.
    for(unsigned i=0;i<=p.current_history_index&&i<32;++i){
        if(!r.filtered_history[i].status)r.history_raw[5*i+4]=0;
        else r.history_raw[5*i+4]|=r.filtered_history[i].status;
    }
    const std::uint16_t gap=previous.minute?std::uint16_t(p.age-previous.minute):0xffff;
    const auto [current, quality]=project_gen1_ble_current(r.trend_glucose.data(),tq.data(),r.filtered_history.data(),
        p.age,p.current_trend_index,p.current_history_index,p.blend_previous_current?previous.filtered_glucose:0.f,
        previous.filtered_rate,gap,r.current_correction,previous.rate_quality,require_history,processor);
    r.current=current;
    if (!format_gen1_ble_reading(r,p,tq[p.current_trend_index],current_record_status,quality,
            require_history,processor)) {
        r.quality=0;
        if(!(r.current.filtered_glucose>0.f))r.quality|=0x8000;
        r.quality|=tq[p.current_trend_index]|current_record_status;
        // The glucose curve can turn a small positive input negative; that is no reading either,
        // not a clipped low.
        if(!r.quality&&!(scan_curve(r.current.filtered_glucose)>0.f))r.quality|=0x8000;
        r.rate_quality=quality.rate_disagreement;
        // Exactly 8000 means this optional trend estimate is unavailable. Native
        // aggregation skips it; source faults carrying other bits still propagate.
        for(unsigned i=0;i<3;++i)if(quality.rate_status[i]!=0x8000)r.rate_quality|=quality.rate_status[i];
        if(require_history)r.rate_quality|=quality.rate_status[3];
        if(r.quality||quality.context_status)r.rate_quality=0x8000;
        if(r.rate_quality){r.current.filtered_rate=0.f;r.current.reported_rate=0.f;}
        if(r.quality)r.current.filtered_glucose=0.f;
        r.reported_glucose=r.quality?0.f:scan_curve(r.current.filtered_glucose);
        r.trend_raw[5*p.current_trend_index+4]|=r.quality;
        r.glucose=r.quality?0:round_reported_glucose(r.reported_glucose,p.maximum,p.minimum);
        r.secondary_glucose=r.quality?0:round_unclipped_glucose(r.reported_glucose);
        r.reported_rate=r.current.reported_rate;
        r.display_range_valid=r.glucose>=p.minimum&&r.glucose<=p.maximum;
        if(!r.display_range_valid){r.reported_rate=0.f;r.current.reported_rate=0.f;r.current.filtered_rate=0.f;r.rate_quality|=0x8000;}
        r.arrow=r.display_range_valid?trend_arrow(r.reported_rate):0;
        r.range_category=r.quality?0:projected_range_category(r.reported_glucose,r.reported_rate,r.glucose,quality.rate_disagreement,p.low,p.high);
        const float temperature=r.trend_temperature[p.current_trend_index*5+1];
        if(!r.quality&&temperature>0.f&&temperature<50.f)r.temperature_tenths=std::uint16_t(std::lround(static_cast<double>(temperature*10.f)));
        r.rate_hundredths=static_cast<std::int16_t>(std::lround(static_cast<double>(r.reported_rate*100.f)));
        // Nothing before the sensor settles; during the rest of the warm-up only a reading inside the
        // display range, before clipping, counts as glucose.
        const auto warm=p.elapsed_minutes==0xffffffffu?p.age:p.elapsed_minutes;
        const bool implausible_warmup=warm<p.warmup_minutes&&
            (r.reported_glucose<float(p.minimum)||r.reported_glucose>float(p.maximum));
        if(warm<settle_minutes||implausible_warmup){
            r.quality|=0x8000;r.rate_quality=0x8000;r.glucose=r.secondary_glucose=0;r.rate_hundredths=0;
            r.arrow=r.range_category=0;r.temperature_tenths=999;r.display_range_valid=false;
            r.current.filtered_glucose=r.current.filtered_rate=0.f;
        }
    }
    r.state.minute=p.age;r.state.filtered_glucose=r.current.filtered_glucose;r.state.filtered_rate=r.current.filtered_rate;
    r.state.rate_quality=r.rate_quality;
    const unsigned reported_index=p.history_output_delay_minutes==2?p.history_last_valid_index:
        (p.age<p.history_output_delay_minutes?0u:(p.age-p.history_output_delay_minutes)/15u);
    const unsigned first=reported_index>31?reported_index-31:1;
    const auto clock=p.elapsed_minutes==0xffffffffu?p.age:p.elapsed_minutes;
    const HistoryReportLimits limits{true,std::int64_t(clock)-p.age+15*first,std::uint16_t(settle_minutes),p.wear_minutes,p.warmup_minutes};
    if(r.history_count)r.state.history=merge_reported_history(previous.history,r.filtered_history.data(),r.history_correction.data(),p.history_first_index,first,p.maximum,p.minimum,p.is_scan,r.history_count,limits,processor);
    return r;
}
} // namespace libre2_processing
