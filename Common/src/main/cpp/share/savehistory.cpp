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
/*      Fri Jan 27 12:37:55 CET 2023                                                 */


#include "SensorGlucoseData.hpp"
#include "jnihistory.h"
#include "nfcdata.hpp"
#include "datbackup.hpp"
#include "libre2_imp/ble_window_merger.hpp"
#include "libre2_imp/nfc_timeout_guard.hpp"

// Some scan and stream instances map the same sensor database separately.
static std::mutex libre2HistoryWriteMutex;
static void finishScanHistory(SensorGlucoseData &save,int end,int firstchanged) {
save.setendScanhistory(end);
if(save.getStreamendhistory()) {
	if(firstchanged!=-1) {
		int maxint=backup->getupdatedata()->sendnr;
		save.setstarthistback(maxint,firstchanged);
		const auto first=std::max((uint16_t)firstchanged,save.getinfo()->startedwithStreamhistory);
		if(save.getinfo()->libreviewnotsendHistory>first) {
			LOGGER("libreviewnotsendHistory=%d\n",first);
			save.getinfo()->libreviewnotsendHistory=first;
			}
		}
	}

}

static bool writeGen1HistorySlot(SensorGlucoseData &save,int position,
        const std::int16_t *words,const libre2_imp::BleWindowMerger &processor) {
    static_assert(offsetof(Glucose,time)==0 && offsetof(Glucose,id)==4 && offsetof(Glucose,glu)==6);
    auto *destination=save.elstart(position);
    return processor.writeRecord && processor.writeRecord(
        std::span<const std::int16_t>(words,6),std::span<std::uint8_t>(destination,12));
}

// Only expose the cursor range; Kotlin applies a monotonic rewind to the
// current mapped values, preserving peers which are already further behind.
static bool rewindGen1Cursors(const libre2_imp::BleWindowMerger &processor,
        std::uint8_t *first,unsigned count,unsigned stride,unsigned width,std::uint32_t target) {
    if (!count) return true;
    if (!processor.writeRecord || !first || count>UINT16_MAX || stride>UINT16_MAX ||
        (width!=2 && width!=4) || stride<width || (width==2 && target>UINT16_MAX)) return false;
    const std::array<std::int16_t,5> plan{std::int16_t(count),std::int16_t(stride),
        std::int16_t(width),std::int16_t(target),std::int16_t(target>>16)};
    return processor.writeRecord(plan,{first,std::size_t(count-1)*stride+width});
}

