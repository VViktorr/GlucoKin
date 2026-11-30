
#include <math.h>
#include "SensorGlucoseData.hpp"
#include "fromjava.h"
#include "streamdata.hpp"


extern "C" JNIEXPORT jint JNICALL   fromjava(calibrateNR)(JNIEnv *env, jclass cl,jlong sensorptr) {
    if(!sensorptr)
        return 0;
    const auto *sensor=reinterpret_cast<const SensorGlucoseData*>(sensorptr);
#ifdef __ANDROID__
    if (sensor->isLibre2() && !sensor->isAiDex() && sensor->hasLibrePatchInfo() && sensor->getsensorgen()==1) {
        const auto count=sensor->getinfo()->caliNr;
        return count<=maxcaliNr ? jint(count) : 0;
    }
#endif
    return sensor->getinfo()->caliNr;
    }
extern "C" JNIEXPORT jboolean JNICALL   fromjava(getCalibrator)(JNIEnv *env, jclass cl,jlong sensorptr,jint pos,jobject jcalip) {
    if(!sensorptr || !jcalip || pos<0)
        return false;
    const auto *sensor=reinterpret_cast<const SensorGlucoseData*>(sensorptr);
    const auto *info=sensor->getinfo();
    const auto caliNr=info->caliNr;
    if(unsigned(pos)>=caliNr || unsigned(pos)>=std::size(info->caliPara))
        return false;

    // A JNI local class reference cannot be retained across calls.
    const jclass jcaliC=env->GetObjectClass(jcalip);
    if(!jcaliC) return false;
    const jfieldID jtime=env->GetFieldID(jcaliC,"time","J");
    const jfieldID ja=jtime && !env->ExceptionCheck() ? env->GetFieldID(jcaliC,"a","D") : nullptr;
    const jfieldID jb=ja && !env->ExceptionCheck() ? env->GetFieldID(jcaliC,"b","D") : nullptr;
    env->DeleteLocalRef(jcaliC);
    if(!jtime || !ja || !jb || env->ExceptionCheck()) return false;
    const CaliPara item = info->caliPara[pos];

    env->SetLongField(jcalip,jtime,item.time*1000LL);
    env->SetDoubleField(jcalip,ja,item.a);
    env->SetDoubleField(jcalip,jb,gconvert(item.b*10));
    return true;
    }
extern void wakeupall();
extern void setCalibrates(uint16_t sensorindex) ;
extern "C" JNIEXPORT jboolean JNICALL   fromjava(removeCalibrator)(JNIEnv *env, jclass cl,jlong sensorptr,jint pos) {
    if(!sensorptr)
        return false;
    auto *sensor=reinterpret_cast<SensorGlucoseData*>(sensorptr);
    if(pos<0) return false;
    bool removed=false;
#ifdef __ANDROID__
    if (sensor->isLibre2() && !sensor->isAiDex() && sensor->hasLibrePatchInfo() && sensor->getsensorgen()==1) {
        extern std::mutex caliMutex;
        extern int mutateGen1Calibration(SensorGlucoseData *,int,uint32_t,float,double,double);
        const std::lock_guard<std::mutex> lock(caliMutex);
        const int result=mutateGen1Calibration(sensor,2,uint32_t(pos),0,0,0);
        removed=result==-2 ? (sensor->getinfo()->caliNr<=maxcaliNr && sensor->getinfo()->removeCaliPos(pos)) : result>=0;
    } else
#endif
    {
        removed=sensor->getinfo()->removeCaliPos(pos);
    }
    if(removed) {
        setCalibrates(sensor->sensorIndex);
        return true;
        }
    return false;
    }

extern bool shouldexclude(const uint32_t time);
 extern "C" JNIEXPORT jboolean JNICALL   fromjava(shouldExclude)(JNIEnv *env, jclass cl,jlong msec) {
        uint32_t time=msec/1000;
        bool should= shouldexclude(time);
       LOGGER("shouldExclude(%u)=%d\n",time,should);
        return should;
        }

extern "C" JNIEXPORT void JNICALL fromjava(requestMirrorCalibrationSync)(JNIEnv *env,
                                                                         jclass cl,
                                                                         jstring jsensorId) {
    if(!jsensorId) {
        return;
    }
    const char *sensorId = env->GetStringUTFChars(jsensorId, nullptr);
    if(!sensorId) {
        return;
    }
    int sensorindex = sensors ? sensors->sensorindexshort(sensorId) : -1;
    if(sensorindex < 0 && sensors) {
        sensorindex = sensors->sensorindex(sensorId);
    }
    env->ReleaseStringUTFChars(jsensorId, sensorId);
    if(sensorindex >= 0) {
        setCalibrates(sensorindex);
    }
    // Room-only drivers have no native index. Their profiles still need a
    // sender wake, including edits/deletions while no glucose is arriving.
    wakeupall();
}
