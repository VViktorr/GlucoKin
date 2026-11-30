/*      This file is part of Juggluco, an Android app to receive and display         */
/*      glucose values from Freestyle Libre 2, Libre 3, Dexcom G7/ONE+ and           */
/*      Sibionics GS1Sb sensors.                                                     */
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
/*      Sat Jul 05 15:19:21 CEST 2025                                                */


#include <vector>
#include <array>
#include <cstring>
#include <math.h>
#include <algorithm>
#include <numeric>
#include <limits>
#include <cmath>
#ifdef __ANDROID__
#include <jni.h>
#endif
#include "secs.h"
#include "calculate.hpp"
#include "SensorGlucoseData.hpp"
#include "nums/numdata.hpp"
#include "sensoren.hpp"
#include "calibrateValue.hpp"
extern vector<Numdata*> numdatas;


/*
static constexpr const double  maxCalSecs=14*daysecs;
static double mkweight(double age) {
    return (maxCalSecs-age)/maxCalSecs; 
    } */
static  const ScanData *firstnotless(const ScanData *scan, const ScanData *endscan,const uint32_t tim) {
    const ScanData scanst{.t=tim};
    auto comp=[](const ScanData &el,const ScanData &se ){return el.t<se.t;};
    const ScanData *hit=std::lower_bound(scan,endscan, scanst,comp);
    while(hit<endscan&&!hit->valid())  {
        ++hit;
        }
    return hit;
    }
extern std::mutex caliMutex;
std::mutex caliMutex;
extern void setCalibrates(uint16_t sensorindex) ;
extern void removeCalibration(const Num *num);

static void reCalcCali(SensorGlucoseData *sens, int fromnr);
#ifdef __ANDROID__
int mutateGen1Calibration(SensorGlucoseData *,int,uint32_t,float,double,double);
static bool managedGen1Calibration(const SensorGlucoseData *sens) {
    return sens->isLibre2() && !sens->isAiDex() && sens->hasLibrePatchInfo() && sens->getsensorgen()==1;
}
#endif
static int removeCalibrationRecord(SensorGlucoseData *sens,uint32_t time) {
#ifdef __ANDROID__
    if (managedGen1Calibration(sens)) {
        return mutateGen1Calibration(sens,1,time,0,0,0);
    }
#endif
    return sens->removeCali(time);
}

static void removeCalibrationThread(const uint32_t tim) {
    vector<int> sens=sensors->sensorsInPeriod(tim-5*60, tim+5*60);
    if(sens.size()) {
        for(int index:sens) {
            SensorGlucoseData *sens=sensors->getSensorData(index);
                {
                const std::lock_guard<std::mutex> lock(caliMutex);
                int rempos=removeCalibrationRecord(sens,tim);
                reCalcCali(sens,rempos);
                }
            }
        setCalibrates(*std::ranges::min_element(sens));
        }
    }
    /*
void reCalcCalithread(SensorGlucoseData *sens, int fromnr) {
    reCalcCali(sens,fromnr);
    updateCaliUpdated(fromnr);
    setCalibrates(sens->sensorIndex);
    wakeupall();
    }

void recalculate(SensorGlucoseData *sens, int fromnr) {
    std::thread  th(reCalcCalithread,sens,rempos);
    }
    */
void removeCalibration(uint32_t tim) {
    std::thread remthread(removeCalibrationThread,tim);
    remthread.detach();
    }
void removeCalibration(const Num *num) {
    if(num->type!=settings->data()->bloodvar)
        return;
    removeCalibration(num->gettime());
     }

static bool wrongChange(const ScanData *value) {
        if(value->getchange()>=1.0) {
            #ifndef NOLOG
            time_t tim=value->gettime();
            LOGGER("Rises too much %.1f %s",value->getchange(),ctime(&tim));
            #endif
            return true;
            }
        if(value->getchange()<=-1.0) {
            #ifndef NOLOG
            time_t tim=value->gettime();
            LOGGER("falls too much %.1f %s",value->getchange(),ctime(&tim));
            #endif
            return true;
            }
       return false;
    } 
static int maxtimedifference=6*60;
//static int maxglucosedifference=9;
//Should also have a smaller influenc when calibrated with a larger value
/*static constexpr const float getMaxglucosedifference(float val) {
    return 0.0272727f*(val - 70.0f) + 9.0f;
    } */
static constexpr const auto getMaxglucosedifference(auto val) {
    return 9;
    }
static bool         wrongNeighbours(const ScanData *startsen,const ScanData *endsen,const ScanData *value) {
    const uint32_t startInterval=value->gettime()-maxtimedifference;
    const auto theval=value->getmgdL();
    const auto maxglucosedifference=getMaxglucosedifference(theval);
    const auto mgdLmin=theval-maxglucosedifference;
    const auto mgdLmax=theval+maxglucosedifference;
    for(const ScanData *it=value-1;it>=startsen&&it->gettime()>startInterval;--it) {
        const auto val=it->getmgdL();
        if(val<mgdLmin||val>mgdLmax) {
            LOGGER("wrongNeighbours %d extreme\n",val);
            return true;
            }
        }
    const uint32_t endInterval=value->gettime()+maxtimedifference;
    for(const ScanData *it=value+1;it<endsen&&it->gettime()<endInterval;++it) {
        const auto val=it->getmgdL();
        if(val<mgdLmin||val>mgdLmax) {
            LOGGER("wrongNeighbours too large difference between %d and %d diff=%d maxdifference %d\n",val,theval,abs((int)(theval-val)),maxglucosedifference);
            return true;
            }
        }
    return false;
    }
static bool notSuitable(uint32_t numtim,const ScanData *startsen,const ScanData *endsen,const ScanData *value,int maxdifference) {
        const int64_t sensLater=((int64_t)value->gettime())-numtim;
        if(sensLater>maxdifference) {
                LOGGER("too late sensor %u, blood %d %lld\n",value->gettime(),numtim,sensLater);
                return true;
                }
        if(wrongChange(value)) return true;
        return wrongNeighbours(startsen,endsen,value);
        }

    constexpr const int maxdifference=3*60;
/*bool shouldexclude(const uint32_t time) {
   uint32_t starttime=time-maxdifference;
   uint32_t endtime=time+maxdifference;
   vector<int> indices=sensors->sensorsInPeriod(starttime, endtime);
   if(!indices.size()) 
        return true;
    bool wrong=true;
    for(int index:indices) {
        auto *sens=sensors->getSensorData(index);
        std::span<const ScanData> stream=sens->getPolldata();
        const ScanData *after=firstnotless(stream.begin(),stream.end(),time);
        for(auto *iter=cur.end()-1;iter>=cur.begin();--iter) {
            if(iter->valid()) {
                if(wrongChange(iter))
                    return true;
                #ifndef NOLOG
                time_t tim=iter->gettime();
                LOGGER("shouldExclude: good value %.1f %s",iter->getchange(),ctime(&tim));
                #endif
                wrong=false;
                break; 
                }
            }
        }
    return wrong; 
    }*/