static void finishGen1ScanHistory(SensorGlucoseData &save,int end,
        std::span<const std::uint16_t> committed,
        const libre2_imp::BleWindowMerger &processor) {
    auto *info=save.getinfo();
    const auto maximum=save.maxpos();
    // Kotlin owns the complete successful publication: the scan end and all
    // Clone/LibreView rewinds. Only this synchronous call borrows the Info view.
    if (committed.size()<=32 && processor.writeRecord && end>=0 && end<=maximum) {
        using Info=SensorGlucoseData::Info;
        static_assert(sizeof(Info)<=UINT16_MAX);
        static_assert(sizeof(info->endhistory)==4 && sizeof(info->endStreamhistory)==2 &&
            sizeof(info->startedwithStreamhistory)==2 && sizeof(info->libreviewnotsendHistory)==2 &&
            sizeof(info->update[0].histstart)==4);
        const auto peers=backup ? std::clamp<int>(backup->getupdatedata()->sendnr,0,std::size(info->update)) : 0;
        std::array<std::int16_t,48> sync{
            std::int16_t(offsetof(Info,endhistory)),std::int16_t(offsetof(Info,endStreamhistory)),
            std::int16_t(offsetof(Info,startedwithStreamhistory)),std::int16_t(offsetof(Info,libreviewnotsendHistory)),
            std::int16_t(offsetof(Info,update)+offsetof(updatestate,histstart)),
            std::int16_t(peers),std::int16_t(sizeof(info->update[0])),std::int16_t(committed.size()),
            std::int16_t(end),std::int16_t(std::uint32_t(end)>>16),
            std::int16_t(maximum),std::int16_t(std::uint32_t(maximum)>>16)
        };
        std::copy(committed.begin(),committed.end(),sync.begin()+12);
        if (processor.writeRecord(sync,{reinterpret_cast<std::uint8_t *>(info),sizeof(*info)})) return;
        LOGSTRING("GEN1 scan synchronization transaction unavailable; preserving committed history\n");
    }
    const auto safeEnd=[&] {
        const auto current=info->endhistory;
        return current>=end && current<=maximum ? current : end;
    };
    const auto fallback=[&] {
        const int first=committed.empty() ? -1 : int(*std::min_element(committed.begin(),committed.end()));
        finishScanHistory(save,safeEnd(),first);
    };
    if (committed.size()>32) {
        fallback();
        return;
    }
    std::array<std::int16_t,84> words{};
    words[0]=std::int16_t(end);
    words[1]=std::int16_t(std::uint32_t(end)>>16);
    words[2]=save.getStreamendhistory()!=0;
    words[3]=std::int16_t(info->startedwithStreamhistory);
    words[5]=std::int16_t(committed.size());
    std::copy(committed.begin(),committed.end(),words.begin()+6);
    if (!processor(words) || words[42]!=1) {
        fallback();
        return;
    }
    const auto firstChanged=std::int32_t(std::uint32_t(std::uint16_t(words[38])) |
        (std::uint32_t(std::uint16_t(words[39]))<<16));
    // Reject invalid bridge results before publishing shared cursors.
    if (words[40] && (firstChanged<0 ||
            std::find(committed.begin(),committed.end(),firstChanged)==committed.end())) {
        fallback();
        return;
    }
    const std::array<std::int16_t,4> advance{
        std::int16_t(end),std::int16_t(std::uint32_t(end)>>16),
        std::int16_t(maximum),std::int16_t(std::uint32_t(maximum)>>16)};
    if (!processor.writeRecord || !processor.writeRecord(advance,
            {reinterpret_cast<std::uint8_t *>(&info->endhistory),sizeof(info->endhistory)})) {
        info->endhistory=safeEnd();
    }
    if (words[40]) {
        // Other publishers still own these shared cursors: apply a monotonic rewind
        // against the current values, not a stale snapshot of the destination list.
        if (backup) {
            const auto peers=std::clamp<int>(backup->getupdatedata()->sendnr,0,std::size(info->update));
            auto *updates=save.getinfo()->update;
            static_assert(sizeof(updates[0].histstart)==4);
            if (!rewindGen1Cursors(processor,reinterpret_cast<std::uint8_t *>(&updates[0].histstart),
                    peers,sizeof(updates[0]),sizeof(updates[0].histstart),std::uint32_t(firstChanged))) {
                // Rows have already been committed. Preserve their sync notification even if
                // the bridge refuses the mapped view.
                save.setstarthistback(peers,firstChanged);
            }
        }
        auto &pending=save.getinfo()->libreviewnotsendHistory;
        if (!rewindGen1Cursors(processor,reinterpret_cast<std::uint8_t *>(&pending),
                1,sizeof(pending),sizeof(pending),std::uint16_t(words[41]))) {
            pending=std::min(pending,std::uint16_t(words[41]));
        }
    }
}

