#include "LibreHist.hpp"
#include "libreview.hpp"
#include "settings/settings.hpp"
//Lives here rather than in libreview.cpp because that file is stubbed out on Wear OS while
//this one is built everywhere.
uint32_t libreviewCutoff(const SensorGlucoseData *sens) {
	if(!sens||!settings->data()->libreviewOfficialEnd())
		return UINT32_MAX;
	//isLibre2() is true by elimination, so it also matches the direct stream shells of managed
	//drivers (Ottai, Medtrum, iCan, AiDex, followers...). They have no 12 hour grace period and
	//a lifetime of their own, which officialendtime() would replace with the 14 day fallback.
	//Only a sensor that gave its patch info over NFC is a real Libre 1/2, the same test g.cpp
	//uses for the Libre history lane; anything else is sent whole.
	if(!sens->isLibre2()||sens->isAiDex()||!sens->hasLibrePatchInfo())
		return UINT32_MAX;
	return sens->officialendtime();
	}
/*
bool startedwithStreamhistory(const SensorGlucoseData *sensdata) {
	const bool userealhistory= (sensdata->getinfo()->libreviewnotsendHistory>= sensdata->getinfo()->startedwithStreamhistory)||!sensdata->pollcount();
	} */
#ifdef __ANDROID__
static bool switchGen1LibreViewMode(SensorGlucoseData *sens,bool torealhistory);
#endif
void switchrealhistory(SensorGlucoseData *sensdata,bool torealhistory) {
#ifdef __ANDROID__
    if (sensdata->isLibre2() && !sensdata->isAiDex() && sensdata->hasLibrePatchInfo() && sensdata->getsensorgen()==1) {
        if (switchGen1LibreViewMode(sensdata,torealhistory)) return;
        // A failed plan must not advance an acknowledged cursor or read an
        // unbounded legacy index. Retry the transition on the next upload.
        LOGAR("GEN1 LibreView mode transition deferred");
        return;
    }
#endif
	if(torealhistory) {
		if(!sensdata->getinfo()->realHistory) {
			LOGAR("switchrealhistory ON");
			const std::span<const ScanData> stream=sensdata->getPolldata() ;
			int histnum=4;
			int notsend=sensdata->getinfo()->libreviewnotsend;
			if(notsend>0) {
				auto *first=&stream.front();
				for(auto *last=&stream[notsend-1];last>=first;--last) {
					if(last->valid()) {
						constexpr int periodmin=15;
						constexpr int periodright=15/2;
						histnum=1+(last->id + periodright-1)/periodmin;
						LOGGER("last->valid id=%d\n",last->id);
						break;
						}
					}
				}
			sensdata->getinfo()->libreviewnotsendHistory=histnum;
			LOGGER("libreviewnotsend=%d\n",sensdata->getinfo()->libreviewnotsendHistory);
			sensdata->getinfo()->realHistory=true;
			}
		}
	else {
		if(sensdata->getinfo()->realHistory) {
			LOGAR("switchrealhistory OFF");
			int lastid=0;
			int notsend=sensdata->getinfo()->libreviewnotsendHistory;
			if(notsend>0) {
				for(int iter=notsend-1;iter>=0;iter--) {
					const Glucose *gl=sensdata->getglucose(iter);
					if(gl->valid()) {
						lastid=gl->getid()+8;
						break;
						}
					}
				}
			const std::span<const ScanData> stream=sensdata->getPolldata() ;
			auto *first=&stream.front();
			int nownotsend=0;
			for(auto *iter=&stream.back();iter>=first;--iter) {
				if(iter->valid()) {
					if(iter->getid()<lastid) {
						nownotsend=iter-first+1;
						}
					}
				}
			LOGGER("lastid=%d libreviewnotsend old=%d new=%d\n",lastid,notsend,nownotsend);
			sensdata->getinfo()->libreviewnotsend=nownotsend;
			sensdata->getinfo()->realHistory=false;
			}
		}
	}


#ifdef __ANDROID__
#include <jni.h>
#include <vector>
#include <array>
#include <algorithm>
#include <cmath>
#include <memory>
#include <span>
extern JNIEnv *getenv();
namespace {
jclass gen1HistoryClass=nullptr;
jmethodID gen1HistoryPlan=nullptr;
jmethodID gen1ModePlan=nullptr;
jmethodID gen1PollBuckets=nullptr;
jmethodID gen1BucketAggregate=nullptr;
jmethodID gen1AckPlan=nullptr;
jmethodID gen1ResetPlan=nullptr;
jmethodID gen1ScanPlan=nullptr;
jmethodID gen1CurrentPlan=nullptr;
jmethodID gen1PublicationPlan=nullptr;
jmethodID gen1HistoryModeSelection=nullptr;
jmethodID gen1RealHistoryRange=nullptr;
jmethodID gen1ViewedRetention=nullptr;
}
void initGen1LibreViewHistory(JNIEnv *env) {
    if (!env || env->ExceptionCheck() || gen1HistoryClass) return;
    const auto local=env->FindClass("tk/glucodata/drivers/libre2/Libre2Gen1HistoryExport");
    if (!local || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(local);
        LOGAR("GEN1 missing Libre2Gen1HistoryExport class");
        return;
    }
    gen1HistoryClass=static_cast<jclass>(env->NewGlobalRef(local));
    if (gen1HistoryClass && !env->ExceptionCheck()) {
        // Resolve independently: one unavailable entry point must not disable
        // unrelated managed features. Their callers check individual handles.
        const auto method=[&](const char *name,const char *signature) -> jmethodID {
            const auto result=env->GetStaticMethodID(local,name,signature);
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
                LOGGER("GEN1 missing Libre2Gen1HistoryExport.%s%s\n",name,signature);
                return nullptr;
            }
            return result;
        };
        gen1HistoryPlan=method("planLibreViewHistory","([JIJJJ)[I");
        gen1ModePlan=method("planStoredLibreViewMode","([I[IIIZI)I");
        gen1PollBuckets=method("planStoredLibreViewBuckets","([JIJJ[B)[I");
        gen1BucketAggregate=method("aggregateLibreViewPollBuckets","([J[I)[J");
        gen1AckPlan=method("planLibreViewAcknowledgement","([ILjava/nio/ByteBuffer;IIII)J");
        gen1ResetPlan=method("planLibreViewResetState","([J[J[JJIJZ)[J");
        gen1ScanPlan=method("planLibreViewScans","([JIIZJJJ)[I");
        gen1CurrentPlan=method("planLibreViewCurrents","([JIJ[IJJ)[I");
        gen1PublicationPlan=method("planLibreViewPublication","(I[J[J[J[I)J");
        gen1HistoryModeSelection=method("selectLibreViewHistoryMode","(IIJ)I");
        gen1RealHistoryRange=method("planRealHistoryRange","(JJII)J");
        gen1ViewedRetention=method("retainViewedAfterPublication","([IJJ)[I");
    }
    env->DeleteLocalRef(local);
    if (env->ExceptionCheck()) env->ExceptionClear();
}

