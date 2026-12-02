/*      This file is part of Juggluco, an Android app to receive and display         */
/*      glucose values from Freestyle Libre 2 and 3 sensors.                         */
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
/*      Tue Apr 30 15:11:24 CEST 2024                                                 */

#define setthreadname(buf) prctl(PR_SET_NAME, buf, 0, 0, 0)

#include <string.h>
#include <jni.h>
#include <assert.h>
#include <filesystem>
#include <sys/prctl.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <dlfcn.h>
#include <link.h>
#include <string_view>
#include "SensorGlucoseData.hpp"
#include "debugclone.hpp"
#include "settings/settings.hpp"
#include "libre2.hpp"
#include "libre2_imp/nfc_timeout_guard.hpp"
#include "jnisubin.hpp"
#include "hexstr.hpp"
#if !defined(__aarch64__)        //||!defined(NOLOG)
#define GEN2ROOTSHECK 1
#endif
//constexpr const int librewearduration=14*24*60;

typedef struct JNINativeInterface * JNIEnvC;
extern struct JNINativeInterface envbuf;
extern JavaVM *getnewvm();

extern "C" jint         subRegisterNatives(JNIEnv*, jclass name, const JNINativeMethod*methods, jint nr);
#define VISIBLE __attribute__((__visibility__("default")))
#include "fromjava.h"
// subtrace.h's emulated JNIEnv routes RegisterNatives here. Only the removed vendor
// library registered natives through it.
jint         subRegisterNatives(JNIEnv*, jclass, const JNINativeMethod*, jint nr) {
    LOGGER("RegisterNatives(%d) ignored\n",nr);
    return 0;
    }
jint parsertype=1095774808;

// Libre 1/2 glucose, payloads and patch metadata come from the open libre2_imp backend.
#include "libre2_imp/backend.hpp"
#include "libre2_imp/processing/input_window.hpp"
#include "libre2_imp/processing/patch_profile.hpp"

extern string  encodeStatusCode(jlong j);
int gettimezoneoffset(const time_t *timp) {
     struct tm tmbuf;
     return timegm(localtime_r(timp,&tmbuf)) - *timp;
    }
data_t *fromjbyteArray(JNIEnv *env,jbyteArray jar,jint len) {
     jsize lens=env->GetArrayLength(jar);
     if(len>=0&&lens>len)
         lens=len;
     data_t *dat=data_t::newex(lens);
    env->GetByteArrayRegion(jar, 0, lens, dat->data());
    LOGGER("fromjbyteArray %d\n",lens);
    return dat;
    }

//timevalues     patchtimevalues(const data_t *info) {
static jint getFamily(const data_t *info) {
    const jint fam=libre2_imp::family(subenv,nullptr, parsertype, (jbyteArray) info,nullptr);
    LOGGER("getProductFamily()=%d\n", fam);
    return fam;
    }


static timevalues gen1PatchTiming(const data_t *info,const libre2_imp::BleWindowMerger *processor,bool *bluetooth=nullptr);

static string gen1ScanSerial(const data_t *uid,const data_t *info,
        const libre2_imp::BleWindowMerger *processor) {
    if (processor && uid && uid->size()==8 && info && info->size()==6) {
        std::array<std::int16_t,34> words{};
        for (unsigned i=0;i<8;++i) words[i]=static_cast<unsigned char>(uid->data()[i]);
        words[8]=static_cast<unsigned char>(info->data()[2]);
        if ((*processor)(words) && words[25]==1) {
            string serial;
            serial.reserve(16);
            for (unsigned i=9;i<25;++i) serial.push_back(static_cast<char>(words[i]));
            // Validate the directory component at the native storage boundary.
            if (serial.size()==16 && serial[4]=='-' && (serial[5]=='3' || serial[5]=='7') &&
                serial.find_first_not_of("0123456789ABCDEF",0)==4 &&
                serial.find_first_not_of("0123456789ACDEFGHJKLMNPQRTUVWXYZ",6)==string::npos)
                return serial;
        }
    }
    // A managed Gen1 scan must use the Kotlin identity. Never open a different
    // sensor directory by falling back to native family detection.
    if (processor) return {};
    return getserial(getFamily(info),reinterpret_cast<const unsigned char *>(uid->data()));
}

Abbott::Abbott(string_view basedir,data_t *uidin,const data_t *info,
        const libre2_imp::BleWindowMerger *reader)
    : Abbott(basedir,gen1ScanSerial(uidin,info,reader),uidin,reader) {}

Abbott::Abbott(JNIEnv *env,string_view basedir,jbyteArray juid, const data_t *info,const libre2_imp::BleWindowMerger *reader): Abbott(basedir,fromjbyteArray(env,juid),info,reader) {
    if (error()) return;
    if(hist&&hist->getinfo()->wearduration>(60*7*24)) {
        warmup=hist->getinfo()->warmup;
        wearduration=hist->getinfo()->wearduration;
        }
    else {
        timevalues times=gen1PatchTiming(info,reader);
        if (reader && (!times.warmup || !times.wear)) {
            errorcode=1;
            return;
        }
        warmup=times.warmup;
        wearduration=times.wear;
      if(hist) {
           auto *record=hist->getinfo();
           if (reader) {
               if (!libre2_imp::writeManagedPatchTiming(*reader,record->warmup,record->wearduration,warmup,wearduration)) {
                   errorcode=1;
                   return;
               }
           } else {
               libre2_imp::writePatchTiming(nullptr,record->warmup,record->wearduration,warmup,wearduration);
           }
          }
        }
    }
extern jclasser AlarmC, NonActiona, GluRange, attconf;
AlgorithmResults *callAbbottAlg(data_t *uid,int startsincebase,scanstate *oldstate,scandata *data,scanstate *newstate,outobj *starttime,outobj *endtime,jobject person,int warmup,int wear) {
    const unsigned known_start=startsincebase>0?unsigned(startsincebase):0;
    return libre2_imp::scan(uid,data->info,data->data,oldstate,newstate,unsigned(data->gettime()-basesecs),starttime,endtime,warmup,known_start,data->decodedFram,data->gen1NfcRecords,data->gen1NfcDivisors,data->gen1NfcProcessor);
    }

//AlgorithmResults *callAbbottAlg(data_t *uid,int startsincebase,scanstate *oldstate,scandata *data,scanstate *newstate,outobj *starttime,outobj *endtime,jobject person) {
AlgorithmResults *Abbott::callAbbottAlg(int startsincebase,scanstate *oldstate,scandata *data,scanstate *newstate,outobj *starttime,outobj *endtime,jobject person) {

    return ::callAbbottAlg(uid,startsincebase,oldstate,data,newstate,starttime,endtime,person,warmup,wearduration) ;
    }
//extern bool savehistory(AlgorithmResults *res,time_t nutime,nfcdata &nfc,SensorGlucoseData &save) ;
//nfcdata  *lastnfcdata=nullptr;
//extern bool savehistory(const AlgorithmResults *res,time_t nutime,const nfcdata *nfcptr,SensorGlucoseData &save) ;
extern void setusedsensors() ;




void Abbott::removestate(const libre2_imp::BleWindowMerger *processor) {
    if (!processor) {
        if (hist) removestatelnk(hist->getsensordir());
        if (state) state->removefile();
        return;
    }
    if (!hist) return;
    const auto &directory=hist->getsensordir();
    const auto filename=state ? state->filename : std::string_view{};
    const auto slash=filename.find_last_of('/');
    const auto basename=slash==std::string_view::npos ? filename : filename.substr(slash+1);
    if (directory.empty() || directory.size()>1024 || basename.size()>255) return;
    const libre2_imp::NfcTimeoutGuard timeout;
    if (!timeout) return;
    std::lock_guard lock(hist->mutex);
    std::array<std::int16_t,1282> words{};
    words[0]=std::int16_t(directory.size());
    words[1]=std::int16_t(basename.size());
    for (unsigned i=0;i<directory.size();++i) words[2+i]=static_cast<unsigned char>(directory[i]);
    for (unsigned i=0;i<basename.size();++i) words[1026+i]=static_cast<unsigned char>(basename[i]);
    if (!(*processor)(words) || words.back()==0) {
        LOGSTRING("GEN1 checkpoint invalidation failed; retaining shared state link\n");
    }
    // Never fall back to unlinking a possibly newer checkpoint on the managed path.
}

