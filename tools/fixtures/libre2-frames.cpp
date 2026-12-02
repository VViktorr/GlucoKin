#include <algorithm>
#include <bit>
#include <memory>
// Built by tools/test-libre2-processing.py: the production frame path from the JNI call down to
// the backend's verdict, with a scripted backend.
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <mutex>
#include <utility>
#include <vector>
#include <unistd.h>

#define HASP1 1
#define CHECK(c, ...) do { if(!(c)) { std::fprintf(stderr, __VA_ARGS__); std::fputc('\n', stderr); return 1; } } while(0)
#define JNIEXPORT
#define JNICALL
#define fromjava(x) x
#define LOGGER(...) ((void)0)
#define LOGAR(...) ((void)0)
#define LOGSTRING(...) ((void)0)
#define setthreadname(x) ((void)0)
#include "libre2_imp/ble_window_merger.hpp"
#define NORAWSTREAM
using jlong = int64_t; using jbyte = int8_t; using jlongArray = jlong *; using jint = int; using jintArray = jint *;
struct JNIEnv {
    bool ExceptionCheck() { return false; }
    int GetArrayLength(void *) { return 46; }
    int GetArrayLength(jlongArray) { return 2; }
    int GetArrayLength(jintArray) { return 45; }
    void GetIntArrayRegion(jintArray src, int pos, int count, jint *out) {
        for (int i = 0; i < count; ++i) out[i] = src[pos + i];
    }
    void SetLongArrayRegion(jlongArray out, int pos, int count, const jlong *values) {
        for (int i = 0; i < count; ++i) out[pos + i] = values[i];
    }
}; using jclass = void *; using jobject = void *; using jbyteArray = void *;
constexpr float convfactordL = 18.f;

static time_t clock_now;
#define time(x) clock_now

struct data_t { static void deleteex(data_t *d) { delete d; } };
static data_t *fromjbyteArray(JNIEnv *, jbyteArray) { return new data_t; }
template <class F> struct destruct { F f; ~destruct() { f(); } };
template <class F> destruct(F) -> destruct<F>;

struct jniHistory {};
struct GlucoseNow {
    int value, quality;
    int getValue() const { return value; }
    int getQuality() const { return quality; }
    int getId() const { return 1; }
    int trend() const { return 0; }
    float rate() const { return 0.f; }
};
struct AlgorithmResults {
    GlucoseNow now;
    jniHistory past;
    const GlucoseNow &currentglucose() const { return now; }
    const jniHistory &history() const { return past; }
};
static const AlgorithmResults *ALGDUP_VALUE = reinterpret_cast<const AlgorithmResults *>(1ul);
static const AlgorithmResults *ALGNO_VALUE = reinterpret_cast<const AlgorithmResults *>(2ul);

// What a saved state is worth, and which one the sensor directory holds now.
enum Saved { Missing, Incompatible, Usable };
static Saved disk = Usable;
static int loads;
constexpr int defaultscanstate = 4;
struct Directory {};
struct scanstate {
    Saved kind;
    explicit scanstate(int) : kind(Usable) {}
    explicit scanstate(Directory) : kind(disk) { ++loads; }
    bool good() const { return kind != Missing; }
    static scanstate *reload(Directory directory, const libre2_imp::BleWindowMerger *) {
        return new scanstate(directory);
    }
};
namespace libre2_imp {
static bool usable_state(scanstate *state, const data_t *, const BleWindowMerger *) { return state && state->kind == Usable; }
}
template <class B, class M, class... Ts> B *locknew(M &mu, Ts &&...args) {
    std::lock_guard<M> lock(mu);
    return new B(std::forward<Ts>(args)...);
}