// The managed planner owns post-HTTP publication decisions. C++ supplies snapshots
// and keeps the final mapped-store write and stale-snapshot guard.
jlong planGen1LibreViewPublication(int kind,std::span<const jlong> expected,
        std::span<const jlong> observed,std::span<const jlong> proposed,std::span<const jint> uploaded) {
    if (!gen1HistoryClass || !gen1PublicationPlan || expected.size()>5 || observed.size()>5 ||
        proposed.size()>2 || uploaded.size()>std::size_t(INT32_MAX)) return -1;
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return -1;
    const auto longs=[&](std::span<const jlong> values) -> jlongArray {
        if (env->ExceptionCheck()) return nullptr;
        const auto array=env->NewLongArray(jsize(values.size()));
        if (array && !values.empty() && !env->ExceptionCheck())
            env->SetLongArrayRegion(array,0,jsize(values.size()),values.data());
        return array;
    };
    const auto e=longs(expected),o=longs(observed),p=longs(proposed);
    const auto u=env->ExceptionCheck()?nullptr:env->NewIntArray(jsize(uploaded.size()));
    if (u && !uploaded.empty() && !env->ExceptionCheck())
        env->SetIntArrayRegion(u,0,jsize(uploaded.size()),uploaded.data());
    const auto result=e && o && p && u && !env->ExceptionCheck() ?
        env->CallStaticLongMethod(gen1HistoryClass,gen1PublicationPlan,jint(kind),e,o,p,u) : jlong(-1);
    env->DeleteLocalRef(e);
    env->DeleteLocalRef(o);
    env->DeleteLocalRef(p);
    env->DeleteLocalRef(u);
    if (env->ExceptionCheck()) { env->ExceptionClear(); return -1; }
    return result;
}

int selectGen1LibreViewHistoryMode(const SensorGlucoseData *sens) {
    if (!gen1HistoryClass || !gen1HistoryModeSelection) return -1;
    const auto *info=sens->getinfo();
    const auto started=info->startedwithStreamhistory;
    const auto cursor=info->libreviewnotsendHistory;
    const auto count=sens->pollcount();
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return -1;
    const auto mode=env->CallStaticIntMethod(gen1HistoryClass,gen1HistoryModeSelection,
        jint(started),jint(cursor),jlong(count));
    if (env->ExceptionCheck()) { env->ExceptionClear(); return -1; }
    return mode>=0 && mode<=1 && info->startedwithStreamhistory==started &&
        info->libreviewnotsendHistory==cursor && sens->pollcount()==count ? mode : -1;
}

bool planGen1ViewedRetention(const std::vector<int> &viewed,uint32_t previous,uint32_t next,
        std::vector<int> &retained) {
    if (!gen1HistoryClass || !gen1ViewedRetention || viewed.size()>std::size_t(INT32_MAX)) return false;
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return false;
    const auto input=env->NewIntArray(jsize(viewed.size()));
    if (input && !viewed.empty() && !env->ExceptionCheck())
        env->SetIntArrayRegion(input,0,jsize(viewed.size()),viewed.data());
    const auto result=input && !env->ExceptionCheck() ?
        static_cast<jintArray>(env->CallStaticObjectMethod(gen1HistoryClass,gen1ViewedRetention,
            input,jlong(previous),jlong(next))) : nullptr;
    bool ok=false;
    if (result && !env->ExceptionCheck()) {
        const auto size=env->GetArrayLength(result);
        if (size>=0 && std::size_t(size)<=viewed.size()) {
            retained.resize(size);
            if (size) env->GetIntArrayRegion(result,0,size,retained.data());
            ok=!env->ExceptionCheck();
        }
    }
    env->DeleteLocalRef(input);
    env->DeleteLocalRef(result);
    if (env->ExceptionCheck()) { env->ExceptionClear(); return false; }
    if (!ok) return false;
    // Check exactly the ordered retained subset before publishing it.
    std::size_t pos=0;
    for (const int slot:viewed) if (slot<0 || uint32_t(slot)>=next) {
        if (pos>=retained.size() || retained[pos++]!=slot) return false;
    }
    return pos==retained.size();
}