static bool prepareGen1ScanLayout(const jniHistory &hist,int interval,int count,
        SensorGlucoseData &save,std::array<int,32> &positions,int &previousEnd,
        const libre2_imp::BleWindowMerger &processor) {
    if (count<1 || count>32 || interval<=0) return false;
    const auto maximum=save.maxpos();
    if (maximum<=0 || maximum>UINT16_MAX) return false;
    std::array<std::int16_t,80> words{};
    const auto store=[&](unsigned at,std::uint32_t value) {
        words[at]=std::int16_t(value);
        words[at+1]=std::int16_t(value>>16);
    };
    const auto load=[&](unsigned at) {
        return std::uint32_t(std::uint16_t(words[at])) |
            (std::uint32_t(std::uint16_t(words[at+1]))<<16);
    };
    words[0]=count;
    store(1,interval);
    for (int i=0;i<count;++i) {
        const int id=hist.get(i).getId();
        if (id<0 || id>UINT16_MAX) return false;
        store(4+2*i,id);
    }
    const int oldEnd=std::clamp(save.getScanendhistory(),0,maximum);
    const int oldStart=save.getstarthistory();
    store(68,oldEnd);
    store(70,oldStart);
    if (!processor(words) || words[79]!=1 || words[3]!=1) return false;
    for (int i=0;i<count;++i) {
        const auto position=load(4+2*i);
        if (position>UINT16_MAX) return false;
        positions[i]=int(position);
    }
    const auto next=std::int32_t(load(72));
    if (next!=oldStart && next>=0 && next<maximum) {
        auto &cursor=save.getinfo()->starthistory;
        const std::array<std::int16_t,6> commit{
            std::int16_t(oldStart),std::int16_t(std::uint32_t(oldStart)>>16),
            std::int16_t(next),std::int16_t(std::uint32_t(next)>>16),
            std::int16_t(maximum),std::int16_t(std::uint32_t(maximum)>>16)};
        if (!processor.writeRecord || !processor.writeRecord(commit,
                {reinterpret_cast<std::uint8_t *>(&cursor),sizeof(cursor)})) return false;
        if (words[74]) save.setsendhiststart();
    }
    previousEnd=oldEnd;
    return true;
}