struct Info { std::uint16_t warmup = 60, wearduration = 14 * 24 * 60; double pollinterval = 60; };
struct ScanData { uint32_t t = 0; int id = 0; };
struct SensorGlucoseData {
    ScanData latest;
    const ScanData *lastpoll() const { return latest.t ? &latest : nullptr; }
    std::mutex mutex;
    Info info;
    int polls = 0;
    int pollcount() const { return polls; }
    bool validPollIndex(int index) const { return index >= 0 && index < 100; }
    bool waiting = false;
    Info *getinfo() { return &info; }
    Directory getsensordir() const { return {}; }
    uint32_t getstarttime() const { return 100000; }
    int getWarmupSEC() const { return 60 * 60; }
    bool isDexcom() const { return false; }
    int generation=2;
    bool isLibre2() const { return true; }
    bool isAiDex() const { return false; }
    bool hasLibrePatchInfo() const { return true; }
    int getsensorgen() const { return generation; }
    bool savepoll(uint32_t time, int id, int, int, float) { latest = {time,id}; ++polls; return true; }
    static std::recursive_mutex &pollWriteMutex() {
        static std::recursive_mutex mutex;
        return mutex;
    }
    template <typename Writer>
    bool appendGen1Poll(int id, Writer write,const libre2_imp::BleWindowMerger &,bool updateInterval=false,double interval=0.0) {
        std::array<std::uint8_t,20> record{};
        if (!write(std::span<std::uint8_t>(record))) return false;
        uint32_t time;
        std::memcpy(&time,record.data(),sizeof(time));
        return savepoll(time,id,0,0,0);
    }
/* SENSOR_METHODS */
};
static std::pair<int, int> patchtimevalues(const data_t *) { return {60, 14 * 24 * 60}; }
struct timevalues { std::uint16_t warmup,wear; };
static bool planGen1PatchTiming(const data_t *,const libre2_imp::BleWindowMerger &,timevalues &timing) {
    timing={60,14*24*60};
    return true;
}
static void setGen1FrameError(SensorGlucoseData &history,uint32_t time,uint32_t code,
        const libre2_imp::BleWindowMerger *,bool pastWear=false,bool clear=false) {
    if (clear) history.clearSensorError();
    else {
        history.setSensorError(time,code);
        if (pastWear) history.replacesensor=true;
    }
}
static bool streamHistory() { return true; }
static int histories;
static bool addStreamHistory(const jniHistory &, time_t, int, SensorGlucoseData &, const libre2_imp::BleWindowMerger *) { ++histories; return true; }

struct libre2stream {
    SensorGlucoseData *hist;
    scanstate *state;
    int sensorindex = 0, startsincebase = 0;
    jbyte person = 0;
    libre2stream(SensorGlucoseData *h) : hist(h), state(new scanstate(Directory{})) {}
    ~libre2stream() { delete state; }
    const data_t *getident() const { return nullptr; }
    const data_t *getinfo() const { return nullptr; }
    void setstate(scanstate *next) { delete state; state = next; }
    const AlgorithmResults *processTooth(data_t *, scanstate *, uint32_t, bool &, bool, const int *, const libre2_imp::BleWindowMerger *);
};
enum Verdict { Refused, PastWear, NoValue, Reading };
static Verdict verdict;
static int backend_calls;
static bool backend_plaintext;
static int backend_first_sample;
static AlgorithmResults *processBlue(data_t *, jbyte, const data_t *, const data_t *, scanstate *, scanstate *,
        uint32_t, uint32_t, int, int, bool &pastWear, bool plaintext, const int *samples, const libre2_imp::BleWindowMerger *) {
    ++backend_calls;
    backend_plaintext = plaintext;
    backend_first_sample = samples ? samples[0] : -1;
    pastWear = verdict == PastWear;
    if(verdict == Refused || pastWear) return nullptr;
    return new AlgorithmResults{verdict == Reading ? GlucoseNow{100, 0} : GlucoseNow{0, 0x8000}, {}};
}

struct sensor { bool finished = false; bool reactivateFromData() { return true; } };
struct Sensors { sensor one; sensor *getsensor(int) { return &one; } } sensors_, *sensors = &sensors_;
struct Backup { enum { wakestream }; unsigned wakes=0; void wakebackup(int) { ++wakes; } void resensordata(int) {} } backup_, *backup = &backup_;
static unsigned checkpoints;
static bool savestate(libre2stream *, JNIEnv *, jobject) { ++checkpoints; return true; }
static unsigned managedPublicationCalls;
static void wakewithcurrent() {}
static jlong glucoseback(uint32_t, uint32_t value, float, SensorGlucoseData *) { return jlong(value) * 10; }