const ScanData *findNextStream(const ScanData *startsen,const ScanData *endsen,uint32_t numtim) {
        if(startsen==endsen) {
            LOGAR("startsen==endsen");
            return nullptr;
            }
        const ScanData *after=firstnotless(startsen,endsen,numtim);
        if(after==endsen)  {
            do{
                if(after==startsen) {
                    LOGGER("findNextStream no value around %u\n",numtim);
                    return nullptr;
                    }
              --after;
              }while(!after->valid());
            if((after->gettime()+maxdifference)<numtim) {
        #ifndef NOLOG
                time_t tim=after->gettime();
                LOGGER("findNextStream: last value too early %.1f %s",after->getchange(),ctime(&tim));
        #endif
                return nullptr;
                }
            }
        if(notSuitable(numtim,startsen,endsen,after,maxdifference)) {
            return nullptr;
            }
        #ifndef NOLOG
         time_t tim=after->gettime();
        LOGGER("findNextStream: good value %.1f %s",after->getmmolL(),ctime(&tim));
        #endif
         return after;
         }

#ifdef __ANDROID__
static int gen1ReferenceEligibility(const SensorGlucoseData *sens,std::span<const ScanData> stream,uint32_t time);
#endif
bool shouldexclude(const uint32_t time) {
   uint32_t starttime=time-maxdifference;
   uint32_t endtime=time+maxdifference;
   vector<int> indices=sensors->sensorsInPeriod(starttime, endtime);
   if(!indices.size())  {
        LOGGER("shouldexclude: no sensors between %u and %u\n",starttime,endtime);
        return true;
        }
    bool exclude=true;
    for(int index:indices) {
        auto *sens=sensors->getSensorData(index);
        if (!sens) continue;
        std::span<const ScanData> stream=sens->getPolldata();
#ifdef __ANDROID__
        if (managedGen1Calibration(sens)) {
            const int eligible=gen1ReferenceEligibility(sens,stream,time);
            if (eligible==1) exclude=false;
            if (eligible<0) LOGAR("GEN1 reference eligibility unavailable; retaining existing calibration");
            continue;
        }
#endif
        if(stream.size()) {
            if(const ScanData *el=findNextStream(&stream.begin()[0],&stream.end()[0],time)) {
                const int mgdL=el->getmgdL();
                if(mgdL>=sens->getminmgdL()&&mgdL<=sens->getmaxmgdL())
                    exclude=false;
                 else {
                    LOGGER("shouldexclude: %d out of range\n",mgdL);
                    }
                }
          }

        }
    LOGGER("shouldexclude:  %u - %u nrsensors=%d exclude=%d\n",starttime,endtime,indices.size(),exclude);
    return exclude; 
    }

struct CalcPara {
    float64_t  a;
    float64_t  b;
    float32_t weight;
    };