bool planGen1LibreViewCurrents(const SensorGlucoseData *sens,uint32_t now,
        bool includeViewed,std::vector<int> &plan) {
    const auto *info=sens->getinfo();
    const auto rows=sens->getPolldata();
    const auto base=std::min<int>(info->pollstart,sens->pollcount());
    const auto cursor=info->libreCurrentIter;
    const auto cutoff=libreviewCutoff(sens);
    if (!gen1HistoryClass || !gen1CurrentPlan || base<0 ||
        rows.size()>std::size_t(INT32_MAX/3) || sens->viewed.size()>INT32_MAX-2) return false;
    std::vector<jlong> snapshot;
    snapshot.reserve(rows.size()*3);
    for (const auto &row:rows) {
        snapshot.push_back(row.gettime());
        snapshot.push_back(row.valid(0));
        snapshot.push_back(row.current(0));
    }
    const std::vector<jint> viewed=includeViewed ?
        std::vector<jint>(sens->viewed.begin(),sens->viewed.end()) : std::vector<jint>{};
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return false;
    const auto input=env->NewLongArray(jsize(snapshot.size()));
    const auto jview=env->ExceptionCheck()?nullptr:env->NewIntArray(jsize(viewed.size()));
    if (input && jview && !env->ExceptionCheck()) {
        if (!snapshot.empty()) env->SetLongArrayRegion(input,0,jsize(snapshot.size()),snapshot.data());
        if (!viewed.empty() && !env->ExceptionCheck())
            env->SetIntArrayRegion(jview,0,jsize(viewed.size()),viewed.data());
    }
    const auto result=input && jview && !env->ExceptionCheck() ?
        static_cast<jintArray>(env->CallStaticObjectMethod(gen1HistoryClass,gen1CurrentPlan,
            input,jint(base),jlong(cursor),jview,jlong(now),jlong(cutoff))) : nullptr;
    bool ok=false;
    const auto end=std::size_t(base)+rows.size();
    if (result && !env->ExceptionCheck()) {
        const auto size=env->GetArrayLength(result);
        if (size>=2 && std::size_t(size-2)<=viewed.size()) {
            plan.resize(size);
            env->GetIntArrayRegion(result,0,size,plan.data());
            ok=!env->ExceptionCheck() && plan[0]>=base && std::size_t(plan[0])<=end &&
                plan[1]>=-1;
            const auto first=std::max<uint64_t>(base,cursor);
            for (int i=1;ok && i<size;++i) {
                const auto slot=plan[i];
                if (i==1 && slot==-1) continue;
                if (slot<0 || uint64_t(slot)<first || std::size_t(slot)>=end ||
                    slot>=plan[0]) { ok=false; break; }
                const auto at=3*std::size_t(slot-base);
                ok=snapshot[at+1]==1 && snapshot[at]<=cutoff &&
                    (i==1 ? snapshot[at+2]==1 && snapshot[at]>=int64_t(now)-300 :
                    (plan[1]<0 || slot<plan[1]) &&
                    std::find(viewed.begin(),viewed.end(),slot)!=viewed.end());
            }
        }
    }
    env->DeleteLocalRef(input);
    env->DeleteLocalRef(jview);
    env->DeleteLocalRef(result);
    if (env->ExceptionCheck()) { env->ExceptionClear(); return false; }
    return ok && info->libreCurrentIter==cursor &&
        std::min<int>(info->pollstart,sens->pollcount())==base;
}

bool planGen1LibreViewScans(const SensorGlucoseData *sens,uint32_t after,uint32_t start,
        std::vector<int> &plan) {
    const auto *info=sens->getinfo();
    const auto scans=sens->getScandata();
    if (!gen1HistoryClass || !gen1ScanPlan || scans.size()>INT32_MAX-2) return false;
    const int id=info->libreviewScan,offset=info->scanoff;
    const bool initialized=info->newscan;
    const auto cutoff=libreviewCutoff(sens);
    std::vector<jlong> times;
    times.reserve(scans.size());
    for (const auto &row:scans) times.push_back(row.valid(0)?jlong(row.gettime()):-1);
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return false;
    const auto input=env->NewLongArray(jsize(times.size()));
    if (input && !times.empty()) env->SetLongArrayRegion(input,0,jsize(times.size()),times.data());
    const auto result=input && !env->ExceptionCheck() ?
        static_cast<jintArray>(env->CallStaticObjectMethod(gen1HistoryClass,gen1ScanPlan,input,
            jint(id),jint(offset),jboolean(initialized),jlong(after),jlong(start),jlong(cutoff))) : nullptr;
    bool ok=false;
    if (result && !env->ExceptionCheck()) {
        const auto size=env->GetArrayLength(result);
        if (size>=2 && std::size_t(size-2)<=scans.size()) {
            plan.resize(size);
            env->GetIntArrayRegion(result,0,size,plan.data());
            if (!env->ExceptionCheck() && plan[0]>=INT16_MIN && plan[0]<=INT16_MAX &&
                plan[1]>=id && plan[1]<=UINT16_MAX) {
                const int begin=id+plan[0];
                const int end=begin+plan[1]-id;
                ok=begin>=0 && end>=begin && std::size_t(end)<=times.size();
                int previous=begin-1;
                for (int i=2;ok && i<size;++i) {
                    const int slot=plan[i];
                    ok=slot>previous && slot<end && times[slot]>(id?0:start) && times[slot]<=cutoff;
                    previous=slot;
                }
            }
        }
    }
    env->DeleteLocalRef(input);
    env->DeleteLocalRef(result);
    if (env->ExceptionCheck()) { env->ExceptionClear(); return false; }
    return ok && info->libreviewScan==id && info->scanoff==offset && bool(info->newscan)==initialized;
}

