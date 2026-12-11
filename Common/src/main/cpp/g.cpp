
#define setthreadname(buf) prctl(PR_SET_NAME, buf, 0, 0, 0)
/*#ifndef NOLOG
#define TESTGEN2 1
#endif       */
/*      This file is part of Juggluco, an Android app to receive and display */
/*      glucose values from Freestyle Libre 2 and 3 sensors. */
/*                                                                                   */
/*      Copyright (C) 2021 Jaap Korthals Altes <jaapkorthalsaltes@gmail.com> */
/*                                                                                   */
/*      Juggluco is free software: you can redistribute it and/or modify */
/*      it under the terms of the GNU General Public License as published */
/*      by the Free Software Foundation, either version 3 of the License, or */
/*      (at your option) any later version. */
/*                                                                                   */
/*      Juggluco is distributed in the hope that it will be useful, but */
/*      WITHOUT ANY WARRANTY; without even the implied warranty of */
/*      MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. */
/*      See the GNU General Public License for more details. */
/*                                                                                   */
/*      You should have received a copy of the GNU General Public License */
/*      along with Juggluco. If not, see <https://www.gnu.org/licenses/>. */
/*                                                                                   */
/*      Fri Jan 27 12:35:35 CET 2023 */

//
// Created by jka on 27-11-20.
//
#include <algorithm>
#include "healthconnectbackfill.hpp"
#include <cmath>
#include <cinttypes>
#include <future>
#include <jni.h>
#include <map>
#include <signal.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string>
#include <sys/prctl.h>
#include <sys/types.h>
#include <sys/uio.h>
#include <sys/wait.h>
#include <thread>
#include <tuple>
#include <unistd.h>
#include <vector>
extern "C" {
typedef void (*sighandler_t)(int);

sighandler_t bsd_signal(int signum, sighandler_t handler);
};
#define asignal signal
// #include <sys/syscall.h>
// #undef NOLOG
#include "fromjava.h"
#include "inout.hpp"
#include "libre2.hpp"
#include "libre2_imp/backend.hpp"
#include "libre2_imp/processing/patch_profile.hpp"
#include "logs.hpp"
#include "serial.hpp"
#include "streamdata.hpp"

#include "datbackup.hpp"
#include "error_codes.h"
#include "exchangetrend.hpp"
#include "settings/settings.hpp"

// extern string getstatus(JNIEnv *env, jobject thiz, const char *serial,time_t
// start,time_t lastread,time_t nu,bool endedearly) ;
void testserial(JNIEnv *env, jobject thiz);
#ifdef NDEBUG
#define EXTRA 50
#else
#define EXTRA 20
#endif
bool setbluetoothon = false;
extern void setusedsensors();
#include "debugclone.hpp"
extern int timestr(char *buf, time_t tim);
extern lastscan_t scantoshow;
// JNIEXPORT void JNICALL Java_tk_glucodata_Glucose_nfcdata(JNIEnv *env, jobject
// thiz, jbyteArray uid, jbyteArray info,jbyteArray data) { JNIEXPORT int
// JNICALL Java_tk_glucodata_Natives_nfcdata(JNIEnv *env, jclass thiz,
// jbyteArray uid, jbyteArray info,jbyteArray data) {
#if defined(SCANLOG) //|| defined(__arm__)

class scanlogger {
  int senslen;
  char buf[1024];
  const scandata *datptr;
  unsigned long issame;
  static constexpr const char rawin[]{"rawin.dat"};

public:
  void firstdata(const std::string_view sensordir, const scandata *datptr) {
    this->datptr = datptr;
    senslen = sensordir.length();
    //        buf=new char[senslen+30+EXTRA];
    time_t tim = datptr->gettime();
    memcpy(buf, sensordir.data(), senslen);
    buf[senslen++] = '/';
    senslen += timestr(buf + senslen, tim);
    mkdir(buf, 0700);
    buf[senslen++] = '/';
    memcpy(buf + senslen, rawin, sizeof(rawin));
    issame = *reinterpret_cast<unsigned long *>(datptr->data->data());
    writeall(buf, datptr->data->data(), datptr->data->size());
    const char infostr[]{"info.dat"};
    memcpy(buf + senslen, infostr, sizeof(infostr));
    writeall(buf, datptr->info->data(), datptr->info->size());
  }
  void lastdata() {
    const char raw[]{"raw.dat"};
    if (issame != *reinterpret_cast<unsigned long *>(datptr->data->data())) {
      memcpy(buf + senslen, raw, sizeof(raw));
      writeall(buf, datptr->data->data(), datptr->data->size());
    } else {
      buf[senslen] = '\0';
      int dir = open(buf, O_DIRECTORY | O_PATH);
      if (dir > 0) {
        if (renameat(dir, rawin, dir, raw) != 0) {
          lerror("renameat rawin.dat raw.dat");
        }
        close(dir);
      } else
        lerror(buf);
    }
    //       delete[] buf;
  }
};
#if defined(SCANLOG)
inline constexpr const static bool logscan = true;
#else
bool logscan = false;
#endif
#else

class scanlogger {
public:
  void firstdata(const std::string_view sensordir, const scandata *datptr) {}
  void lastdata() {}
};
#define logscan false
#endif
#ifdef LOGSCANRESULT
void AlgorithmResults::showresults(FILE *stream, scandata *dat) const {
  time_t nutime = dat->gettime();
  int nuid = glu->id;
  fprintf(stream, "History:\n");
  constexpr const int maxtim = 17;
  char buf[maxtim];
  jint len = hist->size();
  int uselen = std::min(history::num, len);
  for (int i = 0; i < uselen; i++) {
    const GlucoseValue *g = (*hist)[i];
    int gv = g->value;
    int id = g->id;
    time_t was = nutime - (nuid - id) * 60;
    uint16_t raw = dat->gethistoryglucose(i);

    showtime(&was, buf);
    fprintf(stream, "Glucose %d\t%.1f\t(%d\t%.1f)\t%d\t%d\t%s\n", gv,
            gv / convfactordL, (int)roundf(raw / 10.0), raw / 180.0, id,
            g->dataQuality, buf);
  }
  showtime(&nutime, buf);
  fputc('\n', stream);
  for (int i = 0; i < trend::num; i++) {
    uint16_t raw = dat->gettrendglucose(i);
    fprintf(stream, "%.1f ", raw / 180.0);
  }
  fprintf(stream, "\n%s Nu Glucose %.1f %s %f %d %d\n", buf,
          (float)glu->value / convfactordL, glu->trendstr(), glu->rate(), nuid,
          glu->dataQuality);
  fflush(stream);
}
static void logscanresult(const AlgorithmResults *alg) {
  extern pathconcat logbasedir;
  static pathconcat logfile(logbasedir, "uit.txt");
  if (mkdir(logbasedir.data(), 0700) && errno != EEXIST) {
    LOGGER("mkdir(%s) failed\n", logbasedir.data());
  } else {
    FILE *fp = fopen(logfile.data(), "a");
    alg->showresults(fp, datptr);
    fclose(fp);
  }
}
#else
#define logscanresult(alg)
#endif
pid_t nfcdatatid = 0;
thread_local jmp_buf jumpenv;
thread_local bool jumpenvset = false;
void usr2handler(int get) {
  int tid = syscall(SYS_gettid);
  LOGGER("handler: %d\n", tid);
  if (jumpenvset) {
    asignal(get, SIG_IGN);
    longjmp(jumpenv, tid);
  }
  LOGSTRING("no jump\n");
}

constexpr const int usesig = SIGUSR2;
void alarmhandler(int sig) {
#ifndef NOLOG
  pid_t tid = syscall(SYS_gettid);
  LOGGER("Alarm %d\n", tid);
#endif
  if (nfcdatatid != 0) {
    asignal(SIGALRM, SIG_IGN);
    pid_t grid = syscall(SYS_getpid);
    if (tgkill(grid, nfcdatatid, usesig))
      lerror("tgkill");
  }
}
// s/setthreadname(\([^);
extern void setstreaming(SensorGlucoseData *hist);
extern void wakeaftermin(const int waitmin);
// Added to a status without glucose (warm-up, reading error): the scan saved a rebuilt state,
// and no BLE stream exists for the sensor yet, so restart Bluetooth. ScanNfcV strips it.
constexpr const int restartBleFlag = 0x40 << 16;
enum class NfcStatusKind : std::int16_t { initialized, warmup, noValue, live };

static jint nfcStatus(NfcStatusKind kind,int age,int glucose,bool enable,bool rebuilt,bool finished) {
  switch(kind) {
    case NfcStatusKind::initialized:
      return (age<60 ? (5<<16 | (60-age)<<24) : 7<<16) | (enable ? 0x80<<16 : 0);
    case NfcStatusKind::warmup:
      return (5<<16 | (60-age)<<24) | (enable ? 0x80<<16 : rebuilt ? restartBleFlag : 0);
    case NfcStatusKind::noValue:
      return (6<<16) | (rebuilt ? restartBleFlag : 0);
    case NfcStatusKind::live:
      return glucose | ((enable || finished) ? 8<<16 : rebuilt ? 9<<16 : 0);
  }
  return 2<<16;
}
extern void initializeLibre2StreamHistory(SensorGlucoseData &,
    const libre2_imp::BleWindowMerger *,bool);
static libre2_imp::BleWindowMerger makeBleWindowMerger(JNIEnv *env, jobject merger);
bool writeGen1File(JNIEnv *env, jobject checkpoint, std::string_view path,
                                const void *state, std::size_t size);
static NfcRawHistory::Result writeGen1RawHistory(JNIEnv *env, jobject writer, const std::string &path,
                                               const std::vector<NfcRawSample> &rows) {
  const auto type = env->GetObjectClass(writer);
  const auto apply = type ? env->GetMethodID(type, "apply", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;") : nullptr;
  if (type) env->DeleteLocalRef(type);
  const auto copy = [env](const void *data, std::size_t size) -> jbyteArray {
    if (env->ExceptionCheck()) return nullptr;
    const auto bytes = env->NewByteArray(static_cast<jsize>(size));
    if (bytes && size) env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(size), static_cast<const jbyte *>(data));
    return bytes;
  };
  jbyteArray filename = apply ? copy(path.data(), path.size()) : nullptr;
  jbyteArray samples = filename ? copy(rows.data(), rows.size() * sizeof(NfcRawSample)) : nullptr;
  auto result = samples && !env->ExceptionCheck() ?
      static_cast<jintArray>(env->CallObjectMethod(writer, apply, filename, samples)) : nullptr;
  jint counts[3]{};
  if (result && !env->ExceptionCheck() && env->GetArrayLength(result)==3) env->GetIntArrayRegion(result,0,3,counts);
  if (result) env->DeleteLocalRef(result);
  if (samples) env->DeleteLocalRef(samples);
  if (filename) env->DeleteLocalRef(filename);
  if (env->ExceptionCheck()) {
    env->ExceptionClear();
    return {};
  }
  return {static_cast<std::size_t>(std::max(0,counts[0])),static_cast<std::size_t>(std::max(0,counts[1])),counts[2]==1};
}

bool writeGen1Info(JNIEnv *env,jclass codec,std::string_view path,const void *record,
        std::size_t size,std::span<const std::int32_t> fields) {
  const auto write=env->GetStaticMethodID(codec,"writeInfoRecord","([B[B[I)Z");
  if (!write) {
    if (env->ExceptionCheck()) env->ExceptionClear();
    return false;
  }
  const auto name=env->NewByteArray(path.size());
  const auto bytes=env->ExceptionCheck() ? nullptr : env->NewByteArray(size);
  const auto metadata=env->ExceptionCheck() ? nullptr : env->NewIntArray(fields.size());
  const destruct locals([&] {
    env->DeleteLocalRef(name);
    env->DeleteLocalRef(bytes);
    env->DeleteLocalRef(metadata);
  });
  if (name && bytes && metadata && !env->ExceptionCheck()) {
    env->SetByteArrayRegion(name,0,path.size(),reinterpret_cast<const jbyte *>(path.data()));
    if (!env->ExceptionCheck()) env->SetByteArrayRegion(bytes,0,size,static_cast<const jbyte *>(record));
    if (!env->ExceptionCheck() && !fields.empty()) env->SetIntArrayRegion(metadata,0,fields.size(),fields.data());
    if (!env->ExceptionCheck()) {
      const bool saved=env->CallStaticBooleanMethod(codec,write,name,bytes,metadata);
      if (!env->ExceptionCheck()) return saved;
    }
  }
  if (env->ExceptionCheck()) env->ExceptionClear();
  return false;
}

static jint processNfcData(JNIEnv *env, jbyteArray uid, jbyteArray info,
                           jbyteArray data, jbyteArray decodedFram, jshortArray records,
                           jfloatArray divisors, jobject processor, jobject checkpoint, jobject rawHistoryWriter,jclass infoWriter,bool managedGen1);

extern "C" JNIEXPORT jint JNICALL fromjava(nfcdata)(JNIEnv *env, jclass thiz,
                                                    jbyteArray uid,
                                                    jbyteArray info,
                                                    jbyteArray data) {
  return processNfcData(env, uid, info, data, nullptr, nullptr, nullptr, nullptr, nullptr, nullptr,nullptr,false);
}

extern "C" JNIEXPORT jint JNICALL fromjava(nfcdataGen1)(
    JNIEnv *env, jclass, jbyteArray uid, jbyteArray info, jbyteArray rawFram,
    jbyteArray decodedFram, jshortArray records, jfloatArray divisors, jobject processor, jobject checkpoint, jobject rawHistoryWriter,jclass infoWriter) {
  return processNfcData(env, uid, info, rawFram, decodedFram, records, divisors, processor, checkpoint, rawHistoryWriter,infoWriter,true);
}