static bool planGen1ScanHistory(const jniHistory &hist, time_t now, int currentId,
        SensorGlucoseData &save, int count, int previousEnd,
        const libre2_imp::BleWindowMerger &processor,const std::array<int,32> &positions) {
    constexpr int header=10, stride=8, capacity=32;
    const auto maximum=save.maxpos();
    if (count<1 || count>capacity || positions[0]<0 || maximum<=0 || maximum>UINT16_MAX || save.glucosebytes()<12) return false;
    previousEnd=std::clamp(previousEnd,0,maximum);
    constexpr int batchFirstWord=header+stride*capacity;
    constexpr int batchLastWord=batchFirstWord+1;
    constexpr int batchCountWord=batchFirstWord+2;
    std::array<std::int16_t,batchCountWord+2> words{};
    const auto store=[&](unsigned at,std::uint32_t value) {
        words[at]=std::int16_t(value);
        words[at+1]=std::int16_t(value>>16);
    };
    words[0]=count;
    words[1]=std::int16_t(std::min(positions[0],maximum));
    words[2]=std::int16_t(previousEnd);
    words[3]=std::int16_t(maximum);
    store(4,currentId);
    store(6,std::uint32_t(now));
    for(int i=0;i<count;++i) {
        const auto point=hist.get(i);
        const auto id=point.getId(), quality=point.getQuality(), value=point.getValue();
        if(id<0 || id>65535 || quality<0 || quality>65535 || value<0 || value>65535) return false;
        const int position=positions[i];
        const int slot=header+stride*i;
        words[slot]=std::int16_t(id);
        words[slot+1]=std::int16_t(position);
        words[slot+2]=std::int16_t(quality);
        words[slot+3]=std::int16_t(value);
        // Raw FRAM history is supplied by the Gen1 Kotlin processor.
        if(position>=0 && position<maximum) {
            auto *item=save.getglucose(position);
            words[slot+6]=std::int16_t(item->glu[2]);
            if(item->valid()) words[slot+4]=item->isStreamed()?2:1;
        }
    }
    if (!processor(words) || words[9]!=1 || words[batchCountWord+1]!=1) return false;
    const auto nextEnd=std::clamp(int(std::uint16_t(words[8])),previousEnd,maximum);
    std::array<std::uint16_t,32> committed{};
    unsigned committedCount=0;
    // The planner supplies the bounded batch range. Kotlin rechecks each
    // mapped row before writing; the sequential fallback rechecks individual slots.
    const unsigned batchCount=std::uint16_t(words[batchCountWord]);
    if (!batchCount) {
        finishGen1ScanHistory(save,nextEnd,{},processor);
        return true;
    }
    const unsigned firstSlot=std::uint16_t(words[batchFirstWord]);
    const unsigned lastSlot=std::uint16_t(words[batchLastWord]);
    if (processor.writeRecord && save.glucosebytes()<=UINT16_MAX &&
            batchCount<=unsigned(count) && firstSlot<=lastSlot && lastSlot<unsigned(maximum)) {
        std::array<std::int16_t,228> batch{};
        batch[0]=std::int16_t(batchCount);
        batch[1]=std::int16_t(previousEnd);
        batch[2]=std::int16_t(save.glucosebytes());
        batch[3]=std::int16_t(firstSlot);
        for (int i=0;i<count;++i) {
            const int slot=header+stride*i;
            if (!words[slot]) continue;
            const auto row=4+7*committedCount;
            batch[row]=words[slot+1];
            std::copy_n(words.data()+slot+2,6,batch.data()+row+1);
            committed[committedCount++]=std::uint16_t(words[slot+1]);
        }
        auto destination=save.gen1HistoryRange(firstSlot,lastSlot-firstSlot+1);
        if (committedCount==batchCount && !destination.empty()) {
            if (processor.writeHistoryResolved) {
                const auto mask=processor.writeHistoryResolved(batch,destination);
                if (mask>=0 && (std::uint64_t(mask)>>committedCount)==0) {
                    unsigned written=0;
                    for (unsigned i=0;i<committedCount;++i)
                        if (std::uint64_t(mask)&(std::uint64_t(1)<<i))
                            committed[written++]=committed[i];
                    finishGen1ScanHistory(save,nextEnd,
                        std::span<const std::uint16_t>(committed.data(),written),processor);
                    return true;
                }
            } else if (processor.writeRecord(batch,destination)) {
                finishGen1ScanHistory(save,nextEnd,
                    std::span<const std::uint16_t>(committed.data(),committedCount),processor);
                return true;
            }
        }
        committedCount=0;
    }
    int retryEnd=nextEnd;
    for(int i=0;i<count;++i) {
        const int slot=header+stride*i;
        if(!words[slot]) continue;
        const auto position=std::uint16_t(words[slot+1]);
        if(position>=maximum) continue;
        auto *item=save.getglucose(position);
        if(item->valid() && (item->isStreamed() || position<previousEnd)) continue;
        if (writeGen1HistorySlot(save,position,words.data()+slot+2,processor)) {
            committed[committedCount++]=position;
        } else {
            // Leave failed slots in the next scan's writable range.
            retryEnd=std::min(retryEnd,std::max(previousEnd,int(position)));
        }
    }
    finishGen1ScanHistory(save,retryEnd,
        std::span<const std::uint16_t>(committed.data(),committedCount),processor);
    return retryEnd==nextEnd;
}

extern bool saveSputnik_PG2(const jniHistory &hist,time_t nutime,int nuid,const nfcdata  *nfcptr, SensorGlucoseData &save, const libre2_imp::BleWindowMerger *processor) ;
/* An NFC scan carries the last 32 history records (8 hours at 15 minutes). Every
   one of them is walked, not just the records past the previous scan end: a BLE
   streaming outage leaves holes below that end, and only a later scan can still
   repair them. Ranking, oldest rule first:
     - a slot holding a valid BLE-streamed value is never touched (1-minute
       accurate, better than the 15-minute scan copy);
     - a slot below the previous scan end is filled only while it is still empty;
     - a slot at or past the previous scan end is refreshed as before.
   Records the algorithm did not vouch for are dropped instead of stored as 0 —
   the newest record of a scan is regularly still in progress and comes back as
   0, and writing that would erase whatever the slot already held. */