bool resetGen1LibreViewDate(SensorGlucoseData *sens,uint32_t start,bool fullReplay) {
    auto *info=sens->getinfo();
    const auto polls=sens->getPolldata();
    const auto scans=sens->getScandata();
    const auto pollBase=std::min<std::size_t>(info->pollstart,sens->pollcount());
    const auto pollCursor=info->libreviewnotsend;
    const auto historyCursor=info->libreviewnotsendHistory;
    const auto scanCursor=info->libreviewScan;
    const auto currentCursor=info->libreCurrentIter;
    const auto originalDate=info->libreStarttime;
    const auto originalOffset=info->scanoff;
    const bool originalMode=info->realHistory,originalNewScan=info->newscan;
    const int historyEnd=sens->getAllendhistory();
    if (!gen1HistoryClass || !gen1ResetPlan || polls.size()>INT32_MAX ||
        scans.size()>INT32_MAX || historyEnd<0 || historyEnd>sens->maxpos()) return false;
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return false;
    std::vector<jlong> pollTimes,historyTimes,scanTimes;
    pollTimes.reserve(polls.size());
    scanTimes.reserve(scans.size());
    historyTimes.reserve(historyEnd);
    if (!fullReplay) {
        for (const auto &row:polls) pollTimes.push_back(row.valid(0)?jlong(row.gettime()):-1);
        for (const auto &row:scans) scanTimes.push_back(row.valid(0)?jlong(row.gettime()):-1);
        for (int i=0;i<historyEnd;++i) {
            const auto *row=sens->getglucose(i);
            historyTimes.push_back(row->valid()?jlong(row->gettime()):-1);
        }
    }
    const auto array=[&](const std::vector<jlong> &rows) -> jlongArray {
        if (env->ExceptionCheck()) return nullptr;
        const auto result=env->NewLongArray(jsize(rows.size()));
        if (result && !rows.empty()) env->SetLongArrayRegion(result,0,jsize(rows.size()),rows.data());
        return result;
    };
    const auto p=array(pollTimes),h=array(historyTimes),q=array(scanTimes);
    const auto result=p && h && q && !env->ExceptionCheck() ?
        static_cast<jlongArray>(env->CallStaticObjectMethod(gen1HistoryClass,gen1ResetPlan,
            p,h,q,jlong(start),jint(std::size(info->sendLibre)),jlong(fullReplay?0:pollBase),
            jboolean(fullReplay))) : nullptr;
    jlong plan[8]{};
    bool ready=result && !env->ExceptionCheck() && env->GetArrayLength(result)==8;
    if (ready) env->GetLongArrayRegion(result,0,8,plan);
    env->DeleteLocalRef(p);
    env->DeleteLocalRef(h);
    env->DeleteLocalRef(q);
    env->DeleteLocalRef(result);
    if (env->ExceptionCheck()) { env->ExceptionClear(); return false; }
    if (!ready || plan[4]!=0 || plan[5]!=jlong(start) || plan[6]!=0 ||
        plan[7]!=(fullReplay?0:1)) return false;
    if (fullReplay) {
        if (plan[0]!=0 || plan[1]!=0 || plan[2]!=0 || plan[3]!=0) return false;
    } else if (plan[0]<0 || plan[0]>0x3fff || plan[1]<0 ||
        plan[1]>historyEnd || std::size_t(plan[1])>std::size(info->sendLibre) ||
        plan[2]<0 || plan[2]>UINT16_MAX || std::size_t(plan[2])>scans.size() ||
        plan[3]<0 || uint64_t(plan[3])>UINT32_MAX || uint64_t(plan[3])<pollBase ||
        uint64_t(plan[3])-pollBase>polls.size() ||
        plan[0]!=(uint64_t(plan[3])-pollBase>0x3fff?0:jlong(uint64_t(plan[3])-pollBase))) return false;
    if (info->libreviewnotsend!=pollCursor || info->libreviewnotsendHistory!=historyCursor ||
        info->libreviewScan!=scanCursor || info->libreCurrentIter!=currentCursor ||
        info->libreStarttime!=originalDate || info->scanoff!=originalOffset ||
        bool(info->realHistory)!=originalMode || bool(info->newscan)!=originalNewScan ||
        std::min<std::size_t>(info->pollstart,sens->pollcount())!=pollBase ||
        sens->getPolldata().size()!=polls.size() || sens->getScandata().size()!=scans.size() ||
        sens->getAllendhistory()!=historyEnd) return false;
    // A date reset may intersect a synthetic bucket missing from the real
    // history store. Clear its flags as well; libreStarttime filters replay.
    info->clearLibreSendAll();
    info->realHistory=bool(plan[6]);
    info->libreviewnotsend=plan[0];
    info->libreviewnotsendHistory=plan[1];
    info->libreviewScan=plan[2];
    // Current measurements use the absolute mapped index; synthesized
    // history uses the getPolldata() slice relative to pollstart.
    info->libreCurrentIter=uint32_t(plan[3]);
    info->scanoff=int16_t(plan[4]);
    info->libreStarttime=uint32_t(plan[5]);
    info->newscan=bool(plan[7]);
    return true;
}

static bool switchGen1LibreViewMode(SensorGlucoseData *sens,bool torealhistory) {
    auto *info=sens->getinfo();
    if (bool(info->realHistory)==torealhistory) return true;
    if (!gen1HistoryClass || !gen1ModePlan) return false;
    const auto stream=sens->getPolldata();
    const unsigned pollCursor=info->libreviewnotsend;
    const unsigned historyCursor=info->libreviewnotsendHistory;
    const auto originalDate=info->libreStarttime;
    const bool originalMode=info->realHistory;
    if (stream.size()>INT32_MAX || historyCursor>std::size(info->sendLibre) || (torealhistory && pollCursor>stream.size()) ||
        (!torealhistory && (sens->maxpos()<0 || historyCursor>unsigned(sens->maxpos())))) return false;
    const auto pollCount=torealhistory ? std::size_t(pollCursor) : stream.size();
    const auto historyCount=torealhistory ? 0u : historyCursor;
    std::vector<jint> polls,history;
    polls.reserve(pollCount);
    history.reserve(historyCount);
    for (std::size_t i=0;i<pollCount;++i)
        polls.push_back(stream[i].valid(0)?jint(stream[i].getid()):-1);
    for (unsigned i=0;i<historyCount;++i) {
        const auto *row=sens->getglucose(i);
        history.push_back(row->valid()?jint(row->getid()):-1);
    }
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return false;
    const auto jp=env->NewIntArray(jsize(polls.size()));
    const auto jh=env->ExceptionCheck()?nullptr:env->NewIntArray(jsize(history.size()));
    if (jp && jh && !env->ExceptionCheck()) {
        if (!polls.empty()) env->SetIntArrayRegion(jp,0,jsize(polls.size()),polls.data());
        if (!history.empty() && !env->ExceptionCheck())
            env->SetIntArrayRegion(jh,0,jsize(history.size()),history.data());
    }
    const jint cursor=jp && jh && !env->ExceptionCheck() ?
        env->CallStaticIntMethod(gen1HistoryClass,gen1ModePlan,jp,jh,jint(pollCursor),
            jint(historyCursor),jboolean(torealhistory),jint(std::size(info->sendLibre))) : -1;
    env->DeleteLocalRef(jp);
    env->DeleteLocalRef(jh);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    if (cursor<0 || (torealhistory ? unsigned(cursor)>std::size(info->sendLibre) : cursor>0x3fff) ||
        bool(info->realHistory)!=originalMode || info->libreviewnotsend!=pollCursor ||
        info->libreviewnotsendHistory!=historyCursor || info->libreStarttime!=originalDate ||
        sens->getPolldata().size()!=stream.size()) return false;
    if (torealhistory) info->libreviewnotsendHistory=cursor;
    else info->libreviewnotsend=cursor;
    info->realHistory=torealhistory;
    return true;
}