struct Gen1PublicationPlan { bool managed{},clearError{},reactivate{},notify{}; };
static jlong gen1GlucoseBack(uint32_t time,uint32_t value,float rate,SensorGlucoseData *history,
        const libre2_imp::BleWindowMerger &,const sensor &,Gen1PublicationPlan &) {
    ++managedPublicationCalls;
    // The fixture verifies dispatch to this boundary. Packing the publication
    // and selecting its notification plan are outside this stub.
    return glucoseback(time,value,rate,history);
}

static bool rejectSavePlan=false;
static bool rejectStatePlan=false;
static bool rejectTimingWrite=false;
static bool omitManagedHistoryWriter=false;
static bool forceDuplicate=false;
static bool complete=false;
static std::int16_t responseMask, responseDuplicate, responseMarker;


static libre2_imp::BleWindowMerger makeBleWindowMerger(JNIEnv *, jobject processor) {
    if (!processor) return {};
    libre2_imp::BleWindowMerger bridge=[](std::span<std::int16_t> words) {
        if (words.size()==13) {
            if (rejectStatePlan) return false;
            words[3]=words[0] ? 0 : (words[1] ? 2 : 1);
            words[4]=words[0] && std::uint16_t(words[2])<7*24*60;
            words[5]=1;
            return true;
        }
        if (words.size()==17) {
            if (rejectSavePlan) return false;
            const bool current=words[0] && !words[1];
            words[12]=current;
            const auto time = std::uint32_t(std::uint16_t(words[2])) |
                (std::uint32_t(std::uint16_t(words[3])) << 16);
            const auto start = std::uint32_t(std::uint16_t(words[4])) |
                (std::uint32_t(std::uint16_t(words[5])) << 16);
            const auto warmup = std::uint32_t(std::uint16_t(words[6])) |
                (std::uint32_t(std::uint16_t(words[7])) << 16);
            words[13]=!current && time >= start + warmup;
            words[14]=words[11] ? (current ? 1 : 2) : 0;
            words[15]=1;
            words[16]=1;
            return true;
        }

        if (words.size()==19 && complete) {
            words[2]=responseMask;
            words[3]=responseDuplicate;
            words[4]=responseMarker;
            return true;
        }
        if (words.size()!=44) return false;

        words[24]=words[4];
        words[25]=words[5];
        words[14]=1;
        words[15]=forceDuplicate ? 0 : 1;
        words[34]=1;
        return true;
    };
    bridge.writeRecord=[](auto words,auto destination) {
        if (destination.size()!=words.size_bytes() || (rejectTimingWrite && words.size()==2)) return false;
        std::memcpy(destination.data(),words.data(),destination.size());
        return true;
    };
    if (!omitManagedHistoryWriter) bridge.writeHistoryResolved=[](auto,auto)->std::int64_t { return -1; };
    return bridge;
}

/* FRAME_METHODS */