extern     bool    setbluetoothon;
static bool publishGen1NfcState(const scandata &scan, scanstate &state, SensorGlucoseData &history) {
    const auto name=scanstate::makefilename(history.getsensordir(),scan.gettime());
    std::unique_ptr<const char[]> filename(name.data());
    if (!(*scan.gen1NfcCheckpoint)(name,{state.map.data(),state.map.size()},history)) {
        LOGSTRING("NFC_DIAG checkpoint gen=1 result=write-unavailable\n");
        return false;
    }
    state.filename=name;
    filename.release();
    return true;
}

// Gen1 owns the patch timing profile. Keep the shared native profile only
// for callers outside the managed Gen1 path.
static bool planGen1PatchTiming(const data_t *info,const libre2_imp::BleWindowMerger &processor,
        timevalues &timing,bool *bluetooth=nullptr) {
    if (!info || info->size()!=6) return false;
    std::array<std::int16_t,32> words{};
    words[0]=static_cast<unsigned char>(info->data()[2]);
    if (!processor(words) || words[3]!=1 || !words[1] || !words[2]) return false;
    if (bluetooth) *bluetooth=words[4]!=0;
    timing={std::uint16_t(words[1]),std::uint16_t(words[2])};
    return true;
}

static timevalues gen1PatchTiming(const data_t *info,const libre2_imp::BleWindowMerger *processor,bool *bluetooth) {
    timevalues timing{};
    if (processor) {
        if (planGen1PatchTiming(info,*processor,timing,bluetooth)) return timing;
        if (bluetooth) *bluetooth=false;
        return {};
    }
    if (bluetooth) *bluetooth=libre2_imp::bluetooth_supported(info);
    return patchtimevalues(info);
}

Abbott::scanresult_t Abbott::callAbbottAlg(scandata *data) {
//    const int sensorindex=sensors->sensorindex(serial.data());
    if(sensorindex<0)
        return {nullptr,nullptr};
        
    if(!hist&&!(hist=sensors->getSensorData(sensorindex)))  {
        LOGGER("getSensorData(%s) returns null\n", serial.data());
        return {nullptr,nullptr};
        }
    scanstate *newstate=data->gen1NfcCheckpoint ? new scanstate(defaultscanstate) :
        new scanstate(sensordir,data->gettime());

    time_t nutime=data->gettime();

    time_t startDate=hist->getstarttime();

#ifndef NOLOG
    char timebuf[30];

    LOGGER("startdate: %s",ctime_r(&startDate,timebuf)?timebuf:"null");
#endif
    int startsincebase=startDate-basesecs;
//    const int timelast=nutime-startDate; LOGGER("timelast=%d endsensorsecs=%d\n",timelast,endsensorsecs);
const    int timeleft=hist->officialendtime()-nutime;
LOGGER("timeleft=%d\n",timeleft); 
    outobj person,starttime,endtime;
    AlgorithmResults *res=callAbbottAlg(startsincebase,state,data,newstate,&starttime,&endtime,person);
    if(res) {
        time_t newnu=basesecs+reinterpret_cast<intptr_t>(endtime.ptr);
        decltype(auto) gl=res->currentglucose();
        int gid=gl.getId();
        const bool hasGlucose=gl.getValue()!=0;
        bool waiting=!hasGlucose;
        bool finished=newnu<(nutime-60*3);
        std::array<std::int16_t,48> scanPlan{};
        const auto *processor=data->gen1NfcProcessor;
#ifndef NOLOG
        if (processor) {
            LOGGER("LIBRE2_EXPIRY stage=known-nfc scanned=%lld measured=%lld readingId=%d "
                   "storedStart=%u rawEstimatedStart=%lld expectedEnd=%u remainingSeconds=%lld\n",
                   static_cast<long long>(nutime),static_cast<long long>(newnu),gid,
                   hist->getstarttime(),static_cast<long long>(newnu)-60LL*gid,
                   hist->expectedEndTime(),static_cast<long long>(hist->expectedEndTime())-
                       static_cast<long long>(nutime));
        }
#endif
        if (processor) {
            if (newnu<0 || nutime<0 || std::uint64_t(newnu)>UINT32_MAX || std::uint64_t(nutime)>UINT32_MAX) {
                delete res;
                delete newstate;
                return {nullptr,nullptr};
            }
            const auto store=[&](unsigned at,std::uint32_t value) {
                scanPlan[at]=std::int16_t(value);
                scanPlan[at+1]=std::int16_t(value>>16);
            };
            store(0,std::uint32_t(newnu));
            store(2,std::uint32_t(nutime));
            store(8,std::uint32_t(gid));
            store(10,std::uint32_t(gl.getValue()));
            store(12,std::uint32_t(res->trend()));
            store(14,std::bit_cast<std::uint32_t>(res->RateOfChange()));
            if (!(*processor)(scanPlan) || scanPlan[27]!=1 || scanPlan[7]!=1) {
                delete res;
                delete newstate;
                return {nullptr,nullptr};
            }
            waiting=scanPlan[5]!=0;
            finished=scanPlan[6]!=0;
        }
        hist->waiting=waiting;
        decltype(auto) reshist=res->history();
extern bool saveSputnik_PG2(const jniHistory &hist,time_t nutime,int nuid,const nfcdata  *nfcptr, SensorGlucoseData &save, const libre2_imp::BleWindowMerger *processor) ;
        saveSputnik_PG2(reshist,newnu,gid, data, *hist,data->gen1NfcProcessor);
extern int saveScanTrend(const nfcdata *nfcptr,time_t nutime,int nuid, SensorGlucoseData &save,
        const libre2_imp::BleWindowMerger *processor,const NfcRawHistoryPersist *writer);
        /*The patch also holds the 16 one-minute samples before the scan; recover the ones
          the BLE stream missed instead of leaving them in trends.dat.*/
        saveScanTrend(data,newnu,gid, *hist,data->gen1NfcProcessor,data->gen1RawHistoryWriter);
        sensor *senso=sensors->getsensor(sensorindex);
        if(finished) {
//            lastscan=nullptr;
            LOGGER("senso->finished was %d, set to 1. %s: newnu=%zd nutime=%zd\n",senso->finished,serial.data(),newnu,nutime);
            senso->markFinished();
            extern void    setstreaming(SensorGlucoseData *hist);
            setstreaming(hist);
            void setusedsensors() ;
            setusedsensors();
            }
        else {
            LOGGER("senso->finished was %d, set to 0\n",senso->finished);
        //    senso->finished=0;
            if (processor) {
                const auto record=std::span<const std::int16_t>(scanPlan.data()+16,10);
                const auto trend=std::span<const std::int16_t>(scanPlan.data()+32,16);
                if (scanPlan[28]!=1 || !hist->appendGen1Scan(newnu,
                        [&](auto destination) { return libre2_imp::stageRecordWords(*processor,record,destination); },
                        *processor,trend)) {
                    delete res;
                    delete newstate;
                    return {nullptr,nullptr};
                }
            } else {
                hist->saveglucose(data,newnu,gid,gl.getValue(),res->trend(),res->RateOfChange());
            }
            auto last= hist->getScandata();
//            lastscan=&last.back();

            if (data->gen1NfcCheckpoint) {
                if (!publishGen1NfcState(*data,*newstate,*hist)) {
                    // The scan record is already visible. Keep the previous state
                    // so failed checkpoint recovery is not reported as a restart.
                    delete newstate;
                    return {res,&last.back()};
                }
            } else {
                newstate->makelink();
                if(state) state->removefile();
            }
            delete state;
            state=newstate;
            hist->awaitsScan=false;
            return {res,&last.back()};
            }

        }
    else
        hist->waiting=true;
    delete newstate; 
    return {res,nullptr};
    }