static jint processNfcData(JNIEnv *env, jbyteArray uid, jbyteArray info,
                           jbyteArray data, jbyteArray decodedFram, jshortArray records, jfloatArray divisors, jobject processor, jobject checkpoint, jobject rawHistoryWriter,jclass infoWriter,bool managedGen1) {
  // Reject a mismatched Gen1 dispatch before opening or modifying its directory.
  if (info && env->GetArrayLength(info)==6) {
    jbyte type=0;
    env->GetByteArrayRegion(info,2,1,&type);
    if (env->ExceptionCheck()) return 2 << 16;
    if ((libre2_processing::libre_security_generation(std::uint8_t(type))==1)!=managedGen1)
      return 2 << 16;
  }
  const auto callback = makeBleWindowMerger(env, processor);
  if (managedGen1 && (!callback || !callback.writeRecord || !callback.writeHistoryResolved || !checkpoint ||
          !rawHistoryWriter || !infoWriter || !uid || env->GetArrayLength(uid)!=8 ||
          !info || env->GetArrayLength(info)!=6 || !data || env->GetArrayLength(data)!=344 ||
          (decodedFram && env->GetArrayLength(decodedFram)!=344) ||
          (records && env->GetArrayLength(records)!=258) ||
          (divisors && (env->GetArrayLength(divisors)<=0 || env->GetArrayLength(divisors)>1501)))) {
    return 2 << 16;
  }
  nfcdatatid = syscall(SYS_gettid);
  LOGGER("nfcdata %d\n", nfcdatatid);
  setthreadname("NFC");
  destruct dest([]() {
    nfcdatatid = 0;
    asignal(SIGALRM, SIG_IGN);
    asignal(usesig, SIG_IGN);
  });
  asignal(usesig, usr2handler);
  asignal(SIGALRM, alarmhandler);
  static const int waitsig = 60;
  alarm(waitsig);
  if (setjmp(jumpenv) == nfcdatatid) {
    LOGSTRING("after jump");
    return 12 << 16;
  }
  jumpenvset = true;

  LOGSTRING("voor Abbott:Abbott\n");
  time_t tim = time(nullptr);
  std::unique_ptr<scandata> unidatptr(new scandata(env, info, data, tim));
  scandata *datptr = unidatptr.get();
  const data_t *plain = decodedFram ? fromjbyteArray(env, decodedFram) : nullptr;
  destruct freePlain([plain] { if (plain) data_t::deleteex(plain); });
  datptr->decodedFram = plain;
  jshort decodedRecords[258];
  if (plain && records && env->GetArrayLength(records) == 258) {
    env->GetShortArrayRegion(records, 0, 258, decodedRecords);
    if (env->ExceptionCheck()) return 2 << 16;
    datptr->gen1NfcRecords = decodedRecords;
  }
  std::array<jfloat, 1501> decodedDivisors;
  if (datptr->gen1NfcRecords && divisors) {
    const auto count = env->GetArrayLength(divisors);
    if (count > 0 && count <= static_cast<jsize>(decodedDivisors.size())) {
      env->GetFloatArrayRegion(divisors, 0, count, decodedDivisors.data());
      if (env->ExceptionCheck()) return 2 << 16;
      datptr->gen1NfcDivisors = {decodedDivisors.data(), static_cast<std::size_t>(count)};
    }
  }
  libre2_imp::BleWindowMerger numericProcessor;
  if (managedGen1) {
    numericProcessor = [&callback](std::span<std::int16_t> words) {
      sigset_t blocked, previous;
      sigemptyset(&blocked);
      sigaddset(&blocked, usesig);
      // The NFC timeout uses longjmp. Defer its signal until the Java call has returned.
      if (pthread_sigmask(SIG_BLOCK, &blocked, &previous)) return false;
      const bool succeeded = callback(words);
      pthread_sigmask(SIG_SETMASK, &previous, nullptr);
      return succeeded;
    };
    if (callback.writeRecord) {
      numericProcessor.writeRecord = [&callback](std::span<const std::int16_t> words,std::span<std::uint8_t> destination) {
        sigset_t blocked, previous;
        sigemptyset(&blocked);
        sigaddset(&blocked,usesig);
        if (pthread_sigmask(SIG_BLOCK,&blocked,&previous)) return false;
        const bool saved=callback.writeRecord(words,destination);
        pthread_sigmask(SIG_SETMASK,&previous,nullptr);
        return saved;
      };
    }
    numericProcessor.writeHistoryResolved = [&callback](std::span<const std::int16_t> words,
        std::span<std::uint8_t> destination) -> std::int64_t {
      sigset_t blocked, previous;
      sigemptyset(&blocked);
      sigaddset(&blocked,usesig);
      if (pthread_sigmask(SIG_BLOCK,&blocked,&previous)) return -1;
      const auto written=callback.writeHistoryResolved(words,destination);
      pthread_sigmask(SIG_SETMASK,&previous,nullptr);
      return written;
    };
    datptr->gen1NfcProcessor = &numericProcessor;
  }
  sigset_t stateBlocked, statePrevious;
  sigemptyset(&stateBlocked);
  sigaddset(&stateBlocked, usesig);
  // The checkpoint reader holds the sensor mutex. Defer longjmp until that lock is released.
  const bool blockedStateLoad=datptr->gen1NfcProcessor &&
      pthread_sigmask(SIG_BLOCK, &stateBlocked, &statePrevious)==0;
  if (managedGen1 && !blockedStateLoad) return 2 << 16;
  Abbott ab(env, sensorbasedir, uid, datptr->info,datptr->gen1NfcProcessor);
  if (blockedStateLoad) pthread_sigmask(SIG_SETMASK, &statePrevious, nullptr);
  LOGSTRING("Na Abbott:Abbott\n");
  if (ab.error()) {
    LOGSTRING("Error in Abbott::Abbott\n");
    return 11 << 16;
  }

  /*
      timevalues times= patchtimevalues(datptr->info) ;
      if(times.wear>0) {
          LOGGER("warmup=%d,wear=%d\n",times.warmup,times.wear);
          } */

  scanlogger logs;
#ifdef SCANLOG
  if (logscan) {
    logs.firstdata(ab.getsensordir(), datptr);
  }
#endif
  std::function<bool(std::string_view, std::span<const unsigned char>, SensorGlucoseData &)> publishCheckpoint;
  if (managedGen1) {
    publishCheckpoint = [env, checkpoint](std::string_view filename, std::span<const unsigned char> state,
                                              SensorGlucoseData &history) {
      sigset_t blocked, previous;
      sigemptyset(&blocked);
      sigaddset(&blocked, usesig);
      if (pthread_sigmask(SIG_BLOCK, &blocked, &previous)) return false;
      bool saved;
      {
        std::lock_guard<std::mutex> lock(history.mutex);
        // Kotlin publishes the link and retires the previous Gen1 checkpoint.
        saved = writeGen1File(env, checkpoint, filename, state.data(), state.size());
      }
      pthread_sigmask(SIG_SETMASK, &previous, nullptr);
      return saved;
    };
    datptr->gen1NfcCheckpoint = &publishCheckpoint;
  }
  NfcRawHistoryPersist persistRawHistory;
  if (managedGen1) {
    persistRawHistory = [env, rawHistoryWriter](SensorGlucoseData &history, const std::vector<NfcRawSample> &rows) {
      sigset_t blocked, previous;
      sigemptyset(&blocked);
      sigaddset(&blocked, usesig);
      if (pthread_sigmask(SIG_BLOCK, &blocked, &previous)) return NfcRawHistory::Result{};
      const NfcRawHistory::Writer writer = [env, rawHistoryWriter](const auto &path, const auto &samples) {
        return writeGen1RawHistory(env,rawHistoryWriter,path,samples);
      };
      const auto result=history.saveNfcRawHistory(rows,&writer);
      pthread_sigmask(SIG_SETMASK, &previous, nullptr);
      return result;
    };
    datptr->gen1RawHistoryWriter = &persistRawHistory;
  }
  SensorGlucoseData::InfoFileWriter writeInfo;
  if (managedGen1) {
    writeInfo=[env,infoWriter](std::string_view path,const void *record,std::size_t size,std::span<const std::int32_t> fields) {
      sigset_t blocked, previous;
      sigemptyset(&blocked);
      sigaddset(&blocked,usesig);
      if (pthread_sigmask(SIG_BLOCK,&blocked,&previous)) return false;
      const bool saved=writeGen1Info(env,infoWriter,path,record,size,fields);
      pthread_sigmask(SIG_SETMASK,&previous,nullptr);
      return saved;
    };
    datptr->gen1InfoWriter=&writeInfo;
  }
  auto [alg, scanda] = ab.ProcessOne(datptr);
  // Abbott::scanresult_t
  //     const AlgorithmResults *alg; const ScanData *scanda;
  LOGSTRING("after ab.ProcessOne\n");
  if (logscan) {
    logs.lastdata();
  }
  LOGSTRING("after lastdata()\n");
  destruct _back([]() { backup->wakebackup(Backup::wakeall); });
  if (datptr->gen1NfcProcessor) {
    // Keep the shared database and publisher in C++. Kotlin decides which effects to apply.
    const bool initialized = alg == Initialized;
    const bool hasAlgorithm = alg && !initialized;
    const int age = initialized || (hasAlgorithm && scanda) ? datptr->getSensorAgeInMinutes() : 0;
    const int glucose = hasAlgorithm && scanda ? alg->currentglucose().getValue() : 0;
    sensor *entry = initialized || (hasAlgorithm && scanda) ? sensors->getsensor(ab.sensorindex) : nullptr;
    const bool removed = hasAlgorithm && scanda && alg->removed;
    if (age >= 0 && age <= UINT16_MAX && glucose >= 0 && glucose <= UINT16_MAX) {
      constexpr std::size_t statusWords = 30;
      constexpr std::size_t framBytes = 344;
      std::array<std::int16_t,statusWords + framBytes/2> words{
        initialized, hasAlgorithm, scanda != nullptr, std::int16_t(age), std::int16_t(glucose),
        setbluetoothon, ab.hist && !ab.hist->streamingIsEnabled(), ab.missingStateRebuilt,
        entry && entry->finished, removed, removed && alg->getlsaDetected(),
      };
      std::size_t wordCount = statusWords;
      if (!alg && datptr->data && datptr->data->size()==framBytes) {
        // scan() may have replaced the ciphertext with validated FRAM.
        // Use the same buffer as the native fallback.
        const auto *fram = reinterpret_cast<const std::uint8_t *>(datptr->data->data());
        for (std::size_t i = 0; i < framBytes/2; ++i)
          words[statusWords+i] = std::int16_t(fram[2*i] | (unsigned(fram[2*i+1]) << 8));
        wordCount = words.size();
      }
      if ((*datptr->gen1NfcProcessor)(std::span(words).first(wordCount)) && words[15]==1) {
        enum Effect { markInitialized=1, publishScan=2, reactivate=4,
                      clearFinishedAndEnable=8, removeState=16, markFinished=32 };
        const auto effects = std::uint16_t(words[14]);
        std::unique_ptr<const AlgorithmResults> owned(hasAlgorithm ? alg : nullptr);
        if ((effects & ~std::uint16_t(63)) ||
            ((effects & publishScan) && (!hasAlgorithm || !scanda)) ||
            ((effects & (markInitialized | reactivate | clearFinishedAndEnable | markFinished)) && !entry) ||
            ((effects & (reactivate | markFinished)) && !ab.hist)) {
          LOGSTRING("NFC_DIAG Gen1 completion rejected: invalid effects\n");
          return 2 << 16;
        }
        if ((words[13] & 0x3f) == 6 && hasAlgorithm && scanda) {
          const int quality = alg->currentglucose().getQuality();
          LOGGER("NFC_DIAG Gen1 no-reading stage=numeric-result reason=%s quality=0x%x\n",
                 quality ? "quality-rejected" : "no-numeric-value", unsigned(quality));
        }
        if (hasAlgorithm && scanda) logscanresult(alg);
        if (effects & publishScan) {
          scantoshow = {ab.sensorindex, scanda, static_cast<uint32_t>(tim)};
          wakeaftermin(0);
        }
        if (effects & removeState) ab.removestate(datptr->gen1NfcProcessor);
        if (effects & clearFinishedAndEnable) {
          setbluetoothon = true;
          entry->finished = 0;
          backup->resensordata(ab.sensorindex);
        }
        if (effects & markInitialized) entry->initialized = true;
        if (effects & (reactivate | markFinished)) {
          if (effects & markFinished) entry->finished = 1;
          setstreaming(ab.hist);
          setusedsensors();
          if (effects & reactivate) entry->finished = 0;
          backup->resensordata(ab.sensorindex);
        }
        const auto bits = std::uint32_t(std::uint16_t(words[12])) |
            (std::uint32_t(std::uint16_t(words[13])) << 16);
        return std::bit_cast<jint>(bits);
      }
    }
    if (hasAlgorithm) delete alg;
    return 2 << 16;
  }
  int ret = 2 << 16;
  if (alg == Initialized) {
    LOGSTRING("Initialized\n");
    const int min = datptr->getSensorAgeInMinutes();
    const bool enablestreaming =
        setbluetoothon || (ab.hist && !ab.hist->streamingIsEnabled());
    ret = nfcStatus(NfcStatusKind::initialized,min,0,enablestreaming,false,false);

    sensor *senso = sensors->getsensor(ab.sensorindex);
    senso->initialized = true;
  } else {
    if (alg) {
      destruct _desalg(
          [alg = alg] { delete alg; }); //[alg] also works with g++ 13.1.1 , but
                                        // not with clang++ version 14.0.7
      LOGAR("alg!=null");
      if (scanda) {
        LOGSTRING("scanda\n");
        logscanresult(alg);
        int gluval = alg->currentglucose().getValue();
        if (gluval) {
          scantoshow = {ab.sensorindex, scanda, static_cast<uint32_t>(tim)};
          wakeaftermin(0);
          if (setbluetoothon || !ab.hist->streamingIsEnabled()) {
            return nfcStatus(NfcStatusKind::live,0,gluval,true,false,false);
            /*
        if(!waitstreaming()|| ((tim-ab.hist->beginscans()->gettime())>120)) {
            return 8<<16|gluval;
            }
        else   {
            if(!ab.hist->resetdevice) {
                ab.hist->resetdevice=true;
                return 9<<16|gluval;
                }
            } */
          }
          sensor *senso = sensors->getsensor(ab.sensorindex);
          if (senso->finished) {
            LOGAR("was finished");
            setstreaming(ab.hist); // NEEDED/
            setusedsensors();      // NEEDED
            senso->finished = 0;
            backup->resensordata(ab.sensorindex);
            return nfcStatus(NfcStatusKind::live,0,gluval,false,false,true);
          }
          if (ab.missingStateRebuilt) {
            // Without a usable state no BLE stream was created for this sensor; restart it
            // with the saved provisioning now that the scan rebuilt the state.
            LOGAR("state rebuilt, reset BLE");
          }
          return nfcStatus(NfcStatusKind::live,0,gluval,false,ab.missingStateRebuilt,false);
        }
        const int min = datptr->getSensorAgeInMinutes();
        if (min < 60) {
          sensor *senso = sensors->getsensor(ab.sensorindex);
          if (senso->finished) {
            LOGSTRING("was finished\n");
            setbluetoothon = true;
            senso->finished = 0;
            backup->resensordata(ab.sensorindex);
          }
          senso->initialized = true;
          const bool enablestreaming =
              setbluetoothon || (ab.hist && !ab.hist->streamingIsEnabled());
          return nfcStatus(NfcStatusKind::warmup,min,0,enablestreaming,
                           ab.missingStateRebuilt,false);
        } else {
          sensor *senso = sensors->getsensor(ab.sensorindex);
          jlong ret;
          if (alg->removed) {
            LOGGER("%s was %d,set senso->finished=1;\n",
                   senso->shortsensorname()->data(), senso->finished);
            if (alg->getlsaDetected()) {
              ret = SAS_SENSOR_TERMINATED << 16;
            } else {
              ab.removestate();
              if (!senso->finished) {
                senso->finished = 1;
                setstreaming(ab.hist);
                setusedsensors();
                backup->resensordata(ab.sensorindex);
              }
              return SAS_SENSOR_REMOVED << 16;
            }

          } else {
            ret = nfcStatus(NfcStatusKind::noValue,0,0,false,ab.missingStateRebuilt,false);
          }
          if (senso->finished) {
            LOGSTRING("was finished\n");
            setstreaming(ab.hist); // NEEDED/
            setusedsensors();      // NEEDED
            senso->finished = 0;
            backup->resensordata(ab.sensorindex);
          }
          return ret;
        }
      }
      ret = 4 << 16;
    } else {
      LOGAR("alg==null");
      // Only a verified, not yet started sensor (phase, checksums, ring pointers, age 0) is
      // activated; a zero age in unreadable data is not enough.
      if (libre2_imp::needs_activation(datptr->data))
        ret = 3 << 16;
    }
  }
  return ret;
}

// extern SensorGlucoseData  *usedhist;
// SensorGlucoseData  *usedhist;

extern Sensoren *sensors;

// #define fromjava(x) Java_tk_glucodata_Natives_ ##x
// public static native long getdataptr(String sensorname);
// int  nusensornr=0,maxsens=4;; SensorGlucoseData ** nusensors=new
// SensorGlucoseData *[maxsens];
extern "C" JNIEXPORT jlong JNICALL fromjava(getsensorptr)(JNIEnv *env,
                                                          jclass cl,
                                                          jlong dataptr) {
  streamdata *sdata = reinterpret_cast<streamdata *>(dataptr);
  if (!sdata) {

    return 0LL;
  }
  return reinterpret_cast<jlong>(sdata->hist);
}
double calibrateONEtest(const SensorGlucoseData *sens, const ScanData &value);
extern "C" JNIEXPORT jlong JNICALL fromjava(streamfromSensorptr)(
    JNIEnv *env, jclass cl, jlong sensorptr, int pos) {
  if (!sensorptr) {
    return 0LL;
  }
  const auto *sens = reinterpret_cast<const SensorGlucoseData *>(sensorptr);
  const ScanData *start = sens->beginpolls();
  const int len = sens->pollcount();
  for (int i = pos; i < len; i++) {
    const ScanData *item = start + i;
    if (item->valid()) {
      for (++i; i < len && !start[i].valid(); i++)
        ;
      long mgdL;
      if (double calibrated = calibrateONEtest(sens, *item);
          !isnan(calibrated)) {
        mgdL = (long)round(calibrated);
      } else
        mgdL = item->getmgdL();
      return ((jlong)item->gettime()) |
             (((jlong)mgdL) << 32 | ((jlong)i) << 48);
    }
  }
  return ((jlong)len) << 48;
}
extern "C" JNIEXPORT void JNICALL fromjava(setHidefromSensorptr)(
    JNIEnv *env, jclass cl, jlong sensorptr, jboolean hide) {
  if (!sensorptr) {
    return;
  }
  reinterpret_cast<SensorGlucoseData *>(sensorptr)->hide = hide;
}
extern "C" JNIEXPORT jboolean JNICALL
fromjava(getHidefromSensorptr)(JNIEnv *env, jclass cl, jlong sensorptr) {
  if (!sensorptr) {
    return false;
  }
  return reinterpret_cast<const SensorGlucoseData *>(sensorptr)->hide;
}

static SensorGlucoseData *findSensorByName(JNIEnv *env, jstring jsensor) {
  if (!jsensor || !sensors) {
    return nullptr;
  }
  const char *sensorChars = env->GetStringUTFChars(jsensor, nullptr);
  if (!sensorChars) {
    return nullptr;
  }
  SensorGlucoseData *sens = sensors->getSensorData(sensorChars);
  if (!sens) {
    sens = sensors->gethistshort(sensorChars);
  }
  if (!sens) {
    LOGGER("ERROR: %s unknown sensor\n", sensorChars);
  }
  env->ReleaseStringUTFChars(jsensor, sensorChars);
  return sens;
}

static jint sensorKindForUi(const SensorGlucoseData *sens) {
  if (!sens) {
    return -1;
  }
  if (sens->isSibionics()) {
    return 0x10;
  }
  if (sens->isAccuChek()) {
    return 0x20;
  }
  if (sens->isAir()) {
    return careSensAirKind;
  }
  if (sens->isAiDex()) {
    return 0x30;
  }
  if (sens->isDexcom()) {
    return 0x40;
  }
  if (sens->isLibre3()) {
    return 3;
  }
  if (sens->isLibre2()) {
    return 2;
  }
  return 0;
}

static HealthConnectBackfillProgress healthConnectBackfillProgress;

extern "C" JNIEXPORT void JNICALL fromjava(healthConnectReset)(JNIEnv *env,
                                                               jclass cl) {
  sensors->onallsensors([](SensorGlucoseData *sens) {
    std::lock_guard<std::recursive_mutex> writing(SensorGlucoseData::pollWriteMutex());
    auto *info = sens->getinfo();
    info->healthconnectiter = info->pollstart;
    if (info->managedFamilyCode() == 9u)
      healthConnectBackfillProgress.rewind(sens, info->pollstart, info->healthconnectiter);
  });
}
extern "C" JNIEXPORT jint JNICALL
fromjava(healthConnectfromSensorptr)(JNIEnv *env, jclass cl, jlong sensorptr) {
  LOGGER("healthConnectfromSensorptr(%p)\n", sensorptr);
  if (!sensorptr) {
    return 0;
  }
  std::lock_guard<std::recursive_mutex> writing(SensorGlucoseData::pollWriteMutex());
  auto *hist = reinterpret_cast<SensorGlucoseData *>(sensorptr);
  auto *info = hist->getinfo();
  int start = info->healthconnectiter;
  if (!start) {
    info->healthconnectiter = start = info->pollstart;
  }
  if (info->managedFamilyCode() == 9u)
    healthConnectBackfillProgress.begin(hist, start, info->pollcount);
  auto res = start | ((int)info->pollcount << 16);
  LOGGER("healthConnectfromSensorptr=%x\n", res);
  return res;
}
extern "C" JNIEXPORT jboolean JNICALL fromjava(healthConnectWritten)(
    JNIEnv *env, jclass cl, jlong sensorptr, jint pos) {
  if (!sensorptr) {
    return JNI_FALSE;
  }
  std::lock_guard<std::recursive_mutex> writing(SensorGlucoseData::pollWriteMutex());
  auto *hist = reinterpret_cast<SensorGlucoseData *>(sensorptr);
  auto *info = hist->getinfo();
  if (info->managedFamilyCode() == 9u)
    return healthConnectBackfillProgress.acknowledge(hist, pos, info->healthconnectiter)
               ? JNI_TRUE : JNI_FALSE;
  info->healthconnectiter = pos;
  return JNI_TRUE;
}
extern "C" JNIEXPORT jlong JNICALL fromjava(getSensorStartmsec)(JNIEnv *env,
                                                                jclass cl,
                                                                jlong dataptr) {
  if (!dataptr)
    return 0LL;
  const streamdata *sdata = reinterpret_cast<const streamdata *>(dataptr);
  return sdata->hist->getstarttime() * 1000LL;
}
extern "C" JNIEXPORT jint JNICALL
fromjava(getSensorWarmupMinutes)(JNIEnv *env, jclass cl, jlong dataptr) {
  const auto *stream = reinterpret_cast<const streamdata *>(dataptr);
  return stream && stream->hist ? stream->hist->getWarmupMIN() : 0;
}
extern "C" JNIEXPORT jlong JNICALL
fromjava(getSensorStartmsecFromSensorptr)(JNIEnv *env, jclass cl,
                                          jlong sensorptr) {
  const auto *sens = reinterpret_cast<const SensorGlucoseData *>(sensorptr);
  if (!sens)
    return 0LL;
  return sens->getstarttime() * 1000LL;
}
extern "C" JNIEXPORT jint JNICALL
fromjava(getSensorWarmupMinutesByName)(JNIEnv *env, jclass cl,
                                       jstring jsensor) {
  if (!sensors || !jsensor)
    return 0;
  const char *name = env->GetStringUTFChars(jsensor, nullptr);
  if (!name)
    return 0;
  const int index = sensors->sensorindexshort(name);
  env->ReleaseStringUTFChars(jsensor, name);
  if (index < 0)
    return 0;
  const SensorGlucoseData *sens = sensors->getSensorData(index);
  return sens ? sens->getWarmupMIN() : 0;
}
extern "C" JNIEXPORT jint JNICALL
fromjava(getSensorManagedFamilyFromSensorptr)(JNIEnv *env, jclass cl,
                                             jlong sensorptr) {
  const auto *sens = reinterpret_cast<const SensorGlucoseData *>(sensorptr);
  const auto *info = sens ? sens->getinfo() : nullptr;
  return info ? static_cast<jint>(info->managedFamilyCode()) : 0;
}
// Kept from the removed proprietary Libre 3 driver: iCan reads the life counts, and moving
// a sensor to the Kotlin Libre 3 driver reads the BLE PIN its NFC scan stored.
extern "C" JNIEXPORT jint JNICALL fromjava(getlastLifeCountReceived)(JNIEnv *env, jclass thiz,jlong sensorptr) {
	if(SensorGlucoseData *sens=reinterpret_cast<SensorGlucoseData *>(sensorptr)) {
		return sens->getinfo()->lastLifeCountReceived;
		}
	return 0;
	}
extern "C" JNIEXPORT jint JNICALL fromjava(getlastHistoricLifeCountReceived)(JNIEnv *env, jclass thiz,jlong sensorptr) {
	if(SensorGlucoseData *sens=reinterpret_cast<SensorGlucoseData *>(sensorptr)) {
		int lastpos=sens->getinfo()->lastHistoricLifeCountReceivedPos;
		if(!lastpos)
			return 0;
		Glucose *item=sens->getglucose(lastpos);
		return item->id;
		}
	return 0;
	}
extern "C" JNIEXPORT jbyteArray JNICALL fromjava(getpin)(JNIEnv *env, jclass thiz,jlong sensorptr) {
	SensorGlucoseData *sens=reinterpret_cast<SensorGlucoseData *>(sensorptr);
	if(!sens) {
		LOGAR("getpin sensorptr==null");
		return nullptr;
		}
	const jbyte *pin=reinterpret_cast<const jbyte *>(&sens->getinfo()->pin);
	constexpr const int pinlen=4;
	jbyteArray uit=env->NewByteArray(pinlen);
	env->SetByteArrayRegion(uit, 0, pinlen,pin);
	return uit;
	}
extern "C" JNIEXPORT void JNICALL fromjava(updateUsedSensors)(JNIEnv *env,
                                                              jclass cl) {
  setusedsensors();
}

static void finishsensor(SensorGlucoseData *sensorptr, int sensorindex) {
  LOGGER("finishSensor %s\n", sensorptr->showsensorname().data());
  sensors->finishsensor(sensorindex);
  setstreaming(sensorptr);
  setusedsensors();
  backup->wakebackup(Backup::wakeall);
}
extern "C" JNIEXPORT void JNICALL fromjava(finishSensor)(JNIEnv *env, jclass cl,
                                                         jlong dataptr) {
  streamdata *sdata = reinterpret_cast<streamdata *>(dataptr);
  if (!sdata) {
    LOGAR("finishSensor dataptr=null");
    return;
  }
  SensorGlucoseData *sensorptr = sdata->hist;
  int sensorindex = sdata->sensorindex;
  finishsensor(sensorptr, sensorindex);
}

static std::vector<int> sensorIndicesFromId(JNIEnv *env, jstring jsensor) {
  if (!sensors || !jsensor)
    return {};
  const char *sensorChars = env->GetStringUTFChars(jsensor, nullptr);
  if (!sensorChars)
    return {};
  const auto sensorindices =
      sensors->sensorindices(std::string_view(sensorChars));
  env->ReleaseStringUTFChars(jsensor, sensorChars);
  return sensorindices;
}

extern "C" JNIEXPORT jboolean JNICALL
fromjava(removeSensorById)(JNIEnv *env, jclass cl, jstring jsensor) {
  const auto sensorindices = sensorIndicesFromId(env, jsensor);
  if (sensorindices.empty()) {
    LOGAR("removeSensorById unknown sensor");
    return JNI_FALSE;
  }
  bool removedAll = true;
  for (const int sensorindex : sensorindices) {
    SensorGlucoseData *sensorptr = sensors->getSensorData(sensorindex);
    LOGGER("removeSensorById %s index=%d of %zu\n",
           sensors->getsensor(sensorindex)->showsensorname(), sensorindex,
           sensorindices.size());
    if (!sensors->removesensor(sensorindex)) {
      removedAll = false;
      continue;
    }
    if (sensorptr)
      setstreaming(sensorptr);
    if (!sensors->getsensor(sensorindex)->wasRemovedByUser())
      removedAll = false;
  }
  setusedsensors();
  if (backup)
    backup->wakebackup(Backup::wakeall);
  return removedAll ? JNI_TRUE : JNI_FALSE;
}

