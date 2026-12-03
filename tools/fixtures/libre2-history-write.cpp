// Instantiates the production append and record-write helpers with mapped storage stand-ins.
#include <array>
#include <cassert>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <mutex>
#include <vector>
#include "libre2_imp/ble_window_merger.hpp"

#define LOGGER(...)
using jint = int;

struct GlucoseValue {
    int id, quality=0, value=100;
    int getId() const { return id; }
    int getQuality() const { return quality; }
    int getValue() const { return value; }
    bool valid() const { return quality==0 && value>=39 && value<=501; }
};
struct jniHistory {
    std::vector<GlucoseValue> readings;
    int size() const { return readings.size(); }
    GlucoseValue get(int i) const { return readings[i]; }
};
struct Glucose {
    std::uint32_t time;
    std::uint16_t id;
    std::uint16_t glu[3];
};
struct SensorGlucoseData {
    struct Info { std::int32_t starthistory=0; std::uint32_t neighbor=0x12345678; std::uint16_t endStreamhistory=0; } info;
    std::array<Glucose,32> slots{};
    int interval=15;
    unsigned notifications=0;

    int getmininterval() const { return interval; }
    int maxpos() const { assert(interval>0); return slots.size(); }
    int getAllendhistory() const { return info.endStreamhistory; }
    int getstarthistory() const { return info.starthistory; }
    int glucosebytes() const { return sizeof(Glucose); }
    Info *getinfo() { return &info; }
    std::uint8_t *elstart(int position) { return reinterpret_cast<std::uint8_t *>(&slots[position]); }
    void saveel(int position,time_t measured,int id,const std::uint16_t (&words)[3]) {
        assert(position==int(std::round(id/double(interval))));
        slots[position]={std::uint32_t(measured),std::uint16_t(id),{words[0],words[1],words[2]}};
    }
    void setendStreamhistory(int end) { info.endStreamhistory=end; }
    void setsendhiststart() { ++notifications; }
    void setstarthistory(int position) { if (info.starthistory!=position) { info.starthistory=position; setsendhiststart(); } }
};

static std::mutex libre2HistoryWriteMutex;

/* HISTORY_WRITER_METHODS */

