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
#include "temporal_components.hpp"
#include "persistent_state.hpp"
#include "../ble_window_merger.hpp"
namespace libre2_processing {
// Native historical projection mixture: three projections and the filtered
// measurement, followed by the additive correction and scan curve.
inline std::array<TemporalSample,31> project_reported_history(const TemporalSample*history,const float*correction,
        const libre2_imp::BleWindowMerger *processor=nullptr){
    if (processor) {
        std::array<std::int16_t,158> words;
        const auto store=[&](unsigned index,float value) {
            const auto bits=std::bit_cast<std::uint32_t>(value);
            words[index]=std::int16_t(bits);
            words[index+1]=std::int16_t(bits>>16);
        };
        for(unsigned i=0;i<32;++i) {
            store(3*i,history[i].glucose);
            words[3*i+2]=std::int16_t(history[i].status);
        }
        for(unsigned i=0;i<31;++i) store(96+2*i,correction[i]);
        if ((*processor)(words)) {
            std::array<TemporalSample,31> result{};
            for(unsigned i=0;i<31;++i) {
                const auto bits=std::uint32_t(std::uint16_t(words[3*i])) |
                    (std::uint32_t(std::uint16_t(words[3*i+1]))<<16);
                result[i]={std::bit_cast<float>(bits),std::uint16_t(words[3*i+2]),0};
            }
            return result;
        }
    }
    std::array<float,40>values{};std::array<std::uint16_t,40>flags{};flags.fill(0x8000);
    for(int i=0;i<32;++i){values[i+2]=history[i].glucose;flags[i+2]=history[i].status;}
    constexpr float weights[3]{94.f,94.f,92.f};std::array<TemporalSample,31>out{};
    for(int i=0;i<31;++i){
        float sum=0.f,weight=0.f;
        for(int m=0;m<3;++m){const auto p=project_history(values.data(),flags.data(),i+2,m);if(!p.status){sum=sum+p.glucose*weights[m];weight=weight+weights[m];}}
        if(!history[i].status){sum=sum+history[i].glucose*75.f;weight=weight+75.f;}
        if(weight>0.f){out[i].glucose=scan_curve(sum/weight+correction[i]);if(out[i].glucose<0.f)out[i].glucose=0.f;out[i].status=0;}
        else out[i].status=history[i].status|0x8000;
    }
    return out;
}
// Cached entries are reused by timestamp, including nonzero quality codes.
// ffff is missing: scans may fill every slot, streams only the newest.
// The 32-point raw window can move before completed timestamps advance.
// JugglucoNG: until plausible_until (the end of the warm-up) a point counts only when its value
// before clipping lies in [minimum,maximum], as for the current reading.
struct HistoryReportLimits {bool enabled{};std::int64_t first_elapsed{};std::uint16_t warmup{},wear=65535,plausible_until{};};
inline std::array<PersistedHistory,31> merge_reported_history(
        const std::array<PersistedHistory,31>&previous,const TemporalSample*history,
        const float*correction,unsigned raw_first_index,unsigned output_first_index,
        std::uint16_t maximum=500,std::uint16_t minimum=40,bool is_scan=true,unsigned output_count=31,HistoryReportLimits limits={},
        const libre2_imp::BleWindowMerger *processor=nullptr){
    const auto projected=project_reported_history(history,correction,processor);
    std::array<PersistedHistory,31>out{};
    if (processor) {
        // Prior reported slots, new projected samples, then selection and time bounds.
        std::array<std::int16_t,262> words;
        const auto store=[&](unsigned index,float value) {
            const auto bits=std::bit_cast<std::uint32_t>(value);
            words[index]=std::int16_t(bits);
            words[index+1]=std::int16_t(bits>>16);
        };
        for (unsigned i=0;i<31;++i) {
            const auto &entry=previous[i];
            words[5*i]=std::int16_t(entry.glucose);
            words[5*i+1]=std::int16_t(entry.quality);
            words[5*i+2]=std::int16_t(entry.minute);
            store(5*i+3,entry.filtered_glucose);
            store(155+3*i,projected[i].glucose);
            words[157+3*i]=std::int16_t(projected[i].status);
        }
        words[248]=std::int16_t(raw_first_index);
        words[249]=std::int16_t(output_first_index);
        words[250]=std::int16_t(maximum);
        words[251]=std::int16_t(minimum);
        words[252]=is_scan;
        words[253]=std::int16_t(output_count);
        words[254]=limits.enabled;
        const auto elapsed=static_cast<std::uint64_t>(limits.first_elapsed);
        for(unsigned i=0;i<4;++i) words[255+i]=std::int16_t(elapsed>>(16*i));
        words[259]=std::int16_t(limits.warmup);
        words[260]=std::int16_t(limits.wear);
        words[261]=std::int16_t(limits.plausible_until);
        if ((*processor)(words)) {
            for(unsigned i=0;i<31;++i) {
                const unsigned slot=5*i;
                const auto bits=std::uint32_t(std::uint16_t(words[slot+3])) |
                    (std::uint32_t(std::uint16_t(words[slot+4]))<<16);
                out[i]={std::uint16_t(words[slot]),std::uint16_t(words[slot+1]),
                    std::uint16_t(words[slot+2]),std::bit_cast<float>(bits)};
            }
            return out;
        }
    }
    for(unsigned i=0;i<31;++i){
        const unsigned index=output_first_index+i;const auto minute=static_cast<std::uint16_t>(15*index);
        out[i]={0,0xffff,minute,0.f};
        if(i>=output_count)continue;
        bool reused=false;
        for(const auto&p:previous)if(p.minute==minute&&(p.quality!=0xffff||(!is_scan&&i+1<output_count))){out[i]=p;reused=true;break;}
        if(reused)continue;
        out[i]={0,0xffff,minute,0.f};
        if(!is_scan&&i+1<output_count)continue;
        // JugglucoNG: the native slots are positional. In the first two minutes of a quarter hour
        // the raw window has moved on and the reported one has not, so that gave a point the
        // sample of 15 minutes later. Take the sample of the point's own minute; the oldest point
        // has then left the raw window and stays missing.
        if(index<raw_first_index||index-raw_first_index>=projected.size())continue;
        const auto&r=projected[index-raw_first_index];
        const auto elapsed=limits.first_elapsed+15*i;
        if(limits.enabled&&(elapsed<limits.warmup||elapsed>limits.wear)){out[i].quality=r.status|0x8000;continue;}
        // JugglucoNG: project_reported_history raises a negative result to 0, which would be
        // stored as a clipped low; it is no reading.
        if(!r.status&&!(r.glucose>0.f)){out[i].quality=0x8000;continue;}
        if(limits.enabled&&elapsed<limits.plausible_until&&!r.status&&
                (r.glucose<float(minimum)||r.glucose>float(maximum))){out[i].quality=0x8000;continue;}
        out[i].quality=r.status;out[i].filtered_glucose=r.glucose;
        if(!r.status)out[i].glucose=round_reported_glucose(r.glucose,maximum,minimum);
    }
    return out;
}
} // namespace libre2_processing
