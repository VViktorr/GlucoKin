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
/*      Sun Nov 15 11:43:27 CET 2026                                                 */

#include "backend.hpp"
#include "processing/activation.hpp"
#include "processing/ble_processing.hpp"
#include "jnisub.hpp"
#include "jnisubin.hpp"
#include <cstring>
#include <memory>
#include <span>
#include <cmath>
#include <limits>
namespace libre2_imp {
namespace ar=libre2_processing;
namespace {
using View=std::span<const std::uint8_t>;
View bytes(const data_t *a){
    if(!a||a->size()<=0)return {};
    return {reinterpret_cast<const std::uint8_t*>(a->data()),std::size_t(a->size())};
}
bool compatible_state(View state,unsigned nominal_wear){
    if(!ar::has_state_header(state))return false;
    const auto *config=state.data()+ar::state_header_size;
    if(!ar::valid_configuration(std::span<const std::uint8_t,ar::configuration_size>(
            config,ar::configuration_size)))return false;
    // Processing flags use the same layout across saved states.
    return ar::read_state_u32(config)!=0&&ar::read_state_u16(config+0x14)==nominal_wear;
}
enum class BleSavedState : std::int16_t { incompatible, reuse, restore_start, missing_start };

BleSavedState plan_ble_saved_state(View state,std::span<const std::uint8_t,6> patch,
        const BleWindowMerger *processor,bool legacy_start=false,std::uint32_t known_start=0) {
    if(!ar::has_state_header(state))return BleSavedState::incompatible;
    if (processor && ar::libre_security_generation(patch[2])==1) {
        static_assert(ar::configuration_size==1248);
        const auto *config=state.data()+ar::state_header_size;
        std::array<std::int16_t,636> words{};
        for(unsigned i=0;i<624;++i) words[i]=std::int16_t(ar::read_state_u16(config+2*i));
        words[624]=std::int16_t(patch[2]);
        words[627]=legacy_start;
        words[628]=known_start!=0;
        if ((*processor)(words) && words[626]==1 && words[625]>=0 && words[625]<=3)
            return static_cast<BleSavedState>(words[625]);
        return BleSavedState::incompatible;
    }
    if (!compatible_state(state,ar::patch_metadata(patch).wear_minutes))
        return BleSavedState::incompatible;
    if (!legacy_start) return BleSavedState::reuse;
    return known_start ? BleSavedState::restore_start : BleSavedState::missing_start;
}
template<std::size_t N> bool read_array(JNIEnv *env,jbyteArray a,std::array<std::uint8_t,N>&out){
    if(!a||env->GetArrayLength(a)!=N)return false;
    env->GetByteArrayRegion(a,0,N,reinterpret_cast<jbyte*>(out.data()));return !env->ExceptionCheck();
}
template<std::size_t N> jbyteArray array(JNIEnv *env,const std::array<std::uint8_t,N>&a){
    auto out=env->NewByteArray(N);
    if(out)env->SetByteArrayRegion(out,0,N,reinterpret_cast<const jbyte*>(a.data()));
    return out;
}
#ifndef __ANDROID__
bool classic_ble_identity(JNIEnv *env,jbyteArray uid,jbyteArray patch,ar::SensorUid&u,ar::PatchInfo&p){
    return read_array(env,uid,u)&&read_array(env,patch,p)&&ar::classic_ble_patch(p);
}
#endif
bool identity(const data_t *uid,const data_t *info){return bytes(uid).size()==8&&bytes(info).size()==6;}
enum class NfcStateAction : std::int16_t { reject, initialize, rebuild, restore_start, use_saved };

NfcStateAction select_nfc_state_action(bool empty,bool compatible,bool legacy_start,
        std::uint32_t saved_start,std::uint32_t now) {
    if (empty && !saved_start) return NfcStateAction::initialize;
    if (!compatible) return saved_start && now>=saved_start ? NfcStateAction::rebuild : NfcStateAction::reject;
    if (legacy_start) return saved_start ? NfcStateAction::restore_start : NfcStateAction::reject;
    return NfcStateAction::use_saved;
}
struct ScanClock { std::uint32_t reading_time; std::int32_t activation_day; };

bool plan_gen1_nfc_open(View old,std::uint8_t type,bool legacy_start,
        std::uint32_t known_start,std::uint32_t now,const ar::NfcPayload &decoded,
        const BleWindowMerger &processor,ar::ActivationOptions &options,
        NfcStateAction &action,ScanClock &clock) {
    if (!decoded.prepared_cache) return false;
    std::array<std::int16_t,642> words{};
    words[624]=type;
    words[625]=old.empty();
    words[626]=ar::has_state_header(old);
    words[627]=legacy_start;
    if (words[626]) {
        const auto *config=old.data()+ar::state_header_size;
        for (unsigned i=0;i<624;++i) words[i]=std::int16_t(ar::read_state_u16(config+2*i));
    }
    words[628]=std::int16_t(known_start);
    words[629]=std::int16_t(known_start>>16);
    words[630]=std::int16_t(now);
    words[631]=std::int16_t(now>>16);
    words[632]=std::int16_t(decoded.prepared_reading_delay_minutes);
    if (!processor(words) || words[641]!=1 || words[634]<0 || words[634]>4)
        return false;
    const auto load=[&](unsigned at) {
        return std::uint32_t(std::uint16_t(words[at])) |
            (std::uint32_t(std::uint16_t(words[at+1]))<<16);
    };
    options.wear_minutes=std::uint16_t(words[633]);
    action=static_cast<NfcStateAction>(words[634]);
    clock={load(635),std::int32_t(load(637))};
    return true;
}

bool restore_activation_start(View old,ar::PersistentState &state,unsigned start,
        const BleWindowMerger *processor){
    // Legacy FAKE states can use a start shifted by 24 hours. Keep their
    // calibration and cached readings, and restore the database's start.
    std::copy(old.begin(),old.end(),state.begin());
    auto config=std::span(state).subspan<ar::state_header_size,ar::configuration_size>();
    if (processor) {
        static_assert(ar::configuration_size == 1248);
        std::array<std::int16_t,629> words{};
        for (unsigned i=0;i<624;++i) words[i]=std::int16_t(ar::read_state_u16(config.data()+2*i));
        words[624]=std::int16_t(start);
        words[625]=std::int16_t(start>>16);
        if ((*processor)(words) && words[628]==1) {
            for (unsigned i=0;i<624;++i) ar::write_state_u16(config.data()+2*i,std::uint16_t(words[i]));
            return true;
        }
        return false;
    }
    ar::write_processing_u32(config.data(),start);
    ar::update_configuration_checksum(config);
    return true;
}
void save(scanstate *next,const ar::PersistentState&state){
    auto *out=next->alloc(state.size());std::memcpy(out->data(),state.data(),state.size());next->setpos(MESS,out);
    next->makenull(COMP);next->makenull(ATTE);
    // JugglucoNG: the flag slot travels with the state file, also to a watch, and names its owner.
    next->datpos(FAKE)=open_backend_state;
}
enum class ResultKind : std::int16_t { scan, stream, initial };

AlgorithmResults *makeResults(jniHistory *history,GlucoseValue value,int trend,float rate,int alarm) {
    return new AlgorithmResults{.hist=history,.glu=new GlucoseNow(&value,trend,rate),
        .alarm=alarm,.isActionable=JNI_FALSE,.esaMinutesToWait=0,.lsaDetected=JNI_FALSE,.inserted=true,.removed=false};
}

AlgorithmResults *decode_gen1_projection(std::span<const std::int16_t,138> words) {
    if (words[0]<0 || words[0]>32) return nullptr;
    const auto word=[&](unsigned i) { return std::uint16_t(words[i]); };
    const auto dword=[&](unsigned i) { return std::uint32_t(word(i)) | (std::uint32_t(word(i+1))<<16); };
    const auto count=word(0);
    auto history=new jniHistory;
    if (count) {
        history->reserve(count);
        for (unsigned i=0;i<count;++i) {
            const auto row=10+4*i;
            history->push_back(new GlucoseValue{int(dword(row)),word(row+2),word(row+3)});
        }
    }
    return makeResults(history,{word(1),word(2),word(3)},int(dword(4)),std::bit_cast<float>(dword(6)),int(dword(8)));
}

AlgorithmResults *project_gen1_results(const ar::PersistentState &state,ResultKind kind,const BleWindowMerger &processor) {
    static_assert(ar::persisted_result_size==360);
    std::array<std::int16_t,182> words{};
    const auto *result=state.data()+ar::persisted_result_offset;
    for (unsigned i=0;i<ar::persisted_result_size/2;++i) words[i]=std::int16_t(ar::read_state_u16(result+2*i));
    words[180]=static_cast<std::int16_t>(kind);
    if (!processor(words) || words[181]!=1 || words[0]<0 || words[0]>32) return nullptr;
    return decode_gen1_projection(std::span<const std::int16_t,138>(words.data(),138));
}

AlgorithmResults *results(const ar::PersistentState&state,ResultKind kind=ResultKind::scan,
        const BleWindowMerger *processor=nullptr,const ar::Gen1ResultProjection *projection=nullptr) {
    if (projection && projection->available) {
        if (auto *managed=decode_gen1_projection(projection->words)) return managed;
    }
    if (processor) {
        return project_gen1_results(state,kind,*processor);
    }
    auto h=new jniHistory;const auto r=ar::read_persisted_result(state);
    const bool initial=kind==ResultKind::initial;
    const unsigned count=initial?0u:std::min<unsigned>(r.history_count,r.history.size());
    if(count){
        const bool pending=kind==ResultKind::stream;
        h->reserve(count+pending);
        for(unsigned i=0;i<count;++i){const auto &v=r.history[i];h->push_back(new GlucoseValue{v.minute,v.quality,v.glucose});}
        // The native stream list includes the pending quarter-hour after the
        // persisted entries. Juggluco saves the preceding entry at len-2.
        if(pending)h->push_back(new GlucoseValue{r.history[count-1].minute+15,0x8000,0});
    }
    GlucoseValue value{initial?0:r.minute,initial?0x8000:r.quality,initial?0:r.glucose};
    // The public native result uses hundredths. JugglucoNG: an unreliable rate is unknown (NaN,
    // trend 0), not a steady 0 with a STABLE arrow.
    const bool rate_known=!initial&&!r.rate_quality;
    const float rate=rate_known?float(r.rate_hundredths)/100.f:NAN;
    return makeResults(h,value,rate_known?int(r.trend):0,rate,initial?0:int(r.range_category));
}
}
bool bluetooth_supported(const data_t *info){
    const auto patch=bytes(info);
    return patch.size()==6&&ar::libre_security_generation(patch[2])!=0;
}
bool needs_activation(const data_t *fram){
    const auto raw=bytes(fram);
    if(raw.size()!=344||raw[4]!=1)return false;
    const auto decoded=ar::decode_nfc_payload(raw.first<344>());
    return decoded.checksums_valid&&decoded.pointers_valid&&decoded.fram_age==0;
}
bool usable_state(scanstate *state,const data_t *info,const BleWindowMerger *gen1_processor){
    const auto patch=bytes(info);
    return state&&bluetooth_supported(info)&&
        plan_ble_saved_state(bytes(state->get(MESS)),patch.first<6>(),gen1_processor)==BleSavedState::reuse;
}
AlgorithmResults *scan(const data_t *uid,const data_t *info,data_t *data, scanstate *previous,scanstate *next,unsigned now,outobj *start,outobj *end,int warmup,unsigned known_start,const data_t *decoded_fram,const std::int16_t *gen1_records,std::span<const float> gen1_divisors,const BleWindowMerger *gen1_processor){
    if(!identity(uid,info)||bytes(data).size()!=344||!next)return nullptr;
    const auto u=std::span<const std::uint8_t,8>(bytes(uid).data(),8);
    const auto p=std::span<const std::uint8_t,6>(bytes(info).data(),6);
    // processScan also returns decrypted FRAM in place. Juggluco subsequently
    // reads this buffer for sensor age, activation, raw history and logging.
    const auto generation=ar::libre_security_generation(p[2]);
    const auto format=generation==0?ar::NfcRecordFormat::libre1:ar::NfcRecordFormat::libre2;
    const bool managedGen1=gen1_processor!=nullptr;
    if (managedGen1 && generation!=1) return nullptr;
#ifdef __ANDROID__
    // Android Gen1 must use the managed decoder even if another native caller
    // bypasses the higher-level JNI admission guard. Host parity fixtures
    // retain the original decoder for comparison.
    if (generation==1 && !managedGen1) return nullptr;
#endif
    auto plain=bytes(data).first<344>();
    ar::Fram decrypted;
    // An authenticated patch can still carry an inner legacy ciphertext.
    if(decoded_fram){
        if(generation!=1||bytes(decoded_fram).size()!=344)return nullptr;
        plain=bytes(decoded_fram).first<344>();
    }else if(managedGen1){
        return nullptr;
    }else if(ar::classic_payload_cipher(p[2])){
        decrypted=ar::crypt_nfc(u,p,plain);
        plain=decrypted;
    }else if(ar::encrypted_scan_only(p[2])){
        decrypted=ar::crypt_nfc(u,p,plain,ar::NfcCipher::libre_us14day);
        plain=decrypted;
    }
    if (managedGen1) {
        std::array<std::int16_t,31> admission{};
        if (!(*gen1_processor)(admission) || admission[1]!=1 ||
                admission[0]<1 || admission[0]>2 || !gen1_records) return nullptr;
        if (plain.data()!=bytes(data).data()) std::memcpy(data->data(),plain.data(),plain.size());
        if (admission[0]==1 || gen1_divisors.empty()) return nullptr;
    }
    const auto decoded=ar::decode_nfc_payload(plain,format,decoded_fram ? gen1_records : nullptr);
    if (!managedGen1) {
        if(!decoded.checksums_valid||!decoded.pointers_valid)return nullptr;
        if(plain.data()!=bytes(data).data())std::memcpy(data->data(),plain.data(),plain.size());
        if(!decoded.readable())return nullptr;
    }
    const auto old=bytes(previous?previous->get(MESS):nullptr);
    ar::ActivationOptions options{};
    options.warmup_minutes=std::uint16_t(warmup);
    const bool legacy_start=previous && previous->datpos(FAKE)==1;
    NfcStateAction action{};
    ScanClock clock{};
    if (managedGen1) {
        if (!plan_gen1_nfc_open(old,p[2],legacy_start,known_start,now,decoded,
                *gen1_processor,options,action,clock)) return nullptr;
    } else {
        options.wear_minutes=std::uint16_t(ar::patch_metadata(p).wear_minutes);
        action=select_nfc_state_action(old.empty(),compatible_state(old,options.wear_minutes),
            legacy_start,known_start,now);
        clock={decoded.reading_time(now),ar::activation_day_from_start(known_start)};
    }
    if(action==NfcStateAction::reject)return nullptr;
    if(action==NfcStateAction::initialize){
        const auto initial=ar::make_initial_state_eu(plain,options,gen1_records,gen1_processor);if(!initial.accepted)return nullptr;
        const auto activation_start=ar::estimate_activation_start_eu(plain,now,gen1_processor);
        if(!activation_start)return nullptr;
        auto *result=results(initial.state,ResultKind::initial,gen1_processor);
        if(!result)return nullptr;
        start->ptr=reinterpret_cast<void*>(std::uintptr_t(*activation_start));
        end->ptr=reinterpret_cast<void*>(std::uintptr_t(clock.reading_time));
        save(next,initial.state);
        return result;
    }
    ar::PersistentState migrated;
    auto active_state=old;
    if(action==NfcStateAction::rebuild){
        // Rebuild an unknown old state only from verified NFC factory data and
        // the sensor start already saved by Juggluco; never interpret its bytes.
        const auto initial=ar::make_initial_state_eu(plain,options,gen1_records,gen1_processor);
        if(!initial.accepted)return nullptr;
        const auto active=ar::activation_complete_eu(initial.state,clock.activation_day,known_start,gen1_processor);
        if(!active.accepted)return nullptr;
        migrated=active.state;
        active_state=migrated;
    }else if(action==NfcStateAction::restore_start){
        if(!restore_activation_start(old,migrated,known_start,gen1_processor))return nullptr;
        active_state=migrated;
    }
    const auto state=std::span<const std::uint8_t,ar::state_size>(active_state.data(),ar::state_size);
    const auto processed=ar::process_active_nfc(plain,state,now,format,gen1_records,gen1_divisors,gen1_processor);if(!processed.accepted)return nullptr;
    auto *result=results(processed.state,ResultKind::scan,gen1_processor,&processed.projection);
    if(!result)return nullptr;
    start->ptr=reinterpret_cast<void*>(std::uintptr_t(ar::read_state_u32(processed.state.data()+ar::state_header_size)));
    end->ptr=reinterpret_cast<void*>(std::uintptr_t(clock.reading_time));
    save(next,processed.state);
    // JugglucoNG: upstream also fills AlgorithmResults::scanTrendMgL here, which this fork does not have.
    return result;
}
AlgorithmResults *stream(const data_t *uid,const data_t *info,const data_t *packet,
        scanstate *previous,scanstate *next,unsigned now,unsigned known_start,bool plaintext,const char **why,bool *past_wear,const int *gen1_samples,const BleWindowMerger *gen1_merger){
    const auto refuse=[why](const char *reason)->AlgorithmResults*{if(why)*why=reason;return nullptr;};
    if(!identity(uid,info)||!bluetooth_supported(info)||bytes(packet).size()!=46||!previous||!next)return refuse("sensor identity or frame size");
    const auto patch=bytes(info).first<6>();
    const bool gen1 = ar::libre_security_generation(patch[2]) == 1;
    if (gen1_samples && (!plaintext || !gen1 || !gen1_merger))
        return refuse("managed processing unavailable");
#ifdef __ANDROID__
    if (gen1 && (!gen1_samples || !plaintext || !gen1_merger || !*gen1_merger))
        return refuse("Gen1 Kotlin decoder required");
#endif
    const auto *verified_samples = gen1_samples;
    auto old=bytes(previous->get(MESS));
    const auto saved=plan_ble_saved_state(old,patch,verified_samples ? gen1_merger : nullptr,
        previous->datpos(FAKE)==1,known_start);
    if(saved==BleSavedState::incompatible)return refuse("saved state does not fit this sensor");
    if(saved==BleSavedState::missing_start)return refuse("start time missing for the saved state");
    std::unique_ptr<ar::PersistentState> migrated;
    if(saved==BleSavedState::restore_start){
        migrated=std::make_unique_for_overwrite<ar::PersistentState>();
        if(!restore_activation_start(old,*migrated,known_start,verified_samples ? gen1_merger : nullptr))
            return refuse("saved start restoration unavailable");
        old=*migrated;
    }
    const auto frame=bytes(packet).first<46>();
    const auto state=old.first<ar::state_size>();
    const bool classic=!plaintext && ar::classic_payload_cipher(patch[2]) &&
        (gen1 ||
         ar::state_crc(frame.subspan<2,42>())!=ar::read_state_u16(frame.data()+44));
    const auto processed=classic?
        ar::process_active_ble_eu(bytes(uid).first<8>(),patch,frame,state,now):
        ar::process_active_ble_plain(frame,state,now,verified_samples,verified_samples ? gen1_merger : nullptr);
    if(!processed.accepted){
        if(processed.past_wear){
            if(past_wear)*past_wear=true;
            return refuse("past the end of wear");
        }
        if(classic)return refuse("frame failed decryption, checksum or time check");
        return refuse(!verified_samples && ar::state_crc(frame.subspan<2,42>())!=ar::read_state_u16(frame.data()+44)?
            "frame checksum":"frame time or wear check");
    }
    auto *result=results(processed.state,ResultKind::stream,verified_samples ? gen1_merger : nullptr,&processed.projection);
    if(!result)return refuse("managed result projection unavailable");
    save(next,processed.state);
    return result;
}
jint family(JNIEnv *env,jobject,jint,jbyteArray patch,jbyteArray){
    ar::PatchInfo p{};if(!read_array(env,patch,p))return 0;
    return ar::patch_metadata(p).family;
}
jboolean times(JNIEnv *env,jobject,jint,jbyteArray patch,jobject warmup,jobject wear,jbyteArray){
    ar::PatchInfo p{};if(!read_array(env,patch,p))return JNI_FALSE;
    const auto timing=ar::patch_metadata(p);
    reinterpret_cast<outobj*>(warmup)->ptr=reinterpret_cast<void*>(std::uintptr_t(timing.warmup_minutes));
    reinterpret_cast<outobj*>(wear)->ptr=reinterpret_cast<void*>(std::uintptr_t(timing.wear_minutes));return JNI_TRUE;
}
jbyte activation_command(JNIEnv *env,jobject,jint,jbyteArray patch,jbyteArray){
    ar::PatchInfo p{};if(!read_array(env,patch,p))return 0;
    return jbyte(ar::patch_metadata(p).activation_command);
}
jbyteArray activation_payload(JNIEnv *env,jobject,jint,jbyteArray uid,jbyteArray patch,jbyte,jbyteArray){
    ar::SensorUid u{};ar::PatchInfo p{};if(!read_array(env,uid,u)||!read_array(env,patch,p))return nullptr;
    #ifdef __ANDROID__
    if(ar::libre_security_generation(p[2])==1)return nullptr; // Kotlin activation API owns Gen1.
    #endif
    if(ar::patch_metadata(p).activation_command==0xa1)return array(env,ar::activation_payload_eu(u));
    return array(env,std::array<std::uint8_t,4>{0xc2,0xad,0x75,0x21});
}
jbyteArray enable_payload(JNIEnv *env,jobject,jint,jbyteArray uid,jbyteArray patch,jbyte,jint code,jbyteArray){
#ifdef __ANDROID__
    // This helper only accepted classic (Gen1) BLE patches. The Android path
    // is now Libre2Gen1RecordLifecycle.enableStreaming + Libre2Gen1Crypto.
    return nullptr;
#else
    ar::SensorUid u{};ar::PatchInfo p{};if(!classic_ble_identity(env,uid,patch,u,p))return nullptr;
    return array(env,ar::enable_streaming_payload_eu(u,p,std::uint32_t(code)));
#endif
}
jbyteArray activate_state(JNIEnv *env,jobject,jbyteArray uid,jint day,jint start,jbyteArray mess,jbyteArray,const BleWindowMerger *processor){
    ar::SensorUid u{};ar::PersistentState old{};if(!read_array(env,uid,u)||!read_array(env,mess,old))return nullptr;
    const auto r=ar::activation_complete_eu(old,day,std::uint32_t(start),processor);return r.accepted?array(env,r.state):nullptr;
}
}