Abbott::scanresult_t Abbott::ProcessOne(scandata *data) {
    // A known sensor rebuilds a missing or unusable state from NFC and the saved start time.
    // A first scan initializes below.
    const bool hadState=state&&state->good();
    if(!hadState) {
        delete state;
        state=nullptr;
        }
    const bool knownStart=hist&&hist->getstarttime()>basesecs;
    int action;
    if (data->gen1NfcProcessor) {
        std::array<std::int16_t,4> words{hadState,knownStart,0,0};
        if (!(*data->gen1NfcProcessor)(words) || words[3]!=1 || words[2]<0 || words[2]>2)
            return {nullptr,nullptr};
        action=words[2];
    } else {
        action=knownStart ? 1 : (hadState ? 0 : 2);
    }
    if(action==1) {
        const auto res=callAbbottAlg(data);
        const bool hasState=state&&state->good();
        missingStateRebuilt=!hadState&&hasState;
        if (data->gen1NfcProcessor) {
            std::array<std::int16_t,40> words{std::int16_t(hadState),std::int16_t(hasState)};
            if ((*data->gen1NfcProcessor)(words) && words[3]==1)
                missingStateRebuilt=words[2]!=0;
        }
        return res;
        }
    if(action==2) {
        delete state;
        state=initnewsensor( data) ;
        if(!state)  
            return {nullptr,nullptr};
            
        else 
            {
            return { Initialized,nullptr}; 
            }
        }
    return callAbbottAlg(data);
    }

//const data_t*  getStreamingPayload(const data_t * sensorident, const data_t * patchinfo, uint32_t tim) ;
//scanstate is a bad idea, I should change it to malloc e.d.
const data_t*  getStreamingPayload(scanstate *stateptr,const data_t * sensorident, const data_t * patchinfo, uint32_t tim) ;
extern std::mutex libre2StreamingRecordMutex;
extern bool streamHistory();

scanstate *Abbott::initnewsensor( scandata *data) {
    LOGAR("initnewsensor");
    bool bluetoothCapable=false;
    timevalues times{};
    if (data->gen1NfcProcessor) {
        if (!planGen1PatchTiming(data->info,*data->gen1NfcProcessor,times,&bluetoothCapable)) return nullptr;
    } else {
        times=gen1PatchTiming(data->info,nullptr,&bluetoothCapable);
    }
    jbyteArray juid =(jbyteArray) uid; 
    scanstate inp,newstate(4);
    outobj person,endtime,starttime;
    AlgorithmResults * alg=callAbbottAlg(0,&inp,data,&newstate,&starttime,&endtime,person);
    if(!alg) {
        return nullptr;
        }
    jint startminbase=starttime.toint();
    time_t start=basesecs+startminbase;

#ifndef NOLOG
    // Diagnostic only: compare the factory-clock estimate with raw sensor minutes.
    // The NFC algorithm uses its own epoch; publish Unix seconds here, as BLE does.
    if (data->gen1NfcProcessor && data->decodedFram && data->decodedFram->size()==344) {
        const auto *fram=reinterpret_cast<const unsigned char *>(data->decodedFram->data());
        const unsigned age=unsigned(fram[0x13c]) | (unsigned(fram[0x13d])<<8);
        const unsigned clock=unsigned(fram[0x146]) | (unsigned(fram[0x147])<<8);
        const auto scanned=static_cast<long long>(data->gettime());
        const auto elapsed=scanned-static_cast<long long>(start);
        const auto rawStart=scanned-60LL*age;
        LOGGER("LIBRE2_EXPIRY stage=first-nfc scanned=%lld framAgeMinutes=%u factoryClock=%u "
               "footerType=%u nominalMinutes=%d estimatedElapsedSeconds=%lld rawElapsedSeconds=%lld "
               "nfcStart=%lld rawStart=%lld deltaRawSeconds=%lld\n",
               scanned,age,clock,unsigned(fram[0x142]),int(times.wear),elapsed,60LL*age,
               static_cast<long long>(start),rawStart,
               static_cast<long long>(start)-rawStart);
    }
#endif

    constexpr int threeyear=94694400;
    constexpr int sec_per_day=60*60*24;
    int activationDay=(startminbase>threeyear ? startminbase-threeyear : 0)/sec_per_day;

    const auto registerSensor=[&]() {
        int index=sensors->sensorindex(serial.data());
        const bool existing=index>=0;
        const auto *processor=data->gen1NfcProcessor;
        auto *previous=existing ? sensors->getSensorData(index) : nullptr;
        if (existing && !previous) return false;
        const auto end=previous ? std::uint32_t(previous->getinfo()->endhistory) : 0u;
        bool initializeHistory=false;
        bool planned=false;
        std::array<std::int16_t,22> metadata{};
        if (processor) {
            metadata[0]=existing;
            metadata[1]=previous ? previous->streamingIsEnabled() : 0;
            metadata[2]=!existing && streamHistory();
            metadata[3]=std::int16_t(times.wear);
            metadata[4]=std::int16_t(end);
            metadata[5]=std::int16_t(end>>16);
            metadata[11]=std::int16_t(startminbase);
            metadata[12]=std::int16_t(std::uint32_t(startminbase)>>16);
            planned=(*processor)(metadata) && metadata[10]==1;
            if (!planned || metadata[6]<0 || metadata[6]>1 || metadata[7]<0 || metadata[7]>1 ||
                    metadata[8]<1 || metadata[8]>255 || (metadata[7] && !metadata[9])) return false;
        }
        if (!existing) {
            const auto *patch=reinterpret_cast<const char *>(data->info->data());
            const auto bluetoothStart=bluetoothCapable ? 0 : SensorGlucoseData::bluestartunknown;
            const bool prepared=SensorGlucoseData::mkdatabase(sensordir,start,
                reinterpret_cast<const char *>(uid->data()),patch,&times,3,bluetoothStart,
                nullptr,SensorGlucoseData::defaultinterval,data->gen1InfoWriter);
            if (data->gen1InfoWriter && !prepared) return false;
            index=sensors->addsensor(std::string_view(serial),0,data->gen1NfcProcessor,planned ? metadata[8] : -1);
            if (index<0) return false;
        }

        hist=existing ? previous : sensors->getSensorData(index);
        if (!hist) return false;
        sensorindex=index;
        auto *entry=sensors->getsensor(index);
        if (planned) {
            activationDay=std::int32_t(std::uint32_t(std::uint16_t(metadata[13])) |
                (std::uint32_t(std::uint16_t(metadata[14]))<<16));
            // Stage both existing fields before publishing either of them.
            auto streaming=hist->getinfo()->streamingIsEnabled;
            auto wear=entry->halfdays;
            if ((metadata[6] && !libre2_imp::writeManagedRecordIndex(*processor,streaming,std::int8_t(0))) ||
                    (existing && !libre2_imp::writeManagedRecordIndex(*processor,wear,std::uint8_t(metadata[8])))) return false;
            hist->getinfo()->streamingIsEnabled=streaming;
            entry->halfdays=wear;
            initializeHistory=metadata[7]!=0;
        } else {
            if (existing && hist->streamingIsEnabled()==1) hist->setbluetoothOn(0);
            entry->halfdays=times.wear/(30*24)+1;
            initializeHistory=!existing && streamHistory();
        }
        if (initializeHistory) {
            extern void setstartedwithStreamhistory(const libre2_imp::BleWindowMerger *);
            setstartedwithStreamhistory(processor);
            auto &baseline=hist->getinfo()->startedwithStreamhistory;
            if (planned && !baseline) {
                if (!libre2_imp::writeManagedRecordIndex(*processor,baseline,std::uint16_t(metadata[9]))) return false;
            }
        }
        return true;
    };
    bool registered;
    if (data->gen1InfoWriter) {
        libre2_imp::NfcTimeoutGuard timeout;
        if (timeout) {
            std::lock_guard lock(libre2StreamingRecordMutex);
            registered=registerSensor();
        } else {
            registered=false;
        }
    } else {
        registered=registerSensor();
    }
    if (!registered) {
        delete alg;
        return nullptr;
    }
#ifndef NOLOG
    if (data->gen1NfcProcessor) {
        LOGGER("LIBRE2_EXPIRY stage=nfc-registered scanned=%lld estimatedStart=%lld storedStart=%u "
               "officialEnd=%u expectedEnd=%u expectedWearSeconds=%d remainingSeconds=%lld\n",
               static_cast<long long>(data->gettime()),static_cast<long long>(start),
               hist->getstarttime(),hist->officialendtime(),hist->expectedEndTime(),
               hist->expectedWearDuration(),
               static_cast<long long>(hist->expectedEndTime())-static_cast<long long>(data->gettime()));
    }
#endif

    scanstate *newstateptr=data->gen1NfcCheckpoint ? new scanstate(defaultscanstate) :
        new scanstate(sensordir,data->gettime());
    jnidata_t  hierjnidata={&envbuf,newstateptr};
    JNIEnv *hiersubenv=(JNIEnv *) &hierjnidata;

    data_t *messuit;


    LOGSTRING("voor activationComplete ");
    if( (messuit=reinterpret_cast<data_t *>( libre2_imp::activate_state(hiersubenv,nullptr,juid, activationDay, startminbase, (jbyteArray)newstate.get(MESS),nullptr,data->gen1NfcProcessor)))&&messuit->length()>0) {
        LOGSTRING(" activationComplete>0\n");
        newstateptr->makenull(COMP);    //NODIG?
        newstateptr->makenull(ATTE);    
        }
    else {
        if (data->gen1NfcProcessor) {
            LOGSTRING("GEN1 activation completion rejected; retaining previous checkpoint\n");
            delete newstateptr;
            delete alg;
            return nullptr;
        }
        newstateptr->reset();
        data_t *messwas=newstate.get(MESS);
        messuit=newstateptr->alloc(messwas->length());
        memcpy(messuit->data(),messwas->data(),messwas->length());
        }
    delete alg;
    newstateptr->setpos(MESS,messuit);
    if (data->gen1NfcCheckpoint) {
        if (!publishGen1NfcState(*data,*newstateptr,*hist)) {
            delete newstateptr;
            return nullptr;
        }
    } else {
        newstateptr->makelink();
    }
    return newstateptr;
    }