#ifdef __ANDROID__
extern JNIEnv *getenv();
namespace {
jclass gen1CalibrationClass=nullptr;
jmethodID gen1FitReadingsMethod=nullptr;
jmethodID gen1ReferenceMethod=nullptr;
jmethodID gen1CalibrateAtMethod=nullptr;
jmethodID gen1ExportBatchMethod=nullptr;
jmethodID gen1GraphMethod=nullptr;
jmethodID gen1CloneCursorMethod=nullptr;
jmethodID gen1CloneStartMethod=nullptr;
jmethodID gen1CloneAckMethod=nullptr;
jmethodID gen1MutateRecordsMethod=nullptr;
jmethodID gen1ReplaceRecordsMethod=nullptr;
}
void initGen1UserCalibration(JNIEnv *env) {
    if (!env || env->ExceptionCheck() || gen1CalibrationClass) return;
    const auto local=env->FindClass("tk/glucodata/drivers/libre2/Libre2Gen1UserCalibration");
    if (!local || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(local);
        LOGAR("GEN1 missing Libre2Gen1UserCalibration class");
        return;
    }
    gen1CalibrationClass=static_cast<jclass>(env->NewGlobalRef(local));
    if (gen1CalibrationClass && !env->ExceptionCheck()) {
        // Resolve independently: one unavailable entry point must not disable
        // unrelated managed features. Their callers check individual handles.
        const auto method=[&](const char *name,const char *signature) -> jmethodID {
            const auto result=env->GetStaticMethodID(local,name,signature);
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
                LOGGER("GEN1 missing Libre2Gen1UserCalibration.%s%s\n",name,signature);
                return nullptr;
            }
            return result;
        };
        gen1FitReadingsMethod=method("fitReadings","([D[DJIIZ)[D");
        gen1MutateRecordsMethod=method("mutateRecords","(Ljava/nio/ByteBuffer;IIIJFDD)I");
        gen1ReferenceMethod=method("referenceEligibility","([DJII)I");
        gen1CalibrateAtMethod=method("calibrateAt","([DJDZ)D");
        gen1GraphMethod=method("planGraph","([D[DZZ)[D");
        gen1CloneCursorMethod=method("cloneCursorAt","([JJ)I");
        gen1CloneStartMethod=method("cloneSendStart","(IJ)I");
        gen1CloneAckMethod=method("cloneAcknowledgedCursor","(IJIIJZ)I");
        gen1ReplaceRecordsMethod=method("replaceRecords","(Ljava/nio/ByteBuffer;IIJJFDD)I");
        gen1ExportBatchMethod=method("calibrateExportBatch","([D[JZ)[I");
    }
    env->DeleteLocalRef(local);
    if (env->ExceptionCheck()) env->ExceptionClear();
}
static int mutateGen1CalibrationImpl(SensorGlucoseData *sens,int op,uint32_t key,float weight,double a,double b,uint32_t oldTime) {
    if (!managedGen1Calibration(sens) || !gen1CalibrationClass || !gen1MutateRecordsMethod ||
        (op==5 && !gen1ReplaceRecordsMethod)) return -2;
    static_assert(sizeof(CaliPara)==24 && offsetof(CaliPara,time)==0 &&
        offsetof(CaliPara,weight)==4 && offsetof(CaliPara,a)==8 && offsetof(CaliPara,b)==16);
    auto *info=sens->getinfo();
    const int peers=std::clamp<int>(getgetsendnr(),0,std::size(info->caliUpdated));
    constexpr auto countAt=sizeof(info->caliPara);
    constexpr auto peerAt=countAt+sizeof(info->caliNr);
    const auto oldCount=info->caliNr;
    if (oldCount>std::size(info->caliPara)) return -1;
    // The managed ABI is independent of offsets in Info. Stage the complete
    // table and active peer cursors; only publish a validated result.
    std::array<std::uint8_t,peerAt+sizeof(info->caliUpdated)> staged{};
    std::memcpy(staged.data(),info->caliPara,oldCount*sizeof(CaliPara));
    std::memcpy(staged.data()+countAt,&oldCount,sizeof(oldCount));
    std::memcpy(staged.data()+peerAt,info->caliUpdated,peers*sizeof(uint32_t));
    const auto before=staged;
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return -2;
    const auto view=env->NewDirectByteBuffer(staged.data(),peerAt+peers*sizeof(uint32_t));
    jint result=-2;
    if (view && !env->ExceptionCheck()) {
        if (op==5) result=env->CallStaticIntMethod(gen1CalibrationClass,gen1ReplaceRecordsMethod,view,
            jint(std::size(info->caliPara)),jint(peers),jlong(oldTime),jlong(key),jfloat(weight),jdouble(a),jdouble(b));
        else result=env->CallStaticIntMethod(gen1CalibrationClass,gen1MutateRecordsMethod,view,
            jint(std::size(info->caliPara)),jint(peers),jint(op),jlong(key),jfloat(weight),jdouble(a),jdouble(b));
    }
    env->DeleteLocalRef(view);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return -2;
    }
    if (result<0) return result==-2 || result==-1 ? result : -1;
    uint32_t nextCount=0;
    std::memcpy(&nextCount,staged.data()+countAt,sizeof(nextCount));
    if (nextCount>std::size(info->caliPara) || unsigned(result)>std::size(info->caliPara) ||
        ((op==0 || op==5) && (unsigned(result)>=nextCount || nextCount>oldCount+1)) ||
        ((op==1 || op==2) && (nextCount>oldCount || (op==2 && nextCount+1!=oldCount))) ||
        ((op==3 || op==4) && nextCount!=oldCount)) return -1;
    uint32_t previous=0;
    for (unsigned i=0;i<nextCount;++i) {
        CaliPara row;
        std::memcpy(&row,staged.data()+i*sizeof(row),sizeof(row));
        if ((i && row.time<previous) || !std::isfinite(row.weight) ||
            !std::isfinite(row.a) || !std::isfinite(row.b)) return -1;
        previous=row.time;
    }
    if (op==4 && std::memcmp(staged.data(),before.data(),peerAt)!=0) return -1;
    // The returned index is the Kotlin rewind boundary. A tail-only deletion
    // must keep its old cursor so Clone sees the changed count and transmits
    // it; rewinding it to the new count would falsely mark it acknowledged.
    const bool rewind=op==3 || op==4 || op==5 ||
        (op==0 && unsigned(result)<oldCount) ||
        ((op==1 || op==2) && nextCount<oldCount && unsigned(result)<nextCount);
    const auto ceiling=rewind ? uint32_t(result) : UINT32_MAX;
    for (int i=0;i<peers;++i) {
        uint32_t oldCursor,newCursor;
        std::memcpy(&oldCursor,before.data()+peerAt+i*4,4);
        std::memcpy(&newCursor,staged.data()+peerAt+i*4,4);
        if (newCursor!=std::min(oldCursor,ceiling)) return -1;
    }
    // A concurrent incoming Clone update must not be overwritten by this
    // earlier snapshot. Return refusal, not permission for a native retry.
    if (info->caliNr!=oldCount ||
        std::memcmp(info->caliPara,before.data(),oldCount*sizeof(CaliPara))!=0) return -1;
    if (op!=4) std::memcpy(info->caliPara,staged.data(),nextCount*sizeof(CaliPara));
    if (rewind)
        for (int i=0;i<peers;++i)
            info->caliUpdated[i]=std::min(info->caliUpdated[i],ceiling);
    info->caliNr=nextCount;
    return result;
}
int mutateGen1Calibration(SensorGlucoseData *sens,int op,uint32_t key,float weight,double a,double b) {
    return mutateGen1CalibrationImpl(sens,op,key,weight,a,b,0);
}
// The same compact coefficient snapshot is used by scalar and graph readers.
// Keep the original table for validation without retaining a mapped pointer
// across a managed call.
struct Gen1CoefficientSnapshot {
    std::array<CaliPara,maxcaliNr> original{};
    std::array<jdouble,3*maxcaliNr> words{};
    unsigned count=0;

    bool capture(const SensorGlucoseData *sens) {
        const auto *info=sens->getinfo();
        count=info->caliNr;
        if (count>original.size()) return false;
        std::memcpy(original.data(),info->caliPara,count*sizeof(CaliPara));
        for (unsigned i=0;i<count;++i) {
            words[3*i]=original[i].time;
            words[3*i+1]=original[i].a;
            words[3*i+2]=original[i].b;
        }
        return unchanged(sens);
    }
    bool unchanged(const SensorGlucoseData *sens) const {
        const auto *info=sens->getinfo();
        return count<=original.size() && info->caliNr==count &&
            std::memcmp(original.data(),info->caliPara,count*sizeof(CaliPara))==0;
    }
    jdoubleArray toJava(JNIEnv *env) const {
        const auto result=env->NewDoubleArray(jsize(3*count));
        if (result && count) env->SetDoubleArrayRegion(result,0,jsize(3*count),words.data());
        return result;
    }
};

bool calibrateGen1ExportBatch(const SensorGlucoseData *sens,std::span<const jlong> rows,
        std::vector<int> &output) {
    if (!managedGen1Calibration(sens) || !gen1CalibrationClass || !gen1ExportBatchMethod ||
        rows.size()%2 || rows.size()>std::size_t(INT32_MAX)) return false;
    Gen1CoefficientSnapshot snapshot;
    if (!snapshot.capture(sens)) return false;
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return false;
    const auto coefficients=snapshot.toJava(env);
    const auto input=env->ExceptionCheck()?nullptr:env->NewLongArray(jsize(rows.size()));
    if (input && !rows.empty()) env->SetLongArrayRegion(input,0,jsize(rows.size()),rows.data());
    const bool latest=settings->data()->CalibratePast;
    const auto result=coefficients && input && !env->ExceptionCheck() ?
        static_cast<jintArray>(env->CallStaticObjectMethod(gen1CalibrationClass,gen1ExportBatchMethod,
            coefficients,input,jboolean(latest))) : nullptr;
    bool ok=false;
    if (result && !env->ExceptionCheck() && std::size_t(env->GetArrayLength(result))==rows.size()/2) {
        output.resize(rows.size()/2);
        if (!output.empty()) env->GetIntArrayRegion(result,0,jsize(output.size()),output.data());
        ok=!env->ExceptionCheck();
    }
    env->DeleteLocalRef(coefficients);
    env->DeleteLocalRef(input);
    env->DeleteLocalRef(result);
    if (env->ExceptionCheck()) { env->ExceptionClear(); return false; }
    return ok && snapshot.unchanged(sens) && bool(settings->data()->CalibratePast)==latest;
}