bool managedGen1LibreViewPollHistory(SensorGlucoseData *sens,uint32_t start,LibreHist &out) {
    if (!gen1HistoryClass || !gen1PollBuckets || !gen1BucketAggregate) return false;
    const auto stream=sens->getPolldata();
    const auto first=std::size_t(sens->getinfo()->libreviewnotsend);
    if (stream.size()>std::size_t(INT32_MAX/3)) return false;
    if (first>=stream.size()) {
        if (first!=stream.size() || first>0x3fff) return false;
        out={.notsend=uint32_t(stream.size())};
        return true;
    }
    const auto cutoff=libreviewCutoff(sens);
    std::vector<jlong> rows;
    rows.reserve(stream.size()*3);
    uint32_t previousTime=0;
    for (const auto &row:stream) {
        // valid() can repair zero timestamps in-place. Snapshot without that
        // side effect; retain a synthetic sort key for empty slots only.
        const bool valid=row.valid(0);
        const auto time=row.gettime();
        rows.push_back(time ? time : previousTime);
        rows.push_back(row.getid());
        rows.push_back(valid);
        if (time) previousTime=time;
    }
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return false;
    const auto input=env->NewLongArray(jsize(rows.size()));
    const auto &flags=sens->getinfo()->sendLibre;
    std::array<jbyte,sizeof(flags)> flagsSnapshot{};
    for (std::size_t i=0;i<flagsSnapshot.size();++i) flagsSnapshot[i]=flags[i]?1:0;
    const auto jf=env->ExceptionCheck()?nullptr:env->NewByteArray(jsize(flagsSnapshot.size()));
    if (input && jf && !env->ExceptionCheck()) {
        env->SetLongArrayRegion(input,0,jsize(rows.size()),rows.data());
        if (!env->ExceptionCheck()) env->SetByteArrayRegion(jf,0,jsize(flagsSnapshot.size()),flagsSnapshot.data());
    }
    const auto result=input && jf && !env->ExceptionCheck() ?
        static_cast<jintArray>(env->CallStaticObjectMethod(gen1HistoryClass,gen1PollBuckets,
            input,jint(first),jlong(start),jlong(cutoff),jf)) : nullptr;
    std::vector<jint> plan;
    if (result && !env->ExceptionCheck()) {
        const auto size=env->GetArrayLength(result);
        if (size>=2 && (size-2)%3==0 && std::size_t((size-2)/3)<=stream.size()) {
            plan.resize(size);
            env->GetIntArrayRegion(result,0,size,plan.data());
        }
    }
    env->DeleteLocalRef(jf);
    env->DeleteLocalRef(input);
    env->DeleteLocalRef(result);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    const bool saturated=first==0x3fff;
    if (plan.size()<2 || plan[0]<0 || (!saturated && std::size_t(plan[0])<first) ||
        std::size_t(plan[0])>stream.size() || plan[1]<0 || std::size_t(plan[1])>flagsSnapshot.size()) return false;
    const auto persistedPoll=uint32_t(std::max(first,std::min<std::size_t>(plan[0],0x3fff)));
    const auto count=(plan.size()-2)/3;
    if (!count) {
        if (plan[1]!=0) return false;
        out={.notsend=persistedPoll};
        return true;
    }
    if (stream.size()>std::size_t(INT32_MAX/6)) return false;
    std::vector<jlong> aggregateRows(stream.size()*6);
    int priorEnd=saturated?0:int(first),priorId=-1;
    for (std::size_t i=0;i<count;++i) {
        const auto id=plan[2+3*i],begin=plan[3+3*i],end=plan[4+3*i];
        if (id<=priorId || id>UINT16_MAX || id%15 || std::size_t(id/15)>=flagsSnapshot.size() ||
            (saturated && flagsSnapshot[id/15]) || begin<priorEnd ||
            end<=begin || end>plan[0]) return false;
        bool hasFinal=false;
        for (int j=begin;j<end;++j) {
            if (!rows[3*j+2]) continue;
            const auto &row=stream[j];
            if (row.gettime()!=rows[3*j] || row.getid()!=rows[3*j+1] ||
                row.gettime()>cutoff || row.getid()<id-7 || row.getid()>id+7) return false;
            hasFinal|=row.hasResolvedGlucose();
            auto *dest=aggregateRows.data()+6*j;
            dest[0]=row.gettime();
            dest[1]=row.getid();
            dest[2]=1;
            dest[3]=row.getmgdL();
            dest[4]=std::max<int>(0,sens->getRawForPoll(&row));
            dest[5]=-1;
        }
        // Preserve the shared resolver's smoothing/view mode and final-value policy.
        if (hasFinal) {
            for (int j=begin;j<end;++j) {
                if (!rows[3*j+2]) continue;
                const auto &row=stream[j];
                auto *dest=aggregateRows.data()+6*j;
                dest[5]=libreviewExportedMgdl(sens,row.gettime(),row.getmgdL(),
                    int(dest[4]),row.hasResolvedGlucose());
            }
        }
        priorEnd=end;
        priorId=id;
    }
    if (priorEnd!=plan[0] || plan[1]!=priorId/15+1) return false;
    const auto aggregateInput=env->NewLongArray(jsize(aggregateRows.size()));
    const auto planInput=env->ExceptionCheck()?nullptr:env->NewIntArray(jsize(plan.size()));
    if (aggregateInput && planInput && !env->ExceptionCheck()) {
        env->SetLongArrayRegion(aggregateInput,0,jsize(aggregateRows.size()),aggregateRows.data());
        if (!env->ExceptionCheck()) env->SetIntArrayRegion(planInput,0,jsize(plan.size()),plan.data());
    }
    const auto aggregates=aggregateInput && planInput && !env->ExceptionCheck() ?
        static_cast<jlongArray>(env->CallStaticObjectMethod(gen1HistoryClass,gen1BucketAggregate,
            aggregateInput,planInput)) : nullptr;
    std::vector<jlong> values(count*4);
    const bool sized=aggregates && !env->ExceptionCheck() &&
        std::size_t(env->GetArrayLength(aggregates))==values.size();
    if (sized) env->GetLongArrayRegion(aggregates,0,jsize(values.size()),values.data());
    env->DeleteLocalRef(aggregateInput);
    env->DeleteLocalRef(planInput);
    env->DeleteLocalRef(aggregates);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    if (!sized) return false;
    for (std::size_t i=0;i<flagsSnapshot.size();++i)
        if (bool(flagsSnapshot[i])!=flags[i]) return false;
    // Mixed buckets already contain final exported glucose. Batch only
    // stock buckets, preserving the existing average-then-calibrate order.
    std::vector<jlong> stockRows;
    stockRows.reserve(count*2);
    for (std::size_t i=0;i<count;++i) {
        const auto *value=values.data()+4*i;
        if (value[0]<0 || value[0]>cutoff || value[1]<=0 || value[1]>UINT16_MAX ||
            value[2]<0 || value[2]>INT32_MAX || (value[3]!=0 && value[3]!=1)) return false;
        if (!value[3]) {
            stockRows.push_back(value[0]);
            stockRows.push_back(value[1]);
        }
    }
    extern bool calibrateGen1ExportBatch(const SensorGlucoseData *,std::span<const jlong>,std::vector<int> &);
    extern int resolveAutoExportedMgdlAt(const SensorGlucoseData *,uint32_t,int,int);
    const bool enabled=settings->data()->DoCalibrate;
    std::vector<int> autoValues;
    const bool batched=enabled && !stockRows.empty() &&
        calibrateGen1ExportBatch(sens,stockRows,autoValues);
    if (bool(settings->data()->DoCalibrate)!=enabled) return false;
    auto list=std::make_unique<LibreHistEl[]>(count);
    std::size_t stock=0;
    for (std::size_t i=0;i<count;++i) {
        const auto *value=values.data()+4*i;
        const auto time=uint32_t(value[0]);
        int glucose=int(value[1]);
        if (!value[3]) {
            const int exported=batched ?
                resolveAutoExportedMgdlAt(sens,time,autoValues[stock],int(value[2])) :
                libreviewExportedMgdl(sens,time,int(value[1]),int(value[2]));
            if (exported>0) glucose=exported;
            ++stock;
        }
        if (glucose<=0 || glucose>UINT16_MAX) return false;
        list[i]={.ti=time,.mgdL=uint16_t(glucose),.id=uint16_t(plan[2+3*i])};
    }
    extern int64_t libreviewHistor(const sensorname_t *);
    out={.histor=libreviewHistor(sens->shortsensorname()),.list=list.release(),.size=int32_t(count),
        .starttime=sens->getstarttime(),.msec=0,.notsend=persistedPoll,
        .notsendHistory=uint32_t(plan[1]),.sendstart=sens->getinfo()->sendsensorstart};
    return true;
}