static jlong frame(libre2stream &s, Verdict v, jlongArray stats = nullptr, jbyteArray decoded = nullptr,
        jintArray samples = nullptr, bool hasProcessor = true, bool checkpointEnabled = false) {
    clock_now += 60;
    verdict = v;
    JNIEnv env;
    return processTooth(&env, nullptr, reinterpret_cast<jlong>(&s), &s, decoded, stats, samples,
        decoded && hasProcessor ? &s : nullptr, checkpointEnabled ? &s : nullptr);
}
static int kotlin_samples_are_forwarded() {
    clock_now = 100000 + 24 * 3600;
    disk = Usable;
    SensorGlucoseData h;
    libre2stream s(&h);
    int samples[45]{0x1234};
    frame(s, Refused, nullptr, samples, samples);
    CHECK(backend_plaintext && backend_first_sample == 0x1234, "decoded Gen1 samples not forwarded");
    auto previousCalls = backend_calls;
    frame(s, Refused, nullptr, nullptr, samples);
    CHECK(backend_calls == previousCalls, "partial Gen1 input fell back to the native decoder");
    frame(s, Refused, nullptr, samples, samples, false);
    CHECK(backend_calls == previousCalls, "missing Gen1 processor fell back to the native decoder");
    frame(s, Refused);
    CHECK(!backend_plaintext && backend_first_sample == -1, "raw frame used Gen1 samples");
    h.generation=1;
    previousCalls=backend_calls;
    CHECK(frame(s, Refused)==0 && backend_calls==previousCalls,
          "raw Gen1 frame entered the legacy decoder");
    omitManagedHistoryWriter=true;
    const auto rejected=frame(s, Refused, nullptr, samples, samples);
    omitManagedHistoryWriter=false;
    CHECK(rejected==0 && backend_calls==previousCalls,
          "Gen1 frame without the history writer entered the decoder");
    frame(s, Refused, nullptr, samples, samples);
    CHECK(backend_calls==previousCalls+1 && backend_plaintext,
          "complete managed Gen1 frame was rejected");
    return 0;
}
static int refused_frames() {
    // A frame the backend refuses says nothing about the sensor, in the warm-up or after it.
    for(time_t start: {100000 + 10 * 60, 100000 + 24 * 3600}) {
        clock_now = start;
        disk = Usable;
        SensorGlucoseData h;
        libre2stream s(&h);
        for(int i = 0; i < 30; ++i) {
            CHECK(!frame(s, Refused), "a refused frame gave a reading");
            CHECK(!h.hasSensorError(clock_now) && !h.replacesensor, "refused frame %d counted as a sensor error", i + 1);
        }
    }
    // It does not end an error the sensor reported either, and a reading does.
    clock_now = 100000 + 24 * 3600;
    SensorGlucoseData h;
    libre2stream s(&h);
    for(int i = 0; i < 2; ++i) {
        const scanstate *before = s.state;
        frame(s, NoValue);
        CHECK(s.state != before, "a frame without a value lost the state it advanced");
    }
    CHECK(!h.hasSensorError(clock_now), "error shown after two frames without a value");
    const scanstate *kept = s.state;
    frame(s, Refused);
    CHECK(s.state == kept, "a refused frame replaced the state");
    CHECK(!h.hasSensorError(clock_now), "a refused frame counted as the third");
    frame(s, NoValue);
    CHECK(h.hasSensorError(clock_now), "error not shown after three frames without a value");
    frame(s, Refused);
    CHECK(h.hasSensorError(clock_now), "a refused frame cleared the error");
    CHECK(frame(s, Reading) == 1000 && !h.hasSensorError(clock_now), "a reading did not clear the error");
    // Frames without a value in the warm-up count toward nothing but keep their history.
    clock_now = 100000 + 10 * 60;
    SensorGlucoseData young;
    libre2stream w(&young);
    histories = 0;
    for(int i = 0; i < 20; ++i) frame(w, NoValue);
    CHECK(!young.hasSensorError(clock_now) && histories == 20, "warm-up gaps counted, or lost their history");
    return 0;
}
static int unusable_state() {
    // The frames wait for a scan without a sensor error. The first one after the scan reads from
    // the state it saved: the running stream needs no restart.
    for(Saved bad: {Missing, Incompatible}) {
        clock_now = 100000 + 24 * 3600;
        disk = bad;
        SensorGlucoseData h;
        libre2stream s(&h);
        backend_calls = 0;
        for(int i = 0; i < 15; ++i) {
            CHECK(!frame(s, Reading), "a frame was read without a usable state");
            CHECK(!h.hasSensorError(clock_now) && !h.replacesensor, "a state we cannot use counted as a sensor error");
            CHECK(h.isScanNeeded(clock_now), "no scan asked for");
        }
        // Frames that stopped arriving are a lost link, which a scan does not bring back.
        CHECK(!h.isScanNeeded(clock_now + 600), "a scan asked for without frames");
        CHECK(!backend_calls, "an unusable state reached the backend");
        disk = Usable;
        CHECK(frame(s, Reading) == 1000 && h.polls == 1, "the frame after the scan gave no reading");
        CHECK(!h.isScanNeeded(clock_now), "a scan still asked for after a reading");
        loads = 0;
        CHECK(frame(s, Reading) == 1000 && !loads, "a usable state was loaded again");
    }
    return 0;
}
static int past_wear() {
    clock_now = 100000 + 15 * 24 * 3600;
    disk = Usable;
    SensorGlucoseData h;
    libre2stream s(&h);
    for(int i = 0; i < 3; ++i) {
        CHECK(!h.hasSensorError(clock_now), "replace hint after %d frames", i);
        CHECK(!frame(s, PastWear), "a frame past the wear gave a reading");
    }
    CHECK(h.hasSensorError(clock_now) && h.replacesensor, "no replace hint for a sensor past its wear");
    CHECK(!h.isScanNeeded(clock_now), "a scan asked for a sensor past its wear");
    return 0;
}
static int frame_statistics() {
    clock_now = 100000 + 2 * 3600;
    disk = Usable;
    SensorGlucoseData h;
    libre2stream s(&h);
    jlong stats[2] = {-1, -1};
    CHECK(frame(s, Reading, stats) > 1 && stats[0] == 0 && stats[1] == 1,
          "first live frame did not report its saved history");
    const auto previous = clock_now;
    CHECK(!backend_plaintext, "legacy frame must use the native decrypt path");
    int samples[45]{};
    CHECK(frame(s, NoValue, stats, &s, samples) == 0 && backend_plaintext &&
          stats[0] == previous && stats[1] == 1,
          "history-only frame did not report the saved row and previous live timestamp");
    CHECK(frame(s, Refused, stats) == 0 && stats[0] == previous && stats[1] == 0,
          "refused frame reported history or changed the previous live timestamp");
    return 0;
}
static int completion_failure_preserves_committed_frame() {
    clock_now = 100000 + 2 * 3600;
    disk = Usable;
    SensorGlucoseData h;
    libre2stream s(&h);
    const auto *previous=s.state;
    const auto wakes=backup->wakes;
    int samples[45]{};
    CHECK(frame(s, Reading, nullptr, &s, samples)==0, "failed Kotlin completion published a reading");
    CHECK(h.pollcount()==1 && s.state!=previous && backup->wakes==wakes+1,
          "failed Kotlin completion lost the committed reading, matching state or backup notification");
    return 0;
}
static int save_plan_failure_keeps_previous_state() {
    clock_now = 100000 + 2 * 3600;
    disk = Usable;
    SensorGlucoseData h;
    libre2stream s(&h);
    const auto *previous=s.state;
    const auto savedHistories=histories;
    int samples[45]{};
    rejectSavePlan=true;
    const auto result=frame(s, Reading, nullptr, &s, samples);
    rejectSavePlan=false;
    CHECK(result==0 && h.pollcount()==0 && s.state==previous && histories==savedHistories,
          "a refused Kotlin save plan changed the poll, history or saved state");
    return 0;
}
static int state_plan_failure_does_not_request_nfc() {
    clock_now = 100000 + 2 * 3600;
    disk = Usable;
    SensorGlucoseData h;
    libre2stream s(&h);
    const auto *previous=s.state;
    const auto calls=backend_calls;
    int samples[45]{};
    rejectStatePlan=true;
    const auto result=frame(s, Reading, nullptr, &s, samples);
    rejectStatePlan=false;
    CHECK(result==0 && s.state==previous && !h.awaitsScan && backend_calls==calls,
          "a refused Kotlin state plan ran the decoder or changed NFC recovery");
    return 0;
}
static int rejected_timing_write_preserves_sensor_metadata() {
    clock_now = 100000 + 2 * 3600;
    disk = Usable;
    SensorGlucoseData h;
    h.info.wearduration=1;
    libre2stream s(&h);
    const auto calls=backend_calls;
    int samples[45]{};
    rejectTimingWrite=true;
    const auto result=frame(s, Reading, nullptr, &s, samples);
    rejectTimingWrite=false;
    CHECK(result==0 && h.info.wearduration==1 && backend_calls==calls,
          "rejected Kotlin timing write changed timing or ran the decoder");
    return 0;
}
static int staged_scalar_writes_are_atomic_on_rejection() {
    libre2_imp::BleWindowMerger bridge;
    uint8_t wear=29;
    int32_t main=-1;
    bridge.writeRecord=[](auto,auto dest) {
        std::fill(dest.begin(),dest.end(),0xff);
        return false;
    };
    CHECK(!libre2_imp::writeManagedRecordIndex(bridge,wear,uint8_t(31)) && wear==29,
          "failed scalar writer modified published wear");
    CHECK(!libre2_imp::writeManagedRecordIndex(bridge,main,int32_t(2)) && main==-1,
          "failed scalar writer modified main sensor");
    bridge.writeRecord=[](auto,auto dest) {
        std::fill(dest.begin(),dest.end(),0);
        return true;
    };
    CHECK(!libre2_imp::writeManagedRecordIndex(bridge,wear,uint8_t(31)) && wear==29,
          "wrong scalar output was accepted");
    bridge.writeRecord=[](auto words,auto dest) {
        for (size_t i=0;i<dest.size();++i)
            dest[i]=uint8_t(uint16_t(words[i/2])>>(8*(i%2)));
        return true;
    };
    CHECK(libre2_imp::writeManagedRecordIndex(bridge,wear,uint8_t(31)) && wear==31,
          "valid wear write refused");
    CHECK(libre2_imp::writeManagedRecordIndex(bridge,main,int32_t(2)) && main==2,
          "valid main selection refused");
    return 0;
}
static int staged_timing_and_record_writes_reject_bad_bytes() {
    libre2_imp::BleWindowMerger bridge;
    struct Timing { uint16_t warmup=30, wear=10080; } timing;
    const auto untouched=timing;
    bridge.writeRecord=[](auto,auto dest) {
        std::fill(dest.begin(),dest.end(),0xff);
        return false;
    };
    CHECK(!libre2_imp::writeManagedPatchTiming(bridge,timing.warmup,timing.wear,60,20160) &&
          timing.warmup==untouched.warmup && timing.wear==untouched.wear,
          "partial timing write escaped staging");
    bridge.writeRecord=[](auto,auto dest) {
        std::fill(dest.begin(),dest.end(),0);
        return true;
    };
    CHECK(!libre2_imp::writeManagedPatchTiming(bridge,timing.warmup,timing.wear,60,20160) &&
          timing.warmup==untouched.warmup && timing.wear==untouched.wear,
          "incorrect timing result escaped staging");
    bridge.writeRecord=[](auto words,auto dest) {
        if (words.size_bytes()!=dest.size()) return false;
        std::memcpy(dest.data(),words.data(),dest.size());
        return true;
    };
    CHECK(libre2_imp::writeManagedPatchTiming(bridge,timing.warmup,timing.wear,60,20160) &&
          timing.warmup==60 && timing.wear==20160, "valid timing was refused");
    const std::array<int16_t,10> words{1,2,3,4,5,6,7,8,9,10};
    std::array<uint8_t,20> record{};
    CHECK(libre2_imp::stageRecordWords(bridge,words,record), "valid scan record refused");
    CHECK(!libre2_imp::stageRecordWords(bridge,words,std::span(record).first(16)),
          "mismatched row size was accepted");
    return 0;
}
// Wire bits from Libre2Gen1StreamHistory.planFrameCompletion. Kotlin emits
// retain + publish, plus checkpoint when available. The native bridge also
// permits an explicit backup wake; the synthetic matrix covers that extension.
constexpr int completionRetain = 1 << 0;
constexpr int completionWake = 1 << 1;
constexpr int completionCheckpoint = 1 << 2;
constexpr int completionPublish = 1 << 3;
constexpr int acceptedCompletion = 1;
constexpr int newReading = 0;
constexpr int liveCompletion = completionRetain | completionPublish;