static bool gen1CalibrateAt(const SensorGlucoseData *sens,uint32_t time,double value,bool latest,double &out) {
    if (!gen1CalibrationClass || !gen1CalibrateAtMethod) return false;
    Gen1CoefficientSnapshot snapshot;
    if (!snapshot.capture(sens)) return false;
    if (!snapshot.count) { out=NAN; return true; }
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return false;
    const auto input=snapshot.toJava(env);
    const bool ready=input && !env->ExceptionCheck();
    const auto result=ready ? env->CallStaticDoubleMethod(gen1CalibrationClass,
        gen1CalibrateAtMethod,input,jlong(time),jdouble(value),
        jboolean(latest)) : NAN;
    env->DeleteLocalRef(input);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    if (!ready || !snapshot.unchanged(sens)) return false;
    out=std::isfinite(result)?result:NAN;
    return true;
}

int gen1CloneCalibrationCursor(const SensorGlucoseData *sens,uint32_t time) {
    if (!gen1CalibrationClass || !gen1CloneCursorMethod) return -1;
    Gen1CoefficientSnapshot snapshot;
    if (!snapshot.capture(sens)) return -1;
    const auto count=snapshot.count;
    std::array<jlong,maxcaliNr> times{};
    for (unsigned i=0;i<count;++i) times[i]=snapshot.original[i].time;
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return -1;
    const auto array=env->NewLongArray(jsize(count));
    if (array && count) env->SetLongArrayRegion(array,0,jsize(count),times.data());
    const int cursor=array && !env->ExceptionCheck() ?
        env->CallStaticIntMethod(gen1CalibrationClass,gen1CloneCursorMethod,array,jlong(time)) : -1;
    env->DeleteLocalRef(array);
    if (env->ExceptionCheck()) { env->ExceptionClear(); return -1; }
    return cursor>=0 && unsigned(cursor)<=count && snapshot.unchanged(sens) ? cursor : -1;
}

int gen1CloneCalibrationStart(unsigned count,uint32_t cursor) {
    if (!gen1CalibrationClass || !gen1CloneStartMethod || count>maxcaliNr) return -1;
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return -1;
    const int start=env->CallStaticIntMethod(gen1CalibrationClass,gen1CloneStartMethod,jint(count),jlong(cursor));
    if (env->ExceptionCheck()) { env->ExceptionClear(); return -1; }
    return start>=0 && unsigned(start)<=count ? start : -1;
}

int gen1CloneCalibrationAck(unsigned count,uint32_t cursor,unsigned start,
        unsigned observedCount,uint32_t observedCursor,bool sameCoefficients) {
    if (!gen1CalibrationClass || !gen1CloneAckMethod || count>maxcaliNr ||
        observedCount>maxcaliNr || start>count) return -1;
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return -1;
    const auto result=env->CallStaticIntMethod(gen1CalibrationClass,gen1CloneAckMethod,
        jint(count),jlong(cursor),jint(start),jint(observedCount),jlong(observedCursor),
        jboolean(sameCoefficients));
    if (env->ExceptionCheck()) { env->ExceptionClear(); return -1; }
    return result==int(count) ? result : -1;
}

static bool gen1GraphCalibration(const SensorGlucoseData *sens,const ScanData *input,ScanData *output,
        int nr,bool latest,bool allValues,std::pair<const ScanData *,const ScanData *> &range) {
    if (nr<=0) { range={}; return true; }
    if (!gen1CalibrationClass || !gen1GraphMethod || !input || !output || nr>INT32_MAX/4) return false;
    Gen1CoefficientSnapshot snapshot;
    if (!snapshot.capture(sens)) return false;
    // A selected record may be overwritten by output when caller's buffers
    // overlap; use a stable copy for both the numeric plan and publication.
    const std::vector<ScanData> source(input,input+nr);
    std::vector<jdouble> readings(std::size_t(nr)*4);
    for (int i=0;i<nr;++i) {
        const auto &row=source[i];
        readings[4*i]=row.gettime();
        readings[4*i+1]=row.getmgdL();
        readings[4*i+2]=row.valid(0);
        readings[4*i+3]=row.hasResolvedGlucose();
    }
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return false;
    const auto jc=snapshot.toJava(env);
    const auto jr=env->ExceptionCheck()?nullptr:env->NewDoubleArray(jsize(readings.size()));
    if (jc && jr && !env->ExceptionCheck())
        env->SetDoubleArrayRegion(jr,0,jsize(readings.size()),readings.data());
    const auto result=jc && jr && !env->ExceptionCheck() ?
        static_cast<jdoubleArray>(env->CallStaticObjectMethod(gen1CalibrationClass,gen1GraphMethod,
            jc,jr,jboolean(latest),jboolean(allValues))) : nullptr;
    std::vector<jdouble> plan;
    bool ok=false;
    if (result && !env->ExceptionCheck()) {
        const auto size=env->GetArrayLength(result);
        if (size>=0 && size%2==0 && size/2<=nr) {
            plan.resize(size);
            if (size) env->GetDoubleArrayRegion(result,0,size,plan.data());
            ok=!env->ExceptionCheck();
        }
    }
    env->DeleteLocalRef(jc);
    env->DeleteLocalRef(jr);
    env->DeleteLocalRef(result);
    if (env->ExceptionCheck()) { env->ExceptionClear(); return false; }
    if (!ok || !snapshot.unchanged(sens)) return false;
    int previous=-1;
    for (std::size_t i=0;i<plan.size();i+=2) {
        const auto slot=plan[i],value=plan[i+1];
        if (!std::isfinite(slot) || slot<0 || slot>=nr || slot!=int(slot) ||
            slot<=previous || (!std::isnan(value) && (!std::isfinite(value) ||
            value<0 || value>UINT16_MAX))) return false;
        if (!std::isnan(value) && source[int(slot)].hasResolvedGlucose()) return false;
        previous=int(slot);
    }
    if (plan.empty()) { range={}; return true; }
    // Callers consume the returned range; pack the chosen rows in order.
    for (std::size_t i=0;i<plan.size();i+=2) {
        auto &row=output[i/2];
        row=source[int(plan[i])];
        if (!std::isnan(plan[i+1])) row.g=int32_t(plan[i+1]);
    }
    range={output,output+plan.size()/2};
    return true;
}