extern std::string_view libdirname;
// Directory of the app's native libraries; set from Java (javacurve.cpp). Libre 3's legacy loader uses it.
std::string_view libdirname;
// Set by the removed vendor initialisation; share/hooks.cpp still reads it.
bool doinitnative=false;
// Libre 3's legacy library sets this; the Libre 2 stream reads it for its wake lock.
bool rootcheck=false;

static AlgorithmResults * processBlue(data_t * bluedata, jbyte person,

const data_t *ident,
#ifdef HASP1
const data_t *info,
#endif
scanstate *state,
scanstate *newstate,uint32_t startsincebase,uint32_t nutime,int warmup,int wearduration,bool &pastWear,bool plaintext,const int *gen1Samples,const libre2_imp::BleWindowMerger *gen1Merger) ;


timevalues     patchtimevalues(const data_t *info) {
    outobj warmup, wear;
  if(libre2_imp::times(subenv,nullptr,parsertype, (jbyteArray) info, warmup, wear,nullptr)) {
      const auto warmupget=(uint16_t)warmup.toint();
      const auto wearget=(uint16_t)wear.toint();
      LOGGER("patchtimevalues warmup=%d wear=%d\n",warmupget,wearget);
        return  {warmupget, wearget};
            }
     LOGAR("patchtimevalues failed");
     return {0,0};
    }
jbyte  getactivationcommand(const data_t *info) {
    LOGSTRING("start getActivationCommand ");
        jbyte res= libre2_imp::activation_command(subenv,nullptr, parsertype, (jbyteArray) info,nullptr);
    LOGSTRING(" end getActivationCommand\n");
        return res;
        }
extern "C" JNIEXPORT jboolean JNICALL fromjava(hasRootcheck)(JNIEnv* env, jclass obj) {
    return rootcheck;
    }
extern "C" JNIEXPORT jbyte JNICALL fromjava(activationcommandLegacy)(JNIEnv* env, jclass obj,jbyteArray info) {
    LOGAR("start getActivationCommand");
   jbyte res=  libre2_imp::activation_command(env,obj, parsertype, info,nullptr);
    LOGAR(" end getActivationCommand");
    return res;
    }
extern "C" JNIEXPORT jbyteArray  JNICALL fromjava(activationpayloadLegacy)(JNIEnv *env, jclass obj,  jbyteArray patchid, jbyteArray info, jbyte person)  {
    LOGSTRING("start getActivationPayload ");
    jbyteArray res=   libre2_imp::activation_payload(env, obj,  parsertype,  patchid,  info, person,nullptr) ;
    LOGSTRING("end getActivationPayload\n");
    return res;
        }

bool streamHistory() {
    return true;
    }

std::mutex libre2StreamingRecordMutex;

static AlgorithmResults * processBlue(data_t * bluedata, jbyte person,

const data_t *ident,
#ifdef HASP1
const data_t *info,
#endif
scanstate *state,
scanstate *newstate,uint32_t startsincebase,uint32_t nutime,int warmup,int wear,bool &pastWear,bool plaintext,const int *gen1Samples,const libre2_imp::BleWindowMerger *gen1Merger) {
    const char *why="unknown";
    AlgorithmResults *alg=libre2_imp::stream(ident,
#ifdef HASP1
        info,
#else
        nullptr,
#endif
        bluedata,state,newstate,unsigned(nutime-basesecs),startsincebase,plaintext,&why,&pastWear,gen1Samples,gen1Merger);
    if(!alg)
        LOGGER("LIBRE2_DIAG stage=native-frame result=refused reason=%s\n",why);
    return alg;
    }


//extern std::span<streamdat> laststream;

extern bool addStreamHistory(const jniHistory &hist,time_t nutime,int nuid, SensorGlucoseData &save, const libre2_imp::BleWindowMerger *processor) ;

enum class Gen1PollOutcome { unavailable, duplicate, saved };

static Gen1PollOutcome saveGen1Poll(SensorGlucoseData &history,std::uint32_t time,int id,int glucose,int trend,
        float rate,const libre2_imp::BleWindowMerger *processor) {
    if (!processor) return history.savepoll(time,id,glucose,trend,rate) ?
        Gen1PollOutcome::saved : Gen1PollOutcome::duplicate;
    if (!processor->writeRecord) return Gen1PollOutcome::unavailable;
    const std::lock_guard lock(SensorGlucoseData::pollWriteMutex());
    // Validate the mapped capacity before looking up the previous record.
    if (!history.validPollIndex(history.pollcount())) return Gen1PollOutcome::unavailable;
    std::array<std::int16_t,44> words{};
    const auto store=[&](unsigned slot,std::uint32_t value) {
        words[slot]=std::int16_t(value);
        words[slot+1]=std::int16_t(value>>16);
    };
    store(0,std::uint32_t(id));
    store(4,time);
    store(16,std::uint32_t(glucose));
    store(18,std::uint32_t(trend));
    store(20,std::bit_cast<std::uint32_t>(rate));
    if (const auto *last=history.lastpoll()) {
        words[22]=1;
        store(2,std::uint32_t(last->id));
        store(6,last->t);
        const auto interval=std::bit_cast<std::uint64_t>(history.getinfo()->pollinterval);
        store(8,std::uint32_t(interval));
        store(10,std::uint32_t(interval>>32));
    }
    if (!(*processor)(words) || words[34]!=1 || words[14]!=1 ||
            words[15]<0 || words[15]>2) {
        return Gen1PollOutcome::unavailable;
    }
    if (words[15]==0) return Gen1PollOutcome::duplicate;
    double interval=0.0;
    if (words[15]==2) {
        std::uint64_t bits=0;
        for (unsigned i=0;i<4;++i) bits|=std::uint64_t(std::uint16_t(words[8+i]))<<(16*i);
        interval=std::bit_cast<double>(bits);
    }
    const auto record=std::span<const std::int16_t>(words.data()+24,10);
    const bool saved=history.appendGen1Poll(id,[&](auto destination) {
        return libre2_imp::stageRecordWords(*processor,record,destination);
    },*processor,words[15]==2,interval);
    return saved ? Gen1PollOutcome::saved : Gen1PollOutcome::unavailable;
}