int main() {
    constexpr time_t now=1700000000;
    const jniHistory history{{{15},{30}}};
    SensorGlucoseData sensor;

    sensor.interval=0;
    assert(!addStreamHistory(history,now,16,sensor,nullptr));
    sensor.interval=8;
    assert(!addStreamHistory(history,now,16,sensor,nullptr));
    assert(!sensor.getAllendhistory() && !sensor.slots[1].time);

    const libre2_imp::BleWindowMerger brokenPlanner=[](std::span<std::int16_t> words) {
        words[0]=1;
        words[1]=4;
        words[5]=5;
        return true;
    };
    sensor.interval=15;
    assert(!addStreamHistory(history,now,16,sensor,&brokenPlanner));
    assert(!sensor.getAllendhistory() && !sensor.slots[4].time);

    assert(addStreamHistory(history,now,16,sensor,nullptr));
    assert(sensor.getAllendhistory()==2 && sensor.getstarthistory()==1);
    assert(sensor.slots[1].time==now-60 && sensor.slots[1].id==15);
    assert(sensor.slots[1].glu[1]==1000 && sensor.slots[1].glu[2]==0x4000);
    assert(!addStreamHistory(history,now+60,16,sensor,nullptr));
    assert(sensor.getAllendhistory()==2 && sensor.slots[1].time==now-60);

    libre2_imp::BleWindowMerger planner=[](std::span<std::int16_t> words) {
        words[0]=1;
        words[1]=2;
        words[5]=3;
        words[6]=std::int16_t(now);
        words[7]=std::int16_t(now>>16);
        words[8]=30;
        words[9]=0;
        words[10]=1000;
        words[11]=0x4000;
        words[12]=words[13];
        return true;
    };
    // A rejected mapped write must leave both the slot and its cursor unchanged.
    planner.writeRecord=[](auto,auto destination) {
        destination[0]=0xff;
        return false;
    };
    assert(!addStreamHistory(jniHistory{{{30},{45}}},now,30,sensor,&planner));
    assert(sensor.getAllendhistory()==2 && !sensor.slots[2].time);
    planner.writeRecord=[](auto,auto destination) {
        destination[0]=0xff;
        return true;
    };
    assert(!addStreamHistory(jniHistory{{{30},{45}}},now,30,sensor,&planner));
    assert(sensor.getAllendhistory()==2 && !sensor.slots[2].time);
    SensorGlucoseData managed;
    planner.writeRecord=[&](auto words,auto destination) {
        if (words.size()==6) {
            std::memcpy(destination.data(),words.data(),destination.size());
            return true;
        }
        if (words.size()==7) {
            assert(managed.slots[2].time==now && !managed.getAllendhistory());
            assert(words[6]==1);
            const std::int32_t start=2;
            const std::uint16_t end=3;
            std::memcpy(destination.data()+std::uint16_t(words[0]),&start,sizeof(start));
            std::memcpy(destination.data()+std::uint16_t(words[1]),&end,sizeof(end));
            return true;
        }
        return false;
    };
    assert(addStreamHistory(jniHistory{{{30},{45}}},now,30,managed,&planner));
    assert(managed.getAllendhistory()==3 && managed.getstarthistory()==2);
    assert(managed.notifications==1 && managed.info.neighbor==0x12345678);
    SensorGlucoseData staleCursor;
    planner.writeRecord=[&](auto words,auto destination) {
        if (words.size()==6) {
            std::memcpy(destination.data(),words.data(),destination.size());
            return true;
        }
        if (words.size()==7) staleCursor.info.endStreamhistory=4;
        return false;
    };
    assert(addStreamHistory(jniHistory{{{30},{45}}},now,30,staleCursor,&planner));
    assert(staleCursor.slots[2].id==30 && staleCursor.getAllendhistory()==4);
    // The managed batch writer must not mutate mapped data on a failed or
    // malformed response, including writes outside the returned mask.
    std::array<std::int16_t,228> batch{};
    batch[0]=2; batch[2]=16; batch[3]=10;
    batch[4]=10; batch[11]=12;
    for (unsigned j=0;j<6;++j) {
        batch[5+j]=std::int16_t(0x1100+j);
        batch[12+j]=std::int16_t(0x2200+j);
    }
    std::array<std::uint8_t,48> mapped{};
    mapped.fill(0x55);
    const auto original=mapped;
    const auto copyRow=[](auto words,auto dest,unsigned row) {
        const auto offset=std::size_t(std::uint16_t(words[4+7*row])-std::uint16_t(words[3]))*16;
        for (unsigned j=0;j<12;++j)
            dest[offset+j]=std::uint8_t(std::uint16_t(words[5+7*row+j/2])>>(8*(j%2)));
    };
    planner.writeHistoryResolved=[&](auto words,auto dest)->std::int64_t {
        copyRow(words,dest,0); dest[15]=0; return 1;
    };
    assert(libre2_imp::stageHistoryBatch(planner,batch,mapped)==-1 && mapped==original);
    planner.writeHistoryResolved=[&](auto words,auto dest)->std::int64_t {
        copyRow(words,dest,0); return -1;
    };
    assert(libre2_imp::stageHistoryBatch(planner,batch,mapped)==-1 && mapped==original);
    planner.writeHistoryResolved=[&](auto words,auto dest)->std::int64_t {
        copyRow(words,dest,0); return 4;
    };
    assert(libre2_imp::stageHistoryBatch(planner,batch,mapped)==-1 && mapped==original);
    planner.writeHistoryResolved=[&](auto words,auto dest)->std::int64_t {
        copyRow(words,dest,1); return 2;
    };
    assert(libre2_imp::stageHistoryBatch(planner,batch,mapped)==2);
    auto expected=original;
    copyRow(std::span<const std::int16_t>(batch),std::span<std::uint8_t>(expected),1);
    assert(mapped==expected);
    planner.writeHistoryResolved=[&](auto words,auto dest)->std::int64_t {
        copyRow(words,dest,0);
        mapped[20]=0x66; // Simulate a competing write during the callback.
        return 1;
    };
    assert(libre2_imp::stageHistoryBatch(planner,batch,mapped)==-1);
    expected[20]=0x66;
    assert(mapped==expected);
    std::puts("PASS: Libre 2 history slot and cursor publication, duplicate and rejected indices");
}