static std::vector<jdouble> captureGen1CalibrationStream(std::span<const ScanData> stream) {
    std::vector<jdouble> rows;
    rows.reserve(stream.size()*4);
    uint32_t previousTime=0;
    for (const auto &row:stream) {
        const auto timestamp=row.gettime();
        // valid() normally repairs holes in place. Do not mutate the mapped
        // poll store or dereference the preceding slot during a read snapshot.
        rows.push_back(timestamp ? timestamp : previousTime);
        rows.push_back(row.getmgdL());
        rows.push_back(row.getchange());
        rows.push_back(row.valid(0));
        if (timestamp) previousTime=timestamp;
    }
    return rows;
}

static int gen1ReferenceEligibility(const SensorGlucoseData *sens,std::span<const ScanData> stream,uint32_t time) {
    if (!gen1CalibrationClass || !gen1ReferenceMethod ||
        stream.size()>std::size_t(std::numeric_limits<jsize>::max()/4)) return -1;
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return -1;
    auto rows=captureGen1CalibrationStream(stream);
    const auto input=env->NewDoubleArray(jsize(rows.size()));
    if (input && !rows.empty()) env->SetDoubleArrayRegion(input,0,jsize(rows.size()),rows.data());
    const jint result=input && !env->ExceptionCheck() ?
        env->CallStaticIntMethod(gen1CalibrationClass,gen1ReferenceMethod,input,jlong(time),
            jint(sens->getminmgdL()),jint(sens->getmaxmgdL())) : -1;
    env->DeleteLocalRef(input);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return -1;
    }
    return result==0 || result==1 ? result : -1;
}

static bool fitGen1Readings(const SensorGlucoseData *sens,std::span<const ScanData> stream,
        uint32_t oldtime,uint32_t newtime,int bloodvar,CalcPara &out) {
    if (!gen1CalibrationClass || !gen1FitReadingsMethod) return false;
    auto *env=getenv();
    if (!env || env->ExceptionCheck() ||
        stream.size()>std::size_t(std::numeric_limits<jsize>::max()/4)) return false;
    auto readings=captureGen1CalibrationStream(stream);
    std::vector<jdouble> references;
    unsigned group=0;
    for (const Numdata *source:numdatas) {
        const auto *begin=source->begin();
        for (auto *it=source->firstAfter(newtime);it>begin;) {
            --it;
            if (!source->valid(it)) continue;
            const auto time=it->gettime();
            if (time<oldtime) break;
            if (!it->calibrator(bloodvar)) continue;
            if (references.size()>std::size_t(std::numeric_limits<jsize>::max()-3)) return false;
            references.push_back(group);
            references.push_back(time);
            references.push_back(backconvert(it->value)*.1f);
        }
        ++group;
    }
    const auto input=env->NewDoubleArray(jsize(readings.size()));
    const auto refs=env->ExceptionCheck()?nullptr:env->NewDoubleArray(jsize(references.size()));
    if (input && refs && !env->ExceptionCheck()) {
        if (!readings.empty()) env->SetDoubleArrayRegion(input,0,jsize(readings.size()),readings.data());
        if (!references.empty() && !env->ExceptionCheck())
            env->SetDoubleArrayRegion(refs,0,jsize(references.size()),references.data());
    }
    const auto result=input && refs && !env->ExceptionCheck() ?
        static_cast<jdoubleArray>(env->CallStaticObjectMethod(gen1CalibrationClass,gen1FitReadingsMethod,
            input,refs,jlong(newtime),jint(sens->getminmgdL()),jint(sens->getmaxmgdL()),
            jboolean(settings->data()->DoNotCalibrateA))) : nullptr;
    bool valid=false;
    if (result && !env->ExceptionCheck()) {
        const auto size=env->GetArrayLength(result);
        if (!size) {
            out={NAN,NAN,float(NAN)};
            valid=true;
        } else if (size==3) {
            jdouble values[3]{};
            env->GetDoubleArrayRegion(result,0,3,values);
            valid=!env->ExceptionCheck() && std::isfinite(values[0]) &&
                std::isfinite(values[1]) && std::isfinite(values[2]) && values[2]>0;
            if (valid) out={values[0],values[1],static_cast<float>(values[2])};
        }
    }
    env->DeleteLocalRef(input);
    env->DeleteLocalRef(refs);
    env->DeleteLocalRef(result);
    if (env->ExceptionCheck()) env->ExceptionClear();
    return valid;
}
#endif