// The native store owns the shared status fields; Gen1 Kotlin owns the transition.
static void setGen1FrameError(SensorGlucoseData &history,std::uint32_t now,std::uint32_t code,
        const libre2_imp::BleWindowMerger *processor,bool pastWear=false,bool clear=false) {
    if (processor) {
        std::array<std::int16_t,20> words{};
        const auto store=[&](unsigned slot,std::uint32_t value) {
            words[slot]=std::int16_t(value);
            words[slot+1]=std::int16_t(value>>16);
        };
        const auto load=[&](unsigned slot) {
            return std::uint32_t(std::uint16_t(words[slot])) |
                (std::uint32_t(std::uint16_t(words[slot+1]))<<16);
        };
        store(0,now);
        store(2,code);
        store(4,history.sensorErrorTime);
        store(6,history.sensorErrorStart);
        store(8,history.sensorErrorCode);
        store(10,history.sensorErrorFrames);
        words[12]=history.sensorerror;
        words[13]=history.replacesensor;
        words[15]=pastWear;
        words[16]=clear;
        const auto validEpisode=[&] {
            for (const unsigned flag:{12u,13u,17u,18u})
                if (words[flag]!=0 && words[flag]!=1) return false;
            if (words[14]!=1) return false;
            if (clear) return !load(4) && !load(6) && !load(8) && !load(10) &&
                !words[12] && !words[13] && !words[17] && words[18]==1;
            return load(4)==now && words[12]==1 && words[17]==1 && !words[18] &&
                (!pastWear || words[13]==1);
        };
        if ((*processor)(words) && validEpisode()) {
            history.sensorErrorTime=load(4);
            history.sensorErrorStart=load(6);
            history.sensorErrorCode=load(8);
            history.sensorErrorFrames=load(10);
            history.sensorerror=words[12]!=0;
            history.persistentSensorError=words[17]!=0;
            history.replacesensor=words[13]!=0;
            if (words[18]) history.dexcomWarmingUp=false;
            return;
        }
        // Keep the existing safety status if the managed transition is invalid.
        LOGSTRING("GEN1 error episode bridge unavailable; using shared safety recovery\n");
    }
    if (clear) history.clearSensorError();
    else {
        history.setSensorError(now,code);
        if (pastWear) history.replacesensor=true;
    }
}

// A Gen1 frame can use the cached state, reload once after an NFC scan, or
// wait for an NFC scan. The native store still validates and owns each state.
enum class BleStateAction : std::int16_t { use, reload, awaitScan, unavailable };
struct BleStatePlan {
    BleStateAction action;
    bool repairTiming;
};
static BleStatePlan planBleState(bool usable,bool reloaded,std::uint16_t wear,
        const libre2_imp::BleWindowMerger *processor) {
    if (processor) {
        std::array<std::int16_t,13> words{usable,reloaded,std::int16_t(wear)};
        if (!(*processor)(words) || words[5]!=1 || words[3]<0 || words[3]>2 ||
                words[4]<0 || words[4]>1) return {BleStateAction::unavailable,false};
        const auto action=static_cast<BleStateAction>(words[3]);
        if ((action==BleStateAction::use && !usable) ||
                (action==BleStateAction::reload && reloaded)) return {BleStateAction::unavailable,false};
        return {action,words[4]!=0};
    }
    return {usable ? BleStateAction::use : (reloaded ? BleStateAction::awaitScan : BleStateAction::reload),
        usable && wear < 7*24*60};
}