enum class CompletionOutcome { refused, duplicate, historyOnly, current };

static int check_managed_completion(CompletionOutcome outcome, bool checkpointEnabled,
        bool bridgeReturns, int marker, int duplicateFlag, int mask) {
    complete=bridgeReturns;
    SensorGlucoseData history;
    history.generation=1;
    libre2stream stream(&history);
    const auto *old = stream.state;
    const auto priorWakes=backup->wakes;
    const auto priorPublications=managedPublicationCalls;
    const auto priorCheckpoints=checkpoints;
    const auto priorHistory=histories;
    int samples[45]{};
    forceDuplicate=(outcome==CompletionOutcome::duplicate);
    responseMask=mask;
    responseDuplicate=duplicateFlag;
    responseMarker=marker;
    const auto verdict=forceDuplicate ? Reading :
        outcome==CompletionOutcome::historyOnly ? NoValue : outcome==CompletionOutcome::current ? Reading : Refused;
    const auto result=frame(stream,verdict,nullptr,&stream,samples,true,checkpointEnabled);
    const bool live=outcome==CompletionOutcome::current;
    const bool historyOnly=outcome==CompletionOutcome::historyOnly;
    const bool checkpointResponse = (mask & completionCheckpoint) != 0;
    const int withoutWake = mask & ~completionWake;
    const bool liveMask = withoutWake == liveCompletion ||
        (checkpointEnabled && withoutWake == (liveCompletion | completionCheckpoint));
    const bool approved = live && bridgeReturns && marker == acceptedCompletion &&
        duplicateFlag == newReading && liveMask;
    CHECK(result==(approved ? 1000 : outcome==CompletionOutcome::duplicate ? 1 : 0),"unexpected publication for outcome %d, mask %d",int(outcome),mask);
    CHECK((stream.state!=old)==(live || historyOnly),"saved state mismatch, outcome %d",int(outcome));
    CHECK(history.pollcount()==int(live),"poll count mismatch, outcome %d",int(outcome));
    CHECK(histories-priorHistory==int(live || historyOnly),"history count mismatch, outcome %d",int(outcome));
    CHECK(managedPublicationCalls-priorPublications==unsigned(approved),"publication dispatch mismatch, outcome %d",int(outcome));
    CHECK(checkpoints-priorCheckpoints==unsigned(approved && checkpointResponse),"checkpoint mismatch, outcome %d",int(outcome));
    const auto expectedWakes=unsigned(live || historyOnly)+unsigned(approved && (mask & completionWake));
    CHECK(backup->wakes-priorWakes==expectedWakes,"backup mismatch, outcome %d, mask %d",int(outcome),mask);
    return 0;
}