static CalcPara calculate(const SensorGlucoseData *sens, const uint32_t newtime,bool *bridgeUnavailable=nullptr) {
    if (bridgeUnavailable) *bridgeUnavailable=false;
    const auto oldtime=sens->firstpolltime();
    const int bloodvar=settings->data()->bloodvar;
    std::vector<double> y,x,w;
    std::span<const ScanData> stream=sens->getPolldata();
#ifdef __ANDROID__
    if (sens->isLibre2() && !sens->isAiDex() && sens->hasLibrePatchInfo() && sens->getsensorgen()==1) {
        CalcPara managed{};
        if (fitGen1Readings(sens,stream,oldtime,newtime,bloodvar,managed)) return managed;
        // A failed Kotlin fit is not a request to apply a second algorithm.
        // Leave existing coefficients intact and defer the edit.
        if (bridgeUnavailable) *bridgeUnavailable=true;
        LOGAR("GEN1 calibration sample bridge unavailable; deferring calibration");
        return {NAN,NAN,float(NAN)};
    }
#endif
    const ScanData *startsen=&stream.begin()[0];
    const int mindistance=30*60;
    uint32_t nexttime=UINT_MAX;
    const int minmgdL=sens->getminmgdL();
    const int maxmgdL=sens->getmaxmgdL();
    for(const Numdata *numdata:numdatas) {
        const ScanData *endsen=&stream.end()[0];
        const Num* endnum=numdata->firstAfter(newtime);
        const Num* begnum=numdata->begin();
        for(const Num *num=endnum-1;num>=begnum;--num) {
            if(numdata->valid(num)) {
                const uint32_t numtim=num->gettime();
                if(numtim<oldtime) {    
                    break;
                    }
                if(numtim>nexttime) {
                    #ifndef NOLOG
                    if(num->type==bloodvar) {
                        LOGGER("calibrate: %u too near previousvalue\n",numtim);
                        }
                    #endif
                    continue;
                    }
                if(!num->calibrator(bloodvar))
                    continue;
                const ScanData *after=findNextStream(startsen,endsen,numtim);
                if(!after)
                    continue;
                
                double weight=mkweight(newtime-numtim);
                if(weight<=0.0)
                    continue;
                nexttime=numtim-mindistance;
                endsen=after;
                const int mgdL= after->getmgdL();
                const double streamvalue=mgdL;
                if(mgdL<minmgdL) {
                    LOGGER("calibrate calculate %d too low\n",mgdL);
                    continue;
                    }
                if(mgdL>maxmgdL) {
                    LOGGER("calibrate calculate %d too high\n",mgdL);
                    continue;
                    }
                #ifndef NOLOG
                char buf1[27],buf2[27];
                time_t tnumtim=numtim;
                time_t tsenstim=after->gettime();
                LOGGER("calculate: num %.1f %.24s stream %.1f %s",num->value,ctime_r(&tnumtim,buf1),gconvert(streamvalue*10),ctime_r(&tsenstim,buf2));
                #endif
                y.push_back(backconvert(num->value)*.1f);
                w.push_back(weight);
                x.push_back(streamvalue);
                }
            }
          }
    printvector("x",x);
    printvector("y",y);
    printvector("w",w);
    const int nr=x.size();
    if(nr<1) {
        constexpr const double nan=NAN;
        return {nan,nan,(float)NAN};
        }
    const long double totweight=std::reduce(std::begin(w),std::end(w),(long double){});

    if(totweight>=4&&!settings->data()->DoNotCalibrateA) {
        const auto [meanstream,count]=mean_mgdL(stream);
        const double sdstream=sd_mgdL(meanstream,count,stream);
        const auto [meancali,countcali]=mean_mgdL(x);
        const double sdcali=sd_mgdL(meancali,countcali,x); //not devided by count-1. Data should be of the same kind
        LOGGER("mean sensor=%.2Lf mean calibratie=%.2Lf\n",meanstream,meancali);
        LOGGER("sd sensor=%.2f sd calibratie=%.2f\n",sdstream,sdcali);
        if(sdcali>(sdstream*.7)) {
            double preA=getA(w,x,y,nr);
            double a=moderateA(preA,totweight,3.0);
            double preB=getB(w,x,y,nr);
            double b=moderateB(preB,totweight,3.0);
            LOGGER("calibrate: preA=%.2f a=%.2f preB=%.2f b=%.2f\n",preA,a,preB,b);
            return {a,b,(float)totweight}; 
             }
        }
     double preB=distance(w,x,y, nr)/totweight;
     double b =moderateB(preB,totweight,3.0);
     LOGGER("calibrate: preB=%.2f b=%.2f\n",preB,b);
     return {1.0,b,(float)totweight};
    }

static void reCalcCali(SensorGlucoseData *sens, int fromnr) {
    int caliNr=sens->getinfo()->caliNr;
    if(fromnr<0 || fromnr>=caliNr || caliNr>maxcaliNr) {
        return;
        } 
    LOGGER("reCalcCali %s %d-%d\n",sens->shortsensorname()->data(),fromnr,caliNr);
    auto *caliPara=sens->getinfo()->caliPara;
    for(int it=fromnr;it<caliNr;++it) {
        const auto [a,b,weight]=calculate(sens,  caliPara[it].time);
        if(isnan(a)) {
            LOGGER("reCalcCali %d a is nan\n",it);
            continue;
            }
        if(isnan(b)) {
            LOGGER("reCalcCali %d b is nan\n",it);
            continue;
            }
#ifdef __ANDROID__
        if (managedGen1Calibration(sens)) {
            if (mutateGen1Calibration(sens,3,it,weight,a,b)<0)
                LOGAR("GEN1 recalibration record unchanged");
            continue;
        }
#endif
        caliPara[it].weight=weight;
        caliPara[it].a=a;
        caliPara[it].b=b;
        }
    }
static void changeCali(SensorGlucoseData *sens, const uint32_t oldtime,const uint32_t newtime,const Num *num, const Numdata *numdata) {
    std::unique_lock<std::mutex> gen1Lock(caliMutex,std::defer_lock);
#ifdef __ANDROID__
    if (managedGen1Calibration(sens)) gen1Lock.lock();
#endif
    int rempos=-1;
    bool managed=false;
#ifdef __ANDROID__
    managed=managedGen1Calibration(sens);
#endif
    // For Gen1, finish the fit before touching an existing calibration.
    // The fit reads reference measurements, not the coefficient table.
    if(oldtime && !managed)
        rempos=removeCalibrationRecord(sens,oldtime);
    bool bridgeUnavailable=false;
    const auto [a,b,weight]=calculate(sens,newtime,&bridgeUnavailable);
    if (managed && bridgeUnavailable) return;
    // Keep an edit atomic when both an old and a new coefficient exist.
    if (managed && oldtime && (isnan(a) || isnan(b))) {
        rempos=removeCalibrationRecord(sens,oldtime);
        if (rempos<0) return;
    }
    if(isnan(a)) {
        LOGAR("changeCali a is nan");
        if(rempos>=0)
            reCalcCali(sens,rempos);
        return;
        }
    if(isnan(b)) {
        LOGAR("changeCali b is nan");
        if(rempos>=0)
            reCalcCali(sens,rempos);
        return;
        }
      {
    if (!gen1Lock.owns_lock()) gen1Lock.lock();
    if(num<numdata->end()&&num->gettime()==newtime) {
        int calpos=-2;
#ifdef __ANDROID__
        if (managed) {
            calpos=mutateGen1CalibrationImpl(sens,oldtime ? 5 : 0,newtime,weight,a,b,oldtime);
            if (calpos<0) return;
            reCalcCali(sens,oldtime ? calpos : calpos+1);
            return;
        }
#endif
        if (calpos==-2 && !managed) calpos=sens->addCali(newtime,weight,a,b);
        if(rempos>=0&&oldtime<=newtime)
            reCalcCali(sens,rempos);
         else {
            if(calpos>=0)
                reCalcCali(sens,calpos+1);
            }
        }
   else {
       LOGGER("changeCali %u not longer present\n",newtime);
        if(rempos>=0)
            reCalcCali(sens,rempos);
        }
      }
    }
static void calibrateIndices(const vector<int> &sens,uint32_t oldtime,uint32_t tim,const Num *num,const Numdata *numdata) {
        for(int index:sens) {
            LOGGER("calibrateIndices %d\n",index);
            changeCali(sensors->getSensorData(index),oldtime,tim,num,numdata);
            }
        setCalibrates(*std::ranges::min_element(sens));
        extern void render(); 
        render(); 
        backup->wakebackup(Backup::wakenums);
    }