const AlgorithmResults *  libre2stream::processTooth(data_t * bluedata, scanstate *newstate,uint32_t nutime, bool &historySaved, bool plaintext, const int *gen1Samples,const libre2_imp::BleWindowMerger *gen1Merger) {
hist->lastPacketTime = nutime;
const data_t *ident=getident();
#ifdef HASP1
const data_t *info=getinfo();
#endif

const auto *processor=gen1Samples ? gen1Merger : nullptr;
const auto usable=[&](scanstate *candidate) {
    return candidate && candidate->good() && libre2_imp::usable_state(candidate,info,gen1Merger);
};
auto statePlan=planBleState(usable(state),false,hist->getinfo()->wearduration,processor);
if(statePlan.action==BleStateAction::unavailable) return nullptr;
// An NFC scan may have rebuilt the saved state since this stream loaded its copy.
if(statePlan.action==BleStateAction::reload) {
    std::unique_ptr<scanstate> fresh;
    {
        std::lock_guard lock(hist->mutex);
        fresh.reset(scanstate::reload(hist->getsensordir(),gen1Merger));
    }
    statePlan=planBleState(usable(fresh.get()),true,hist->getinfo()->wearduration,processor);
    if(statePlan.action==BleStateAction::unavailable) return nullptr;
    if(statePlan.action==BleStateAction::awaitScan) {
        LOGGER("LIBRE2_DIAG stage=native-frame result=needs-nfc state=%s\n",
            !fresh||!fresh->good()?"missing":"does not fit this sensor");
        hist->awaitsScan=true;
        return nullptr;
        }
    delete state;
    state=fresh.release();
    LOGSTRING("LIBRE2_DIAG stage=native-state result=reloaded\n");
    }
if(statePlan.action==BleStateAction::awaitScan) {
    hist->awaitsScan=true;
    return nullptr;
}
hist->awaitsScan=false;
if(statePlan.repairTiming) {
    auto *record=hist->getinfo();
    if (processor) {
        timevalues timing{};
        if (!planGen1PatchTiming(info,*processor,timing) ||
                !libre2_imp::writeManagedPatchTiming(*processor,record->warmup,record->wearduration,
                    timing.warmup,timing.wear)) return nullptr;
    } else {
        const auto [warmup,wear]=patchtimevalues(info);
        libre2_imp::writePatchTiming(nullptr,record->warmup,record->wearduration,warmup,wear);
    }
}

bool pastWear=false;
const AlgorithmResults * alg= processBlue(bluedata, person,

ident,
#ifdef HASP1
info,
#endif
state,
newstate, startsincebase,nutime,hist->getinfo()->warmup,hist->getinfo()->wearduration,pastWear,plaintext,gen1Samples,gen1Merger);
if(!alg&&pastWear) {
    // Not a fault of ours or of the link: the sensor is over.
    setGen1FrameError(*hist,nutime,0,gen1Samples ? gen1Merger : nullptr,true);
    }
if(alg) {
        /*int insert=reinterpret_cast<intptr_t>(confinsert.ptr);
        int isremoved=reinterpret_cast<intptr_t>(removed.ptr);
        LOGGER("Is %sinserted and %sremoved\n",insert?"":"not ",isremoved?"":"not ");*/

//        AlgorithmResults *alg=(AlgorithmResults *)outalgres.ptr;
        const GlucoseNow & gl=alg->currentglucose();
        const int gluc=gl.getValue();
        const int qual=gl.getQuality();
        int gid=gl.getId();
        const int warmupMinutes = hist->getWarmupSEC() / 60;
        const int nominalMinutes = hist->getinfo()->wearduration;
        int wearBand = gid < warmupMinutes ? 0 : (gid > nominalMinutes ? 2 : 1);
        bool saveCurrent=!qual&&gluc;
        const auto start=hist->getstarttime();
        const auto warmupSeconds=std::uint32_t(hist->getWarmupSEC());
        bool flagMissingValue=nutime>=start+warmupSeconds;
        const bool historyEnabled=streamHistory();
        bool saveHistoryAfterPoll=historyEnabled;
        bool saveHistoryWithoutCurrent=historyEnabled;
        if (gen1Samples) {
            if (!gen1Merger || gluc<0 || gluc>UINT16_MAX || qual<0 || qual>UINT16_MAX ||
                    gid<0 || gid>UINT16_MAX) {
                delete alg;
                return nullptr;
            }
            std::array<std::int16_t,17> words{};
            const auto store=[&](unsigned slot,std::uint32_t value) {
                words[slot]=std::int16_t(value);
                words[slot+1]=std::int16_t(value>>16);
            };
            words[0]=std::int16_t(gluc);
            words[1]=std::int16_t(qual);
            store(2,nutime);
            store(4,start);
            store(6,warmupSeconds);
            words[8]=std::int16_t(gid);
            words[9]=std::int16_t(warmupMinutes);
            words[10]=std::int16_t(nominalMinutes);
            words[11]=historyEnabled;
            if (!(*gen1Merger)(words) || words[16]!=1 ||
                    words[12]<0 || words[12]>1 || words[13]<0 || words[13]>1 ||
                    words[14]<0 || words[14]>2 || words[15]<0 || words[15]>2) {
                LOGSTRING("LIBRE2_DIAG stage=native-frame result=refused reason=invalid Gen1 save plan\n");
                delete alg;
                return nullptr;
            }
            saveCurrent=words[12]!=0;
            flagMissingValue=words[13]!=0;
            saveHistoryAfterPoll=words[14]==1;
            saveHistoryWithoutCurrent=words[14]==2;
            wearBand=words[15];
        }
        constexpr const char *wearBands[]{"warmup","nominal","grace"};
        LOGGER("LIBRE2_DIAG stage=native-frame minute=%d wearBand=%s warmupMinutes=%d "
               "nominalMinutes=%d graceMinutes=%u quality=%d hasValue=%d hasRate=%d\n",
               gid,wearBands[wearBand],warmupMinutes,nominalMinutes,
               unsigned(libre2_processing::wear_grace_minutes),qual,gluc>0,std::isfinite(gl.rate()));
        if(saveCurrent) {
            if (!processor) setGen1FrameError(*hist,nutime,0,nullptr,false,true);
#ifndef NOLOG
            const bool firstPoll = hist->pollcount() == 0;
            const auto previousStart = hist->getstarttime();
#endif
            const auto poll = saveGen1Poll(*hist,nutime,gid,gluc,gl.trend(),gl.rate(),
                gen1Samples ? gen1Merger : nullptr);
#ifndef NOLOG
            if (firstPoll) {
                const auto estimatedStart=static_cast<long long>(nutime)-60LL*gid;
                LOGGER("LIBRE2_EXPIRY stage=first-ble received=%u readingId=%d previousStart=%u "
                       "estimatedStart=%lld storedStart=%u saved=%d deltaStartSeconds=%lld "
                       "officialEnd=%u expectedEnd=%u bleEstimatedEnd=%lld remainingSeconds=%lld\n",
                       static_cast<unsigned>(nutime),gid,previousStart,estimatedStart,
                       hist->getstarttime(),poll==Gen1PollOutcome::saved,
                       estimatedStart-static_cast<long long>(hist->getstarttime()),
                       hist->officialendtime(),hist->expectedEndTime(),
                       estimatedStart+hist->expectedWearDuration(),
                       static_cast<long long>(hist->expectedEndTime())-static_cast<long long>(nutime));
            }
#endif
            if(poll==Gen1PollOutcome::saved) {
                if (processor) setGen1FrameError(*hist,nutime,0,processor,false,true);
                if(saveHistoryAfterPoll) {
                         historySaved = addStreamHistory(alg->history(), nutime,gid, *hist,gen1Samples ? gen1Merger : nullptr);
                    }
                return alg;
                }
            else {
                delete alg;
                return poll==Gen1PollOutcome::duplicate ? ALGDUP_VALUE : nullptr;
                }
            }
        else {
            // The frame decrypted and passed its checksum; only its newest minute has no value.
            // Keep the history it carries and the state it advanced.
            if(saveHistoryWithoutCurrent)
                historySaved = addStreamHistory(alg->history(), nutime,gid, *hist,gen1Samples ? gen1Merger : nullptr);
            delete alg;
            LOGGER("no current value: quality=%d value=%d\n", qual, gluc);
            // Gaps during the warm-up are expected and must not count toward "Sensor error" or
            // "Replace sensor?".
            if(flagMissingValue)
                setGen1FrameError(*hist,nutime,qual,gen1Samples ? gen1Merger : nullptr);
            return ALGNO_VALUE;
            }
        }
return nullptr;
}


//WAS_JNIEXPORT jbyteArray JNICALL abbottdec(getEnableStreamingPayload)(JNIEnv *env, jobject obj, jint parsertype, jbyteArray sensorident, jbyteArray info, jbyte person, jint numinbase) { }

const data_t*  getStreamingPayload(scanstate *stateptr,const data_t * sensorident, const data_t * patchinfo, uint32_t tim) {
    jint timeminbase=tim-basesecs;
    jbyte person=0;
jnidata_t  hierjnidata={&envbuf,stateptr};
JNIEnv *hiersubenv=(JNIEnv *) &hierjnidata;
//    basismap.reset(); reinterpret_cast<jnidata_t *>(subenv)->map=&basismap;
    LOGSTRING("start getStreamingPayload ");
    const data_t *pay= reinterpret_cast<data_t *>(libre2_imp::enable_payload(hiersubenv,nullptr, parsertype, (jbyteArray)sensorident, (jbyteArray)patchinfo, person, timeminbase,nullptr));
    LOGSTRING(" end getStreamingPayload\n");
    return pay;
    }

static bool createBluetoothRecord(const string &serial, const data_t *uid,
                                   const data_t *info, time_t starttime, timevalues times,
                                   const SensorGlucoseData::InfoFileWriter *writer=nullptr,int halfdays=-1,
                                   const libre2_imp::BleWindowMerger *rosterWriter=nullptr) {
    const bool prepared=SensorGlucoseData::mkdatabase(pathconcat(sensorbasedir, serial), starttime,
            reinterpret_cast<const char *>(uid->data()),
            reinterpret_cast<const char *>(info->data()), &times, 3, starttime,
            reinterpret_cast<const char *>(info->data()),SensorGlucoseData::defaultinterval,writer);
    if (writer && !prepared) return false;
    const int index = sensors->addsensor(std::string_view(serial),0,rosterWriter,halfdays);
    if (index<0) return false;
    if (!rosterWriter) sensors->getsensor(index)->halfdays=std::uint8_t(halfdays>=0 ? halfdays : times.wear / (30 * 24) + 1);
    return true;
}

static bool reserveBluetoothEnable(const string &serial, const data_t *uid,
                                   const data_t *info, time_t starttime) {
    std::lock_guard lock(libre2StreamingRecordMutex);
    if (auto *hist = sensors->getSensorData(serial.data()))
        return hist->setbluetooth(starttime, info->data());
    return createBluetoothRecord(serial,uid,info,starttime,patchtimevalues(info));
}

static jbyteArray gen1BackupPath(JNIEnv *env,SensorGlucoseData &history) {
    const pathconcat path(history.getsensordir(),SensorGlucoseData::blueback);
    const auto bytes=env->NewByteArray(path.size());
    if (bytes) env->SetByteArrayRegion(bytes,0,path.size(),reinterpret_cast<const jbyte *>(path.data()));
    return bytes;
}