bool saveSputnik_PG2(const jniHistory &hist,time_t nutime,int nuid,const nfcdata  *nfcptr, SensorGlucoseData &save, const libre2_imp::BleWindowMerger *processor) {
    const libre2_imp::NfcTimeoutGuard timeout;
    if (!timeout) return false;
    const std::lock_guard lock(libre2HistoryWriteMutex);
     jint len=hist.size();
    LOGGER("saveSputnik_PG2 size=%d\n",len);
    if(len<=0)
    	return false;
const int mininterval=save.getmininterval();
if(mininterval<=0) {
	LOGGER("saveSputnik_PG2 mininterval=%d\n",mininterval);
	return false;
	}
const int uselen=std::min(history::num,len);
if (processor) {
    std::array<int,32> positions{};
    int previousEnd=0;
    if (!prepareGen1ScanLayout(hist,mininterval,uselen,save,positions,previousEnd,*processor)) return false;
    return planGen1ScanHistory(hist,nutime,nuid,save,uselen,previousEnd,*processor,positions);
}
const int pos=int(round(hist.get(0).getId()/double(mininterval)));
const int prevend=save.getlastpos(pos);
if (pos>=prevend && save.getstarthistory()<=0) save.setstarthistory(pos);
const int histmaxpos=save.maxpos();
int lastgood=std::max(prevend,pos)-1;
int firstchanged=-1;
LOGGER("saveSputnik_PG2 uselen=%d prevend=%d firstpos=%d\n",uselen,prevend,pos);
    for(int i=0;i<uselen;i++) {
	GlucoseValue gluv=hist.get(i);
	const int id=gluv.getId();
	const int topos=int(round(id/(double)mininterval));
	if(topos<0||topos>=histmaxpos) {
		LOGGER("GLU: savehistory pos %d out of 0..%d\n",topos,histmaxpos);
		continue;
		}
	if(!gluv.getQuality())
		lastgood=std::max(lastgood,topos);
	const int value=gluv.getValue();
	if(gluv.getQuality()||value<=38||value>=502) {
		LOGGER("GLU: savehistory skip %d quality=%d value=%d\n",topos,gluv.getQuality(),value);
		continue;
		}
	Glucose *item=save.getglucose(topos);
	if(item->valid()) {
		if(item->isStreamed()) {
#ifndef NOLOG
			time_t tim=item->gettime();
			LOGGER("already streamed %d %.1f %s",item->getid(),(float)item->getmgdL()/convfactordL,ctime(&tim));
#endif
			continue;
			}
		if(topos<prevend)  /*Already written by an earlier scan.*/
			continue;
		}
	const uint16_t gv=10*value;//Same unit as raw
	const uint32_t was=nutime-(nuid-id)*60;
	const uint16_t rawel= nfcptr?nfcptr->gethistoryglucose(i):0;
	*item={.time=was,.id=(uint16_t)id};
	item->glu[0]=rawel;item->glu[1]=gv;
	item->glu[2]&=~0x4000;	/*Scan-sourced: keep the streamed flag truthful.*/
	if(firstchanged<0||topos<firstchanged)
		firstchanged=topos;
#ifndef NOLOG
	time_t tim=item->gettime();
	LOGGER("add %d %.1f %s",item->getid(),(float) item->getmgdL()/convfactordL,ctime(&tim));
#endif
    	}
finishScanHistory(save,lastgood+1,firstchanged);
return true;
}

bool saveSputnik_PG2(const jniHistory &hist,time_t now,int currentId,const nfcdata *nfc,SensorGlucoseData &save) {
    return saveSputnik_PG2(hist,now,currentId,nfc,save,nullptr);
}

extern int saveScanTrend(const nfcdata *nfcptr,time_t nutime,int nuid, SensorGlucoseData &save) ;
/* The upstream trend writer is retained for sensor families outside this Libre 2 fix.
   For Libre 2, raw NFC trend minutes go into a separate file: never call savepoll()
   for them, because its id guard is also the live BLE duplicate cursor.
   The sensor's regular 15-minute history still uses saveSputnik_PG2 above, and
   g.cpp keeps the upstream Path/Raw lanes and gap-filling behavior unchanged. */