// Whether every native slot holding this id was finished or removed by the user.
// An id native has no slot for is not finished: it is a source that lives outside
// native, such as a Nightscout follower.
extern "C" JNIEXPORT jboolean JNICALL
fromjava(sensorFinishedById)(JNIEnv *env, jclass cl, jstring jsensor) {
  const auto sensorindices = sensorIndicesFromId(env, jsensor);
  if (sensorindices.empty())
    return JNI_FALSE;
  for (const int sensorindex : sensorindices) {
    if (!sensors->getsensor(sensorindex)->finished)
      return JNI_FALSE;
  }
  return JNI_TRUE;
}

// Retires a managed driver's native mirror shell by its full id. Unlike
// removeSensorById this only marks the slot finished, so data written after
// the same sensor is added again revives it. finishfromSensorptr cannot stand
// in: it resolves the slot from the last 16 characters of the directory, which
// misses ids shorter than 16 such as Ottai's 12-hex cloud id.
extern "C" JNIEXPORT jboolean JNICALL
fromjava(finishSensorById)(JNIEnv *env, jclass cl, jstring jsensor) {
  const auto sensorindices = sensorIndicesFromId(env, jsensor);
  if (sensorindices.empty()) {
    LOGAR("finishSensorById unknown sensor");
    return JNI_FALSE;
  }
  for (const int sensorindex : sensorindices) {
    LOGGER("finishSensorById %s index=%d of %zu\n",
           sensors->getsensor(sensorindex)->showsensorname(), sensorindex,
           sensorindices.size());
    sensors->finishsensor(sensorindex);
    if (SensorGlucoseData *sensorptr = sensors->getSensorData(sensorindex))
      setstreaming(sensorptr);
  }
  setusedsensors();
  if (backup)
    backup->wakebackup(Backup::wakeall);
  return JNI_TRUE;
}

// Brings a managed driver's native mirror shell back by its full id, for a
// driver that has no dataptr to pass to unfinishSensor (Medtrum). Data written
// to a slot revives it only when it was finished, not when it was removed by
// the user; a driver that is streaming again under the same id has to say so.
extern "C" JNIEXPORT jboolean JNICALL
fromjava(unfinishSensorById)(JNIEnv *env, jclass cl, jstring jsensor) {
  const auto sensorindices = sensorIndicesFromId(env, jsensor);
  if (sensorindices.empty()) {
    LOGAR("unfinishSensorById unknown sensor");
    return JNI_FALSE;
  }
  for (const int sensorindex : sensorindices) {
    LOGGER("unfinishSensorById %s index=%d of %zu\n",
           sensors->getsensor(sensorindex)->showsensorname(), sensorindex,
           sensorindices.size());
    sensors->unfinishsensor(sensorindex);
    if (SensorGlucoseData *sensorptr = sensors->getSensorData(sensorindex))
      setstreaming(sensorptr);
  }
  setusedsensors();
  if (backup)
    backup->wakebackup(Backup::wakeall);
  return JNI_TRUE;
}

static int sensorIndexFromFullName(JNIEnv *env, jstring jsensor) {
  if (!sensors || !jsensor)
    return -1;
  const char *name = env->GetStringUTFChars(jsensor, nullptr);
  if (!name)
    return -1;
  const int index = sensors->sensorindex(name);
  env->ReleaseStringUTFChars(jsensor, name);
  return index;
}