// The successful network response is the prerequisite for this function.
// Preserve the current cursor if a concurrent rewind changed the snapshot.
bool acknowledgeGen1LibreView(SensorGlucoseData *sens,const LibreHist &hists) {
    auto *info=sens->getinfo();
    auto &flags=info->sendLibre;
    if (hists.size<1 || !hists.list || std::size_t(hists.size)>std::size(flags) ||
        hists.notsend>0x3fff || hists.notsendHistory>UINT16_MAX) return false;
    const unsigned poll=info->libreviewnotsend,history=info->libreviewnotsendHistory;
    const bool realHistory=info->realHistory;
    if (!hists.gen1Snapshot || poll!=hists.expectedPoll || history!=hists.expectedHistory ||
        realHistory!=hists.expectedReal || info->libreviewsendall ||
        info->libreStarttime!=hists.expectedStartDate || hists.notsendHistory>std::size(flags) ||
        !std::equal(hists.expectedFlags.begin(),hists.expectedFlags.end(),std::begin(flags))) return false;
    std::vector<jint> minutes;
    minutes.reserve(hists.size);
    for (int i=0;i<hists.size;++i) {
        const auto minute=hists.list[i].id;
        if (minute/15>=std::size(flags)) return false;
        minutes.push_back(minute);
    }
    const unsigned nextPoll=hists.notsend ? hists.notsend : poll;
    const unsigned nextHistory=hists.notsendHistory ? hists.notsendHistory : history;
    if (history>std::size(flags) || nextHistory>std::size(flags)) return false;
    const auto expected=(jlong(nextHistory)<<16)|nextPoll;
    auto expectedFlags=hists.expectedFlags;
    static_assert(sizeof(flags)/sizeof(flags[0])==20*24*4);
    for (const auto minute:minutes) expectedFlags[minute/15]=1;
    auto *env=getenv();
    bool planned=false;
    // Stage only acknowledgement bits, never copy unrelated mapped metadata.
    auto staged=hists.expectedFlags;
    if (env && !env->ExceptionCheck() && gen1HistoryClass && gen1AckPlan) {
        const auto input=env->NewIntArray(jsize(minutes.size()));
        const auto view=env->ExceptionCheck()?nullptr:env->NewDirectByteBuffer(staged.data(),staged.size());
        if (input && view && !env->ExceptionCheck())
            env->SetIntArrayRegion(input,0,jsize(minutes.size()),minutes.data());
        const auto result=input && view && !env->ExceptionCheck() ?
            env->CallStaticLongMethod(gen1HistoryClass,gen1AckPlan,input,view,jint(poll),jint(history),
                jint(hists.notsend),jint(hists.notsendHistory)) : jlong(-1);
        planned=!env->ExceptionCheck() && result==expected;
        if (staged!=expectedFlags) planned=false;
        env->DeleteLocalRef(input);
        env->DeleteLocalRef(view);
        if (env->ExceptionCheck()) env->ExceptionClear();
    }
    if (!planned) {
        LOGAR("GEN1 acknowledgement plan rejected or unavailable; retaining pending history");
        return false;
    }
    if (info->libreviewnotsend!=poll || info->libreviewnotsendHistory!=history ||
        bool(info->realHistory)!=realHistory || info->libreviewsendall ||
        info->libreStarttime!=hists.expectedStartDate ||
        !std::equal(hists.expectedFlags.begin(),hists.expectedFlags.end(),std::begin(flags))) return false;
    // Publish only the validated managed result. A rejected JNI plan must
    // not silently use a second algorithm after the HTTP response.
    for (std::size_t i=0;i<staged.size();++i) if (staged[i]!=hists.expectedFlags[i])
        flags[i]=bool(staged[i]);
    info->libreviewnotsend=nextPoll;
    info->libreviewnotsendHistory=nextHistory;
    return true;
}