// The two views expose only BLE fields during this synchronous, locked call.
static bool updateGen1BluetoothRecord(JNIEnv *env,jclass codec,SensorGlucoseData &history,
        jlong start,jbyteArray patch) {
    const auto method=patch
        ? env->GetStaticMethodID(codec,"updateBluetoothRecord","([BLjava/nio/ByteBuffer;Ljava/nio/ByteBuffer;J[B)Z")
        : env->GetStaticMethodID(codec,"restoreBluetoothRecord","([BLjava/nio/ByteBuffer;Ljava/nio/ByteBuffer;J)Z");
    if (!method) return false;
    auto *info=history.getinfo();
    static_assert(sizeof(info->bluestart)==4 && sizeof(info->blueinfo.len)==4);
    static_assert(offsetof(decltype(info->blueinfo), data)==4);
    const auto path=gen1BackupPath(env,history);
    const auto clock=env->ExceptionCheck() ? nullptr : env->NewDirectByteBuffer(&info->bluestart,4);
    const auto data=env->ExceptionCheck() ? nullptr : env->NewDirectByteBuffer(&info->blueinfo,10);
    const destruct locals([&] {
        env->DeleteLocalRef(path);
        env->DeleteLocalRef(clock);
        env->DeleteLocalRef(data);
    });
    if (!path || !clock || !data || env->ExceptionCheck()) return false;
    if (patch) return env->CallStaticBooleanMethod(codec,method,path,clock,data,start,patch);
    return env->CallStaticBooleanMethod(codec,method,path,clock,data,start);
}

extern bool writeGen1Info(JNIEnv *,jclass,std::string_view,const void *,std::size_t,std::span<const std::int32_t>);

extern "C" JNIEXPORT jint JNICALL fromjava(writeLibre2Gen1StreamingRecord)(
        JNIEnv *env, jclass, jbyteArray sensorident, jbyteArray patchinfo,
        jlong enabledAt, jstring serialName, jint wearMinutes, jboolean create,jclass backupCodec) {
    if (!backupCodec || !serialName || !sensorident || !patchinfo ||
            env->GetStringUTFLength(serialName) != 16) return -1;

    const auto reservation=env->GetStaticMethodID(backupCodec,"bluetoothReservationHalfDays",
        "([B[BLjava/lang/String;JI)I");
    if (!reservation) return -1;
    const auto halfdays=env->CallStaticIntMethod(backupCodec,reservation,
        sensorident,patchinfo,serialName,enabledAt,wearMinutes);
    if (env->ExceptionCheck() || halfdays<1 || halfdays>255) return -1;

    const char *name=env->GetStringUTFChars(serialName,nullptr);
    if (!name) return -1;
    const string serial(name);
    env->ReleaseStringUTFChars(serialName,name);
    const auto starttime = static_cast<time_t>(enabledAt);
    std::lock_guard lock(libre2StreamingRecordMutex);
    auto *hist=sensors->getSensorData(serial.data());
    const auto selectAction=env->GetStaticMethodID(backupCodec,"bluetoothRecordAction","(ZZ)I");
    if (!selectAction) return -1;
    const auto action=env->CallStaticIntMethod(backupCodec,selectAction,jboolean(hist!=nullptr),create);
    if (env->ExceptionCheck()) return -1;
    if (action==0) return 1;
    if (action==1 && !hist) {
        const data_t *uid = fromjbyteArray(env, sensorident);
        destruct freeUid([uid] { data_t::deleteex(uid); });
        const data_t *info = fromjbyteArray(env, patchinfo);
        destruct freeInfo([info] { data_t::deleteex(info); });
        const SensorGlucoseData::InfoFileWriter writer=[env,backupCodec](
                std::string_view path,const void *record,std::size_t size,std::span<const std::int32_t> fields) {
            return writeGen1Info(env,backupCodec,path,record,size,fields);
        };
        const auto writeRoster=env->GetStaticMethodID(backupCodec,"writeBluetoothRoster","([SLjava/nio/ByteBuffer;)Z");
        if (!writeRoster) return -1;
        libre2_imp::BleWindowMerger rosterWriter;
        rosterWriter.writeRecord=[env,backupCodec,writeRoster](std::span<const std::int16_t> words,
                std::span<std::uint8_t> destination) {
            if (env->ExceptionCheck() || words.empty() || destination.empty() ||
                words.size()>18 || (words.size()==12 ? destination.size()>32u*65535u : destination.size()>27)) return false;
            const auto packet=env->NewShortArray(jsize(words.size()));
            const auto view=env->ExceptionCheck()?nullptr:env->NewDirectByteBuffer(destination.data(),destination.size());
            const destruct locals([&] {
                env->DeleteLocalRef(packet);
                env->DeleteLocalRef(view);
            });
            bool saved=false;
            if (packet && view && !env->ExceptionCheck()) {
                env->SetShortArrayRegion(packet,0,jsize(words.size()),words.data());
                if (!env->ExceptionCheck()) saved=env->CallStaticBooleanMethod(backupCodec,writeRoster,packet,view);
            }
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
                return false;
            }
            return saved;
        };
        return createBluetoothRecord(serial,uid,info,starttime,{60,static_cast<uint16_t>(wearMinutes)},
            &writer,halfdays,&rosterWriter) ? 0 : -1;
    }
    if (action!=2 || !hist) return -1;
    if (!updateGen1BluetoothRecord(env,backupCodec,*hist,enabledAt,patchinfo) || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return -1;
    }
    return 0;
}

static int streamingPatchGeneration(JNIEnv *env,jbyteArray patch) {
    if (!patch || env->GetArrayLength(patch)!=6) return -1;
    jbyte type=0;
    env->GetByteArrayRegion(patch,2,1,&type);
    if (env->ExceptionCheck()) return -1;
    return libre2_processing::libre_security_generation(std::uint8_t(type));
}

extern "C" JNIEXPORT jbyteArray  JNICALL fromjava(bluetoothOnKey)(JNIEnv *envin, jclass cl,jbyteArray sensorident, jbyteArray patchinfo) {
#ifdef __ANDROID__
    const int generation=streamingPatchGeneration(envin,patchinfo);
    // Managed Gen1 reserves its login timestamp in Kotlin before sending NFC.
    // Do not let a stale caller reserve a competing timestamp in native code.
    if (generation<0 || generation==1 || !sensorident || envin->GetArrayLength(sensorident)!=8) return nullptr;
#endif

      setthreadname( "bluetoothOnKey");
    int fam= libre2_imp::family(envin, cl, parsertype, patchinfo, nullptr);

    const data_t *uid=fromjbyteArray(envin,sensorident);
    destruct _destuid([uid]{data_t::deleteex(uid);});
    string serial=getserial(fam,reinterpret_cast<const unsigned char *>(uid->data()));

    time_t starttime=time(NULL);
    const data_t *info=fromjbyteArray(envin,patchinfo);
    destruct _destinfo([info]{data_t::deleteex(info);});

    LOGGER("bluetoothOnKey %s\n",serial.data());
    if (!reserveBluetoothEnable(serial, uid, info, starttime))
        return nullptr;
    scanstate astate;
    const data_t* pay=getStreamingPayload(&astate,uid, info, starttime); 
    if(pay) {
         LOGSTRING("getStreamingPayload returned something\n");
        jint uitlen=pay->size();
        jbyteArray uit=envin->NewByteArray(uitlen);
        envin->SetByteArrayRegion(uit, 0, uitlen, pay->data());
        return uit;
        }
    else
        {
        if(SensorGlucoseData *hist=sensors->getSensorData(serial.data())) {
            hist->setnobluetooth();
//            hist->bluetoothback();
            }
        
         LOGSTRING("getStreamingPayload returned null\n");
        }
    return nullptr;
    }
//    return abbottcall(getEnableStreamingPayload)(envin,nullptr, parsertype, sensorident, patchinfo, person, timeminbase);



string getserial(JNIEnv *envin, jclass cl,jbyteArray sensorident,jbyteArray patchinfo) {
    LOGAR("getserial");
    int fam= libre2_imp::family(envin, cl, parsertype, patchinfo,nullptr);
    const data_t *uid=fromjbyteArray(envin,sensorident);
    destruct _dest([uid] {data_t::deleteex(uid);});
    return getserial(fam,reinterpret_cast<const unsigned char *>(uid->data()));
    }

extern "C" JNIEXPORT jstring  JNICALL fromjava(getserialLegacy)(JNIEnv *envin, jclass cl,jbyteArray sensorident,jbyteArray patchinfo) {
    LOGAR("jgetserial");
    return envin->NewStringUTF(getserial(envin,cl,sensorident,patchinfo).data()+5);
    }