static int saveScanTrendToPolls(const nfcdata *nfcptr,time_t nutime,int nuid, SensorGlucoseData &save) {
	if(!nfcptr)
		return 0;
	int added=0,skipped=0;
	for(int i=0;i<trend::num-1;i++) {
		const uint16_t raw=nfcptr->gettrendglucose(i);
		if(!raw)	/*Ring buffer not filled yet.*/
			continue;
		/*Same plausibility window Glucose::valid() applies to this unit.*/
		if(raw<=380||raw>=5020) {
			LOGGER("GLU: scantrend implausible raw=%hu\n",raw);
			continue;
			}
		const int minutesback=trend::num-1-i;
		const int id=nuid-minutesback;
		if(id<0)
			continue;
		if(!save.validPollIndex(save.pollcount())) {
			LOGGER("GLU: scantrend poll store full at %d\n",save.pollcount());
			break;
			}
		const time_t was=nutime-minutesback*60;
		/*rawpolls holds mmol/L x 10, see compactRawMgdl() in g.cpp.*/
		const int rawpoll=(int)lround(raw/convfactordL);
		/*savepoll() refuses anything at or before the newest stored id, so minutes the
		  BLE stream already delivered keep their algorithm value untouched.*/
		if(save.savepoll(was,id,0,0,NAN,rawpoll)) {
			++added;
			LOGGER("scantrend add %d %.1f raw %s",id,raw/convfactor,ctime(&was));
			}
		else
			++skipped;
		}
	LOGGER("saveScanTrend added=%d already known=%d\n",added,skipped);
	return added;
	}

static bool planGen1RawTrend(time_t now,int currentId,SensorGlucoseData &save,
        std::vector<NfcRawSample> &rows,int &invalid,int &empty,int &anchored,
        const libre2_imp::BleWindowMerger &processor) {
    if (now<0 || std::uint64_t(now)>UINT32_MAX) return false;
    std::array<std::int16_t,407> words{};
    const auto store=[&](unsigned index,std::uint32_t value) {
        words[index]=std::int16_t(value);
        words[index+1]=std::int16_t(value>>16);
    };
    store(0,std::uint32_t(currentId));
    store(2,std::uint32_t(now));
    store(4,maxminutes);
    // Kotlin already owns the verified raw FRAM trend ring.
    unsigned anchors=0;
    for (const auto &poll:save.getPolldata()) {
        // Keep only candidates within 30 minutes of any recovered trend minute.
        const auto offset=std::int64_t(poll.id)-currentId;
        if(offset< -45 || offset>29 || !poll.valid(0)) continue;
        if(anchors==96) return false;
        const auto at=22+4*anchors++;
        store(at,std::uint32_t(poll.id));
        store(at+2,poll.t);
    }
    words[6]=std::int16_t(anchors);
    if (!processor(words) || words[406]!=1 || words[0]<0 || words[0]>15) return false;
    const auto load=[&](unsigned index) {
        return std::uint32_t(std::uint16_t(words[index])) |
            (std::uint32_t(std::uint16_t(words[index+1]))<<16);
    };
    for (int i=0;i<words[0];++i) {
        const auto at=4+5*i;
        const NfcRawSample row{load(at+2),std::int32_t(load(at)),std::uint16_t(words[at+4])};
        if(NfcRawHistory::valid(row)) rows.push_back(row);
    }
    invalid=words[1];
    empty=words[2];
    anchored=words[3];
    return true;
}