static jlong planGen1RealHistoryRange(const SensorGlucoseData *sens,uint32_t first,uint32_t end) {
    if (!gen1HistoryClass || !gen1RealHistoryRange) return -1;
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return -1;
    const auto physical=sens->maxpos();
    const auto capacity=std::size(sens->getinfo()->sendLibre);
    const auto result=env->CallStaticLongMethod(gen1HistoryClass,gen1RealHistoryRange,
        jlong(first),jlong(end),jint(physical),jint(capacity));
    if (env->ExceptionCheck()) { env->ExceptionClear(); return -1; }
    // Validate the managed result against physical and bitmap limits.
    if (result<0 || (uint64_t(result)>>32)>1 ||
        uint32_t(result)>end || uint32_t(result)>capacity ||
        physical<0 || end>uint32_t(physical) || first>capacity ||
        sens->getinfo()->libreviewnotsendHistory!=first ||
        uint32_t(sens->getAllendhistory())!=end || sens->maxpos()!=physical) return -1;
    const bool read=bool(uint64_t(result)>>32);
    if (read!=(first<uint32_t(result))) return -1;
    if (!read && end>uint32_t(result)) return -1;
    return result;
}

static bool planGen1LibreViewHistory(SensorGlucoseData *sens,uint32_t first,uint32_t end,
        uint32_t actualEnd,uint32_t start,uint32_t cutoff,std::vector<jint> &plan) {
    if (!gen1HistoryClass || !gen1HistoryPlan || end<first || actualEnd<end ||
            end>std::size(sens->getinfo()->sendLibre)) return false;
    auto *env=getenv();
    if (!env || env->ExceptionCheck()) return false;
    std::vector<jlong> rows;
    rows.reserve(2*(end-first));
    for (uint32_t slot=first;slot<end;++slot) {
        const auto *gl=sens->getglucose(slot);
        rows.push_back(gl->gettime());
        rows.push_back(gl->valid() && !sens->getinfo()->isLibreSend(slot));
    }
    const auto input=env->NewLongArray(jsize(rows.size()));
    if (input && !rows.empty()) env->SetLongArrayRegion(input,0,jsize(rows.size()),rows.data());
    const auto result=input && !env->ExceptionCheck() ?
        static_cast<jintArray>(env->CallStaticObjectMethod(gen1HistoryClass,gen1HistoryPlan,
            input,jint(first),jlong(start),jlong(cutoff),jlong(actualEnd))) : nullptr;
    bool valid=false;
    if (result && !env->ExceptionCheck()) {
        const auto size=env->GetArrayLength(result);
        if (size>0 && uint32_t(size)<=end-first+1) {
            plan.resize(size);
            env->GetIntArrayRegion(result,0,size,plan.data());
            valid=!env->ExceptionCheck() && plan[0]>=jint(first) && plan[0]<=jint(end);
            int previous=-1;
            for (int i=1;valid && i<size;++i) {
                const auto slot=plan[i];
                valid=slot>=jint(first) && slot<plan[0] && slot>previous &&
                    rows[2*(slot-first)+1]==1 && rows[2*(slot-first)]<=cutoff;
                previous=slot;
            }
        }
    }
    env->DeleteLocalRef(input);
    env->DeleteLocalRef(result);
    if (env->ExceptionCheck()) env->ExceptionClear();
    return valid;
}
#endif