static int managed_completion_matrix() {
    clock_now = 100000 + 2 * 3600;
    disk = Usable;
    unsigned cases = 0;
    for (const auto outcome : {CompletionOutcome::refused, CompletionOutcome::duplicate,
            CompletionOutcome::historyOnly, CompletionOutcome::current}) {
        for (const bool checkpointEnabled : {false,true}) {
            for (const bool bridgeReturns : {false,true}) {
                for (const int marker : {0,1,2}) {
                    for (const int duplicateFlag : {-1,0,1,2}) {
                        for (const int mask : {-1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16}) {
                            if (check_managed_completion(outcome, checkpointEnabled, bridgeReturns,
                                    marker, duplicateFlag, mask)) return 1;
                            ++cases;
                        }
                    }
                }
            }
        }
    }
    complete=false;
    forceDuplicate=false;
    std::printf("PASS: %u Gen1 BLE native completion cases\n",cases);
    return 0;
}

static int managed_error_recovers_on_a_current_frame() {
    clock_now = 100000 + 2 * 3600;
    disk = Usable;
    SensorGlucoseData history;
    history.generation=1;
    libre2stream stream(&history);
    int samples[45]{};
    // Script a post-warmup history-only frame plan, followed by a current one.
    complete=true;
    responseMarker=acceptedCompletion;
    responseDuplicate=newReading;
    responseMask=completionRetain | completionWake;
    for (int i=0; i<3; ++i) {
        CHECK(frame(stream,NoValue,nullptr,&stream,samples)==0,"history-only frame reported a current reading");
        CHECK(history.hasSensorError(clock_now)==(i==2),"wrong error episode state at frame %d",i+1);
    }
    responseMask=liveCompletion;
    CHECK(frame(stream,Reading,nullptr,&stream,samples)==1000,"current frame did not enter publication");
    CHECK(!history.hasSensorError(clock_now),"current frame did not clear the error episode");
    complete=false;
    return 0;
}

int main() {
    if (managed_completion_matrix() || managed_error_recovers_on_a_current_frame()) return 1;
    if (staged_timing_and_record_writes_reject_bad_bytes() || staged_scalar_writes_are_atomic_on_rejection() || kotlin_samples_are_forwarded() || completion_failure_preserves_committed_frame() || save_plan_failure_keeps_previous_state() || state_plan_failure_does_not_request_nfc() || rejected_timing_write_preserves_sensor_metadata()) return 1;
    if(refused_frames() || unusable_state() || past_wear() || frame_statistics()) return 1;
    std::puts("PASS: Libre 2 refused frames, state rebuilt under a running stream, frames past the wear");
}