static void threadCalibration(uint32_t oldtime,uint32_t tim,const Num *num,const Numdata *numdata) {
    vector<int> sens=sensors->sensorsInPeriod(tim-5*60, tim+5*60);
    if(sens.size()) {
        LOGGER("threadCalibration: %d sensors\n",sens.size());
        calibrateIndices(sens, oldtime, tim,num,numdata);
        }
    else {
        LOGGER("threadCalibration: no sensors at %u\n",tim);
        }
     
    }
extern Numdata *getherenums();
static void calibrateLastThread() {
    const int bloodvar=settings->data()->bloodvar;
    time_t now=time(nullptr);
#ifndef NOLOG
    vector<int> sensindices=sensors->sensorsInPeriod(now-60*24*60*60, now);
#else
    vector<int> sensindices=sensors->sensorsInPeriod(now-60*60, now);
#endif
    if(sensindices.size()<=0) {
        LOGAR("calibrateLast  no sensors");
        return;
        }
    uint32_t previoustime=0;
    for(auto index:sensindices) {
        LOGGER("calibrateLastThread sensor %d\n",index);
        auto tim=sensors->getSensorData(index)->getinfo()->lastCalibrated();
        if(tim>previoustime)
            previoustime=tim;
        }
    const Numdata *numdata=getherenums();
    const Num *start=numdata->begin();
    const Num *ends=numdata->end();
    for(const Num*it=ends-1;it>=start;--it) {
        if(!numdata->valid(it))
            continue;
        if(it->gettime()<previoustime) {
            LOGGER("calibrateLast %u before previoustime %u\n",it->gettime(),previoustime);
            return;
            }
        if(it->calibrator(bloodvar)) {
            calibrateIndices(sensindices, 0, it->gettime(),it,numdata);
            return;
            }
        }
    LOGAR("calibrateLast no not excluded blood measurement");
    }

void calibrateLast() {
    if(settings->data()->bloodvar>=maxvarnr) {
        LOGAR("calibrateLast bloodvar not set");
        return;
        }
    std::thread  th(calibrateLastThread);
    th.detach();
    }
extern void addCalibration(uint32_t tim,int type,Num *num,const Numdata *numdata) ;
void addCalibration(uint32_t tim,int type,Num *num,const Numdata *numdata) {
    if(type!=settings->data()->bloodvar)
        return;
    if(num->exclude) {
        LOGGER("addCalibration exclude %u\n",tim);
        return;
        }

    if(shouldexclude(tim))  {
        LOGGER("addCalibration %u set exclude=true\n",tim);
        num->exclude=true;
        return;
        }
    std::thread  th(threadCalibration,0u,tim,num,numdata);
    th.detach();
    }

void changeCalibration(uint32_t oldtime,bool oldexclude,uint32_t tim,int type,Num *num,const Numdata *numdata) {
    if(type!=settings->data()->bloodvar)
        return;
    if(num->exclude) {
        if(!oldexclude)
            removeCalibration(oldtime);
        LOGGER("addCalibration exclude %u\n",tim);
        return;
        }

    if(shouldexclude(tim))  {
        if(!oldexclude)
            removeCalibration(oldtime);
        LOGGER("addCalibration %u set exclude=true\n",tim);
        num->exclude=true;
        return;
        }
    if(oldexclude)
        oldtime=0;
    std::thread  th(threadCalibration,oldtime,tim,num,numdata);
    th.detach();
    }
double calibrateValue(const CaliPara &cali ,const ScanData &el) {
       return calibrateValue(cali , el.gettime(),el.getmgdL());
    }

double     calibrateNowNoCheck(const SensorGlucoseData *sens,const uint32_t time, const double value) {
#ifdef __ANDROID__
    if (managedGen1Calibration(sens)) {
        double managed=NAN;
        if (gen1CalibrateAt(sens,time,value,true,managed)) return managed;
        if (sens->getinfo()->caliNr>maxcaliNr) return NAN;
    }
#endif
    const auto *info=sens->getinfo();
    const uint32_t nr=info->caliNr;
    if(nr==0) {
        return NAN;
        }
    const CaliPara &cali = info->caliPara[nr-1];
     return calibrateValue(cali,time,value);
    }

double     calibrateNow(const SensorGlucoseData *sens,const uint32_t time, const double value) {
    if(!settings->data()->DoCalibrate)
        return NAN;
    return     calibrateNowNoCheck(sens,time,  value) ;
    }
double     calibrateNowNoCheck(const SensorGlucoseData *sens,const ScanData &value) {
    if(value.hasResolvedGlucose()) return NAN;
    return calibrateNowNoCheck(sens,value.gettime(),value.getmgdL());
    }
extern double     calibrateNow(const SensorGlucoseData *sens,const ScanData &value);
double     calibrateNow(const SensorGlucoseData *sens,const ScanData &value) {
    if(value.hasResolvedGlucose()) return NAN;
    return calibrateNow(sens,value.gettime(),value.getmgdL());
    }

const CaliPara *getCaliBefore(const CaliPara *first,const CaliPara *end,uint32_t time) {
    CaliPara zoek;
    zoek.time=time;
    const CaliPara *cali=std::lower_bound(first,end,zoek,[](const CaliPara &one,const CaliPara &two) {
            return one.time<two.time;
            });
    if(cali==first) {
        return nullptr;
        }
    return cali-1;
    }

double     calibrateONE(const SensorGlucoseData *sens,const uint32_t time, const double value) {
#ifdef __ANDROID__
    if (managedGen1Calibration(sens)) {
        double managed=NAN;
        if (gen1CalibrateAt(sens,time,value,settings->data()->CalibratePast,managed)) return managed;
        if (sens->getinfo()->caliNr>maxcaliNr) return NAN;
    }
#endif
    const auto *info=sens->getinfo();
    const uint32_t nr=info->caliNr;
    if(!nr)  {
        LOGGER("calibrateONE(%s,%u,%.1f) no calibrators\n",sens->shortsensorname()->data(),time,value);
        return NAN;
        }
    const CaliPara *first = info->caliPara;
    if(settings->data()->CalibratePast) 
        return calibrateValue(first[nr-1],time,value);
        
    if(const CaliPara *cali=getCaliBefore( first,first+nr,time)) {
        return calibrateValue(*cali,time,value);
        }
    LOGGER("calibrateONE(%s,%u,%.1f) no calibrator before time\n",sens->shortsensorname()->data(),time,value);
    return NAN;
    }
extern double     calibrateONE(const SensorGlucoseData *sens,const ScanData &value);
double     calibrateONE(const SensorGlucoseData *sens,const ScanData &value) {
    if(value.hasResolvedGlucose()) return NAN;
    return calibrateONE(sens,value.gettime(),value.getmgdL());
    }