int saveScanTrend(const nfcdata *nfcptr,time_t nutime,int nuid, SensorGlucoseData &save,
        const libre2_imp::BleWindowMerger *processor,const NfcRawHistoryPersist *writer) {
    if(!nfcptr) return 0;
    // Security generations 1/2 identify Libre 2 variants. Other sensors keep the normal writer.
    const int generation = save.getsensorgen();
    if (!save.isNfcLibre2() ||
        generation < 1 || generation > 2)
        return saveScanTrendToPolls(nfcptr, nutime, nuid, save);
    std::vector<NfcRawSample> rows;
    rows.reserve(trend::num-1);
    int invalid=0, empty=0, anchored=0;
    const bool managedGen1=processor && generation==1;
    if (managedGen1) {
        if (!writer || !planGen1RawTrend(nutime,nuid,save,rows,invalid,empty,anchored,*processor)) {
            LOGSTRING("NFC_DIAG trend-history gen=1 result=managed-writer-unavailable\n");
            return 0;
        }
    } else {
        const auto polls=save.getPolldata();
        for(int i=0;i<trend::num-1;i++) {
            const uint16_t raw=nfcptr->gettrendglucose(i);
            if(!raw) { ++empty; continue; }
            const int minutesback=trend::num-1-i;
            const int64_t wideId=static_cast<int64_t>(nuid)-minutesback;
            if(wideId<0||wideId>=maxminutes) { ++invalid; continue; }
            const int id=static_cast<int>(wideId);
            int64_t timestamp=static_cast<int64_t>(nutime)-minutesback*60;
            // NFC scans and BLE receipt times can differ by most of a minute. A nearby
            // measured BLE sample anchors this sensor-life minute without moving its cursor.
            int closest=31;
            for(const auto &poll:polls) {
                if(!poll.valid(0)) continue;
                const int64_t distance=std::abs(static_cast<int64_t>(id)-poll.id);
                if(distance<closest) {
                    closest=static_cast<int>(distance);
                    timestamp=static_cast<int64_t>(poll.t)+(static_cast<int64_t>(id)-poll.id)*60;
                }
            }
            if(timestamp<=1598911200LL||timestamp>=2145909600LL) {
                ++invalid;
                continue;
            }
            const NfcRawSample row{static_cast<uint32_t>(timestamp),id,raw};
            if(!NfcRawHistory::valid(row)) { ++invalid; continue; }
            if(closest<31) ++anchored;
            rows.push_back(row);
        }
    }
    // Do not use savepoll(): its duplicate guard protects the live BLE/parser cursor.
    // This separate file is keyed by sensor-life minute, not by the last BLE id.
    const auto result=managedGen1 ? (*writer)(save,rows) : save.saveNfcRawHistory(rows);
    const int firstMinute=rows.empty()?-1:rows.front().id;
    const int lastMinute=rows.empty()?-1:rows.back().id;
    LOGGER("NFC_DIAG trend-history gen=%d firstMinute=%d lastMinute=%d candidate=%zu "
           "anchored=%d empty=%d invalid=%d added=%zu known=%zu persisted=%d\n",
           generation,firstMinute,lastMinute,rows.size(),anchored,empty,invalid,
           result.added,result.known,result.persisted?1:0);
    return static_cast<int>(result.added);
}

int saveScanTrend(const nfcdata *nfcptr,time_t now,int currentId,SensorGlucoseData &save) {
    return saveScanTrend(nfcptr,now,currentId,save,nullptr,nullptr);
}

extern std::vector<int> usedsensors;
extern void setusedsensors();
void initializeLibre2StreamHistory(SensorGlucoseData &sensor,
        const libre2_imp::BleWindowMerger *processor,bool reset) {
    auto *info=sensor.getinfo();
    auto &cursor=info->startedwithStreamhistory;
    if (processor && processor->writeRecord && sensor.getsensorgen()==1) {
        const auto end=std::uint32_t(info->endhistory);
        const std::array<std::int16_t,3> words{std::int16_t(end),std::int16_t(end>>16),reset};
        static_assert(sizeof(cursor)==2);
        if (processor->writeRecord(words,{reinterpret_cast<std::uint8_t *>(&cursor),sizeof(cursor)}))
            return;
    }
    if (reset || !cursor) cursor=std::max(info->endhistory,1);
}

void setstartedwithStreamhistory(const libre2_imp::BleWindowMerger *processor) {
    if (auto *sensor=sensors->getSensorData(); sensor && sensor->isLibre2())
        initializeLibre2StreamHistory(*sensor,processor,false);
    if (settings->data()->streamHistLib) return;
    setusedsensors();
    for (int index:usedsensors) {
        if (auto *sensor=sensors->getSensorData(index); sensor && sensor->isLibre2())
            initializeLibre2StreamHistory(*sensor,processor,true);
    }
    settings->data()->streamHistLib=true;
}
void setendedwithStreamhistory() {
	if(!settings->data()->streamHistLib) 
		return;
	setusedsensors();
	for(int index:usedsensors) {
		  SensorGlucoseData *sens=sensors->getSensorData(index );
		  if(sens&&sens->isLibre2()) {
			sens->getinfo()->startedwithStreamhistory=0;
			}
		}
	settings->data()->streamHistLib=false;
	}