static void rollbackBluetoothRecord(const string &serial) {
    std::lock_guard lock(libre2StreamingRecordMutex);
    if (auto *history=sensors->getSensorData(serial.c_str())) history->bluetoothback();
}

extern "C" JNIEXPORT void JNICALL fromjava(bluetoothback)(JNIEnv *env, jclass cls,
        jbyteArray uid,jbyteArray info) {
    #ifdef __ANDROID__
    const int generation=streamingPatchGeneration(env,info);
    if (generation<0 || generation==1 || !uid || env->GetArrayLength(uid)!=8) return;
    #endif
    rollbackBluetoothRecord(getserial(env,cls,uid,info));
}

extern "C" JNIEXPORT void JNICALL fromjava(rollbackLibre2Gen1StreamingRecord)(
        JNIEnv *env,jclass,jstring recordName,jlong enabledAt,jclass codec) {
    if (!recordName || !codec || enabledAt<0 || std::uint64_t(enabledAt)>UINT32_MAX) return;
    const char *name=env->GetStringUTFChars(recordName,nullptr);
    if (!name) return;
    const string serial(name);
    env->ReleaseStringUTFChars(recordName,name);
    if (serial.size()!=16) return;
    std::lock_guard lock(libre2StreamingRecordMutex);
    auto *history=sensors->getSensorData(serial.c_str());
    if (!history) return;
    updateGen1BluetoothRecord(env,codec,*history,enabledAt,nullptr);
    if (env->ExceptionCheck()) env->ExceptionClear();
}

//extern "C" JNIEXPORT jbyteArray  JNICALL fromjava(hasBluetooth)(JNIEnv *envin, jclass cl,jbyteArray sensorident,jbyteArray patchinfo,jlong tim) {
extern "C" JNIEXPORT jboolean  JNICALL fromjava(hasBluetoothLegacy)(JNIEnv *envin, jclass cl,jbyteArray sensorident,jbyteArray patchinfo) {
    if(!patchinfo||envin->GetArrayLength(patchinfo)!=6)return JNI_FALSE;
    auto info=fromjbyteArray(envin,patchinfo);const bool capable=libre2_imp::bluetooth_supported(info);
    data_t::deleteex(info);return capable;
    }

#include "hex.hpp"
bool  setDeviceAddressB(JNIEnv *env,SensorGlucoseData *hist,jbyteArray jaddress ) {
    if(jaddress==nullptr) {
        LOGSTRING("setDeviceAddressB(null)\n");
        return false;
        }
     jsize len=env->GetArrayLength(jaddress);
     if(len!=6) {
        LOGGER("setDeviceAddressB(len=%d)\n",len);
         return false;
        }
    jbyte address[7];
    env->GetByteArrayRegion(jaddress, 0, len, address);

    char *saddress=hist->deviceaddress();
    for(int i=5;i>=0;i--) {
        *saddress++=showhex<1>(address[i]);
        *saddress++=showhex<0>(address[i]);
        *saddress++=':';
        }
    saddress[-1]='\0';
    LOGSTRING("LIBRE2_DIAG stage=ble-address result=stored\n");
    return true;
    }

extern void sendstreaming(SensorGlucoseData *hist);

extern "C" JNIEXPORT jboolean JNICALL fromjava(finishLibre2Gen1StreamingRecord)(
        JNIEnv *env,jclass,jstring recordName,jlong enabledAt,jboolean enabled,jstring address,jclass codec) {
    if (!codec || !recordName || env->GetStringUTFLength(recordName)!=16 ||
        enabledAt<0 || std::uint64_t(enabledAt)>UINT32_MAX) return false;
    const auto finish=env->GetStaticMethodID(codec,"finishBluetoothRecord",
        "(JJZLjava/lang/String;Ljava/nio/ByteBuffer;Ljava/nio/ByteBuffer;)Z");
    if (!finish) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return false;
    }
    const char *name=env->GetStringUTFChars(recordName,nullptr);
    if (!name) return false;
    const string serial(name);
    env->ReleaseStringUTFChars(recordName,name);

    SensorGlucoseData *history;
    {
        std::lock_guard lock(libre2StreamingRecordMutex);
        history=sensors->getSensorData(serial.c_str());
        if (!history) return false;
        auto *info=history->getinfo();
        const auto status=env->NewDirectByteBuffer(&info->streamingIsEnabled,sizeof(info->streamingIsEnabled));
        const auto device=env->ExceptionCheck() ? nullptr :
            env->NewDirectByteBuffer(history->deviceaddress(),SensorGlucoseData::deviceaddresslen);
        const bool saved=status && device && !env->ExceptionCheck() &&
            env->CallStaticBooleanMethod(codec,finish,jlong(info->bluestart),enabledAt,enabled,address,status,device);
        env->DeleteLocalRef(status);
        env->DeleteLocalRef(device);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return false;
        }
        if (!saved) return false;
        setbluetoothon=false;
    }
    sendstreaming(history);
    return true;
}

extern "C" JNIEXPORT void JNICALL   fromjava(enabledStreaming)(JNIEnv *envin, jclass cl,jbyteArray sensorident,jbyteArray patchinfo,jint val,jbyteArray address) {
    LOGGER("enabledStreaming(%d)\n",val);
#ifdef __ANDROID__
    const int generation=streamingPatchGeneration(envin,patchinfo);
    if (generation<0 || generation==1 || !sensorident || envin->GetArrayLength(sensorident)!=8) return;
#endif
      setthreadname( "enabledStreaming");
    int fam= libre2_imp::family(envin, cl, parsertype, patchinfo,nullptr);
    const data_t *uid=fromjbyteArray(envin,sensorident);
    destruct _dest([uid] {data_t::deleteex(uid);});
    string serial=getserial(fam,reinterpret_cast<const unsigned char *>(uid->data()));
    if(SensorGlucoseData *hist=sensors->getSensorData(serial.data())) {
        hist->setbluetoothOn( val); 
        if(val==1) 
            setDeviceAddressB(envin,hist,address);
        setbluetoothon=false;
        sendstreaming(hist);
        }
    }
// Saves the Gen2 BLE address and provisioning record. The family, and with it the serial, comes
// from the patch info as in the scan, so the record lands on the scanned sensor.
extern "C" JNIEXPORT jboolean JNICALL   fromjava(USenabledStreaming)(JNIEnv *envin, jclass cl,jbyteArray sensorident,jbyteArray patchinfo,jbyteArray jauth,jbyteArray address) {
    const char uslog[]="USenabledStreaming";
    setthreadname(uslog );
    LOGGERN(uslog,sizeof(uslog)-1);
    if(!sensorident||envin->GetArrayLength(sensorident)!=8||!patchinfo||envin->GetArrayLength(patchinfo)!=6)
        return JNI_FALSE;
    const int fam=libre2_imp::family(envin, cl, parsertype, patchinfo,nullptr);
    if(!fam)
        return JNI_FALSE;
    const data_t *uid=fromjbyteArray(envin,sensorident);
    destruct _dest([uid] {data_t::deleteex(uid);});
    string serial=getserial(fam,reinterpret_cast<const unsigned char *>(uid->data()));
    if(SensorGlucoseData *hist=sensors->getSensorData(serial.data())) {
        if(!hist->hasbluetooth())
            hist->getinfo()->bluestart=0;
        hist->setbluetoothOn( 1); 
        setDeviceAddressB(envin,hist,address);
        hist->setsensorgen();
        if(hist->getsensorgen()==2) {
            jsize authlen=envin->GetArrayLength(jauth);
            if(authlen<=12) {
                envin->GetByteArrayRegion(jauth, 0, authlen, (jbyte *)hist->getinfo()->streamingAuthenticationData);
                hist->getinfo()->auth12=authlen==12;
                }
            }
        setbluetoothon=false;
        sendstreaming(hist);
        return JNI_TRUE;
        }
    LOGGER("USenabledStreaming: no sensor %s\n",serial.data());
    return JNI_FALSE;
    }