double     calibrateONEtest(const SensorGlucoseData *sens,const ScanData &value) {
    if(!settings->data()->DoCalibrate)
        return NAN;
     return calibrateONE(sens,value);
     }

#ifndef NOLOG
void showCalis(const char *name,const CaliPara *first,const uint32_t nr) {
    const int totlen=25+(24+12+2*8+10)*nr;
    char buf[totlen];
    int bufpos=0;
    bufpos=snprintf(buf,totlen,"%s: Calibrators nr=%u",name,nr);
    for(int i=0;i<nr;++i) {
        const CaliPara &cali=first[i];
        bufpos+=snprintf(buf+bufpos,totlen-bufpos,"\n%u a=%.2f b=%.2f %u",cali.time,cali.a,cali.b,cali.time);
        }
    LOGGERN(buf,bufpos);
    }
#endif
std::pair<const ScanData*,const ScanData*>      makecalibrated(const SensorGlucoseData *sens,const ScanData *input,ScanData *calibrated,int nr,bool allvalues) {
#ifdef __ANDROID__
    if (managedGen1Calibration(sens)) {
        std::pair<const ScanData *,const ScanData *> range;
        if (gen1GraphCalibration(sens,input,calibrated,nr,false,allvalues,range)) return range;
        if (nr<=0 || sens->getinfo()->caliNr>maxcaliNr) return {};
    }
#endif
    const auto *info=sens->getinfo();
    const CaliPara *first= info->caliPara;
    const auto caliNr=info->caliNr;
    if(!caliNr) {
        LOGGER("makecalibrated %s: No calibrations\n",sens->shortsensorname()->data());
        if(allvalues) {
            memcpy(calibrated,input,nr*sizeof(input[0]));
            return {calibrated,calibrated+nr};
            }
        else
            return {};
        }
    //showCalis(sens->shortsensorname()->data(),first,caliNr);
    
    const CaliPara *end = info->caliPara+caliNr;
    const ScanData *initer=input+nr-1;
    ScanData *outiter=calibrated+nr-1;
    while(!initer->valid()) {
        --initer;
        --outiter;
        if(initer<input) {
            LOGGER("makecalibrated %s: no valid stream values\n",sens->shortsensorname()->data());
            return {};
            }
        }
        
    CaliPara zoek;
    zoek.time=initer->gettime();
    const CaliPara *cali=std::lower_bound(first,end,zoek,[](const CaliPara &one,const CaliPara &two) {
            return one.time<two.time;
            });
    if(cali==first) {
    #ifndef NOLOG
        time_t tim=zoek.time;
        LOGGER("makecalibrated %s %u not in interval %s\n",sens->shortsensorname()->data(),zoek.time,ctime(&tim));
#endif
        if(allvalues) {
            memcpy(calibrated,input,nr*sizeof(input[0]));
            return {calibrated,calibrated+nr};
            }
        else
            return {};
        }
    --cali;
    LOGGER("makecalibrated %s: calibrator %u for %u\n",sens->shortsensorname()->data(),cali->time,zoek.time);
    ScanData *endout=outiter+1; 
    for(;initer>=input;--initer) {
       if(initer->valid()) {
            if(initer->hasResolvedGlucose()) {
                *outiter--=*initer;
                continue;
            }
            while(cali->time>initer->gettime()) {
                --cali;
                if(cali<first) {
                #ifndef NOLOG
                     time_t tim=initer->gettime();;
                     LOGGER("%s before first calibration %s",sens->shortsensorname()->data(), ctime(&tim));
                #endif
                     if(allvalues) {
                        int inleft=initer-input+1;
                        ScanData *startpos=outiter-inleft +1;
                        memcpy( startpos ,input,inleft*sizeof(outiter[0]));
                        return {startpos,endout};
                        }
                     else
                         return {outiter+1,endout};
                    }
                }
                double calvalue=calibrateValue(*cali,*initer);
                if(isnan(calvalue)) {
                    if(allvalues) {
                       *outiter--=*initer;
                        }
                    continue;
                    }
                *outiter=*initer;
                outiter--->g=calvalue;
              }
        }
    LOGGER("end makecalibrated len=%d\n",endout-outiter-1);
     return {outiter+1,endout};
    }
std::pair<const ScanData*,const ScanData*>      makecalibratedback(const SensorGlucoseData *sens,const ScanData *input,ScanData *calibrated,int nr,bool allvalues) {
#ifdef __ANDROID__
    if (managedGen1Calibration(sens)) {
        std::pair<const ScanData *,const ScanData *> range;
        if (gen1GraphCalibration(sens,input,calibrated,nr,true,allvalues,range)) return range;
        if (nr<=0 || sens->getinfo()->caliNr>maxcaliNr) return {};
    }
#endif
    const auto *info=sens->getinfo();
    const auto caliNr=info->caliNr;
    if(!caliNr) {
        if(allvalues) {
            memcpy(calibrated,input,nr*sizeof(input[0]));
            return {calibrated,calibrated+nr};
            }
         else 
            return {};
        }
    const CaliPara *cali = info->caliPara+caliNr-1;
    ScanData *outiter=calibrated;
    for(int i=0;i<nr;++i) {
        const ScanData &el=input[i];
        if(el.valid()) {
                if(el.hasResolvedGlucose()) {
                    *outiter++=el;
                    continue;
                }
                double calvalue=calibrateValue(*cali,el);
                if(isnan(calvalue))
                    continue;
                *outiter=el;
//                outiter++->g=el.getmgdL()*cali->a+cali->b;
                outiter++->g=calvalue;
            }
        }
    return {calibrated,outiter};
    }


int     caliPosAfter(const SensorGlucoseData *sens,const uint32_t time) {
#ifdef __ANDROID__
    if (managedGen1Calibration(sens)) {
        const int cursor=gen1CloneCalibrationCursor(sens,time);
        if (cursor>=0) return cursor;
        // Restart requests are conservative: a failed managed lookup can
        // only trigger a full resend, not a second coefficient search.
        return 0;
    }
#endif
    const auto *info=sens->getinfo();
    const uint32_t nr=info->caliNr;
    if(!nr)  {
        LOGGER("caliPosAfter(%s,%u) no calibrators\n",sens->shortsensorname(),time);
        return 0;
        }
    const CaliPara *first = info->caliPara;
    if(const CaliPara *cali=getCaliBefore( first,first+nr,time)) {
        int pos=cali-first+1;
        LOGGER("caliPosAfter(%s,%u)=%d\n",sens->shortsensorname(),time,pos);
        return pos;
        }
    LOGGER("caliPosAfter(%s,%u) no calibrator before time\n",sens->shortsensorname(),time);
    return 0;
    }