LibreHist  libreRealHistory(SensorGlucoseData *sens,uint32_t starttime,uint32_t nu) { //test on start time;
	const uint32_t notsend=sens->getinfo()->libreviewnotsendHistory;
	const uint32_t endpos=sens->getAllendhistory();
	const uint32_t cutoff=libreviewCutoff(sens);
#ifndef NOLOG
	time_t tim=starttime;
	LOGGER("libreRealHistory %s getAllendhistory=%d libreviewnotsendHistory=%d from %s", sens->shortsensorname()->data(), endpos, notsend,ctime(&tim));
#endif
#ifdef __ANDROID__
    if (sens->isLibre2() && !sens->isAiDex() && sens->hasLibrePatchInfo() && sens->getsensorgen()==1) {
        // The managed planner owns bitmap exhaustion and empty-range policy.
        const auto range=planGen1RealHistoryRange(sens,notsend,endpos);
        if (range<0) {
            LOGAR("GEN1 invalid or exhausted real history range; retaining pending data");
            return {.size=-1};
        }
        const auto boundedEnd=uint32_t(range);
        if (!(uint64_t(range)>>32)) return {.notsendHistory=boundedEnd};
        std::vector<jint> plan;
        if (planGen1LibreViewHistory(sens,notsend,boundedEnd,endpos,starttime,cutoff,plan)) {
            const auto next=uint32_t(plan[0]);
            if (sens->getinfo()->libreviewnotsendHistory!=notsend ||
                uint32_t(sens->getAllendhistory())!=endpos) return {.size=-1};
            if (plan.size()==1) {
                // Defensive check of the managed result, not a second selection algorithm.
                if (next==boundedEnd && endpos>boundedEnd) return {.size=-1};
                return {.notsendHistory=next};
            }
            const auto count=int32_t(plan.size()-1);
            auto list=std::make_unique<LibreHistEl[]>(count);
            std::vector<jlong> rows;
            rows.reserve(std::size_t(count)*2);
            for (int i=0;i<count;++i) {
                const auto *gl=sens->getglucose(plan[i+1]);
                if (!gl->valid() || gl->gettime()>cutoff || gl->getid()/15>=std::size(sens->getinfo()->sendLibre))
                    return {.size=-1};
                list[i]={.ti=gl->gettime(),.mgdL=uint16_t(gl->getmgdL()),.id=uint16_t(gl->getid())};
                rows.push_back(list[i].ti);
                rows.push_back(list[i].mgdL);
            }
            extern bool calibrateGen1ExportBatch(const SensorGlucoseData *,std::span<const jlong>,std::vector<int> &);
            extern int resolveAutoExportedMgdlAt(const SensorGlucoseData *,uint32_t,int,int);
            std::vector<int> autoValues;
            const bool enabled=settings->data()->DoCalibrate;
            const bool batched=enabled && calibrateGen1ExportBatch(sens,rows,autoValues);
            if (bool(settings->data()->DoCalibrate)!=enabled) return {.size=-1};
            for (int i=0;i<count;++i) {
                const auto &row=list[i];
                const auto resolved=batched ?
                    resolveAutoExportedMgdlAt(sens,row.ti,autoValues[i],0) :
                    libreviewExportedMgdl(sens,row.ti,row.mgdL);
                const auto value=resolved>0 ? resolved : row.mgdL;
                if (value<=0 || value>UINT16_MAX) return {.size=-1};
                list[i].mgdL=uint16_t(value);
            }
            extern int64_t libreviewHistor(const sensorname_t *);
            return {.histor=libreviewHistor(sens->shortsensorname()),.list=list.release(),.size=count,
                .starttime=sens->getstarttime(),.msec=0,.notsendHistory=next,.sendstart=sens->getinfo()->sendsensorstart};
        }
        LOGAR("GEN1 LibreView history planner unavailable; deferring upload");
        return {.size=-1};
    }
#endif
	auto iter=notsend;
	auto *info=sens->getinfo();
	while(true) {
		if(iter>=endpos) {
			return {.notsendHistory=endpos};
			}
		const Glucose *gl=sens->getglucose(iter);

		if(gl->valid()&&!info->isLibreSend(iter)&&gl->gettime()>starttime) {
			//Past the official end the entries stay unsent and the cursor stays on the
			//first of them, so switching the option off sends them.
			if(gl->gettime()>cutoff)
				return {.notsendHistory=iter};
			break;
			}
		++iter;
		}
	int datalen=(int)endpos-iter;
	LibreHistEl *list=new LibreHistEl[datalen];
#ifndef NOLOG
	int startit=iter;	
#endif
	int uitit=0;
	uint32_t nextpos=endpos;
	for(;iter<endpos;iter++) {
		const Glucose *gl=sens->getglucose(iter);
		if(gl->valid()&&!info->isLibreSend(iter)) {
			if(gl->gettime()>cutoff) {
				nextpos=iter;
				break;
				}
			list[uitit++]={.ti=gl->gettime(),
			               .mgdL=(uint16_t)libreviewExportedMgdl(sens,gl->gettime(),gl->getmgdL()),
			               .id=(uint16_t)(gl->getid())};
			}
		}
	LOGGER("startit=%d nr=%d\n",startit,uitit);
	extern int64_t libreviewHistor(const sensorname_t *sensorid) ;
	const int64_t histor=libreviewHistor(sens->shortsensorname());
	return {.histor=histor,.list=list,.size=uitit,.starttime=sens->getstarttime(),.msec=0,.notsendHistory=nextpos,.sendstart=sens->getinfo()->sendsensorstart };
	}

void setlibresend(SensorGlucoseData *sens,const LibreHist &hists) {
#ifdef __ANDROID__
    if (sens->isLibre2() && !sens->isAiDex() && sens->hasLibrePatchInfo() && sens->getsensorgen()==1) {
        // Gen1 acknowledgements include the original cursor snapshot and are
        // published exclusively by acknowledgeGen1LibreView.
        LOGAR("GEN1 rejected legacy history acknowledgement");
        return;
    }
#endif
	const int len=hists.size;
	const LibreHistEl *lists=hists.list;;
	for(int i=0;i<len;i++) {
		int index=lists[i].id/15;
		sens->getinfo()->setLibreSend(index);
		}

	}