bool addStreamHistory(const jniHistory &hist,time_t nutime,int nuid, SensorGlucoseData &save,
        const libre2_imp::BleWindowMerger *processor) {
    const jint len=hist.size();
    LOGGER("addStreamHistory size=%d\n",len);
    if (len<2) return false;

    const std::lock_guard lock(libre2HistoryWriteMutex);
    const int end=save.getAllendhistory();
    const int interval=save.getmininterval();
    GlucoseValue point=hist.get(len-2);
    const int id=point.getId();
    if (interval<=0 || id<0 || id>UINT16_MAX || save.glucosebytes()<12) return false;

    const int maximum=save.maxpos();
    // Kotlin selects the slot for Gen1. Native code checks the mapped range.
    if (processor && end>=0 && end<=UINT16_MAX && maximum<=UINT16_MAX && interval<=INT16_MAX) {
        std::array<std::int16_t,14> words{};
        const auto store=[&](unsigned slot,std::uint32_t value) {
            words[slot]=std::int16_t(value);
            words[slot+1]=std::int16_t(value>>16);
        };
        store(0,id);
        store(2,point.getQuality());
        store(4,point.getValue());
        store(6,nuid);
        words[8]=std::int16_t(interval);
        words[9]=std::int16_t(end);
        words[10]=std::int16_t(maximum);
        store(11,std::uint32_t(nutime));
        words[13]=!save.getstarthistory();
        if ((*processor)(words)) {
            const int position=std::uint16_t(words[1]);
            const int nextEnd=std::uint16_t(words[5]);
            if (!words[0] || position<end || position>=maximum ||
                    nextEnd!=position+1 || std::uint16_t(words[8])!=id) return false;
            if (!writeGen1HistorySlot(save,position,words.data()+6,*processor)) return false;
            auto *info=save.getinfo();
            auto &start=info->starthistory;
            auto &streamEnd=info->endStreamhistory;
            static_assert(sizeof(start)==4 && sizeof(streamEnd)==2);
            const bool initialize=words[12] && !start;
            auto *base=reinterpret_cast<std::uint8_t *>(info);
            const auto startAt=std::size_t(reinterpret_cast<std::uint8_t *>(&start)-base);
            const auto endAt=std::size_t(reinterpret_cast<std::uint8_t *>(&streamEnd)-base);
            const auto first=std::min(startAt,endAt);
            const auto last=std::max(startAt+sizeof(start),endAt+sizeof(streamEnd));
            const std::array<std::int16_t,7> commit{
                std::int16_t(startAt-first),std::int16_t(endAt-first),std::int16_t(streamEnd),
                std::int16_t(nextEnd),std::int16_t(position),0,std::int16_t(initialize)};
            if (last<=sizeof(*info) && last-first<=UINT16_MAX && processor->writeRecord &&
                    processor->writeRecord(commit,{base+first,last-first})) {
                if (initialize && position!=0 && start==position) save.setsendhiststart();
            } else {
                // A stored row must still be visible if the managed metadata bridge fails.
                if (streamEnd<nextEnd) libre2_imp::writeRecordIndex(*processor,streamEnd,std::uint16_t(nextEnd));
                if (initialize && !save.getstarthistory()) save.setstarthistory(position);
            }
            return true;
        }
    }

    if (processor) return false;
    const int position=id/interval;
    if (position<end || position>=maximum || id%interval>=interval/2+interval%2) return false;
    if (!point.valid()) return false;
    const std::uint16_t glucose=10*point.getValue();
    const time_t measured=nutime-(nuid-id)*60;
    save.saveel(position,measured,id,{0,glucose,0x4000});
    save.setendStreamhistory(position+1);
    if (!save.getstarthistory()) save.setstarthistory(position);
    return true;
}