extern "C" JNIEXPORT jboolean JNICALL
fromjava(sensorRemovedByFullName)(JNIEnv *env, jclass cl, jstring jsensor) {
  const int index = sensorIndexFromFullName(env, jsensor);
  return index >= 0 && sensors->getsensor(index)->wasRemovedByUser() ? JNI_TRUE
                                                                  : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
fromjava(setSensorRemovedByFullName)(JNIEnv *env, jclass cl, jstring jsensor,
                                    jboolean removed) {
  const int index = sensorIndexFromFullName(env, jsensor);
  if (index < 0 || sensors->getsensor(index)->wasRemovedByUser() == removed)
    return;
  if (removed)
    sensors->removesensor(index);
  else
    sensors->unfinishsensor(index);
  if (SensorGlucoseData *sensorptr = sensors->getSensorData(index))
    setstreaming(sensorptr);
  setusedsensors();
  if (backup)
    backup->wakebackup(Backup::wakeall);
}

static void unfinishsensor(SensorGlucoseData *sensorptr, int sensorindex) {
  LOGGER("unfinishSensor %s\n", sensorptr->showsensorname().data());
  sensors->unfinishsensor(sensorindex);
  setusedsensors();
}
extern "C" JNIEXPORT void JNICALL fromjava(unfinishSensor)(JNIEnv *env,
                                                           jclass cl,
                                                           jlong dataptr) {
  streamdata *sdata = reinterpret_cast<streamdata *>(dataptr);
  if (!sdata) {
    LOGAR("unfinishSensor dataptr=null");
    return;
  }
  SensorGlucoseData *sensorptr = sdata->hist;
  int sensorindex = sdata->sensorindex;
  unfinishsensor(sensorptr, sensorindex);
}

extern bool streamHistory();
#ifdef SIBIONICS
extern bool siInit(bool);
#endif
extern "C" JNIEXPORT jlong JNICALL fromjava(str2sensorptr)(JNIEnv *env,
                                                           jclass cl,
                                                           jstring jsensor) {
  if (!sensors) {
    LOGAR("ERROR: sensors==null");
    return 0LL;
  }
  const char *sensorChars = env->GetStringUTFChars(jsensor, nullptr);
  if (sensorChars == nullptr)
    return 0LL;

  int sensorindex = sensors->sensorindexshort(sensorChars);
  if (sensorindex < 0) {
    LOGGER("ERROR: %s unknown sensor\n", sensorChars);
    env->ReleaseStringUTFChars(jsensor, sensorChars);
    return 0LL;
  }
  SensorGlucoseData *sens = sensors->getSensorData(sensorindex);
  sens->clearSensorError();
  env->ReleaseStringUTFChars(jsensor, sensorChars);
  return reinterpret_cast<jlong>(sens);
}

extern "C" JNIEXPORT jlong JNICALL fromjava(getSensorEndData)(JNIEnv *env,
                                                              jclass cl,
                                                              jstring jsensor) {
  if (!sensors) {
    LOGAR("ERROR: sensors==null");
    return 0LL;
  }
  const char *sensorChars = env->GetStringUTFChars(jsensor, nullptr);
  if (sensorChars == nullptr)
    return 0LL;

  const SensorGlucoseData *sens = sensors->gethistshort(sensorChars);
  if (sens == nullptr) {
    LOGGER("ERROR: %s unknown sensor addr\n", sensorChars);
    env->ReleaseStringUTFChars(jsensor, sensorChars);
    return 0LL;
  }
  env->ReleaseStringUTFChars(jsensor, sensorChars);
  jlong show = (!(sens->pollcount() && sens->isLibre3() > 0));
  const auto expectedEnd = sens->expectedEndTime();
#ifndef NOLOG
  if (sens->isLibre2()) {
    const auto start = sens->getstarttime();
    const auto wear = sens->getweardurationMIN();
    const auto officialEnd = sens->officialendtime();
    auto expiry = std::make_tuple(sens, start, wear, officialEnd, expectedEnd);
    static thread_local decltype(expiry) lastExpiry{};
    if (expiry != lastExpiry) {
      LOGGER("LIBRE2_EXPIRY stage=display-end start=%u wearMinutes=%d officialEnd=%u calendarEnd=%u\n",
             start, wear, officialEnd, expectedEnd);
      lastExpiry = expiry;
    }
  }
#endif
  return expectedEnd | show << 32;
}
static SensorGlucoseData *ensureDirectStreamShellForId(const char *sensorId,
                                                       uint32_t startTimeSec,
                                                       size_t minimumRecords = 0);
static void seedDirectStreamStateIfMissing(SensorGlucoseData *hist,
                                           time_t timestamp);
static void syncListStarttime(SensorGlucoseData *hist, uint32_t start);
static bool isManagedDirectStreamSensorId(JNIEnv *env, const char *sensorId);
extern "C" JNIEXPORT jlong JNICALL fromjava(getDataPtrWithLibre2StateReader)(JNIEnv *env, jclass cl,
                                                        jstring jsensor,jobject stateReader) {
  if (!jsensor) {
    LOGAR("ERROR: getdataptr jsensor==null");
    return 0LL;
  }
  if (!sensors) {
    LOGAR("ERROR: sensors==null");
    return 0LL;
  }

  const char *sensor_chars = env->GetStringUTFChars(jsensor, nullptr);
  if (!sensor_chars) {
    return 0LL;
  }
  std::string_view sensor(sensor_chars);
  bool managedDirectStreamId = false;

  int sensorindex = sensors->sensorindexshort(sensor_chars);
  SensorGlucoseData *sens = nullptr;
  if (sensorindex >= 0) {
    sens = sensors->getSensorData(sensorindex);
  }
  if (!sens) {
    managedDirectStreamId = isManagedDirectStreamSensorId(env, sensor_chars);
    if (managedDirectStreamId) {
      sens = ensureDirectStreamShellForId(sensor_chars, 0);
      if (sens) {
        sensorindex = sens->sensorIndex;
      }
    }
  }
  if (!sens && sensorindex < 0) {
    if (sensor.length() >= 2 && sensor.substr(0, 2) == "X-") {
      sensorindex = sensors->addsensor(sensor);
      if (sensorindex >= 0) {
        sens = sensors->getSensorData(sensorindex);
      }
    } else {
      LOGGER("ERROR: %.*s unknown sensor\n", (int)sensor.length(),
             sensor.data());
      env->ReleaseStringUTFChars(jsensor, sensor_chars);
      return 0LL;
    }
  }

  if (!sens && sensorindex >= 0) {
    sens = sensors->getSensorData(sensorindex);
  }
  if (!sens) {
    LOGGER("ERROR: getSensorData(%d) returns null\n", sensorindex);
    env->ReleaseStringUTFChars(jsensor, sensor_chars);
    return 0LL;
  }
  sens->clearSensorError();
  auto makeStreamData = [&]() -> streamdata * {
    streamdata *candidate = nullptr;
#ifdef SIBIONICS
    if (sens->isSibionics()) {
      LOGGER("getdataptr(%.*s) isSibionics notchinese=%d\n",
             (int)sensor.length(), sensor.data(), sens->notchinese());
      if (!siInit(sens->notchinese())) {
        LOGAR("siInit()==false");
        return nullptr;
      }
      candidate = new sistream(sensorindex, sens);
    } else
#endif
    {
#ifdef DEXCOM
      if (sens->isDexcom()) {
        LOGGER("getdataptr(%.*s) Dexcom\n", (int)sensor.length(),
               sensor.data());
        candidate = new dexcomstream(sensorindex, sens);
      } else
#endif
      {
        if (sens->isLibre3()) {
          LOGGER("getdataptr(%.*s) Libre3\n", (int)sensor.length(),
                 sensor.data());
          candidate = new libre3stream(sensorindex, sens);
        } else {
          if (sens->isAccuChek()) {
            LOGGER("getdataptr(%.*s) AccuChek\n", (int)sensor.length(),
                   sensor.data());
            candidate = new accustream(sensorindex, sens);
          } else if (sens->isAir()) {
            LOGGER("getdataptr(%.*s) Air\n", (int)sensor.length(),
                   sensor.data());
            candidate = new airstream(sensorindex, sens);
          } else if (sens->isAiDex()) {
            LOGGER("getdataptr(%.*s) AiDex\n", (int)sensor.length(),
                   sensor.data());
            candidate = new aidexstream(sensorindex, sens);
          } else {
            LOGGER("getdataptr(%.*s) Libre2\n", (int)sensor.length(),
                   sensor.data());
            const auto reader = sens->getsensorgen()==1 ? makeBleWindowMerger(env,stateReader) :
                libre2_imp::BleWindowMerger{};
            candidate = new libre2stream(sensorindex,sens,reader ? &reader : nullptr);
            if (streamHistory() && !sens->getinfo()->startedwithStreamhistory) {
              initializeLibre2StreamHistory(*sens,reader ? &reader : nullptr,false);
            }
          }
        }
      }
    }
    return candidate;
  };

  streamdata *data = makeStreamData();

  if (data && data->good()) {
    env->ReleaseStringUTFChars(jsensor, sensor_chars);
    LOGGER("getdataptr()=%p sens=%p\n", data, sens);
    return reinterpret_cast<jlong>(data);
  }

  if (data) {
    LOGSTRING("getdataptr(): !data->good()\n");
    delete data;
  } else {
    LOGSTRING("getdataptr(): data==null\n");
  }

  if (!managedDirectStreamId) {
    managedDirectStreamId = isManagedDirectStreamSensorId(env, sensor_chars);
  }
  if (managedDirectStreamId) {
    seedDirectStreamStateIfMissing(sens, time(nullptr));
    data = makeStreamData();
    if (data && data->good()) {
      env->ReleaseStringUTFChars(jsensor, sensor_chars);
      LOGGER("getdataptr() retry=%p sens=%p\n", data, sens);
      return reinterpret_cast<jlong>(data);
    }
    if (data) {
      LOGSTRING("getdataptr(): retry !data->good()\n");
      delete data;
    } else {
      LOGSTRING("getdataptr(): retry data==null\n");
    }
  }

  env->ReleaseStringUTFChars(jsensor, sensor_chars);
  return 0LL;
}
extern "C" JNIEXPORT void JNICALL fromjava(freedataptr)(JNIEnv *envin,
                                                        jclass cl,
                                                        jlong dataptr) {
  LOGGER("freedataptr(%p)\n", dataptr);
  streamdata *sdata = reinterpret_cast<streamdata *>(dataptr);
  delete sdata;
}
extern "C" JNIEXPORT jboolean JNICALL
fromjava(askstreamingEnabled)(JNIEnv *env, jclass cl, jlong dataptr) {
  if (!dataptr)
    return false;
  return reinterpret_cast<streamdata *>(dataptr)->hist->streamingIsEnabled() ==
         1;
}

#ifdef SKIPTRIEDOFTEN
#ifdef NOLOG
static constexpr const int DEXTRYADDRESSSECS = 60 * 15;
#else
static constexpr const int DEXTRYADDRESSSECS = 60 * 5;
#endif
#endif
extern "C" JNIEXPORT void JNICALL fromjava(setDeviceAddress)(
    JNIEnv *env, jclass cl, jlong dataptr, jstring jdeviceAddress) {
  if (!dataptr)
    return;
  SensorGlucoseData *usedhist = reinterpret_cast<streamdata *>(dataptr)->hist;
  if (!usedhist)
    return;
  char *deviceaddress = usedhist->deviceaddress();
  if (!jdeviceAddress) {
    deviceaddress[0] = '\0';
  } else {
    const jint getlen = std::min(env->GetStringUTFLength(jdeviceAddress), 17);
    env->GetStringUTFRegion(jdeviceAddress, 0, getlen, deviceaddress);
    deviceaddress[getlen] = '\0';
    usedhist->scannedAddress = true;

#ifdef SKIPTRIEDOFTEN
    if (usedhist->isDexcom()) {
      auto &usedAddresses = usedhist->usedAddresses;
      if (usedAddresses.empty() ||
          memcmp(usedAddresses.back().data(), deviceaddress, getlen + 1)) {
        uint32_t now = time(nullptr);
        const auto &newel = *reinterpret_cast<const address_t *>(deviceaddress);
        if (!usedAddresses.empty() && now < usedhist->usedAddressesTime) {
          usedAddresses.back() = newel;
        } else
          usedAddresses.emplace_back(newel);
        usedhist->usedAddressesTime = now + DEXTRYADDRESSSECS;
      }
    }
#endif
  }
  LOGGER("setDeviceAddress(%s)\n", deviceaddress);
}
extern "C" JNIEXPORT int JNICALL
fromjava(getSensorptrLibreVersion)(JNIEnv *envin, jclass cl, jlong sensorptr) {
  const SensorGlucoseData *sens =
      reinterpret_cast<const SensorGlucoseData *>(sensorptr);
  if (!sens) {
    return -1;
  }
  if (sens->isSibionics()) {
    return 0x10;
  }
  if (sens->isDexcom()) {
    return 0x40;
  }
  if (sens->isLibre3()) {
    return 3;
  }
  if (sens->isLibre3()) {
    return 2;
  }
  return 0;
}
extern "C" JNIEXPORT int JNICALL fromjava(getLibreVersion)(JNIEnv *envin,
                                                           jclass cl,
                                                           jlong dataptr) {
  if (!dataptr)
    return 0;
  streamdata *sdata = reinterpret_cast<streamdata *>(dataptr);
  return sdata->libreversion;
}
extern "C" JNIEXPORT jstring JNICALL fromjava(getSensorName)(JNIEnv *envin,
                                                             jclass cl,
                                                             jlong dataptr) {
  if (!dataptr)
    return nullptr;
  const SensorGlucoseData *usedhist =
      reinterpret_cast<streamdata *>(dataptr)->hist;
  if (!usedhist)
    return nullptr;
  const char *name = usedhist->shortsensorname()->data();
  LOGGER("getSensorName()=%s\n", name);
  return envin->NewStringUTF(name);
}
extern "C" JNIEXPORT jstring JNICALL fromjava(sensorptr2str)(JNIEnv *envin,
                                                             jclass cl,
                                                             jlong sensorptr) {
  if (!sensorptr)
    return nullptr;
  const SensorGlucoseData *usedhist =
      reinterpret_cast<const SensorGlucoseData *>(sensorptr);
  const char *name = usedhist->shortsensorname()->data();
  LOGGER("getSensorName()=%s\n", name);
  return envin->NewStringUTF(name);
}

extern "C" JNIEXPORT jstring JNICALL fromjava(resolveFullSensorName)(
    JNIEnv *envin, jclass cl, jstring sensorId) {
  if (!sensors || !sensorId)
    return nullptr;
  const char *str = envin->GetStringUTFChars(sensorId, nullptr);
  if (!str)
    return nullptr;

  int ind = sensors->sensorindex(str);
  if (ind < 0) {
    ind = sensors->sensorindexshort(str);
  }
  if (ind < 0) {
    envin->ReleaseStringUTFChars(sensorId, str);
    return nullptr;
  }

  const sensor *sens = sensors->getsensor(ind);
  const char *name = sens ? sens->fullname().data() : nullptr;
  jstring result = (name && name[0]) ? envin->NewStringUTF(name) : nullptr;
  envin->ReleaseStringUTFChars(sensorId, str);
  return result;
}

extern "C" JNIEXPORT jint JNICALL fromjava(getSensorIndex)(
    JNIEnv *envin, jclass cl, jstring sensorId) {
  if (!sensors || !sensorId)
    return -1;
  const char *str = envin->GetStringUTFChars(sensorId, nullptr);
  if (!str)
    return -1;

  int ind = sensors->sensorindex(str);
  if (ind < 0) {
    ind = sensors->sensorindexshort(str);
  }
  envin->ReleaseStringUTFChars(sensorId, str);
  return ind;
}

extern "C" JNIEXPORT jint JNICALL fromjava(getSensorIndexFromDataPtr)(
    JNIEnv *envin, jclass cl, jlong dataptr) {
  const streamdata *sdata = reinterpret_cast<const streamdata *>(dataptr);
  return sdata ? sdata->sensorindex : -1;
}

/*
extern "C" JNIEXPORT jstring JNICALL   fromjava(getUsedSensorName)(JNIEnv
*envin, jclass cl,jlong dataptr) { if(!dataptr) return nullptr; const
SensorGlucoseData *usedhist=reinterpret_cast<streamdata *>(dataptr)->hist ;
 if(!usedhist)
     return nullptr;
 const char *name=usedhist->shortsensorname()->data();
 LOGGER("getSensorName()=%s\n",name);
 return envin->NewStringUTF(name);
 }
extern "C" JNIEXPORT jstring JNICALL   fromjava(getShowSensorName)(JNIEnv
*envin, jclass cl,jlong dataptr) { if(!dataptr) return nullptr; const
SensorGlucoseData *usedhist=reinterpret_cast<streamdata *>(dataptr)->hist ;
 if(!usedhist)
     return nullptr;
 const char *name=usedhist->showsensorname()->data();
 LOGGER("getShowSensorName()=%s\n",name);
 return envin->NewStringUTF(name);
 } */

extern "C" JNIEXPORT jstring JNICALL fromjava(getDeviceAddress)(
    JNIEnv *envin, jclass cl, jlong dataptr, jboolean getnew) {
  LOGGER("getDeviceAddress(%p,%d)\n", dataptr, getnew);
  if (!dataptr) {
    LOGAR("getDeviceAddress(null)");
    return nullptr;
  }
  const SensorGlucoseData *usedhist =
      reinterpret_cast<streamdata *>(dataptr)->hist;
  if (!usedhist) {
    LOGAR("getDeviceAddress() usedhist==null");
    return nullptr;
  }
  const char *address = usedhist->deviceaddress();
  if (!*address) {
    LOGAR("deviceaddress()==null");
    return nullptr;
  }
  if (usedhist->isAccuChek() ||
      (getnew && !usedhist->scannedAddress && !usedhist->isLibre() &&
       !usedhist->isAiDex())) {
    LOGAR("getDeviceAddress() !libre getnew");
    return nullptr;
  }
  LOGGER("getDeviceAddress()=%s\n", address);
  return envin->NewStringUTF(address);
}
#include "strconcat.hpp"
extern strconcat getsensortext(const SensorGlucoseData *hist);
extern "C" JNIEXPORT jstring JNICALL
fromjava(getSensorStatusByName)(JNIEnv *envin, jclass cl, jstring jsensor) {
  const SensorGlucoseData *usedhist = findSensorByName(envin, jsensor);
  if (!usedhist)
    return envin->NewStringUTF("");
  return envin->NewStringUTF(getsensortext(usedhist).data());
}
// A display estimate only. The NFC start and native wear boundaries remain
// the source for stored timestamps and sensor lifecycle decisions.
struct Gen1UiBleTiming {
  jlong endMs = 0;
  // A negative timestamp marks records outside the local NFC Gen1 path.
  jlong readingMs = -1;
};

static Gen1UiBleTiming gen1UiBleTiming(const SensorGlucoseData &sensor) {
  if (!sensor.isNfcLibre2() || sensor.getsensorgen() != 1)
    return {};
  const std::lock_guard lock(SensorGlucoseData::pollWriteMutex());
  if (!sensor.validPollIndex(sensor.pollcount() - 1))
    return {0, 0};
  const auto *reading = sensor.lastpoll();
  if (!reading || !reading->t || !reading->valid())
    return {0, 0};

  const auto duration = sensor.expectedWearDuration();
  const auto remainingSeconds = static_cast<int64_t>(duration) - 60LL * reading->id;
  if (remainingSeconds < 0 || remainingSeconds > duration)
    return {0, 0};
  const auto readingMs = static_cast<jlong>(reading->t) * 1000LL;
  return {readingMs + remainingSeconds * 1000LL, readingMs};
}

extern "C" JNIEXPORT jlongArray JNICALL
fromjava(getSensorUiSnapshot)(JNIEnv *env, jclass cl, jstring jsensor) {
  const SensorGlucoseData *sens = findSensorByName(env, jsensor);
  if (!sens) {
    return nullptr;
  }
  const auto *info = sens->getinfo();
  // [5] is the managed driver family: the kind in [0] is Libre 2 by
  // elimination for every shell a Kotlin driver writes into.
  // [6] is the Gen1 UI estimate from recorded BLE time and sensor age.
  // [7] identifies the BLE observation used to compute [6].
  const auto timing = gen1UiBleTiming(*sens);
  const jlong values[8]{
      static_cast<jlong>(sensorKindForUi(sens)),
      static_cast<jlong>(info ? info->viewMode : 0),
      static_cast<jlong>(sens->getstarttime()) * 1000LL,
      static_cast<jlong>(sens->expectedEndTime()) * 1000LL,
      static_cast<jlong>(sens->officialendtime()) * 1000LL,
      static_cast<jlong>(info ? info->managedFamilyCode() : 0),
      timing.endMs, timing.readingMs};
  jlongArray result = env->NewLongArray(8);
  if (!result) {
    return nullptr;
  }
  env->SetLongArrayRegion(result, 0, 8, values);
  return result;
}

extern "C" JNIEXPORT jlong JNICALL fromjava(getWearStreamOrigin)(
    JNIEnv *env, jclass cl, jstring jsensor) {
  const std::lock_guard<std::recursive_mutex> reading(SensorGlucoseData::pollWriteMutex());
  const auto *hist = findSensorByName(env, jsensor);
  return hist && !hist->error() && !hist->hasTemporaryStreamOrigin()
             ? hist->getstarttime() : 0;
}
extern "C" JNIEXPORT jstring JNICALL fromjava(getsensortext)(JNIEnv *envin,
                                                             jclass cl,
                                                             jlong dataptr) {
  if (!dataptr)
    return envin->NewStringUTF("");
  const streamdata *str = reinterpret_cast<const streamdata *>(dataptr);
  const SensorGlucoseData *usedhist = str->hist;
  if (!usedhist)
    return envin->NewStringUTF("");
  return envin->NewStringUTF(getsensortext(usedhist).data());
}

extern "C" JNIEXPORT jint JNICALL fromjava(getSensorErrorCode)(JNIEnv *envin,
                                                              jclass cl,
                                                              jlong dataptr) {
  if (!dataptr) return 0;
  const streamdata *str = reinterpret_cast<const streamdata *>(dataptr);
  const SensorGlucoseData *usedhist = str->hist;
  return usedhist ? static_cast<jint>(usedhist->sensorErrorCode) : 0;
}

extern "C" JNIEXPORT void JNICALL fromjava(resetbluetooth)(JNIEnv *envin,
                                                           jclass cl,
                                                           jlong dataptr) {
  if (!dataptr)
    return;
  SensorGlucoseData *usedhist = reinterpret_cast<streamdata *>(dataptr)->hist;
  if (!usedhist)
    return;
  //    if(!usedhist->bluetoothfirst()||!waitstreaming())
  usedhist->setbluetoothOn(0);
  if (!backup)
    return;
  int maxint = backup->getupdatedata()->sendnr;
  LOGGER("resetbluetooth %d\n", maxint);
  usedhist->sendbluetoothOn(maxint);
  backup->wakebackup(Backup::wakestream);
}

extern std::mutex libre2StreamingRecordMutex;

extern "C" JNIEXPORT jboolean JNICALL fromjava(resetGen1BluetoothRecord)(
        JNIEnv *env,jclass,jlong dataptr,jclass codec) {
  if (!dataptr || !codec) return false;
  auto *history=reinterpret_cast<streamdata *>(dataptr)->hist;
  if (!history || history->getsensorgen()!=1 || !history->getinfo()) return false;
  const auto method=env->GetStaticMethodID(codec,"resetBluetoothRecord","(Ljava/nio/ByteBuffer;)Z");
  if (!method) return false;
  {
    std::lock_guard lock(libre2StreamingRecordMutex);
    auto *info=history->getinfo();
    const auto status=env->NewDirectByteBuffer(&info->streamingIsEnabled,sizeof(info->streamingIsEnabled));
    if (!status) return false;
    const bool saved=env->CallStaticBooleanMethod(codec,method,status);
    env->DeleteLocalRef(status);
    if (!saved || env->ExceptionCheck()) return false;
  }
  // The shared backup transport remains native; the Gen1 record transition is Kotlin.
  if (backup) {
    history->sendbluetoothOn(backup->getupdatedata()->sendnr);
    backup->wakebackup(Backup::wakestream);
  }
  return true;
}

extern "C" JNIEXPORT jbyteArray JNICALL fromjava(reserveLibre2Gen1Unlock)(
    JNIEnv *env,jclass,jlong dataptr,jbyteArray uidOut,jclass policy) {
  if (!policy || !uidOut || env->GetArrayLength(uidOut)!=8) return nullptr;
  const auto reserve=env->GetStaticMethodID(policy,"reserve","([B[BJLjava/nio/ByteBuffer;)[B");
  if (!reserve) return nullptr;
  std::lock_guard lock(libre2StreamingRecordMutex);
  const auto *stream=reinterpret_cast<streamdata *>(dataptr);
  if (!stream || stream->libreversion!=2 || !stream->hist ||
      stream->hist->getsensorgen()!=1) return nullptr;
  auto *history=stream->hist;
  const auto [enabledAt,patch]=history->getbluedata();
  const auto *uid=history->getsensorident();
  if (!uid || uid->size()!=8 || !patch || patch->size()!=6) return nullptr;

  const auto patchBytes=env->NewByteArray(6);
  if (!patchBytes) return nullptr;
  auto &stored=history->getinfo()->lockcount;
  const auto counter=env->NewDirectByteBuffer(&stored,sizeof(stored));
  const destruct release([&] {
    env->DeleteLocalRef(patchBytes);
    env->DeleteLocalRef(counter);
  });
  if (!counter || env->ExceptionCheck()) return nullptr;
  env->SetByteArrayRegion(uidOut,0,8,uid->data());
  if (!env->ExceptionCheck()) env->SetByteArrayRegion(patchBytes,0,6,patch->data());
  if (env->ExceptionCheck()) return nullptr;
  return static_cast<jbyteArray>(
      env->CallStaticObjectMethod(policy,reserve,uidOut,patchBytes,jlong(enabledAt),counter));
}

extern "C" JNIEXPORT jbyteArray JNICALL
fromjava(getsensorident)(JNIEnv *envin, jclass cl, jlong dataptr) {
  streamdata *streamptr = reinterpret_cast<streamdata *>(dataptr);
  if (!dataptr)
    return nullptr;
  if (streamptr->libreversion != 2)
    return nullptr;
  SensorGlucoseData *usedhist = streamptr->hist;
  if (!usedhist)
    return nullptr;
  jbyteArray uit = envin->NewByteArray(8);
  envin->SetByteArrayRegion(uit, 0, 8, usedhist->getsensorident()->data());
  return uit;
}
extern "C" JNIEXPORT jint JNICALL fromjava(getsensorgen)(JNIEnv *envin,
                                                         jclass cl,
                                                         jlong dataptr) {
  streamdata *const streamptr = reinterpret_cast<streamdata *>(dataptr);
  if (!dataptr)
    return -1;
  const SensorGlucoseData *usedhist = streamptr->hist;
  if (!usedhist)
    return -1;
  return usedhist->getsensorgen();
}

extern "C" JNIEXPORT jbyteArray JNICALL fromjava(
    getstreamingAuthenticationData)(JNIEnv *envin, jclass cl, jlong dataptr) {
  streamdata *const streamptr = reinterpret_cast<streamdata *>(dataptr);
  LOGGER("getstreamingAuthenticationData %p\n", streamptr);
  setthreadname("getstreamingAuthenticationData");
  if (!dataptr)
    return nullptr;
  if (streamptr->libreversion != 2)
    return nullptr;
  const SensorGlucoseData *usedhist = streamptr->hist;
  if (!usedhist)
    return nullptr;
  const auto auth = usedhist->getinfo()->getauth();
  const auto authlen = auth.size();
  jbyteArray uit = envin->NewByteArray(authlen);
  envin->SetByteArrayRegion(uit, 0, authlen, (const jbyte *)auth.data());
  return uit;
}
/*
extern time_t *glucosetime;
extern float *glucoserate;
//extern  float *glucose;
extern  uint32_t *glucose;
//typedef const char **sensorname;
typedef const sensorname_t *constcharptr_t;
extern constcharptr_t *sensorname;
*/

// extern streams_t laststream;
// extern data_t *fromjbyteArray(JNIEnv *env,jbyteArray jar,jint len=-1) ;
constexpr const jlong isHighest = 4LL << 48;
constexpr const jlong isHigh = 6LL << 48;
constexpr const jlong isLow = 7LL << 48;
constexpr const jlong isAgain = 3LL << 48;
constexpr const jlong isLowest = 5LL << 48;

constexpr const jlong isVeryHigh = 16LL << 48;
constexpr const jlong isVeryLow = 17LL << 48;

constexpr const jlong isPreHigh = 18LL << 48;
constexpr const jlong isPreLow = 19LL << 48;

#include "gluconfig.hpp"
extern void setbuffer(char *);

bool writeGen1File(JNIEnv *env,jobject checkpoint,std::string_view path,
        const void *state,std::size_t size) {
  if (!checkpoint || path.empty() || path.size()>4096 || !state || !size ||
      size>4u*4096u || env->ExceptionCheck()) return false;
  const auto type = env->GetObjectClass(checkpoint);
  if (!type) {
    if (env->ExceptionCheck()) env->ExceptionClear();
    return false;
  }
  const auto test = env->GetMethodID(type, "test", "(Ljava/lang/Object;Ljava/lang/Object;)Z");
  env->DeleteLocalRef(type);
  if (!test) {
    if (env->ExceptionCheck()) env->ExceptionClear();
    return false;
  }
  const auto copy = [env](const void *data, std::size_t length) -> jbyteArray {
    const auto count = static_cast<jsize>(length);
    auto bytes = env->NewByteArray(count);
    if (bytes && count) env->SetByteArrayRegion(bytes, 0, count, static_cast<const jbyte *>(data));
    return bytes;
  };
  const auto pathBytes = copy(path.data(), path.size());
  const auto stateBytes = env->ExceptionCheck() ? nullptr : copy(state, size);
  const bool saved = pathBytes && stateBytes && !env->ExceptionCheck() &&
      env->CallBooleanMethod(checkpoint, test, pathBytes, stateBytes);
  if (stateBytes) env->DeleteLocalRef(stateBytes);
  if (pathBytes) env->DeleteLocalRef(pathBytes);
  if (env->ExceptionCheck()) {
    env->ExceptionClear();
    return false;
  }
  return saved;
}

static bool savestate(libre2stream *sdata, JNIEnv *env, jobject checkpoint) {
  if (sdata->state->map.size() < 4 * 4096)
    return false;
  const string_view sensordir = sdata->hist->getsensordir();
  const auto *lastpo = sdata->hist->lastpoll();
  if (!lastpo) return false;
  const auto name = scanstate::makefilename(sensordir, lastpo->gettime());
  const std::unique_ptr<const char[]> filename(name.data());
  const auto *state = sdata->state->map.data();
  const auto size = sdata->state->map.size() * sizeof(state[0]);

  std::lock_guard<std::mutex> lock(sdata->hist->mutex);
  if (checkpoint) return writeGen1File(env, checkpoint, name, state, size);
  const auto old = getpreviousstate(sensordir);
  const std::unique_ptr<const char[]> oldFilename(old.data());
  const bool saved = writeall(name.data(), state, size) && scanstate::makelink(name);
  if (saved && old.data() && old != name) unlink(old.data());
  return saved;
}

// Keep alarm predicates in priority order for the native and Gen1 publishers.
static constexpr std::array<jlong,9> alarmPriority{
    isLowest,isHighest,isVeryHigh,isHigh,isVeryLow,isLow,isPreLow,isPreHigh,isAgain,
};
static auto alarmConditions(uint32_t mgL,float rate,const SensorGlucoseData *hist) {
  return std::array{
      mgL<glucoselowestmgL,mgL>hist->getmaxmgdL()*10,
      settings->veryhighAlarm(mgL),settings->highAlarm(mgL),
      settings->verylowAlarm(mgL),settings->lowAlarm(mgL),
      settings->prelowAlarm(mgL,rate),settings->prehighAlarm(mgL,rate),
      settings->availableAlarm() && hist->waiting,
  };
}
static jlong firstAlarm(unsigned mask) {
  for (unsigned i=0;i<alarmPriority.size();++i)
    if (mask & (1u<<i)) return alarmPriority[i];
  return 0;
}
static unsigned alarmMask(uint32_t mgL,float rate,const SensorGlucoseData *hist) {
  const auto active=alarmConditions(mgL,rate,hist);
  unsigned mask=0;
  for (unsigned i=0;i<active.size();++i)
    if (active[i]) mask|=1u<<i;
  return mask;
}
static jlong getalarmonly(uint32_t mgL,float rate,const SensorGlucoseData *hist) {
  return firstAlarm(alarmMask(mgL,rate,hist));
}
int getalarmcode(const uint32_t mgL, float drate, SensorGlucoseData *hist) {
  int res = getalarmonly(mgL, drate, hist) >> 48;
  hist->waiting = false;
  return res;
}
float threshold(float drate) { return glnearnull(drate) ? 0.0f : drate; }
extern "C" JNIEXPORT jfloat JNICALL fromjava(thresholdchange)(JNIEnv *envin,
                                                              jclass cl,
                                                              jfloat drate) {
  return threshold(drate);
}

extern double calibrateNow(const SensorGlucoseData *sens, const uint32_t time,
                           const double value);
static std::uint32_t calibratedMgL(uint32_t nu,uint32_t glval,const SensorGlucoseData *hist) {
  const double calibrated=calibrateNow(hist,nu,glval);
  return std::isnan(calibrated) ? glval*10 : std::uint32_t(round(calibrated*10.0));
}
static jlong packGlucoseResult(uint32_t mgL,float drate,jlong alarmcode) {
  // Rate x1000 in 16 bits; 0x8000 means no rate.
  const jlong rate=std::isnan(drate) ? jlong{0x8000} :
      std::clamp<jlong>(roundl(static_cast<long double>(drate)*1000),-0x7fff,0x7fff);
  return (rate & 0xffff)<<32 | alarmcode | mgL;
}
static jlong glucoselong(uint32_t nu, uint32_t glval, float drate,
                         const SensorGlucoseData *hist) {
  if (!glval) return 0;
  const auto mgL=calibratedMgL(nu,glval,hist);
  const auto res=packGlucoseResult(mgL,drate,getalarmonly(mgL,drate,hist));
  LOGGER("glucoselong=%" PRId64 "\n", res);
  return res;
}
struct Gen1PublicationPlan {
  bool managed{};
  bool clearError{};
  bool reactivate{};
  bool notify{};
  bool clearWaiting{};
  bool markBluetoothOn{};
};

static jlong gen1GlucoseResult(uint32_t now,uint32_t glucose,float rate,const SensorGlucoseData *history,
        const libre2_imp::BleWindowMerger &pack,const sensor *entry,Gen1PublicationPlan *plan,bool resolved=false) {
  const auto *config=settings->data();
  const bool enabled[]{config->hasveryhighalarm(),config->hashighalarm(),config->hasverylowalarm(),
      config->haslowalarm(),config->hasprelowalarm(),config->hasprehighalarm(),
      config->hasavailablealarm()};
  unsigned flags=0;
  for(unsigned i=0;i<std::size(enabled);++i) if(enabled[i]) flags|=1u<<i;
  const auto rateBits=std::bit_cast<std::uint32_t>(rate);
  std::array<std::int16_t,52> words{
      std::int16_t(glucose),std::int16_t(glucose>>16),std::int16_t(rateBits),std::int16_t(rateBits>>16),
      std::int16_t(flags),
  };
  const std::uint32_t thresholds[]{std::uint32_t(glucoselowestmgL),std::uint32_t(history->getmaxmgdL()*10),
      config->averyhighget(),config->ahighget(),config->averylowget(),config->alowget(),
      config->aprelowget(),config->aprehighget()};
  for(unsigned i=0;i<std::size(thresholds);++i) {
    words[5+2*i]=std::int16_t(thresholds[i]);
    words[6+2*i]=std::int16_t(thresholds[i]>>16);
  }
  const auto store=[&](unsigned slot,std::uint64_t value,unsigned count) {
    for(unsigned i=0;i<count;++i) words[slot+i]=std::int16_t(value>>(16*i));
  };
  store(25,now,2);
  const auto *info=history->getinfo();
  const auto calibrationCount=info->caliNr;
  const bool validCalibrationCount=calibrationCount<=std::size(info->caliPara);
  if (validCalibrationCount && calibrationCount) {
    const auto calibration=info->caliPara[calibrationCount-1];
    store(28,calibration.time,2);
    store(30,std::bit_cast<std::uint64_t>(calibration.a),4);
    store(34,std::bit_cast<std::uint64_t>(calibration.b),4);
  }
  words[44]=validCalibrationCount ? std::int16_t(calibrationCount) : 0;
  words[45]=config->DoCalibrate;
  words[46]=1;
  words[47]=history->waiting;
  words[48]=plan!=nullptr;
  words[51]=resolved;
  words[38]=entry && entry->finished!=0;
  words[39]=entry && entry->wasRemovedByUser();
  if (!pack(words) || words[43]!=1) {
    LOGSTRING("LIBRE2_DIAG stage=publication result=gen1-bridge-unavailable\n");
    return 0;
  }
  for (const unsigned flag:{40u,41u,42u,49u,50u})
    if (words[flag]!=0 && words[flag]!=1) return 0;
  std::uint64_t bits=0;
  for (unsigned i=0;i<4;++i) bits|=std::uint64_t(std::uint16_t(words[21+i]))<<(16*i);
  const auto alarm=bits>>48;
  if ((glucose && !std::uint32_t(bits)) ||
      (alarm!=0 && alarm!=3 && alarm!=4 && alarm!=5 && alarm!=6 && alarm!=7 &&
       alarm!=16 && alarm!=17 && alarm!=18 && alarm!=19)) return 0;
  if (plan) *plan={true,words[40]!=0,words[41]!=0,words[42]!=0,words[49]!=0,words[50]!=0};
  return std::bit_cast<jlong>(bits);
}

// extern const SensorGlucoseData * getlaststream(const uint32_t);
extern std::pair<const SensorGlucoseData *, int>
getlaststream(const uint32_t nu);
extern "C" JNIEXPORT jlongArray JNICALL fromjava(getLastGlucoseWithGen1Publication)(JNIEnv *env, jclass, jobject processor) {
  auto nu = time(nullptr);
  if (const auto [hist, _] = getlaststream(nu); hist) {
    const ScanData *poll = hist->lastValidStream();
    if (poll) {
      jlong uit[2];
      uit[0] = poll->gettime();
      if (hist->isLibre2() && hist->getsensorgen()==1) {
        const auto pack=makeBleWindowMerger(env,processor);
        if (!pack) return nullptr;
        uit[1]=gen1GlucoseResult(poll->gettime(),poll->getmgdL(),poll->getchange(),hist,pack,nullptr,nullptr,poll->hasResolvedGlucose());
        if (!uit[1]) return nullptr;
      } else {
        uit[1]=glucoselong(poll->gettime(),poll->getmgdL(),poll->getchange(),hist);
      }
      jlongArray juit = env->NewLongArray(2);
      env->SetLongArrayRegion(juit, 0, 2, uit);
      return juit;
    }
  }
  return nullptr;
}

extern "C" JNIEXPORT void JNICALL fromjava(addGlucoseInjection)(
    JNIEnv *env, jclass cl, jlong timestamp, jfloat glucose, jstring sensorId) {
  if (!sensors || !sensorId)
    return;
  const char *str = env->GetStringUTFChars(sensorId, NULL);
  if (!str)
    return;

  if (timestamp > 0) {
    int ind = -1;
    auto *list = sensors->sensorlist();
    if (list) {
      ind = sensors->sensorindexshort(str);
      if (ind < 0) {
        ind = sensors->addsensor(std::string_view(str));
      }
    }

    if (ind >= 0) {
      if (SensorGlucoseData *hist = sensors->getSensorData(ind)) {
        if (hist->error()) {
          env->ReleaseStringUTFChars(sensorId, str);
          return;
        }

        auto *info = hist->getinfo();
        if (!info) {
          env->ReleaseStringUTFChars(sensorId, str);
          return;
        }

        uint32_t start = hist->getstarttime();
        if (!start && timestamp > 3600) {
          start = timestamp - 3600;
          info->starttime = start;
          syncListStarttime(hist, start);
        }

        int lifeCount = 0;
        if (start > 0 && timestamp >= start) {
          lifeCount = (timestamp - start) / 60;
        }

        uint16_t mgVal = (uint16_t)(glucose * 10.0f);
        int pos = hist->getScanendhistory();

        if (pos >= 0 && pos < hist->maxpos()) {
          hist->savenewhistory(pos, lifeCount, mgVal);
        }

        setstreaming(hist);
      }
    }
  }
  env->ReleaseStringUTFChars(sensorId, str);
}

static SensorGlucoseData *ensureDirectStreamShellForId(const char *sensorId,
                                                       uint32_t startTimeSec,
                                                       size_t minimumRecords) {
  if (!sensors || !sensorId || !sensorId[0]) {
    return nullptr;
  }
  return sensors->ensureDirectStreamShell(std::string_view(sensorId),
                                          startTimeSec, minimumRecords);
}

static bool isManagedDirectStreamSensorId(JNIEnv *env, const char *sensorId) {
  if (!env || !sensorId || !sensorId[0]) {
    return false;
  }
  static jclass sensorIdentityClass = nullptr;
  static jmethodID usesNativeDirectStreamShellMethod = nullptr;
  if (!sensorIdentityClass) {
    jclass localClass = env->FindClass("tk/glucodata/SensorIdentity");
    if (!localClass) {
      LOGSTRING("FindClass(tk/glucodata/SensorIdentity) failed\n");
      env->ExceptionClear();
      return false;
    }
    sensorIdentityClass = reinterpret_cast<jclass>(env->NewGlobalRef(localClass));
    env->DeleteLocalRef(localClass);
    if (!sensorIdentityClass) {
      return false;
    }
  }
  if (!usesNativeDirectStreamShellMethod) {
    usesNativeDirectStreamShellMethod = env->GetStaticMethodID(
        sensorIdentityClass, "usesNativeDirectStreamShell",
        "(Ljava/lang/String;)Z");
    if (!usesNativeDirectStreamShellMethod) {
      LOGSTRING("GetStaticMethodID(SensorIdentity.usesNativeDirectStreamShell) failed\n");
      env->ExceptionClear();
      return false;
    }
  }
  jstring jsensor = env->NewStringUTF(sensorId);
  if (!jsensor) {
    return false;
  }
  const jboolean managed = env->CallStaticBooleanMethod(
      sensorIdentityClass, usesNativeDirectStreamShellMethod, jsensor);
  env->DeleteLocalRef(jsensor);
  if (env->ExceptionCheck()) {
    env->ExceptionDescribe();
    env->ExceptionClear();
    return false;
  }
  return managed == JNI_TRUE;
}

static void seedDirectStreamStateIfMissing(SensorGlucoseData *hist,
                                           time_t timestamp) {
  if (!hist) {
    return;
  }
  const string_view sensordir = hist->getsensordir();
  auto prevstate = getpreviousstate(sensordir);
  const bool hasstate = prevstate.data() != nullptr;
  delete[] prevstate.data();
  if (hasstate) {
    return;
  }
  const time_t stateTime = timestamp > 0 ? timestamp : time(nullptr);
  scanstate seeded(defaultscanstate);
  if (data_t *mess = seeded.alloc(1)) {
    mess->buf[0] = 0;
    seeded.setpos(MESS, mess);
    auto name = scanstate::makefilename(sensordir, stateTime);
    auto *state = seeded.map.data();
    writeall(name.data(), state, seeded.map.size() * sizeof(state[0]));
    scanstate::makelink(name);
    delete[] name.data();
  }
}

static void syncListStarttime(SensorGlucoseData *hist, uint32_t start) {
  if (!hist || !sensors || !Sensoren::validSensorStarttime(start))
    return;
  sensors->setSensorStarttime(hist->sensorIndex, start);
}

static int compactRawMgdl(jfloat rawGlucose) {
  if (rawGlucose <= 0.0f)
    return 0;
  constexpr float mgdlToMmol = 1.0f / 18.0182f;
  return (int)roundf(rawGlucose * mgdlToMmol * 10.0f);
}

static bool storeGlucoseStreamSample(SensorGlucoseData *hist, const char *sensorId,
                                     jlong timestamp, jfloat glucose,
                                     jfloat rawGlucose, jfloat temperatureC,
                                     bool overwriteRaw, bool overwriteTemp,
                                     bool quiet, int *rewindFrom, bool primaryIsResolved = false,
                                     bool onlyIfMissing = false, bool localSource = false,
                                     int trend = 0) {
  if (!hist || hist->error() || timestamp <= 0)
    return false;
  auto *info = hist->getinfo();
  if (!info)
    return false;

  std::unique_lock<std::recursive_mutex> writing(SensorGlucoseData::pollWriteMutex());
  uint32_t start = info->starttime;
  // Gap-only writes require an existing grid. A sample before that grid must
  // not land in slot 0.
  if (onlyIfMissing && (!start || timestamp < start))
    return false;
  if (!start && timestamp > 3600) {
    start = timestamp - 3600;
    info->setStreamStart(start);
    syncListStarttime(hist, start);
  }

  // Dexcom stores one reading per 5-minute sensor slot, not per minute.
  // Readings mirrored from the watch at minute indices ran the stream end far
  // past the live slot, so no backfill was requested any more (#767).
  const bool dexslots = hist->isDexcom();
  int lifeCount = 0;
  if (start > 0 && timestamp >= start)
    lifeCount = dexslots ? hist->dexSlotFor(timestamp)
                         : (timestamp - start) / 60;
  const uint16_t mgVal = (uint16_t)(glucose * 10.0f);

  if (!hist->validPollIndex(lifeCount)) {
    // Capacity failures remain loud even for a bulk reconciliation: unlike a
    // successful duplicate write, this is lost medical data.
    LOGGER("%s: live reading at %lld DROPPED, lifeCount=%lld outside poll "
           "capacity=%zu (starttime=%u)\n",
           sensorId, (long long)timestamp, (long long)lifeCount,
           hist->pollStorageCapacity(), start);
    return false;
  }

  int preservedRaw = 0;
  uint16_t preservedTemp = 0;
  const int storedGlucose = mgVal | (primaryIsResolved ? ScanData::resolvedGlucoseFlag : 0);
  const ScanData *pollsbuf = hist->getPollsData();
  const bool fillsPollGap = pollsbuf && pollsbuf[lifeCount].g <= 0;
  const bool changesPollGlucose = pollsbuf && pollsbuf[lifeCount].g != storedGlucose;
  const bool managedLibre3 = info->managedFamilyCode() == 9u;
  const bool changesEarlierLibre3Slot =
      managedLibre3 && changesPollGlucose && lifeCount < hist->pollcount();
  // Check and write under the same lock as the live driver. Filtering a chunk
  // in Kotlin first would still let a live write be overwritten between them.
  if (onlyIfMissing && !fillsPollGap)
    return false;
  // The driver's own reading for a slot wins; a mirrored copy only fills a
  // slot it missed.
  if (dexslots && lifeCount < hist->pollcount() && !fillsPollGap)
    return false;
  // Nightscout keys uploads by timestamp. Keep the original identity when a
  // newer clinical value replaces a Libre 3 reading in the same minute slot.
  if (managedLibre3 && pollsbuf && !fillsPollGap && pollsbuf[lifeCount].gettime())
    timestamp = pollsbuf[lifeCount].gettime();
  if (hist->hasStreamID(lifeCount)) {
    const RawData *rawbuf = hist->getRawPollsData();
    if (rawbuf)
      preservedRaw = rawbuf[lifeCount].raw;
    preservedTemp = hist->getTempForPoll(lifeCount);
  }
  if (overwriteRaw && rawGlucose > 0.0f)
    preservedRaw = compactRawMgdl(rawGlucose);
  if (overwriteTemp && temperatureC > 0.0f)
    preservedTemp = static_cast<uint16_t>(temperatureC * 10.0f);

  // The sensor classified this minute once, in its live frame. A backfilled or
  // mirrored copy of the minute carries no class and must not erase it.
  if (managedLibre3)
    trend = keptTrendClass(trend, pollsbuf ? pollsbuf + lifeCount : nullptr, fillsPollGap);

  const float change = derivechangeforsample(hist->getPollsData(), 0, lifeCount,
                                             mgVal, timestamp, primaryIsResolved);
  // Persist before the sample, under the same lock as peer imports. A process
  // restart or temporary disconnect must not turn local history into peer data.
  if (localSource && !hist->wearHistoryOrigin.markLocal(hist->getsensordir())) {
    LOGGER("cannot persist local Wear history provenance for %s\n", sensorId);
    return false;
  }
  const bool stored =
      dexslots ? (quiet ? hist->savepollallIDsQuiet<300>(
                              timestamp, lifeCount, storedGlucose, trend, change,
                              preservedRaw, preservedTemp)
                        : hist->savepollallIDs<300>(timestamp, lifeCount,
                                                    storedGlucose, trend, change,
                                                    preservedRaw, preservedTemp))
      : quiet ? hist->savepollallIDsQuiet<60>(timestamp, lifeCount, storedGlucose,
                                              trend, change, preservedRaw,
                                              preservedTemp)
              : hist->savepollallIDs<60>(timestamp, lifeCount, storedGlucose, trend,
                                         change, preservedRaw, preservedTemp);
  if (stored && changesPollGlucose && managedLibre3)
    healthConnectBackfillProgress.rewind(hist, lifeCount, info->healthconnectiter);
  if (stored && lifeCount <= UINT16_MAX) {
    if (changesEarlierLibre3Slot)
      hist->nightscoutHistoryProgress.rewind(static_cast<uint16_t>(lifeCount), info->nightiter);
    else if (fillsPollGap)
      NightscoutHistoryProgress::lowerCursor(static_cast<uint16_t>(lifeCount), info->nightiter);
  }
  writing.unlock();
  if (!stored)
    return false;

  if (backup) {
    if (rewindFrom) {
      *rewindFrom = *rewindFrom < 0 ? lifeCount : std::min(*rewindFrom, lifeCount);
    } else {
      hist->backstream(lifeCount);
      hist->backhistory(lifeCount);
    }
  }
  return true;
}

static bool addGlucoseStreamInternal(JNIEnv *env, jlong timestamp, jfloat glucose,
                                     jfloat rawGlucose, jfloat temperatureC,
                                     jstring sensorId, bool overwriteRaw,
                                     bool overwriteTemp) {
  if (!sensors || !sensorId)
    return false;
  const char *str = env->GetStringUTFChars(sensorId, NULL);
  if (!str)
    return false;

  bool stored = false;
  bool localSource = false;
#ifdef WEAROS
  localSource = isManagedDirectStreamSensorId(env, str);
#endif
  if (timestamp > 0) {
    if (SensorGlucoseData *hist = ensureDirectStreamShellForId(str, 0)) {
      seedDirectStreamStateIfMissing(hist, timestamp);
      stored = storeGlucoseStreamSample(
          hist, str, timestamp, glucose, rawGlucose, temperatureC,
          overwriteRaw, overwriteTemp, false, nullptr, false, false, localSource);
      if (stored)
        setstreaming(hist);
    }
  }
  env->ReleaseStringUTFChars(sensorId, str);
  return stored;
}

extern "C" JNIEXPORT jboolean JNICALL fromjava(addGlucoseStream)(
    JNIEnv *env, jclass cl, jlong timestamp, jfloat glucose, jstring sensorId) {
  return addGlucoseStreamInternal(env, timestamp, glucose, 0.0f, 0.0f, sensorId,
                                  false, false)
             ? JNI_TRUE
             : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL fromjava(addGlucoseStreamWithTemp)(
    JNIEnv *env, jclass cl, jlong timestamp, jfloat glucose, jfloat temperatureC,
    jstring sensorId) {
  return addGlucoseStreamInternal(env, timestamp, glucose, 0.0f, temperatureC,
                                  sensorId, false, true)
             ? JNI_TRUE
             : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL fromjava(addGlucoseStreamBatchWithTemp)(
    JNIEnv *env, jclass cl, jlongArray timestamps, jfloatArray glucoses,
    jfloatArray temperatures, jstring sensorId) {
  if (!sensors || !timestamps || !glucoses || !temperatures || !sensorId)
    return 0;
  const jsize count = env->GetArrayLength(timestamps);
  if (count <= 0 || env->GetArrayLength(glucoses) != count ||
      env->GetArrayLength(temperatures) != count)
    return 0;

  const char *str = env->GetStringUTFChars(sensorId, nullptr);
  jlong *timeValues = env->GetLongArrayElements(timestamps, nullptr);
  jfloat *glucoseValues = env->GetFloatArrayElements(glucoses, nullptr);
  jfloat *temperatureValues = env->GetFloatArrayElements(temperatures, nullptr);
  if (!str || !timeValues || !glucoseValues || !temperatureValues) {
    if (temperatureValues)
      env->ReleaseFloatArrayElements(temperatures, temperatureValues, JNI_ABORT);
    if (glucoseValues)
      env->ReleaseFloatArrayElements(glucoses, glucoseValues, JNI_ABORT);
    if (timeValues)
      env->ReleaseLongArrayElements(timestamps, timeValues, JNI_ABORT);
    if (str)
      env->ReleaseStringUTFChars(sensorId, str);
    return 0;
  }

  jint stored = 0;
  bool localSource = false;
#ifdef WEAROS
  localSource = isManagedDirectStreamSensorId(env, str);
#endif
  jlong firstTimestamp = 0;
  for (jsize index = 0; index < count && firstTimestamp <= 0; ++index)
    firstTimestamp = timeValues[index];
  if (SensorGlucoseData *hist = ensureDirectStreamShellForId(str, 0)) {
    seedDirectStreamStateIfMissing(hist, firstTimestamp);
    int rewindFrom = -1;
    for (jsize index = 0; index < count; ++index) {
      if (storeGlucoseStreamSample(
              hist, str, timeValues[index], glucoseValues[index], 0.0f,
              temperatureValues[index], false, true, true, &rewindFrom,
              false, false, localSource)) {
        ++stored;
      }
    }
    if (rewindFrom >= 0 && backup) {
      hist->backstream(rewindFrom);
      hist->backhistory(rewindFrom);
    }
    if (stored > 0)
      setstreaming(hist);
  }

  env->ReleaseFloatArrayElements(temperatures, temperatureValues, JNI_ABORT);
  env->ReleaseFloatArrayElements(glucoses, glucoseValues, JNI_ABORT);
  env->ReleaseLongArrayElements(timestamps, timeValues, JNI_ABORT);
  env->ReleaseStringUTFChars(sensorId, str);
  return stored;
}

// Raw-carrying sibling of addGlucoseStreamBatchWithTemp, for drivers whose
// history mirror is minute-index-addressed and idempotent (Sibionics, Anytime).
// The point of the batch form is what happens *around* the loop, not the loop:
// one shell resolve, one seedDirectStreamStateIfMissing (stat + read + alloc),
// quiet writes that skip the per-sample LOGGER, a single backstream/backhistory
// rewind from the lowest index touched, and one setstreaming. Mirroring a
// 4867-sample history one call at a time cost all of that per reading.
static jlong ensureSensorShellInternal(const char *str, jlong startTimeSec,
                                       size_t minimumRecords);

static jint addGlucoseStreamBatchWithRawTempInternal(
    JNIEnv *env, jlongArray timestamps, jfloatArray glucoses,
    jfloatArray raws, jfloatArray temperatures, jstring sensorId, bool primaryIsResolved,
    bool wearPeerImport = false, bool forceOnlyMissing = false,
    jintArray trends = nullptr, jlong sourceOrigin = 0, bool repairOnly = false) {
  if (!sensors || !timestamps || !glucoses || !raws || !temperatures ||
      !sensorId)
    return 0;
  const jsize count = env->GetArrayLength(timestamps);
  if (count <= 0 || env->GetArrayLength(glucoses) != count ||
      env->GetArrayLength(raws) != count ||
      env->GetArrayLength(temperatures) != count ||
      (trends && env->GetArrayLength(trends) != count))
    return 0;

  std::vector<jint> trendValues;
  if (trends) {
    trendValues.resize(count);
    env->GetIntArrayRegion(trends, 0, count, trendValues.data());
  }
  const char *str = env->GetStringUTFChars(sensorId, nullptr);
  jlong *timeValues = env->GetLongArrayElements(timestamps, nullptr);
  jfloat *glucoseValues = env->GetFloatArrayElements(glucoses, nullptr);
  jfloat *rawValues = env->GetFloatArrayElements(raws, nullptr);
  jfloat *temperatureValues = env->GetFloatArrayElements(temperatures, nullptr);
  if (!str || !timeValues || !glucoseValues || !rawValues ||
      !temperatureValues) {
    if (temperatureValues)
      env->ReleaseFloatArrayElements(temperatures, temperatureValues, JNI_ABORT);
    if (rawValues)
      env->ReleaseFloatArrayElements(raws, rawValues, JNI_ABORT);
    if (glucoseValues)
      env->ReleaseFloatArrayElements(glucoses, glucoseValues, JNI_ABORT);
    if (timeValues)
      env->ReleaseLongArrayElements(timestamps, timeValues, JNI_ABORT);
    if (str)
      env->ReleaseStringUTFChars(sensorId, str);
    return 0;
  }

  jint stored = 0;
  jlong firstTimestamp = 0;
  for (jsize index = 0; index < count && firstTimestamp <= 0; ++index)
    firstTimestamp = timeValues[index];
  // Classification, shell initialization and import are atomic with local
  // writes. A Kotlin ownership check followed by a JNI write leaves a race.
  std::unique_lock<std::recursive_mutex> importing(SensorGlucoseData::pollWriteMutex(),
                                                  std::defer_lock);
  bool protectLocalHistory = forceOnlyMissing;
  bool localSource = false;
#ifdef WEAROS
  const bool managed = isManagedDirectStreamSensorId(env, str);
  localSource = !wearPeerImport && managed;
#endif
  SensorGlucoseData *hist = nullptr;
  if (wearPeerImport) {
    importing.lock();
    hist = sensors->getSensorData(str);
    if (!hist)
      hist = sensors->gethistshort(str);
    if (hist && hist->error())
      hist = nullptr;
    const bool aidex = hist ? hist->isAiDex() : std::string_view(str).starts_with("X-");
    const bool hasSamples = hist && hist->pollcount() > 0;
    const bool temporaryOrigin = hist && hist->hasTemporaryStreamOrigin();
    const jlong establishedOrigin = hist && !temporaryOrigin ? hist->getstarttime() : 0;
#ifdef WEAROS
    if (hist) {
      const bool legacyMirror = !managed && hist->isMirrorShell() &&
                                hist->getinfo()->managedFamilyCode() == 0;
      protectLocalHistory |= hist->wearHistoryOrigin.protectsExisting(
          hist->getsensordir(), hasSamples, legacyMirror);
    }
#endif
    // Abbott BLE IDs are not elapsed-minute indices. A populated store with
    // no origin also has no grid on which this writer can safely place data.
    // AiDex BLE can reset its origin and rounds slots differently from this
    // writer. Keep optional repair off its grid and let pending local setup
    // establish its own origin before accepting ordinary history.
    if ((hist && hist->isLibre2() && hist->hasLibrePatchInfo()) ||
        (hasSamples && !establishedOrigin) ||
        (aidex && (repairOnly || (temporaryOrigin && protectLocalHistory)))) {
      hist = nullptr;
    } else if ((!protectLocalHistory || temporaryOrigin) && firstTimestamp > 0 &&
               (!repairOnly || !establishedOrigin)) {
      // The sender's hint and the fallback are only for new origins. Passing
      // an older origin to the shell initializer would reindex existing polls.
      const jlong originHint = aidex ? 0 : sourceOrigin;
      const jlong start = establishedOrigin ? establishedOrigin
          : originHint > 0 && originHint <= firstTimestamp ? originHint
          : std::max<jlong>(1, firstTimestamp - 3600);
      // A fresh generic mirror normally has at least 15 days of minute slots.
      // Reserving history before its first tail must leave it comparable
      // headroom for future live samples. Existing mappings never resize here.
      size_t minimumRecords = 0;
      if (!establishedOrigin && originHint > 0 && firstTimestamp - start > 3600) {
        const auto reservedMinutes = std::min<jlong>((firstTimestamp - start) / 60, 4 * 24 * 60);
        minimumRecords = 15 * 24 * 60 + static_cast<size_t>(reservedMinutes);
      }
      hist = reinterpret_cast<SensorGlucoseData *>(ensureSensorShellInternal(
          str, start, minimumRecords));
#ifdef WEAROS
      // Preserve unknown provenance on legacy mirrors, even when their shape
      // permits revisions. A populated store is never relabeled peer-only.
      // A pre-created temporary shell can be waiting for its local driver.
      // Receiving its first history does not prove that the store is peer-only.
      if (hist && !protectLocalHistory && !hasSamples && !temporaryOrigin &&
          !hist->wearHistoryOrigin.markPeerOnly(hist->getsensordir())) {
        LOGGER("cannot persist peer-only Wear history provenance for %s\n", str);
        hist = nullptr;
      }
#endif
    }
  } else {
    hist = ensureDirectStreamShellForId(str, 0);
  }
  if (hist) {
    if (!protectLocalHistory)
      seedDirectStreamStateIfMissing(hist, firstTimestamp);
    int rewindFrom = -1;
    for (jsize index = 0; index < count; ++index) {
      // The shell's existing grid is authoritative. A sample before its
      // origin cannot be represented without remapping existing samples.
      if (wearPeerImport && timeValues[index] < hist->getstarttime())
        continue;
      if (storeGlucoseStreamSample(
              hist, str, timeValues[index], glucoseValues[index],
              rawValues[index], temperatureValues[index], true, true, true,
              &rewindFrom, primaryIsResolved, protectLocalHistory || repairOnly, localSource,
              trends ? trendValues[index] : 0)) {
        ++stored;
      }
    }
    if (rewindFrom >= 0 && backup) {
      hist->backstream(rewindFrom);
      hist->backhistory(rewindFrom);
    }
    if (stored > 0 && !protectLocalHistory)
      setstreaming(hist);
    if (!protectLocalHistory && !repairOnly && stored < count) {
      LOGGER("native mirror %s stored=%d/%d start=%u polls=%d capacity=%zu\n",
             str, stored, count, hist->getstarttime(), hist->pollcount(),
             hist->pollStorageCapacity());
    }
  }

  env->ReleaseFloatArrayElements(temperatures, temperatureValues, JNI_ABORT);
  env->ReleaseFloatArrayElements(raws, rawValues, JNI_ABORT);
  env->ReleaseFloatArrayElements(glucoses, glucoseValues, JNI_ABORT);
  env->ReleaseLongArrayElements(timestamps, timeValues, JNI_ABORT);
  env->ReleaseStringUTFChars(sensorId, str);
  return stored;
}

extern "C" JNIEXPORT jint JNICALL fromjava(importWearGlucoseStreamBatchWithRawTemp)(
    JNIEnv *env, jclass, jlongArray timestamps, jfloatArray glucoses,
    jfloatArray raws, jfloatArray temperatures, jstring sensorId, jboolean localOwner,
    jlong sourceOrigin, jboolean repairOnly) {
  return addGlucoseStreamBatchWithRawTempInternal(env, timestamps, glucoses, raws,
                                                 temperatures, sensorId, false, true, localOwner,
                                                 nullptr, sourceOrigin, repairOnly);
}

extern "C" JNIEXPORT jint JNICALL fromjava(addGlucoseStreamBatchWithRawTemp)(
    JNIEnv *env, jclass, jlongArray timestamps, jfloatArray glucoses,
    jfloatArray raws, jfloatArray temperatures, jstring sensorId) {
  return addGlucoseStreamBatchWithRawTempInternal(env, timestamps, glucoses, raws,
                                                 temperatures, sensorId, false);
}

extern "C" JNIEXPORT jint JNICALL fromjava(addGlucoseStreamBatchWithTrend)(
    JNIEnv *env, jclass, jlongArray timestamps, jfloatArray glucoses,
    jfloatArray raws, jfloatArray temperatures, jintArray trends, jstring sensorId) {
  return addGlucoseStreamBatchWithRawTempInternal(env, timestamps, glucoses, raws,
                                                 temperatures, sensorId, false, false,
                                                 false, trends);
}

extern "C" JNIEXPORT jint JNICALL fromjava(addResolvedGlucoseStreamBatchWithRawTemp)(
    JNIEnv *env, jclass, jlongArray timestamps, jfloatArray glucoses,
    jfloatArray raws, jfloatArray temperatures, jstring sensorId) {
  return addGlucoseStreamBatchWithRawTempInternal(env, timestamps, glucoses, raws,
                                                 temperatures, sensorId, true);
}

extern "C" JNIEXPORT jboolean JNICALL fromjava(addGlucoseStreamWithRawTemp)(
    JNIEnv *env, jclass cl, jlong timestamp, jfloat glucose, jfloat rawGlucose,
    jfloat temperatureC, jstring sensorId) {
  return addGlucoseStreamInternal(env, timestamp, glucose, rawGlucose,
                                  temperatureC, sensorId, true, true)
             ? JNI_TRUE
             : JNI_FALSE;
}

static jlong ensureSensorShellInternal(const char *str, jlong startTimeSec,
                                       size_t minimumRecords) {
  const std::lock_guard<std::recursive_mutex> writing(SensorGlucoseData::pollWriteMutex());
  SensorGlucoseData *hist =
      ensureDirectStreamShellForId(str, static_cast<uint32_t>(startTimeSec),
                                   minimumRecords);
  if (!hist || hist->error()) {
    return 0LL;
  }
  seedDirectStreamStateIfMissing(hist, static_cast<time_t>(startTimeSec));

  hist->clearSensorError();
  const int ind = hist->sensorIndex;
  // A Dexcom's slots are counted from the start the sensor reported; the
  // guess WearSync2 passes (first mirrored reading minus an hour) must not
  // move it, or mirrored and direct readings land on different slots.
  if (hist->isDexcom())
    startTimeSec = 0;
  if (auto *sens = sensors->getsensor(ind)) {
    sens->reactivateFromData();
    if (startTimeSec > 0 &&
        (sens->starttime == 0 ||
         static_cast<uint32_t>(startTimeSec) < sens->starttime)) {
      sens->starttime = static_cast<uint32_t>(startTimeSec);
    }
  }
  if (auto *info = hist->getinfo()) {
    if (startTimeSec > 0 &&
        (info->starttime == 0 ||
         static_cast<uint32_t>(startTimeSec) < info->starttime)) {
      info->setStreamStart(static_cast<uint32_t>(startTimeSec));
      syncListStarttime(hist, static_cast<uint32_t>(startTimeSec));
    }
  }

  return reinterpret_cast<jlong>(hist);
}

extern "C" JNIEXPORT jlong JNICALL fromjava(ensureSensorShell)(
    JNIEnv *env, jclass cl, jstring sensorId, jlong startTimeSec) {
  if (!sensors || !sensorId)
    return 0LL;
  const char *str = env->GetStringUTFChars(sensorId, NULL);
  if (!str)
    return 0LL;
  const jlong result = ensureSensorShellInternal(str, startTimeSec, 0);
  env->ReleaseStringUTFChars(sensorId, str);
  return result;
}

extern "C" JNIEXPORT jlong JNICALL fromjava(ensureSensorShellWithCapacity)(
    JNIEnv *env, jclass cl, jstring sensorId, jlong startTimeSec,
    jint minimumRecords) {
  if (!sensors || !sensorId || minimumRecords <= 0)
    return 0LL;
  const char *str = env->GetStringUTFChars(sensorId, nullptr);
  if (!str)
    return 0LL;
  const jlong result = ensureSensorShellInternal(
      str, startTimeSec, static_cast<size_t>(minimumRecords));
  env->ReleaseStringUTFChars(sensorId, str);
  return result;
}

// Set the wear duration (days) for a direct-stream sensor (e.g. Ottai) by id. The
// AiDex helper aidexSetWearDays takes an aidexstream* and cannot be reused here —
// direct-stream sensors are plain SensorGlucoseData*. Writes info->wearduration2
// (minutes) so officialendtime()/expectedEndTime() and getmaxtime() reflect the
// real activated life.
extern "C" JNIEXPORT void JNICALL fromjava(setSensorWearDays)(
    JNIEnv *env, jclass cl, jstring sensorId, jint days) {
  // wearduration2 is uint16_t minutes, so past 45 days the product wraps into a
  // lifetime shorter than the sensor's; a garbage value must not land at all.
  constexpr const jint maxweardays = 0xFFFF / (24 * 60);
  if (!sensors || !sensorId || days <= 0 || days > maxweardays)
    return;
  const char *str = env->GetStringUTFChars(sensorId, NULL);
  if (!str)
    return;
  sensors->setWearDays(str, days);
  env->ReleaseStringUTFChars(sensorId, str);
}

// Record which managed driver family owns a direct-stream shell, so a phone that
// only receives the sensor over Clone can still say what it is. Written by the
// driver that holds the sensor; read anywhere a dataptr is in hand.
extern "C" JNIEXPORT void JNICALL fromjava(setSensorManagedFamily)(
    JNIEnv *env, jclass cl, jstring sensorId, jint code) {
  if (!sensors || !sensorId || code < 0 ||
      code > static_cast<jint>(SensorGlucoseData::Info::maxManagedFamilyCode))
    return;
  const char *str = env->GetStringUTFChars(sensorId, NULL);
  if (!str)
    return;
  if (SensorGlucoseData *hist = ensureDirectStreamShellForId(str, 0)) {
    if (!hist->error()) {
      if (auto *info = hist->getinfo()) {
        if (info->managedFamilyCode() != static_cast<unsigned>(code)) {
          info->setManagedFamilyCode(static_cast<unsigned>(code));
          LOGGER("setSensorManagedFamily: %s family=%d\n", str, code);
        }
      }
    }
  }
  env->ReleaseStringUTFChars(sensorId, str);
}

// The activation the Libre 3 driver counts lifeCount from, so the LibreView
// upload can number five-minute history the way the sensor does. Only a
// managed Libre 3 shell takes it (SensorGlucoseData::managedLibre3Activation).
extern "C" JNIEXPORT void JNICALL fromjava(setManagedLibre3Activation)(
    JNIEnv *env, jclass cl, jstring sensorId, jlong activationSec) {
  if (!sensors || !sensorId || activationSec <= 0 || activationSec > UINT32_MAX)
    return;
  const char *str = env->GetStringUTFChars(sensorId, nullptr);
  if (!str)
    return;
  if (SensorGlucoseData *hist = sensors->getSensorData(str)) {
    if (!hist->error() && hist->isManagedLibre3()) {
      auto *info = hist->getinfo();
      if (info->libreStarttime != static_cast<uint32_t>(activationSec)) {
        info->libreStarttime = static_cast<uint32_t>(activationSec);
        LOGGER("setManagedLibre3Activation: %s %lld\n", str, (long long)activationSec);
      }
    }
  }
  env->ReleaseStringUTFChars(sensorId, str);
}

extern "C" JNIEXPORT jboolean JNICALL fromjava(setSensorViewMode)(
    JNIEnv *env, jclass cl, jstring sensorId, jint mode) {
  if (!sensors || !sensorId || mode < 0 || mode > 3)
    return JNI_FALSE;
  const char *str = env->GetStringUTFChars(sensorId, nullptr);
  if (!str)
    return JNI_FALSE;
  // Exact identity only: do not create a shell or change a sensor sharing a suffix.
  const int index = sensors->sensorindex(str);
  env->ReleaseStringUTFChars(sensorId, str);
  auto *hist = index >= 0 ? sensors->getSensorData(index) : nullptr;
  if (!hist || hist->error() || !hist->getinfo())
    return JNI_FALSE;
  hist->getinfo()->viewMode = mode;
  return JNI_TRUE;
}

extern "C" JNIEXPORT jint JNICALL fromjava(getSensorManagedFamily)(
    JNIEnv *env, jclass cl, jlong dataptr) {
  if (!dataptr)
    return 0;
  const SensorGlucoseData *hist = reinterpret_cast<streamdata *>(dataptr)->hist;
  if (!hist)
    return 0;
  const auto *info = hist->getinfo();
  return info ? static_cast<jint>(info->managedFamilyCode()) : 0;
}

extern "C" JNIEXPORT jint JNICALL fromjava(getSensorStreamCapacity)(
    JNIEnv *env, jclass cl, jstring sensorId) {
  if (!sensors || !sensorId) return 0;
  const char *str = env->GetStringUTFChars(sensorId, nullptr);
  if (!str) return 0;
  const int index = sensors->sensorindex(str);
  env->ReleaseStringUTFChars(sensorId, str);
  auto *hist = index >= 0 ? sensors->getSensorData(index) : nullptr;
  return hist && !hist->error() ? static_cast<jint>(hist->pollStorageCapacity()) : 0;
}

extern "C" JNIEXPORT jboolean JNICALL fromjava(hasSensorStreamCapacity)(
    JNIEnv *env, jclass cl, jstring sensorId, jint minimumRecords) {
  if (!sensors || !sensorId || minimumRecords <= 0)
    return JNI_FALSE;
  const char *str = env->GetStringUTFChars(sensorId, nullptr);
  if (!str)
    return JNI_FALSE;
  SensorGlucoseData *hist = ensureDirectStreamShellForId(str, 0);
  const bool usable = hist && !hist->error();
  const bool ready = usable &&
      hist->pollStorageCapacity() >= static_cast<size_t>(minimumRecords);
  if (!ready) {
    LOGGER("native stream capacity unavailable for %s: required=%d capacity=%zu "
           "start=%u polls=%d\n", str, minimumRecords,
           usable ? hist->pollStorageCapacity() : 0,
           usable ? hist->getstarttime() : 0, usable ? hist->pollcount() : 0);
  }
  env->ReleaseStringUTFChars(sensorId, str);
  return ready ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL fromjava(rebaseDirectStreamWindow)(
    JNIEnv *env, jclass cl, jstring sensorId, jlong startTimeSec) {
  if (!sensors || !sensorId || startTimeSec <= 0)
    return;
  const char *str = env->GetStringUTFChars(sensorId, NULL);
  if (!str)
    return;

  if (SensorGlucoseData *hist =
          ensureDirectStreamShellForId(str, static_cast<uint32_t>(startTimeSec))) {
    seedDirectStreamStateIfMissing(hist, static_cast<time_t>(startTimeSec));
    if (!hist->error()) {
      hist->rebaseDirectStreamWindow(static_cast<uint32_t>(startTimeSec));
      syncListStarttime(hist, static_cast<uint32_t>(startTimeSec));
    }
  }

  env->ReleaseStringUTFChars(sensorId, str);
}

extern "C" JNIEXPORT void JNICALL
fromjava(addRawGlucoseStream)(JNIEnv *env, jclass cl, jlong timestamp,
                              jfloat rawGlucose, jstring sensorId) {
  if (!sensors || !sensorId)
    return;
  const char *str = env->GetStringUTFChars(sensorId, NULL);
  if (!str)
    return;

  if (timestamp > 0) {
    if (SensorGlucoseData *hist = ensureDirectStreamShellForId(str, 0)) {
      if (hist->error()) {
        env->ReleaseStringUTFChars(sensorId, str);
        return;
      }
      seedDirectStreamStateIfMissing(hist, timestamp);
      auto *info = hist->getinfo();
      if (!info) {
        env->ReleaseStringUTFChars(sensorId, str);
        return;
      }

      uint32_t start = info->starttime;
      if (!start && timestamp > 3600) {
        start = timestamp - 3600;
        info->starttime = start;
        syncListStarttime(hist, start);
      }

      int lifeCount = 0;
      if (start > 0 && timestamp >= start) {
        lifeCount = (timestamp - start) / 60;
      }

      if (hist->validPollIndex(lifeCount) && hist->hasStreamID(lifeCount)) {
        const ScanData &preserved = hist->getPollsData()[lifeCount];
        int preservedAuto = preserved.g;
        uint16_t preservedTemp = hist->getTempForPoll(lifeCount);
        int rawVal = 0;
        if (rawGlucose > 0) {
          rawVal = compactRawMgdl(rawGlucose);
        } else {
          const RawData *rawbuf = hist->getRawPollsData();
          if (rawbuf) {
            rawVal = rawbuf[lifeCount].raw;
          }
        }
        // See addGlucoseStreamInternal(): derive rather than storing a fake flat 0.0f.
        const float change = derivechangeforsample(hist->getPollsData(), 0, lifeCount,
                                                   preserved.getmgdL(), timestamp,
                                                   preserved.hasResolvedGlucose());
        hist->savepollallIDs<60>(timestamp, lifeCount, preservedAuto, 0, change,
                                 rawVal, preservedTemp);
        if (backup) {
          // See addGlucoseStream(): raw-lane rewrites need the same mirror
          // resend range so follower Room data can be corrected too.
          hist->backstream(lifeCount);
          hist->backhistory(lifeCount);
        }
        setstreaming(hist);
      }
    }
  }
  env->ReleaseStringUTFChars(sensorId, str);
}

extern double calibrateNow(const SensorGlucoseData *sens,
                           const ScanData &value);

using HistorySamples = std::map<jlong, std::pair<jlong, jlong>>;

// Libre 1/2 keep two signals: the minute BLE stream in polls and the sensor's
// own 15-minute history (FRAM via NFC, or the history values a BLE packet
// carries) in historydata -- Abbott's smoothed answer, ~16 minutes late. They
// are exported as the two lanes Data mode switches between: Auto is the
// stream, Raw is the history, paired by the sensor's minute id. Libre has no
// other raw lane here. AiDex native shells are Libre 2 by elimination;
// exclude them.
static bool hasLibreHistoryLane(const SensorGlucoseData *hist) {
  // Managed drivers' shells keep their own raw lane in rawpolls.
  return hist->isLibre2() && !hist->isAiDex() && hist->hasLibrePatchInfo();
}

// Gen1 exports a snapshot of the shared store. All calibration, source
// precedence, clock-minute matching and coverage decisions are made in Kotlin.
static bool usesGen1HistoryExport(const SensorGlucoseData *hist) {
  return hasLibreHistoryLane(hist) && hist->getsensorgen()==1;
}

static jlongArray exportGen1History(JNIEnv *env,jclass codec,const SensorGlucoseData *hist,
        jlong starttime,bool laneOnly) {
  if (!codec) return nullptr;
  const auto method=env->GetStaticMethodID(codec,"exportHistory","([JJJDDZZ)[J");
  if (!method) return nullptr;
  // Four words per row: timestamp, sensor minute, glucose in tenths,
  // resolved flag. Header counts delimit stored history, scans and polls.
  std::vector<jlong> input(3);
  const auto append=[&](jlong time,jlong id,jlong glucose,bool resolved) {
    input.push_back(time);
    input.push_back(id);
    input.push_back(glucose);
    input.push_back(resolved);
  };
  const int first=std::max(0,hist->getstarthistory());
  const int end=std::min(hist->getAllendhistory(),hist->maxpos());
  for (int pos=first;pos<end;++pos) {
    const auto *item=hist->getglucose(pos);
    if (!item->valid() || (laneOnly && item->gettime()<=starttime)) continue;
    append(item->gettime(),item->getid(),item->getsputnik(),false);
    ++input[0];
  }
  if (!laneOnly) {
    const auto collect=[&](auto readings,unsigned countSlot,bool includeOld) {
      for (const auto &item:readings) {
        if (!item.valid(0) || (!includeOld && item.t<=starttime)) continue;
        append(item.t,item.id,jlong(item.getmgdL())*10,item.hasResolvedGlucose());
        ++input[countSlot];
      }
    };
    collect(hist->getScandata(),1,false);
    // Older stream points still define the matching and coverage boundaries.
    collect(hist->getPolldata(),2,true);
  }
  const auto *info=hist->getinfo();
  const auto count=info->caliNr;
  const bool enabled=settings->data()->DoCalibrate && count>0 && count<=std::size(info->caliPara);
  const auto calibration=enabled?info->caliPara[count-1]:CaliPara{};
  if (input.size()>std::size_t(INT32_MAX)) return nullptr;
  const auto array=env->NewLongArray(jsize(input.size()));
  if (!array) return nullptr;
  env->SetLongArrayRegion(array,0,jsize(input.size()),input.data());
  if (env->ExceptionCheck()) { env->DeleteLocalRef(array); return nullptr; }
  const auto result=static_cast<jlongArray>(env->CallStaticObjectMethod(codec,method,array,
      starttime,jlong(calibration.time),jdouble(calibration.a),jdouble(calibration.b),
      jboolean(enabled),jboolean(laneOnly)));
  env->DeleteLocalRef(array);
  return env->ExceptionCheck()?nullptr:result;
}

// A history point with a stream reading this close on *both* sides is
// covered by the stream. Anywhere else it is the Auto line's only answer: in a
// stream gap, which is what NFC-only use and BLE dropouts need, and at a gap's
// edge, where dropping it would leave the line's last stream reading and the
// next history point further apart than the chart's 17-minute gap rule.
static constexpr uint32_t kStreamCoversHistorySec = 5 * 60;

static std::vector<uint32_t> streamTimes(const SensorGlucoseData *hist) {
  std::vector<uint32_t> times;
  for (const auto &item : hist->getPolldata()) {
    if (item.valid())
      times.push_back(item.t);
  }
  std::sort(times.begin(), times.end());
  return times;
}

static bool coveredByStream(const std::vector<uint32_t> &times, uint32_t t) {
  // First stream reading at or after t, and the last one at or before it.
  const auto after = std::lower_bound(times.begin(), times.end(), t);
  if (after != times.end() && *after == t)
    return true;
  const bool coveredAfter =
      after != times.end() && *after - t <= kStreamCoversHistorySec;
  const bool coveredBefore =
      after != times.begin() && t - *(after - 1) <= kStreamCoversHistorySec;
  return coveredBefore && coveredAfter;
}

// The stored history value in JNI units (mg/dL * 10), through the same native
// calibration appendPollHistory gives the stream, so the two lanes differ by
// what the sensor reported rather than by which of them was calibrated.
static jlong calibratedHistoryValue(const SensorGlucoseData *hist,
                                    const Glucose *item) {
  const double cali =
      calibrateNow(hist, item->gettime(), item->getsputnik() / 10.0);
  return !isnan(cali) ? (jlong)(cali * 10) : (jlong)item->getsputnik();
}

// Minute ids that hold a valid stream reading, ascending.
static std::vector<int> streamIds(const SensorGlucoseData *hist) {
  std::vector<int> ids;
  for (const auto &item : hist->getPolldata()) {
    if (item.valid())
      ids.push_back(item.id);
  }
  std::sort(ids.begin(), ids.end());
  return ids;
}

// Clock minutes (time / 60) that hold a valid stream reading, ascending. Room
// keeps one row per clock minute, so a history value with no stream reading at
// its own id but one in its clock minute -- the two writers' second offsets
// differ -- has to ride on that reading's row or one of the two lanes is lost.
static std::vector<uint32_t> streamClockMinutes(const SensorGlucoseData *hist) {
  std::vector<uint32_t> minutes;
  for (const auto &item : hist->getPolldata()) {
    if (item.valid())
      minutes.push_back(item.t / 60);
  }
  std::sort(minutes.begin(), minutes.end());
  return minutes;
}

// Each stream reading's History: the value stored for its own minute id, or
// else one stored for a missed id that lands in its clock minute.
struct LibreHistoryPairs {
  std::map<int, jlong> byId;
  std::map<uint32_t, jlong> byClockMinute;
};

static LibreHistoryPairs historyPairs(const SensorGlucoseData *hist) {
  LibreHistoryPairs pairs;
  const std::vector<int> streamed = streamIds(hist);
  const int start = std::max(0, hist->getstarthistory());
  const int end = std::min(hist->getAllendhistory(), hist->maxpos());
  for (int pos = start; pos < end; ++pos) {
    const Glucose *item = hist->getglucose(pos);
    if (!item->valid())
      continue;
    const jlong value = calibratedHistoryValue(hist, item);
    if (std::binary_search(streamed.begin(), streamed.end(), (int)item->getid()))
      pairs.byId[(int)item->getid()] = value;
    else
      pairs.byClockMinute[item->gettime() / 60] = value;
  }
  return pairs;
}

// Compose reads Room, while Libre NFC history is stored in historydata rather
// than polls. Export that 15-minute history so an NFC scan can populate the
// dashboard instead of only reaching native followers/LibreView. For Libre
// 1/2 a value whose minute id or clock minute the stream also has is exported
// with that stream reading (see appendPollHistory); the rest carry the history
// in the Raw lane, and in the Auto lane too where no stream reading is near
// enough to stand for it.
static void appendStoredHistory(const SensorGlucoseData *hist, jlong starttime,
                                HistorySamples &samples) {
  // Dexcom historydata contains saveDexFuture forecasts, including forecasts
  // whose timestamps are now in the past. Actual readings/backfill live in polls.
  // Keep this independent of the graph's prediction visibility setting.
  if (hist->isDexcom())
    return;

  const bool libreLanes = hasLibreHistoryLane(hist);
  const std::vector<uint32_t> stream =
      libreLanes ? streamTimes(hist) : std::vector<uint32_t>{};
  const std::vector<int> streamed =
      libreLanes ? streamIds(hist) : std::vector<int>{};
  const std::vector<uint32_t> streamMinutes =
      libreLanes ? streamClockMinutes(hist) : std::vector<uint32_t>{};
  const int start = std::max(0, hist->getstarthistory());
  const int end = std::min(hist->getAllendhistory(), hist->maxpos());
  for (int pos = start; pos < end; ++pos) {
    const Glucose *item = hist->getglucose(pos);
    if (!item->valid() || item->gettime() <= starttime)
      continue;
    if (!libreLanes) {
      samples[item->gettime()] = {(jlong)item->getsputnik(), 0};
      continue;
    }
    if (std::binary_search(streamed.begin(), streamed.end(),
                           (int)item->getid()) ||
        std::binary_search(streamMinutes.begin(), streamMinutes.end(),
                           item->gettime() / 60))
      continue;
    const jlong value = calibratedHistoryValue(hist, item);
    const bool covered = coveredByStream(stream, item->gettime());
    samples[item->gettime()] = {covered ? 0 : value, value};
  }
}

static bool rawOnlyPollValid(const ScanData &item, uint16_t rawVal,
                             jlong starttime) {
  return rawVal > 0 && item.t > starttime && item.id >= 0 &&
         item.t > 1598911200u && item.t < 2145909600u;
}

static void appendPollHistory(const SensorGlucoseData *hist, jlong starttime,
                              HistorySamples &samples) {
  auto polls = hist->getPolldata();
  static const double convfactordL = 18.0182;
  // Libre 1/2: the Raw lane is the sensor's history at the poll's own minute.
  // rawpolls holds only the uncompensated NFC trend minutes (saveScanTrend),
  // which are neither the stream nor the history and stay out of both lanes.
  const bool libreLanes = hasLibreHistoryLane(hist);
  const LibreHistoryPairs history =
      libreLanes ? historyPairs(hist) : LibreHistoryPairs{};

  for (const auto &item : polls) {
    const uint16_t rawVal = libreLanes ? 0 : hist->getRawForPoll(&item);
    const bool autoValid = item.valid();
    if ((!autoValid || item.t <= starttime) &&
        !rawOnlyPollValid(item, rawVal, starttime)) {
      continue;
    }

    jlong valAuto = 0;
    if (autoValid) {
      double cali = calibrateNow(hist, item);
      valAuto = !isnan(cali) ? (jlong)(cali * 10) : (jlong)item.getmgdL() * 10;
    }

    jlong valRaw = rawVal > 0 ? (jlong)(rawVal * convfactordL) : 0;
    if (libreLanes) {
      valRaw = 0;
      if (autoValid) {
        const auto byId = history.byId.find(item.id);
        const auto byMinute = history.byClockMinute.find(item.t / 60);
        if (byId != history.byId.end())
          valRaw = byId->second;
        else if (byMinute != history.byClockMinute.end())
          valRaw = byMinute->second;
      }
    }

    // BLE polls are the highest-resolution source and win exact timestamp
    // collisions with NFC history or scans.
    samples[item.t] = {valAuto, valRaw};
  }
}

static void appendScanHistory(const SensorGlucoseData *hist, jlong starttime,
                              HistorySamples &samples) {
  const auto scans = hist->getScandata();
  const bool libreLanes = hasLibreHistoryLane(hist);
  for (const auto &item : scans) {
    if (!item.valid() || item.t <= starttime)
      continue;

    const double cali = calibrateNow(hist, item);
    const jlong valAuto = !isnan(cali) ? (jlong)(cali * 10) : (jlong)item.getmgdL() * 10;

    // Scans have no dedicated raw lane like rawpolls.dat. Assignment is
    // intentional: a scan is a newer source than the periodic history point.
    // Libre 1/2: Room keeps one row per clock minute, so a history value
    // appendStoredHistory left in the scan's minute rides on the scan row,
    // or Room would keep one of the two and lose the other lane.
    jlong valRaw = 0;
    if (libreLanes) {
      const jlong minuteStart = (jlong)(item.t / 60) * 60;
      for (auto it = samples.lower_bound(minuteStart);
           it != samples.end() && it->first < minuteStart + 60;) {
        if (it->second.second > 0) {
          valRaw = it->second.second;
          it = samples.erase(it);
        } else {
          ++it;
        }
      }
    }
    samples[item.t] = {valAuto, valRaw};
  }
}

static jlongArray historySamplesToJava(JNIEnv *env,
                                       const HistorySamples &samples) {
  if (samples.empty())
    return nullptr;

  std::vector<jlong> result;
  result.reserve(samples.size() * 3);
  for (const auto &[time, values] : samples) {
    result.push_back(time);
    result.push_back(values.first);
    result.push_back(values.second);
  }

  jlongArray jresult = env->NewLongArray(result.size());
  env->SetLongArrayRegion(jresult, 0, result.size(), result.data());
  return jresult;
}

extern "C" JNIEXPORT jlongArray JNICALL
fromjava(getGlucoseHistoryManaged)(JNIEnv *env, jclass cl, jlong starttime,jclass codec) {
  // Use the user-selected main sensor instead of getlaststream() which picks
  // whichever sensor updated most recently — causing cross-sensor
  // contamination.
  const int mainIdx = sensors->infoblockptr()->current;
  const SensorGlucoseData *hist =
      (mainIdx >= 0) ? sensors->getSensorData(mainIdx) : nullptr;

  if (!hist)
    return nullptr;

  if (usesGen1HistoryExport(hist)) return exportGen1History(env,codec,hist,starttime,false);

  HistorySamples samples;
  appendStoredHistory(hist, starttime, samples);
  appendScanHistory(hist, starttime, samples);
  appendPollHistory(hist, starttime, samples);
  return historySamplesToJava(env, samples);
}

/**
 * Multi-sensor variant: get glucose history for a SPECIFIC sensor by its short
 * name. Unlike getGlucoseHistory() which always reads infoblockptr()->current,
 * this allows the Kotlin layer to sync ALL sensors into Room DB individually.
 *
 * Returns the same format: [time_sec, auto_mgdl*10, raw_mgdl*10, ...]
 * Returns null if sensor not found or has no data.
 */
extern "C" JNIEXPORT jlongArray JNICALL fromjava(getGlucoseHistoryForSensorManaged)(
    JNIEnv *env, jclass cl, jstring sensorName, jlong starttime,jclass codec) {
  if (!sensorName)
    return nullptr;

  const char *name = env->GetStringUTFChars(sensorName, NULL);
  if (!name)
    return nullptr;

  // Try full name first, then short name
  SensorGlucoseData *hist = sensors->getSensorData(name);
  if (!hist)
    hist = sensors->gethistshort(name);

  env->ReleaseStringUTFChars(sensorName, name);

  if (!hist)
    return nullptr;

  if (usesGen1HistoryExport(hist)) return exportGen1History(env,codec,hist,starttime,false);

  HistorySamples samples;
  appendStoredHistory(hist, starttime, samples);
  appendScanHistory(hist, starttime, samples);
  appendPollHistory(hist, starttime, samples);
  return historySamplesToJava(env, samples);
}

/**
 * The sensor's own history as a lane of its own: [time_sec, mgdl*10, ...],
 * every stored point after [starttime], whether or not the stream covers it.
 * Null for anything but a Libre 1/2 with history.
 */
extern "C" JNIEXPORT jlongArray JNICALL fromjava(getSensorHistoryLaneManaged)(
    JNIEnv *env, jclass cl, jstring sensorName, jlong starttime,jclass codec) {
  if (!sensors || !sensorName)
    return nullptr;

  const char *name = env->GetStringUTFChars(sensorName, NULL);
  if (!name)
    return nullptr;

  const SensorGlucoseData *hist = sensors->getSensorData(name);
  if (!hist)
    hist = sensors->gethistshort(name);

  env->ReleaseStringUTFChars(sensorName, name);

  if (!hist || hist->error() || !hasLibreHistoryLane(hist))
    return nullptr;
  if (usesGen1HistoryExport(hist)) return exportGen1History(env,codec,hist,starttime,true);

  std::vector<jlong> result;
  const int start = std::max(0, hist->getstarthistory());
  const int end = std::min(hist->getAllendhistory(), hist->maxpos());
  if (end > start)
    result.reserve((end - start) * 2);
  for (int pos = start; pos < end; ++pos) {
    const Glucose *item = hist->getglucose(pos);
    if (!item->valid() || item->gettime() <= starttime)
      continue;
    result.push_back(item->gettime());
    result.push_back(calibratedHistoryValue(hist, item));
  }
  if (result.empty())
    return nullptr;

  jlongArray jresult = env->NewLongArray(result.size());
  if (jresult)
    env->SetLongArrayRegion(jresult, 0, result.size(), result.data());
  return jresult;
}

// Whether the sensor's two lanes are its Stream and its own History -- the
// question the export answers -- for a card that cannot tell a Libre received
// over Clone from anything else.
extern "C" JNIEXPORT jboolean JNICALL fromjava(hasSensorHistoryLane)(
    JNIEnv *env, jclass cl, jlong dataptr) {
  if (!dataptr)
    return false;
  const SensorGlucoseData *hist = reinterpret_cast<streamdata *>(dataptr)->hist;
  return hist && !hist->error() && hasLibreHistoryLane(hist);
}

jlong glucoseback(uint32_t nu, uint32_t glval, float drate,
                  SensorGlucoseData *hist) {
  if (!glval)
    return 0LL;
  hist->setbluetoothOn(1);
  auto res = glucoselong(nu, glval, drate, hist);
  hist->waiting = false;
  return res;
}

static jlong gen1GlucoseBack(uint32_t now,uint32_t glucose,float rate,SensorGlucoseData *history,
        const libre2_imp::BleWindowMerger &pack,const sensor &entry,Gen1PublicationPlan &plan) {
  const auto result=gen1GlucoseResult(now,glucose,rate,history,pack,&entry,&plan);
  if (plan.markBluetoothOn) history->setbluetoothOn(1);
  if (plan.clearWaiting) history->waiting=false;
  return result;
}

extern void wakeuploader();

extern void wakestreamuploader();
extern void wakelibrecurrent();
static void wakelibreviewwithcurrent() {
#if !defined(WEAROS) && !defined(TESTMENU)
  if (settings->data()->LibreCurrentOnly) {
    LOGAR("wakelibrecurrent()");
    wakelibrecurrent();
  } else {
    LOGAR("!LibreCurrentOnly");
  }
#endif
}
static libre2_imp::BleWindowMerger makeBleWindowMerger(JNIEnv *env, jobject merger) {
  if (!merger) return {};
  const auto type = env->GetObjectClass(merger);
  if (!type) {
    if (env->ExceptionCheck()) env->ExceptionClear();
    return {};
  }
  const auto accept = env->GetMethodID(type, "accept", "(Ljava/lang/Object;)V");
  const auto write = accept ? env->GetMethodID(type,"writeRecord","([SLjava/nio/ByteBuffer;)Z") : nullptr;
  if (!write && env->ExceptionCheck() && accept) env->ExceptionClear();
  const auto resolve = accept ? env->GetMethodID(type,"writeHistoryResolved","([SLjava/nio/ByteBuffer;)J") : nullptr;
  if (!resolve && env->ExceptionCheck() && accept) env->ExceptionClear();
  env->DeleteLocalRef(type);
  if (!accept) {
    if (env->ExceptionCheck()) env->ExceptionClear();
    return {};
  }
  libre2_imp::BleWindowMerger processor = [env, merger, accept](std::span<std::int16_t> words) {
    if (words.empty() || words.size()>16384 || env->ExceptionCheck()) return false;
    const auto size = static_cast<jsize>(words.size());
    const auto input = env->NewShortArray(size);
    if (!input) {
      if (env->ExceptionCheck()) env->ExceptionClear();
      return false;
    }
    env->SetShortArrayRegion(input, 0, size, words.data());
    if (!env->ExceptionCheck()) env->CallVoidMethod(merger, accept, input);
    if (!env->ExceptionCheck()) env->GetShortArrayRegion(input, 0, size, words.data());
    env->DeleteLocalRef(input);
    if (!env->ExceptionCheck()) return true;
    env->ExceptionClear();
    LOGSTRING("Gen1 Kotlin processing callback failed\n");
    return false;
  };
  if (write) {
    processor.writeRecord = [env,merger,write](std::span<const std::int16_t> words,std::span<std::uint8_t> destination) {
      if (words.empty() || words.size()>16384 || destination.empty() ||
          destination.size()>32u*65535u || env->ExceptionCheck()) return false;
      const auto input=env->NewShortArray(jsize(words.size()));
      const auto view=env->ExceptionCheck() ? nullptr : env->NewDirectByteBuffer(destination.data(),destination.size());
      if (input && view) env->SetShortArrayRegion(input,0,words.size(),words.data());
      const bool saved=input && view && !env->ExceptionCheck() &&
          env->CallBooleanMethod(merger,write,input,view);
      env->DeleteLocalRef(input);
      env->DeleteLocalRef(view);
      if (!env->ExceptionCheck()) return saved;
      env->ExceptionClear();
      return false;
    };
  }
  if (resolve) {
    processor.writeHistoryResolved=[env,merger,resolve](std::span<const std::int16_t> words,
        std::span<std::uint8_t> destination)->std::int64_t {
      if (env->ExceptionCheck() || words.size()!=228 || destination.empty()) return -1;
      const auto input=env->NewShortArray(jsize(words.size()));
      const auto view=env->ExceptionCheck()?nullptr:env->NewDirectByteBuffer(destination.data(),destination.size());
      if (input && view && !env->ExceptionCheck()) env->SetShortArrayRegion(input,0,jsize(words.size()),words.data());
      const jlong result=input && view && !env->ExceptionCheck() ?
          env->CallLongMethod(merger,resolve,input,view) : -1;
      env->DeleteLocalRef(input);
      env->DeleteLocalRef(view);
      if (!env->ExceptionCheck()) return result;
      env->ExceptionClear();
      return -1;
    };
  }
  return processor;
}
void wakewithcurrent() {
  wakestreamuploader();
  wakelibreviewwithcurrent();
}
// A managed driver's live reading, for LibreView's "send each current reading".
extern "C" JNIEXPORT void JNICALL
fromjava(wakeLibreviewForLiveReading)(JNIEnv *env, jclass cl) {
  wakelibreviewwithcurrent();
}
extern "C" JNIEXPORT jlong JNICALL fromjava(processTooth)(
    JNIEnv *envin, jclass cl, jlong dataptr, jbyteArray bluetoothdata, jbyteArray decodedFrame, jlongArray frameStats, jintArray gen1Samples, jobject gen1WindowMerger, jobject gen1Checkpoint) {
  //    setbuffer(mystatus);
  setthreadname("processTooth");
  LOGGER("processTooth %ld\n", syscall(SYS_gettid));
  libre2stream *sdata = reinterpret_cast<libre2stream *>(dataptr);
  const bool managed = decodedFrame || gen1Samples || gen1WindowMerger || gen1Checkpoint;
  if (!sdata || !sdata->hist || !bluetoothdata) return 0LL;
  // Never reuse diagnostics from an earlier managed frame, including JNI failures.
  if (managed && frameStats && envin->GetArrayLength(frameStats) >= 2) {
    const jlong stats[]{0, 0};
    envin->SetLongArrayRegion(frameStats, 0, 2, stats);
    if (envin->ExceptionCheck()) return 0LL;
  }
  jint decodedSamples[45];
  const bool hasSamples = decodedFrame && gen1Samples &&
      envin->GetArrayLength(decodedFrame) == 46 &&
      envin->GetArrayLength(gen1Samples) == std::size(decodedSamples);
  const auto merger = hasSamples ? makeBleWindowMerger(envin, gen1WindowMerger) : libre2_imp::BleWindowMerger{};
  if (managed && (envin->GetArrayLength(bluetoothdata) != 46 || !hasSamples || !merger ||
          !merger.writeRecord || !merger.writeHistoryResolved)) {
    LOGSTRING("LIBRE2_DIAG stage=native-frame result=refused reason=invalid Gen1 bridge\n");
    return 0LL;
  }
  // A real Gen1 sensor must not silently enter the legacy numeric driver.
  // The checkpoint callback remains optional because Kotlin schedules its writes.
  if (sdata->hist->isLibre2() && !sdata->hist->isAiDex() &&
      sdata->hist->hasLibrePatchInfo() && sdata->hist->getsensorgen()==1 && !managed) {
    LOGSTRING("LIBRE2_DIAG stage=native-frame result=refused reason=missing Gen1 input\n");
    return 0LL;
  }
  if (hasSamples) {
    envin->GetIntArrayRegion(gen1Samples, 0, std::size(decodedSamples), decodedSamples);
    if (envin->ExceptionCheck()) return 0LL;
  }

  //    jint index=sdata->index;
  data_t *bluedata = fromjbyteArray(envin, bluetoothdata);
  uint32_t nu = time(NULL);
  sdata->hist->lastPacketTime = nu;
#ifndef NORAWSTREAM
  const struct iovec iov[2]{
      {reinterpret_cast<void *>(&nu), sizeof(nu)},
      {reinterpret_cast<void *>(bluedata->data()), (size_t)bluedata->size()}};
  writev(sdata->blueuit, iov, 2);
  /*  write(sdata->blueuit,reinterpret_cast<const char *>(&nu),sizeof(nu));
    write(sdata->blueuit,bluedata->data(),bluedata->size()); */
#endif
  //    scanstate *newstate=new scanstate(sdata->hist->getsensordir(),nu);
  scanstate *newstate = new scanstate(defaultscanstate);
  const auto *previousPoll = frameStats ? sdata->hist->lastpoll() : nullptr;
  const jlong previousPollTime = previousPoll ? previousPoll->t : 0;
  bool historySaved = false;
  // Keep the on-air bytes in the existing raw capture. Kotlin provides a
  // separate frame with the decrypted payload and the original two-byte prefix.
  data_t *decoded = decodedFrame ? fromjbyteArray(envin, decodedFrame) : nullptr;
  const AlgorithmResults *algres = sdata->processTooth(
      decoded ? decoded : bluedata, newstate, nu, historySaved, decoded != nullptr,
      hasSamples ? decodedSamples : nullptr, merger ? &merger : nullptr);
  if (decoded) data_t::deleteex(decoded);
  if (frameStats && envin->GetArrayLength(frameStats) >= 2) {
    const jlong stats[] = {previousPollTime, historySaved ? 1 : 0};
    envin->SetLongArrayRegion(frameStats, 0, 2, stats);
  }

  data_t::deleteex(bluedata);
  // The database supplies the frame outcome; Kotlin selects completion for managed BLE.
  enum class FrameOutcome : std::int16_t { refused, duplicate, historyOnly, current };
  enum FrameEffect { retainState=1, wakeBackup=2, checkpoint=4, publish=8 };
  const auto outcome = !algres ? FrameOutcome::refused : algres == ALGDUP_VALUE ? FrameOutcome::duplicate :
      algres == ALGNO_VALUE ? FrameOutcome::historyOnly : FrameOutcome::current;
  const std::unique_ptr<const AlgorithmResults> ownedReading(outcome==FrameOutcome::current ? algres : nullptr);
  auto effects = outcome == FrameOutcome::current ? (retainState | publish) :
      outcome == FrameOutcome::historyOnly ? (retainState | wakeBackup) : 0;
  if (outcome == FrameOutcome::current && hasSamples && gen1Checkpoint) effects |= checkpoint;
  bool duplicate = outcome == FrameOutcome::duplicate;
  if (merger) {
    std::array<std::int16_t,19> words{static_cast<std::int16_t>(outcome), gen1Checkpoint != nullptr};
    const auto validCompletion=[&] {
      const auto requested=std::uint16_t(words[2]);
      if (words[4]!=1 || (words[3]!=0 && words[3]!=1) ||
          bool(words[3])!=(outcome==FrameOutcome::duplicate) || (requested & ~15u)) return false;
      switch (outcome) {
        case FrameOutcome::refused:
        case FrameOutcome::duplicate: return requested==0;
        case FrameOutcome::historyOnly: return requested==(retainState | wakeBackup);
        case FrameOutcome::current:
          return (requested & (retainState | publish))==(retainState | publish) &&
              (!(requested & checkpoint) || gen1Checkpoint);
      }
      return false;
    };
    if (merger(words) && validCompletion()) {
      effects=words[2];
      duplicate=words[3]!=0;
    } else {
      // An accepted row already owns its matching state. Keep both available
      // for synchronization, while publication still requires a Kotlin plan.
      if (outcome==FrameOutcome::current) effects=retainState | wakeBackup;
      LOGSTRING("LIBRE2_DIAG stage=frame-completion result=gen1-bridge-fallback\n");
    }
  }
  if (effects & retainState) sdata->setstate(newstate);
  else delete newstate;
  if (effects & wakeBackup) backup->wakebackup(Backup::wakestream);
  if (!(effects & publish)) return duplicate ? 1LL : 0LL;

  {
    if ((effects & checkpoint) && !savestate(sdata, envin, gen1Checkpoint)) {
      LOGSTRING("LIBRE2_DIAG stage=checkpoint result=gen1-write-unavailable\n");
    }
    if (!hasSamples) {
      constexpr unsigned waittime = 60 * 60;
      static time_t savetime = nu + waittime;
      if (nu > savetime) {
        savestate(sdata, envin, nullptr);
        savetime = nu + waittime;
      }
    }
    decltype(auto) gluc = algres->currentglucose();
    const uint32_t glval = gluc.getValue();
    const float drate = gluc.rate();
    Gen1PublicationPlan plan{};
    sensor *senso = merger ? sensors->getsensor(sdata->sensorindex) : nullptr;
    if (merger && !senso) {
      // The row is committed; leave it available to the shared store.
      backup->wakebackup(Backup::wakestream);
      return 0LL;
    }
    if (jlong res = merger ? gen1GlucoseBack(nu,glval,drate,sdata->hist,merger,*senso,plan) :
        glucoseback(nu, glval, drate, sdata->hist)) {
      if (!senso) senso = sensors->getsensor(sdata->sensorindex);
      if (!plan.managed || plan.clearError) sdata->hist->clearSensorError();
      if ((!plan.managed || plan.reactivate) && senso->finished) {
        LOGGER("processTooth finished=%d\n", senso->finished);
        // Keep the shared native guard against an intervening explicit removal.
        if (senso->reactivateFromData())
          backup->resensordata(sdata->sensorindex);
      }

      if (!plan.managed || plan.notify) {
        backup->wakebackup(Backup::wakestream);
        wakewithcurrent();
      }

      return res;
    }
    if (merger) backup->wakebackup(Backup::wakestream);
  }
  return 0LL;
}

/*
extern "C" JNIEXPORT void JNICALL   fromjava(backupstream)(JNIEnv *envin, jclass
cl,jlong dataptr) { streamdata *sdata=reinterpret_cast<streamdata *>(dataptr);
backup->updatestream(sdata->hist);
}
*/

extern "C" JNIEXPORT void JNICALL fromjava(setcurrentsensor)(JNIEnv *envin,
                                                             jclass cl,
                                                             jstring name) {
  if (!name)
    return;
  const char *str = envin->GetStringUTFChars(name, NULL);
  if (str) {
    sensors->setCurrentSensor(str);
    envin->ReleaseStringUTFChars(name, str);
  }
}

extern "C" JNIEXPORT jstring JNICALL fromjava(lastsensorname)(JNIEnv *envin,
                                                              jclass cl) {
  if (const auto *name = sensors->shortsensorname()->data()) {
    return envin->NewStringUTF(name);
  }
  return nullptr;
}
extern "C" JNIEXPORT jstring JNICALL fromjava(currentsensorname)(JNIEnv *envin,
                                                                 jclass cl) {
  if (!sensors)
    return nullptr;
  if (const char *name = sensors->currentshortsensorname_chars(); name && *name)
    return envin->NewStringUTF(name);
  return nullptr;
}
extern "C" JNIEXPORT jlong JNICALL fromjava(laststarttime)(JNIEnv *envin,
                                                           jclass cl) {
  return sensors->laststarttime();
}

extern "C" JNIEXPORT jlong JNICALL fromjava(getSensorEndTime)(
    JNIEnv *env, jclass cl, jlong dataptr, jboolean official) {
  if (!dataptr)
    return 0;
  const streamdata *sdata = reinterpret_cast<const streamdata *>(dataptr);
  const SensorGlucoseData *sens = sdata->hist;

  if (!sens)
    return 0;

  if (official) {
    return (jlong)sens->officialendtime() * 1000L;
  } else {
    return (jlong)sens->expectedEndTime() * 1000L;
  }
}
extern "C" JNIEXPORT jlong JNICALL
fromjava(getSensorEndTimeFromSensorptr)(JNIEnv *env, jclass cl, jlong sensorptr,
                                        jboolean official) {
  const auto *sens = reinterpret_cast<const SensorGlucoseData *>(sensorptr);
  if (!sens)
    return 0;

  if (official) {
    return (jlong)sens->officialendtime() * 1000L;
  } else {
    return (jlong)sens->expectedEndTime() * 1000L;
  }
}

extern std::vector<int> usedsensors;
extern void setusedsensors();
extern std::vector<int> usedsensorssnapshot();
extern jclass JNIString;

static jobjectArray sensorNamesToJavaArray(JNIEnv *env,
                                           const std::vector<std::string> &names) {
  jobjectArray sensjar = env->NewObjectArray(names.size(), JNIString, nullptr);
  for (int i = 0; i < static_cast<int>(names.size()); i++) {
    jstring name = env->NewStringUTF(names[i].c_str());
    if (name) {
      env->SetObjectArrayElement(sensjar, i, name);
      env->DeleteLocalRef(name);
    }
  }
  return sensjar;
}

// Unlike activeSensors(), this also includes a recently ended sensor when
// the request covers history from before a sensor change.
extern "C" JNIEXPORT jobjectArray JNICALL fromjava(wearHistorySensors)(
    JNIEnv *env, jclass, jlong afterSec, jlong throughSec) {
  std::vector<std::string> names;
  if (!sensors)
    return sensorNamesToJavaArray(env, names);
  for (int i = sensors->last(); i >= 0 && names.size() < 4; --i) {
    const auto *record = sensors->getsensor(i);
    if (record->wasRemovedByUser() || record->starttime > throughSec ||
        sensors->sensorDirectoryMissing(i))
      continue;
    const auto *history = sensors->getSensorData(i);
    if (!history || history->error())
      continue;
    auto latest = history->lastused();
    if (history->getAllendhistory() > 0)
      latest = std::max(latest, history->getlasttime());
    if (latest > afterSec)
      names.emplace_back(record->fullname());
  }
  return sensorNamesToJavaArray(env, names);
}

/*
extern "C" JNIEXPORT jboolean  JNICALL   fromjava(hasSibionics)(JNIEnv *env,
jclass cl) { setusedsensors(); const int len= usedsensors.size(); for(int
i=0;i<len;i++) { const int index=usedsensors[i]; if(sensors->isSibionics(index))
            return true;
          }
   return false;
    }  */
extern bool hasGlucoseMeters();
extern "C" JNIEXPORT jboolean JNICALL fromjava(hasNeedScan)(JNIEnv *env,
                                                            jclass cl) {
  const auto active = usedsensorssnapshot();
  for (const int index : active) {
    if (sensors->needsScan(index))
      return true;
  }
  return hasGlucoseMeters();
}
#ifndef WEAROS
extern "C" JNIEXPORT jlongArray JNICALL fromjava(activeSensorPtrs)(JNIEnv *env,
                                                                   jclass cl) {
  const auto active = usedsensorssnapshot();
  const int len = active.size();
  std::vector<jlong> longar(len);
  LOGGER("activeSensorPtrs  len=%d\n", len);
  for (int i = 0; i < len; i++) {
    int index = active[i];
    const SensorGlucoseData *sens = sensors->getSensorData(index);
    longar[i] = reinterpret_cast<jlong>(sens);
  }
  jlongArray ptrAr = env->NewLongArray(len);
  if (len > 0)
    env->SetLongArrayRegion(ptrAr, 0, len, longar.data());
  return ptrAr;
}

extern "C" JNIEXPORT jstring JNICALL
fromjava(namefromSensorptr)(JNIEnv *env, jclass cl, jlong sensorptr) {
  const auto *sens = reinterpret_cast<const SensorGlucoseData *>(sensorptr);
  return env->NewStringUTF(sens->shortsensorname()->data());
}

extern "C" JNIEXPORT jstring JNICALL
fromjava(sensortextfromSensorptr)(JNIEnv *envin, jclass cl, jlong sensorptr) {
  if (!sensorptr)
    return envin->NewStringUTF("");
  const auto *sens = reinterpret_cast<const SensorGlucoseData *>(sensorptr);
  if (!sens)
    return envin->NewStringUTF("");
  return envin->NewStringUTF(getsensortext(sens).data());
}
extern "C" JNIEXPORT jint JNICALL
fromjava(getViewModeFromSensorptr)(JNIEnv *env, jclass cl, jlong sensorptr) {
  const auto *sens = reinterpret_cast<const SensorGlucoseData *>(sensorptr);
  if (!sens)
    return 0;
  const auto *info = sens->getinfo();
  return info ? info->viewMode : 0;
}

extern "C" JNIEXPORT void JNICALL
fromjava(finishfromSensorptr)(JNIEnv *env, jclass cl, jlong sensorptr) {
  auto *sens = reinterpret_cast<SensorGlucoseData *>(sensorptr);
  const int sensorindex = sensors->sensorindex(sens->sensorname()->data());
  finishsensor(sens, sensorindex);
}
#endif
// Why activeSensors leaves this sensor out, for the log when its driver is
// removed (#872).
extern std::string usedsensorreason(int ind);
extern "C" JNIEXPORT jstring JNICALL fromjava(activeSensorReason)(JNIEnv *env,
                                                                  jclass cl,
                                                                  jstring jname) {
  if (!sensors || !jname)
    return nullptr;
  const char *name = env->GetStringUTFChars(jname, nullptr);
  if (!name)
    return nullptr;
  int ind = sensors->sensorindexshort(name);
  if (ind < 0)
    ind = sensors->sensorindex(name);
  env->ReleaseStringUTFChars(jname, name);
  if (ind < 0)
    return env->NewStringUTF("not a native sensor");
  std::string why = usedsensorreason(ind);
  if (sensors->sensorDirectoryMissing(ind))
    why += ", directory missing";
  return env->NewStringUTF(why.c_str());
}
#ifdef LIBRE3
extern "C" JNIEXPORT jobjectArray JNICALL fromjava(activeSensors)(JNIEnv *env,
                                                                  jclass cl) {
  const auto active = usedsensorssnapshot();
  std::vector<std::string> names;
  names.reserve(active.size());
  for (const int index : active) {
    if (sensors->sensorDirectoryMissing(index))
      continue;
    const char *name = sensors->shortsensorname_chars(index);
    if (name)
      names.emplace_back(name);
  }
  return sensorNamesToJavaArray(env, names);
}
#else
extern "C" JNIEXPORT jobjectArray JNICALL fromjava(activeSensors)(JNIEnv *env,
                                                                  jclass cl) {
  const auto active = usedsensorssnapshot();
  std::vector<std::string> names;
  names.reserve(active.size());
  for (const int index : active) {
    if (sensors->sensorDirectoryMissing(index))
      continue;
    const SensorGlucoseData *sens = sensors->getSensorData(index);
    const char *name = sensors->shortsensorname_chars(index);
    if (sens && !sens->isLibre3() && name)
      names.emplace_back(name);
  }
  return sensorNamesToJavaArray(env, names);
}
#endif

// extern "C" JNIEXPORT void JNICALL   fromjava(saveState)(JNIEnv *envin, jclass
// cl,jlong dataptr) {

/*
extern "C" JNIEXPORT void JNICALL   fromjava(setwaiting)(JNIEnv *envin, jclass
cl,jlong dataptr,jboolean val) { streamdata *sdata=reinterpret_cast<streamdata
*>(dataptr); SensorGlucoseData *usedhist=sdata->hist ; usedhist->waiting=val;
    }
extern "C" JNIEXPORT jboolean JNICALL   fromjava(iswaiting)(JNIEnv *envin,
jclass cl,jlong dataptr) { if(!settings->availableAlarm()) return false; else {
        streamdata *sdata=reinterpret_cast<streamdata *>(dataptr);
        const SensorGlucoseData *usedhist=sdata->hist ;
        return usedhist->waiting;
        }
    }
    */

#if defined(__aarch64__)
#define archstring "arm64-v8a"
#elif defined(__x86_64__)
#define archstring "x86_64"
#elif defined(__i386__)
#define archstring "x86"
#else // defined(__arm__)
#define archstring "armeabi-v7a"
#endif

extern "C" JNIEXPORT jstring JNICALL fromjava(getCPUarch)(JNIEnv *env,
                                                          jclass cl) {
  return env->NewStringUTF(archstring);
}

/*
#include "destruct.hpp"

extern "C" JNIEXPORT jstring  JNICALL   fromjava(chmod)(JNIEnv *env, jclass
cl,jstring filename,jint mode) { const char *str = env->GetStringUTFChars(
filename, NULL); if (str == nullptr) return nullptr; destruct
dest([filename,str,env]() {env->ReleaseStringUTFChars(filename, str);});
    if(chmod(str,mode)!=0) {
        const int errn=errno;
        return env->NewStringUTF(strerror(errn));
        }
    return nullptr;
    }

extern "C" JNIEXPORT void  JNICALL   fromjava(startbackup)(JNIEnv *env, jclass
cl) { if(backup ) { setthreadname( "Backup"); backup->backupthread();
        }
    }*/

extern "C" JNIEXPORT jboolean JNICALL fromjava(sameSensor)(JNIEnv *env,
                                                           jclass _cl,
                                                           jlong one,
                                                           jlong two) {
  if (one == 0LL || two == 0LL)
    return false;
  streamdata *sone = reinterpret_cast<streamdata *>(one);
  streamdata *stwo = reinterpret_cast<streamdata *>(two);
  if (sone->sensorindex == stwo->sensorindex)
    return true;
  return false;
}
void setstreaming(SensorGlucoseData *hist) {
  LOGSTRING("setstreaming(SensorGlucoseData)\n");
  if (!backup)
    return;
  int maxint = backup->getupdatedata()->sendnr;
  if (maxint > maxsendtohost) {
    maxint = maxsendtohost;
    backup->getupdatedata()->sendnr = maxint;
  }
  if (maxint > 0)
    hist->setsendstreaming(maxint);
}
void sendKAuth(SensorGlucoseData *hist) {
  LOGSTRING("setsendKauth(SensorGlucoseData)\n");
  if (!backup)
    return;
  int maxint = backup->getupdatedata()->sendnr;
  hist->setsendKAuth(maxint);
}

void sendsiScan(SensorGlucoseData *hist) {
  int maxint = backup->getupdatedata()->sendnr;
  hist->setsiScan(maxint);
}

void sendstreaming(SensorGlucoseData *hist) {
  setstreaming(hist);
  backup->wakebackup(Backup::wakeall);
}

extern "C" JNIEXPORT void JNICALL fromjava(reenableStreaming)(JNIEnv *env,
                                                              jclass _cl) {
  setbluetoothon = true;
}


extern "C" JNIEXPORT jboolean JNICALL fromjava(hasstreamed)(JNIEnv *env,
                                                            jclass _cl) {
  if (sensors)
    return sensors->hasstream();
  return false;
}
extern "C" JNIEXPORT jboolean JNICALL fromjava(hasscans)(JNIEnv *env,
                                                         jclass _cl) {
  if (sensors)
    return sensors->hasscans();
  return false;
}

extern std::string_view getdeltaname(float rate);
extern "C" JNIEXPORT jstring JNICALL fromjava(getxDripTrendName)(JNIEnv *envin,
                                                                 jclass cl,
                                                                 jfloat rate) {
  return envin->NewStringUTF(getdeltaname(rate).data());
}
extern "C" JNIEXPORT jboolean JNICALL fromjava(hasData)(JNIEnv *env,
                                                        jclass _cl) {
  return sensors->last() >= 0 || settings->getlabelcount() > 0;
}

extern "C" JNIEXPORT jboolean JNICALL
fromjava(optionStreamHistory)(JNIEnv *env, jclass cl, jlong dataptr) {
#if defined(__aarch64__)
  return false;
#else
  const streamdata *sdata = reinterpret_cast<const streamdata *>(dataptr);
  if (!sdata) {
    return !settings->data()->nobluetooth;
  }
  if (sdata->libreversion >= 2)
    return false;
  const SensorGlucoseData *sensorptr = sdata->hist;
  return !sensorptr->useLibre2rootcheck();
#endif
}
