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
/*      Fri Jan 27 12:39:13 CET 2023 */

#ifndef WEAROS
#include "libreview.hpp"
#include "SensorGlucoseData.hpp"
#include "destruct.hpp"
#include "sensoren.hpp"
#include "settings/settings.hpp"
#include <array>
#include <memory>
#include <vector>
#include <algorithm>
#include <span>
#ifdef __ANDROID__
#include <jni.h>
#endif
#include <stdio.h>
#include <stdlib.h>
#include <string_view>
#include <time.h>
#include <unistd.h>
#ifdef LIBRENUMBERS
#include "librenumbers.hpp"
#include "managedlibre3history.hpp"
#endif
constexpr const int DEBUGLEN = 0;
constexpr const int EXTRALEN =

#ifdef NOLOG
    30
#else
    0
#endif
    ;
constexpr const int histelUitlen =
    sizeof(
        R"({"valueInMgPerDl":159.0,"extendedProperties":{"factoryTimestamp":"2022-06-20T20:24:33.000Z","isFirstAfterTimeChange":false},"recordNumber":-6629292502336270757,"timestamp":"2022-06-20T22:24:33.000+02:00"},)") +
    EXTRALEN;

constexpr const int startsensorlen =
    sizeof(
        R"({"type":"com.abbottdiabetescare.informatics.sensorstart","extendedProperties":{"factoryTimestamp":"2022-06-18T05:57:19.000Z"},"recordNumber":-6629292502336274432,"timestamp":"2022-06-18T07:57:19.000+02:00"})") +
    EXTRALEN;

// int64_t recordnumbermask=-6629292502336274432L;
// constexpr const  std::string_view
// datastart=R"({"DeviceData":{"deviceSettings":{"factoryConfig":{"UOM":")";
constexpr const std::string_view datastart =
    R"({"DeviceData":{"connectedDevices":{"insulinDevices":[]},"deviceSettings":{"factoryConfig":{"UOM":")";
// s/char\(.*\)\[\]=R\(.*\)$/constexpr  std::string_view \1=R\2/g
constexpr const std::string_view afterunit =
    R"("},"firmwareVersion":"2.12.0","miscellaneous":{"isStreaming":)";
constexpr const std::string_view afterstreaming = R"(,"selectedLanguage":")";
constexpr const std::string_view afterlocale =
    R"(","valueGlucoseTargetRangeLowInMgPerDl":)";
constexpr const std::string_view afterlow =
    R"(,"valueGlucoseTargetRangeHighInMgPerDl":)";
constexpr const std::string_view afterhigh = R"(,"selectedTimeFormat":")";
constexpr const std::string_view aftertimeformat =
    R"(hr","selectedCarbType":"grams of carbs"},"timestamp":")";
const constexpr std::string_view aftercurrenttime =
    R"("},"forceUpload":false,"header":{"device":{"hardwareDescriptor":")";
const constexpr std::string_view afterHardDescr = R"(","hardwareName":")";
const constexpr std::string_view afterHardwareName = R"(","modelName":")";
const constexpr std::string_view aftermodelName =
    R"(","osType":"Android","osVersion":")";
const constexpr std::string_view afterosVersionName =
    R"(","uniqueIdentifier":")";
constexpr const std::string_view afterident =
    R"("}},"measurementLog":{"bloodGlucoseEntries":[],"capabilities":["scheduledContinuousGlucose","unscheduledContinuousGlucose","currentGlucose","bloodGlucose","insulin","food","generic-com.abbottdiabetescare.informatics.exercise","generic-com.abbottdiabetescare.informatics.customnote","generic-com.abbottdiabetescare.informatics.ondemandalarm.low","generic-com.abbottdiabetescare.informatics.ondemandalarm.high","generic-com.abbottdiabetescare.informatics.ondemandalarm.projectedlow","generic-com.abbottdiabetescare.informatics.ondemandalarm.projectedhigh","generic-com.abbottdiabetescare.informatics.sensorstart","generic-com.abbottdiabetescare.informatics.error","generic-com.abbottdiabetescare.informatics.isfGlucoseAlarm","generic-com.abbottdiabetescare.informatics.alarmSetting","generic-com.abbottdiabetescare.informatics.sensorend","generic-com.abbottdiabetescare.informatics.bleDisconnect","generic-com.abbottdiabetescare.informatics.bleReconnect"],"currentGlucoseEntries":[)";

const constexpr std::string_view aftercurrents = R"(],)";
const constexpr std::string_view afterdevice2 = R"(,"foodEntries":[)";
const constexpr std::string_view afterfood = R"(],"genericEntries":[)";

// const constexpr  std::string_view  afterident2=R"("},"foodEntries":[)";
const constexpr std::string_view afterlocalstartime = R"(],"insulinEntries":[)";
const constexpr std::string_view afterinsulin =
    R"(],"ketoneEntries":[],"scheduledContinuousGlucoseEntries":[)";
constexpr const std::string_view afterhists =
    R"(],"unscheduledContinuousGlucoseEntries":[)";
//{"valueInMgPerDl":163.0,"extendedProperties":{"factoryTimestamp":"2022-06-20T20:49:33.000Z","trendArrow":"Stable","isActionable":true,"isFirstAfterTimeChange":false},"recordNumber":2304,"timestamp":"2022-06-20T22:49:33.000+02:00"},{"valueInMgPerDl":133.0,"extendedProperties":{"factoryTimestamp":"2022-06-20T21:15:01.000Z","trendArrow":"Stable","isActionable":true,"isFirstAfterTimeChange":false},"recordNumber":2560,"timestamp":"2022-06-20T23:15:01.000+02:00"}
const constexpr std::string_view afterscans = R"(]}},"UserToken":")";
const constexpr std::string_view aftertoken =
    R"(","Domain":"Libreview","GatewayType":"FSLibreLink.Android"})";

inline static void valuestart(char *&ptr, int glvalue) {
  ptr += sprintf(
      ptr, R"({"valueInMgPerDl":%d,"extendedProperties":{"factoryTimestamp":")",
      glvalue);
}

// se},"recordNumber":-6629292502336270757,"timestamp":"2022-06-20T
/*
#if sizeof(int64_t)==sizeof(long)
#define int64printf "%ld"
#else
#define int64printf "%lld"
#endif
*/
#include "LibreHist.hpp"
extern void switchrealhistory(SensorGlucoseData *sensdata, bool torealhistory);
extern LibreHist libreRealHistory(SensorGlucoseData *sens, uint32_t starttime,
                                  uint32_t nu);
extern void setlibresend(SensorGlucoseData *sens, const LibreHist &hists);

constexpr const char *int64printf() {
  if constexpr (sizeof(int64_t) == sizeof(long))
    return "%ld";
  else
    return "%lld";
}
static char *librehistel(const LibreHistEl *el, const int64_t histor,
                         char *buf) {
  char *ptr = buf;
  valuestart(ptr, el->mgdL);
  int mil = getmmsec();
  ptr += TdatestringGMT(el->ti, mil, ptr);
  static constexpr const std::string_view prerecord =
      R"(","isFirstAfterTimeChange":false},"recordNumber":)";
  addstrview(ptr, prerecord);
  ptr += sprintf(ptr, int64printf(), mkhistrecord(histor, el->id));
  static constexpr const std::string_view timestamp = R"(,"timestamp":")";
  addstrview(ptr, timestamp);
  ptr += Tdatestringlocal(el->ti, mil, ptr);
  //    ptr+=sprintf(ptr,R"("})");
  addar(ptr, R"("})");
  return ptr;
}

/* {
    "valueInMgPerDl": 117,
    "extendedProperties": {
       "factoryTimestamp": "2023-09-08T19:57:38.000Z",
       "lowOutOfRange": "false",
       "highOutOfRange": "false",
       "trendArrow": "Stable",
       "isActionable": "true",
       "isFirstAfterTimeChange": "false"
    },
    "recordNumber": 256,
    "timestamp": "2023-09-08T21:57:38.000+02:00"
 } */

static char *libreScanel(const SensorGlucoseData *sens, const ScanData &scanel,
                         const int16_t nr, char *ptr) {
  const auto mgdL = libreviewExportedMgdl(sens, scanel.gettime(), scanel.getmgdL(), 0, scanel.hasResolvedGlucose());
  valuestart(ptr, mgdL);
  int mil = 0;
  ptr += TdatestringGMT(scanel.gettime(), mil, ptr);
  int16_t id = nr >> 8 | (nr & 0xFF) << 8;
  const char lowout[] = R"(","lowOutOfRange":")";
  addar(ptr, lowout);
  if (mgdL < 40) {
    addar(ptr, "true");
  } else
    addar(ptr, "false");
  const char highout[] = R"(","highOutOfRange":")";
  addar(ptr, highout);
  if (mgdL > 500) {
    addar(ptr, "true");
  } else
    addar(ptr, "false");

  ptr += sprintf(
      ptr,
      R"(","trendArrow":"%s","isActionable":true,"isFirstAfterTimeChange":false},"recordNumber":%hd,"timestamp":")",
      trendName(scanel.tr), id);
  ptr += Tdatestringlocal(scanel.gettime(), mil, ptr);
  addar(ptr, R"("})");
  return ptr;
}

static char *writelibrehists(LibreHist *hists, int size, char *buf) {
  char *ptr = buf;
  for (int i = size - 1; i >= 0; --i) {
    if (const int len = hists[i].size) {
      const LibreHistEl *list = hists[i].list;
      const int64_t histor = hists[i].histor;
      for (int j = 0; j < len; j++) {
        ptr = librehistel(list + j, histor, ptr);
        *ptr++ = ',';
      }
    }
  }
  if (buf != ptr)
    --ptr;
  return ptr;
}

#ifdef __ANDROID__
extern bool managedGen1LibreViewPollHistory(SensorGlucoseData *,uint32_t,LibreHist &);
extern bool acknowledgeGen1LibreView(SensorGlucoseData *,const LibreHist &);
extern bool resetGen1LibreViewDate(SensorGlucoseData *,uint32_t,bool);
extern bool planGen1LibreViewScans(const SensorGlucoseData *,uint32_t,uint32_t,std::vector<int> &);
extern bool planGen1LibreViewCurrents(const SensorGlucoseData *,uint32_t,bool,std::vector<int> &);
extern int selectGen1LibreViewHistoryMode(const SensorGlucoseData *);
extern bool planGen1ViewedRetention(const std::vector<int> &,uint32_t,uint32_t,std::vector<int> &);
extern jlong planGen1LibreViewPublication(int,std::span<const jlong>,std::span<const jlong>,
    std::span<const jlong>,std::span<const jint>);
#endif
static LibreHist librehistory(SensorGlucoseData *sensdata, uint32_t starttime,
                              uint32_t nu) {
#ifdef __ANDROID__
  if (sensdata->libreviewLibre2() && !sensdata->isAiDex() && sensdata->hasLibrePatchInfo() &&
      sensdata->getsensorgen()==1) {
    LibreHist managed{};
    if (managedGen1LibreViewPollHistory(sensdata,starttime,managed)) return managed;
    LOGAR("GEN1 LibreView BLE bucket planner unavailable or storage capacity exceeded; deferring upload");
    return {.size=-1};
  }
#endif
  const int notsend = sensdata->getinfo()->libreviewnotsend;
#ifndef NOLOG
  const time_t tim = starttime;
  LOGGER("%s librehistory notsend=%d from %s",
         sensdata->shortsensorname()->data(), notsend, ctime(&tim));
#endif
  const std::span<const ScanData> stream = sensdata->getPolldata();
  uint32_t streamlen = stream.size();
  if (streamlen < 1 || streamlen <= notsend) {
    LOGGER("no hist: streamlen=%d\n", streamlen);
    return {.notsend = streamlen};
  }
  const int lastpos = streamlen - 1;
  const ScanData *laststream = &stream[lastpos];
  const ScanData *firststream = &stream[notsend];
  while (!laststream->valid(lastpos)) {
    if (--laststream < firststream) {
      LOGAR("no hist: no data");
      return {.notsend = streamlen};
    }
  }
  // Past the official end the readings stay unsent, and the cursor stays where it was so
  // switching the option off sends them. The bucket straddling the end is dropped with them,
  // as for any period that is not whole yet.
  const uint32_t cutoff = libreviewCutoff(sensdata);
  while (laststream->t > cutoff) {
    do {
      if (--laststream < firststream) {
        LOGAR("no hist: all past the official end");
        return {.notsend = static_cast<uint32_t>(notsend)};
      }
    } while (!laststream->valid());
  }
  int laststreamid = laststream->id;
  constexpr int periodmin = 15;
  constexpr int periodright = 15 / 2;
  int left = laststreamid % periodmin;
  if (left != periodright) {
    int toid = laststreamid - ((left > periodright)
                                   ? (left - periodright)
                                   : (periodmin - (periodright - left)));
    while (true) {
      --laststream;
      if (laststream < firststream) {
        LOGAR("no librehist no whole period");
        return {.notsend = static_cast<uint32_t>(notsend)};
      }
      if (laststream->valid()) {
        if (laststream->id <= toid) {
          laststreamid = laststream->id;
          break;
        }
      }
    }
  }
  LOGGER("laststreadid=%d\n", laststreamid);
  streamlen = laststream - &stream[0] + 1;
  size_t leftstream = streamlen - notsend;
  const ScanData *found =
      (firststream->t < starttime)
          ? sensdata->firstnotless({firststream, leftstream}, starttime)
          : firststream;
  int startid = 0;
  if (found > &stream[0]) {
    const ScanData &prev = found[-1];
    if (prev.valid()) {
      startid = prev.id + 1;
    }
  }
  while (true) {
    if (found > laststream) {
      LOGGER("found>laststream .notsend=%d\n", streamlen);
      return {.notsend = streamlen};
    }
    if (found->valid())
      break;
    ++found;
  };
  if (!startid)
    startid = found->id;
  int histnum = (startid + periodright - 1) / periodmin;
  int previd = histnum * periodmin;

  int id = previd + periodmin;
  int firstid = previd + periodright + 1;
  //    LOGGER("id=%d\n",id);
  while (true) {
    if (found->id >= firstid)
      break;
    while (true) {
      ++found;
      if (found > laststream) {
        LOGGER("found >laststream notsend=%d\n", streamlen);
        return {.notsend = streamlen};
      }
      if (found->valid())
        break;
    }
  }

  int datalen = 1 + (laststreamid - previd) / periodmin;
  if (datalen <= 0) {
    LOGGER("datalen=%d\n", datalen);
    return {.notsend = streamlen};
  }
  LibreHistEl *list = new LibreHistEl[datalen];
  if (!list)
    return {.notsend = static_cast<uint32_t>(found - stream.data())};
  int datuit = 0;
  const ScanData *useddata = found - 1;
  for (const ScanData *iter = found; iter <= laststream;) {
    uint64_t timesum = 0LL;
    double glusum = 0.0;
    double rawsum = 0.0;
    int rawnum = 0;
    int num = 0;
    bool hasFinal = false;
    const ScanData *bucketStart = iter;
    const int nextid = id + periodright;
    if (nextid > laststreamid)
      break;
    for (; iter->id <= nextid;) {
      //        LOGGER("id %d\n",iter->id);
      timesum += iter->t;
      glusum += iter->getmgdL();
      hasFinal |= iter->hasResolvedGlucose();
      if (const int raw = sensdata->getRawForPoll(iter); raw > 0) {
        rawsum += raw;
        ++rawnum;
      }
      useddata = iter;
      ++num;
      do {
        if (++iter > laststream)
          goto ENDINLOOP;
      } while (!iter->valid());
    }
  ENDINLOOP:
    if (num) {
      //Average first, then calibrate, exactly as the Nightscout uploader does, so both
      //destinations carry the same series rather than two roundings of it.
      const uint32_t avgtime = timesum / num;
      const int avgmgdl = (int)round(glusum / num);
      const int avgraw = rawnum ? (int)lround(rawsum / rawnum) : 0;
      list[datuit].ti = avgtime;
      if (hasFinal) {
        // Resolve mixed legacy/final inputs individually. Entirely stock buckets
        // retain the existing average-then-calibrate behavior.
        double resolvedSum = 0.0;
        for (const auto *sample = bucketStart; sample <= useddata; ++sample) {
          if (sample->valid())
            resolvedSum += libreviewExportedMgdl(sensdata, sample->gettime(), sample->getmgdL(),
                sensdata->getRawForPoll(sample), sample->hasResolvedGlucose());
        }
        list[datuit].mgdL = (int16_t)lround(resolvedSum / num);
      } else {
        list[datuit].mgdL =
            (int16_t)libreviewExportedMgdl(sensdata, avgtime, avgmgdl, avgraw);
      }
      list[datuit++].id = id;
      //    LOGGER("in id=%d\n",id);
    }
    id += periodmin;
  }
  extern int64_t libreviewHistor(const sensorname_t *sensorid);
  const int64_t histor = libreviewHistor(sensdata->shortsensorname());
  uint32_t newnotsend = useddata - stream.data() + 1;
  const uint32_t notsendHistory = datuit ? ((list[datuit - 1].id / 15) + 1) : 0;
  LOGGER("send %d data notsend=%d notsendHistory=%d\n", datuit, newnotsend,
         notsendHistory);

  return {.histor = histor,
          .list = list,
          .size = datuit,
          .starttime = sensdata->getstarttime(),
          .msec = 0,
          .notsend = newnotsend,
          .notsendHistory = notsendHistory,
          .sendstart = sensdata->getinfo()->sendsensorstart};
}

//{"type":"com.abbottdiabetescare.informatics.sensorstart","extendedProperties":{"factoryTimestamp":"2023-09-09T20:16:00.000Z","gmin":"40","gmax":"500","latejoin":"false","puckGen":"3","wearDuration":"20160","warmupTime":"60","isStreaming":"true","productType":"3"},"recordNumber":-6629287740365012992,"timestamp":"2023-09-09T22:16:00.000+02:00"}
//{"type":"com.abbottdiabetescare.informatics.sensorstart","extendedProperties":{"factoryTimestamp":"2023-09-09T20:16:00.000Z","gmin":"40","gmax":"500","latejoin":"false","puckGen":"3","wearDuration":"20160","warmupTime":"60","isStreaming":"true","productType":"3"},"recordNumber":-6629287740365012992,"timestamp":"2023-09-09T22:16:00.000+02:00"}
static int mksensorstart(int64_t recordnumbermask, time_t starttime, int msec,
                         char *buf) {
  static constexpr const char start[] =
      R"({"type":"com.abbottdiabetescare.informatics.sensorstart","extendedProperties":{"factoryTimestamp":")";
  static constexpr const int startlen = sizeof(start) - 1;
  memcpy(buf, start, startlen);
  char *ptr = buf + startlen;
  ptr += TdatestringGMT(starttime, msec, ptr);
  static const char afterstartimeGMT[] =
      R"(","gmin":"40","gmax":"500","latejoin":"false","puckGen":"3","wearDuration":"20160","warmupTime":"60","isStreaming":"true","productType":"3"},"recordNumber":)";
  static constexpr const int aftergmtlen = sizeof(afterstartimeGMT) - 1;
  memcpy(ptr, afterstartimeGMT, aftergmtlen);
  ptr += aftergmtlen;

  ptr += sprintf(ptr, int64printf(), recordnumbermask);
  const char afterrecordmask[] = R"(,"timestamp":")";
  static constexpr const int afterrecordmasklen = sizeof(afterrecordmask) - 1;
  memcpy(ptr, afterrecordmask, afterrecordmasklen);
  ptr += afterrecordmasklen;
  ptr += Tdatestringlocal(starttime, msec, ptr);
  constexpr const char end[] = R"("})";
  constexpr const int endlen = sizeof(end) - 1;
  memcpy(ptr, end, endlen);
  ptr += endlen;
  return ptr - buf;
}

int mksensorstart(const LibreHist *list, char *buf);
int mksensorstart(int64_t recordnumbermask, time_t starttime, char *buf);
static int mksensorstart(const LibreHist &el, char *buf) {
  if (el.sendstart)
    return 0;
  return mksensorstart(el.histor, el.starttime, el.msec, buf);
}
static int writelist(const LibreHist *list, const int len, char *buf,
                     int (*func)(const LibreHist &el, char *buf)) {
  char *bufptr = buf;
  for (int i = len - 1; i >= 0; --i) {
    if (list[i].size) {
      const int added = func(list[i], bufptr);
      if (added) {
        bufptr += added;
        *bufptr++ = ',';
      }
    }
  }
  //    if(bufptr!=buf) --bufptr;
  return bufptr - buf;
}
static int makesensorstarts(const LibreHist *list, const int len, char *buf) {
  return writelist(list, len, buf, mksensorstart);
}
constexpr const int scanelsize = sizeof(
    R"({"valueInMgPerDl":500.0,"extendedProperties":{"factoryTimestamp":"2022-06-20T16:26:06.000Z","trendArrow":"FallingQuickly","isActionable":true,"isFirstAfterTimeChange":false},"recordNumber":10256,"timestamp":"2022-06-20T18:26:06.000+02:00"},)");
#include <jni.h>

extern JNIEnv *getenv();

jclass libreviewclass = nullptr;
extern std::string_view localestr;
extern bool hour24clock;

bool libresendmeasurements(bool libre3, const char *measurements,
                           const int len) {
  static jmethodID postmeasurements =
      getenv()->GetStaticMethodID(libreviewclass, "postmeasurements", "(Z[B)Z");
  auto env = getenv();
  jbyteArray uit = env->NewByteArray(len);
  env->SetByteArrayRegion(uit, 0, len, (const jbyte *)measurements);
  bool res = env->CallStaticBooleanMethod(libreviewclass, postmeasurements,
                                          libre3, uit);
  env->DeleteLocalRef(uit);
  return res;
}

static bool putsensor(bool libre3, const char *sensorid);
bool putwhenneeded(bool libre3, SensorGlucoseData *sensdata) {
  if (!sensdata) {
    return true;
  }
  if (!sensdata->getinfo()->putsensor) {
    time_t nu = time(nullptr);
    // The serial; both names end the sensor directory, so data() is terminated.
    extern std::string_view libre3viewname(const SensorGlucoseData *sens);
    const char *sensorid = (libre3 ? libre3viewname(sensdata)
                                   : sensdata->showsensorname()).data();
    if (nu < sensdata->officialendtime()) {
      if (!(sensdata->getinfo()->putsensor = putsensor(libre3, sensorid))) {
        LOGGER("putsensor %s failed\n", sensorid);
        return false;
      }
      LOGGER("putsensor %s succeeded\n", sensorid);
      return true;
    } else {
      LOGGER("putsensor %s not done, old sensor %s", sensorid, ctime(&nu));
      return true;
    }
  } else {
    LOGAR("putsensor already done");
    return true;
  }
}
extern int betweenviews;
static char *onecurrent(const SensorGlucoseData *sens, const ScanData &scanel,
                        const int nr, char *ptr, bool isviewed,int rawOverride=-1) {
  const auto mgdL = libreviewExportedMgdl(sens, scanel.gettime(), scanel.getmgdL(),
                                          rawOverride>=0 ? rawOverride : (sens ? sens->getRawForPoll(&scanel) : 0), scanel.hasResolvedGlucose());
  valuestart(ptr, mgdL);
  int mil = getmmsec();
  auto wastime = scanel.gettime();

  ptr += TdatestringGMT(wastime, mil, ptr);
  const char currentformat[] =
      R"(","isViewed":"%s","lowOutOfRange":"%s","highOutOfRange":"%s","trendArrow":"%s","isActionable":"true","isFirstAfterTimeChange":"false"},"recordNumber":%d,"timestamp":")";
  const int id = nr * 256;
  ptr += sprintf(ptr, currentformat, isviewed ? "true" : "false",
                 mgdL < 40 ? "true" : "false", mgdL > 500 ? "true" : "false",
                 trendName(scanel.tr), id);
  ptr += Tdatestringlocal(scanel.gettime(), mil, ptr);
  addar(ptr, R"("})");
  return ptr;
};

static void addoldcurrents(char *&uitptr, const SensorGlucoseData *sens,
                           int start, int current) {
  if (!settings->data()->libreIsViewed)
    return;
  const auto &viewed = sens->viewed;
  const ScanData *startstream = sens->beginpolls();
  const uint32_t cutoff = libreviewCutoff(sens);
  for (int i : viewed) {
    if (i >= start && i < current) {
      const ScanData *el = startstream + i;
      if (el->gettime() > cutoff)
        continue;
      uitptr = onecurrent(sens, *el, i, uitptr, true);
      *uitptr++ = ',';
    }
  }
}
static int addcurrents(char *&uitptr, time_t nu,
                       const SensorGlucoseData *sens) {
  if (!sens) {
    LOGAR("addcurrents: SensorGlucoseData==null");
    return -1;
  }
  int start = sens->getinfo()->libreCurrentIter;
  int pollstart = sens->getinfo()->pollstart;
  int ends = sens->pollcount() - 1;
  LOGGER("%s pollstart=%d libreCurrentIter=%d ends=%d\n",
         sens->showsensorname().data(), pollstart, start, ends);
  if (start < pollstart)
    start = pollstart;
  LOGGER("start=%d ends=%d\n", start, ends);
  if (start > ends) {
    LOGAR("addcurrents: start>ends");
    return ends;
  }
  const time_t old = nu - 5 * 60;
  const uint32_t cutoff = libreviewCutoff(sens);
  const ScanData *startstream = sens->beginpolls();
  for (int i = ends; i >= start; i--) {
    const ScanData *el = startstream + i;
    if (el->current(i)) {
      auto wastime = el->gettime();
      if (wastime > cutoff)
        continue;
      if (wastime < old)
        return 0;
      //        const auto &viewed=sens->viewed;
      bool isViewed = false;
      int id = i;
      if (settings->data()->libreIsViewed) {

        extern bool hasglucosecurve();
        if (hasglucosecurve()) {
          isViewed = true;
        }
        /*
        else {
           if(!viewed.empty()) {
              int previd=viewed.back();
              const ScanData *prev=startstream+previd;
              if(((long long)wastime-prev->gettime())<
#ifdef NOTALLVIES
betweenviews
#else
              60
#endif
              ) {
                 LOGGER("previd=%d near %d\n",previd,i);
                 isViewed=true;
                 id=previd;
                 }
              else {
                 LOGGER("previd=%d %x near %d
%x\n",previd,prev->gettime(),i,wastime);
                 }
              }
           }*/
      }
      uitptr = onecurrent(sens, *el, i, uitptr, isViewed);
      *uitptr++ = ',';
      addoldcurrents(uitptr, sens, start, id);
      return ends;
    }
  }
  addoldcurrents(uitptr, sens, start, INT_MAX);
  return ends;
}
extern bool streamHistory();
bool sendlibreviewdata(const int newcurrent, const uint32_t nu) {
  const bool hasnewcurrent = newcurrent >= 0;
#ifdef LIBRE3ONLY
  return true;
#endif
  // const bool streamhist=streamHistory();
  uint32_t starttime = (settings->data()->lastlibretime)
                           ? (settings->data()->lastlibretime)
                           : (nu - librekeepsecs);
  extern Sensoren *sensors;

  vector<int> sensints = sensors->sensorsInPeriod(starttime, nu);
  const int senslen = sensints.size();

#ifndef NOLOG
  time_t tim = starttime;
  LOGGER("start %d sensors sendlibreviewdata librekeepsecs=%d from %s", senslen,
         librekeepsecs, ctime(&tim));
#endif

  if (senslen <= 0) {
    LOGAR("not sensors in period");
    return true;
  }

  std::vector<LibreHist> lists(senslen);
  destruct _dest([&lists] {
    for (const auto &history:lists) delete[] history.list;
  });
  const int last = senslen - 1;
  int histtotal = 0;
  int periodsec = 15 * 60;
  int nrscans = 0;

  int startsensor = 0;
#ifdef __ANDROID__
  struct ManagedScanBatch {
    bool active=false, initialized=false;
    int expectedId=0, expectedOffset=0, nextId=0, nextOffset=0;
    uint32_t expectedDate=0;
    std::vector<std::pair<int,ScanData>> rows;
  };
  std::vector<ManagedScanBatch> managedScans(senslen);
#endif

  {
    int usedsensor = 0;
    uint32_t starttimeiter = settings->data()->startlibretime;
    int i = last;
    for (; i >= 0; i--) {
      int index = sensints[i];
      SensorGlucoseData *sensdata = sensors->getSensorData(index);
      if (!sensdata) {
        LOGGER("sendlibreviewdata: no data for sensor slot %d\n", index);
        lists[i] = {};
        continue;
      }
      auto *info = sensdata->getinfo();
      if (!info->libreviewsendall) {
        if (sensdata->libreviewLibre2()) {
          if (info->libreStarttime) {
            LOGGER("set starttimeiter=%d=libreStarttime=%d\n", starttimeiter,
                   info->libreStarttime);
            starttimeiter = info->libreStarttime;
          } else {
            LOGGER("set libreStarttime=%d\n", starttimeiter);
            info->libreStarttime = starttimeiter;
          }
          const bool managedGen1=sensdata->hasLibrePatchInfo() && !sensdata->isAiDex() &&
              sensdata->getsensorgen()==1;
          bool userealhistory;
#ifdef __ANDROID__
          if (managedGen1) {
            const int mode=selectGen1LibreViewHistoryMode(sensdata);
            if (mode<0) return false;
            userealhistory=mode!=0;
          } else
#endif
          userealhistory = (info->startedwithStreamhistory &&
                                       (info->libreviewnotsendHistory >=
                                            info->startedwithStreamhistory ||
                                        info->startedwithStreamhistory == 1)) ||
                                      !sensdata->pollcount();
          switchrealhistory(sensdata, userealhistory);
          // Gen1's managed transition may defer if its snapshot is stale.
          // Keep the entire batch pending rather than use an unconverted cursor.
          if (sensdata->hasLibrePatchInfo() && !sensdata->isAiDex() &&
              sensdata->getsensorgen()==1 && bool(info->realHistory)!=userealhistory) {
            return false;
          }
          const unsigned beforePoll=info->libreviewnotsend,beforeHistory=info->libreviewnotsendHistory;
          const bool beforeMode=info->realHistory;
          const auto beforeDate=info->libreStarttime;
          std::array<uint8_t,20*24*4> beforeFlags{};
          static_assert(sizeof(info->sendLibre)/sizeof(info->sendLibre[0])==20*24*4);
          if (managedGen1)
            std::copy(std::begin(info->sendLibre),std::end(info->sendLibre),beforeFlags.begin());
          auto &el=lists[i];
          el=(userealhistory ? libreRealHistory : librehistory)(sensdata,starttimeiter,nu);
          if (el.size<0 || (managedGen1 && (info->libreviewnotsend!=beforePoll ||
              info->libreviewnotsendHistory!=beforeHistory || bool(info->realHistory)!=beforeMode ||
              info->libreStarttime!=beforeDate ||
              !std::equal(beforeFlags.begin(),beforeFlags.end(),std::begin(info->sendLibre))))) {
            LOGAR("GEN1 history preparation deferred; preserving pending upload");
            return false;
          }
#ifdef __ANDROID__
          if (managedGen1) {
            el.gen1Snapshot=true;
            el.expectedPoll=beforePoll;
            el.expectedHistory=beforeHistory;
            el.expectedReal=beforeMode;
            el.expectedStartDate=beforeDate;
            el.expectedFlags=beforeFlags;
          }
#endif
          if (const auto elsize = el.size) {
            starttimeiter = el.list[elsize - 1].ti + periodsec;
            if (elsize>INT32_MAX-histtotal) return false;
            histtotal += elsize;
          }
#ifdef __ANDROID__
          if (!managedGen1)
#endif
          {
          int scanoff = info->scanoff;
          int startid = info->libreviewScan;
          int lastscan = scanoff + startid;
          if (!info->newscan || lastscan > sensdata->scancount()) {
            auto scans = sensdata->getScandata();
            const ScanData *startscans = &scans[0];
            const ScanData *endscans = &scans[scans.size()];
            const auto after = settings->data()->lastlibretime + 60 * 20;
            const ScanData *found =
                sensdata->firstnotless({startscans, endscans}, after);
            int index = found - startscans;
            scanoff = info->scanoff = index - info->libreviewScan;
            info->newscan = true;
            lastscan = scanoff + startid;
          }
          LOGGER("startedwithStreamhistory=%d scanoff=%d startid=%d "
                 "lastscan=%d scancount=%d\n",
                 info->startedwithStreamhistory, scanoff, startid, lastscan,
                 sensdata->scancount());
          const uint32_t scancutoff = libreviewCutoff(sensdata);
          if (scancutoff == UINT32_MAX) {
            nrscans += (sensdata->scancount() - lastscan);
          } else {
            // Scans held back past the official end are not pending, or this sensor
            // would look unfinished on every upload until it leaves the period.
            auto scans = sensdata->getScandata();
            for (size_t scan = std::max(lastscan, 0); scan < scans.size(); ++scan) {
              if (scans[scan].gettime() > scancutoff)
                break;
              ++nrscans;
            }
          }

          }
          if (usedsensor > 5) {
            startsensor = i;
            LOGGER("usedsensor=%d startsensor=%d\n", i);
            break;
          }
          ++usedsensor;
        } else {
          if (sensdata->libreviewLibre3()) {
            if (index >= settings->data()->startlibre3view) {
              settings->data()->haslibre3 = true;
            }
          }
          lists[i] = {};
        }
      } else
        lists[i] = {};
    }
  }

#ifdef __ANDROID__
  // Plan and copy Gen1 scan rows before calculating the JSON buffer size.
  // Keep the same cross-sensor date progression as the renderer.
  {
    auto scanStart=starttime;
    const auto after=uint32_t(std::min<uint64_t>(UINT32_MAX,uint64_t(settings->data()->lastlibretime)+1200));
    for (int i=last;i>=startsensor;--i) {
      auto *sens=sensors->getSensorData(sensints[i]);
      if (!sens || sens->getinfo()->libreviewsendall) continue;
      const auto *info=sens->getinfo();
      if (lists[i].gen1Snapshot) {
        auto &batch=managedScans[i];
        batch.expectedId=info->libreviewScan;
        batch.expectedOffset=info->scanoff;
        batch.initialized=info->newscan;
        batch.expectedDate=info->libreStarttime;
        std::vector<int> plan;
        if (!planGen1LibreViewScans(sens,after,scanStart,plan)) {
          LOGAR("GEN1 scan export planner unavailable; retaining pending scan cursor");
          return false;
        }
        const auto scans=sens->getScandata();
        batch.nextOffset=plan[0];
        batch.nextId=plan[1];
        for (std::size_t j=2;j<plan.size();++j) {
          const int slot=plan[j];
          const int id=slot-batch.nextOffset+1;
          if (slot<0 || std::size_t(slot)>=scans.size() || id<=batch.expectedId || id>batch.nextId ||
              !scans[slot].valid(0) || scans[slot].gettime()>libreviewCutoff(sens)) return false;
          batch.rows.emplace_back(id,scans[slot]);
        }
        if (info->libreviewScan!=batch.expectedId || info->scanoff!=batch.expectedOffset ||
            bool(info->newscan)!=batch.initialized || info->libreStarttime!=batch.expectedDate) return false;
        batch.active=true;
        if (nrscans<0 || batch.rows.size()>std::size_t(INT32_MAX-nrscans)) return false;
        nrscans+=int(batch.rows.size());
      }
      if (info->libreviewScan) scanStart=0;
      if (lists[i].size) scanStart=lists[i].list[lists[i].size-1].ti;
    }
  }
#endif

#ifdef LIBRENUMBERS
  Numbers<libre2> numbers;
  int bytesnumbers = numbers.spaceneeded();
  LOGGER("startsensor=%d numbers.spaceneeded()=%d\n", startsensor,
         bytesnumbers);

#else
  constexpr const int bytesnumbers = 0;
#endif
  //Journal entries are pending from the moment they are rendered until the document is
  //answered, so the guard releases them on every path out of here that is not a success.
  const int journalbytes = libreviewJournalPrepare(false);
  destruct _journal([] { libreviewJournalDiscard(); });
  if (!nrscans && !histtotal && !bytesnumbers && !journalbytes && !hasnewcurrent) {
    LOGAR("libreview not needed");
    return true;
  }

  if (nrscans || histtotal || hasnewcurrent) {
    for (int i = startsensor; i < senslen; i++) {
      if (lists[i].size || (sensints[i] == newcurrent)
#ifdef __ANDROID__
          || !managedScans[i].rows.empty()
#endif
      ) {
        const int index = sensints[i];
        SensorGlucoseData *sensdata = sensors->getSensorData(index);
        if (!sensdata)
          continue;
        if (!sensdata->getinfo()->libreviewsendall) {
          if (!putwhenneeded(false, sensdata))
            return false;
          break;
        }
      }
    }
  }
  constexpr const int timeuitlen =
      sizeof(R"(2022-06-21T00:26:21.098+02:00)") - 1;
  constexpr const int deviceidlen =
      sizeof(R"(b76f19a9-d4a0-4d67-8999-56b89b0968ee)") - 1;
  const int usertokenlen = settings->data()->tokensize;
  const std::array<char, 36> &deviceID = settings->data()->libreviewDeviceID;

  constexpr const std::string_view appstart = R"(com.freestylelibre.app.)";

  constexpr const char countries[][3] = {"gb", "fr", "nl", "pl", "ru"};

  constexpr const int unitlen = 6;

  SensorGlucoseData *currentsensor = sensors->getSensorData(newcurrent);
#ifdef __ANDROID__
  const bool managedCurrent=currentsensor && currentsensor->libreviewLibre2() &&
      !currentsensor->isAiDex() && currentsensor->hasLibrePatchInfo() && currentsensor->getsensorgen()==1;
  struct CurrentRow { int slot; ScanData data; int raw; bool viewed; };
  std::vector<CurrentRow> currentRows;
  uint32_t expectedCurrent=0,expectedCurrentDate=0,nextCurrent=0;
  if (managedCurrent) {
    const auto *info=currentsensor->getinfo();
    expectedCurrent=info->libreCurrentIter;
    expectedCurrentDate=info->libreStarttime;
    const bool includeViewed=settings->data()->libreIsViewed;
    std::vector<int> plan;
    if (!planGen1LibreViewCurrents(currentsensor,nu,includeViewed,plan)) return false;
    nextCurrent=plan[0];
    const auto count=currentsensor->pollcount();
    const auto *rows=currentsensor->beginpolls();
    extern bool hasglucosecurve();
    const bool latestViewed=includeViewed && hasglucosecurve();
    for (std::size_t i=1;i<plan.size();++i) {
      const auto slot=plan[i];
      if (i==1 && slot==-1) continue;
      if (slot<0 || slot>=count || slot>INT32_MAX/256 || !rows[slot].valid(0) ||
          rows[slot].gettime()>libreviewCutoff(currentsensor)) return false;
      currentRows.push_back({slot,rows[slot],std::max<int>(0,currentsensor->getRawForPoll(rows+slot)),
          i==1 ? latestViewed : true});
    }
    if (info->libreCurrentIter!=expectedCurrent || info->libreStarttime!=expectedCurrentDate) return false;
  }
#endif
  const auto estimate =
      int64_t(bytesnumbers) + int64_t(histtotal) * histelUitlen + int64_t(startsensorlen) * senslen +
      datastart.size() + unitlen + afterunit.size() + afterstreaming.size() +
      afterlocale.size() + afterlow.size() + 10 + afterhigh.size() + 4 +
      aftertimeformat.size() + 6 + timeuitlen +
      // s/addstrview(uitptr,\(.*\));/\1.size()+/g
      (aftercurrenttime.size() + dMODEL.size() + afterHardDescr.size() +
       dMANUFACTURER.size() + afterHardwareName.size() + aftermodelName.size() +
       5 + afterosVersionName.size() + appstart.size() + sizeof(countries[0]) +
       deviceidlen + afterident.size()) *
          2 +
      350 + timeuitlen + aftercurrents.size() + afterdevice2.size() +
      afterlocalstartime.size() + afterhists.size() + afterscans.size() +
      usertokenlen + aftertoken.size() + int64_t(nrscans) * scanelsize +
      afterfood.size() + afterinsulin.size() + journalbytes;
  if (estimate>INT32_MAX-EXTRALEN*100-DEBUGLEN || nrscans<0 || histtotal<0) return false;
  int totallen=int(estimate);

#ifndef NOLOG

  // time_t stim=scantime;
  LOGGER("usertokenlen=%d histtotal=%d histelUitlen=%d senslen=%d nrscans=%u "
         "scanelsize=%d totallen=%d nu=%u \n",
         usertokenlen, histtotal, histelUitlen, senslen, nrscans, scanelsize,
         totallen, nu);
#endif
#ifdef __ANDROID__
  // Each managed current row has a bounded JSON representation; reserve room
  // for every staged row rather than relying on the legacy fixed slack.
  if (totallen<0 || totallen>INT32_MAX-EXTRALEN*100-DEBUGLEN ||
      currentRows.size()>std::size_t((INT32_MAX-totallen-EXTRALEN*100-DEBUGLEN)/512))
    return false;
  totallen+=int(currentRows.size()*512);
#endif
  char *uitbuf = new (std::nothrow) char[totallen + EXTRALEN * 100 + DEBUGLEN];

  if (!uitbuf) {
    LOGGER("libreview: new char[%d] failed\n", totallen + EXTRALEN * 100);
    return false;
  }
  std::unique_ptr<char[]> bufdeleter(uitbuf);

  // The UOM tells LibreView which unit to display. It must follow the app's
  // display unit (as the Libre3 uploader already does via getunitlabel()),
  // not a cached value: function-local statics here froze the first upload's
  // unit/country for the rest of the process, so changing the unit or the
  // Russia toggle had no effect until restart.
  const int country = settings->data()->getLibreCountry();
  char *uitptr = uitbuf;
  addstrview(uitptr, datastart);
  addstrview(uitptr, settings->getunitlabel());
  addstrview(uitptr, afterunit);
  if (!currentsensor || !currentsensor->pollcount()) {
    addar(uitptr, "false");
  } else {
    addar(uitptr, "true");
  }
  addstrview(uitptr, afterstreaming);
  addstrview(uitptr, localestr);
  addstrview(uitptr, afterlocale);
  uitptr += sprintf(uitptr, "%d", (int)round(settings->targetlow() / 10.0));
  addstrview(uitptr, afterlow);
  uitptr += sprintf(uitptr, "%d", (int)round(settings->targethigh() / 10.0));
  addstrview(uitptr, afterhigh);
  uitptr += sprintf(uitptr, "%d", hour24clock ? 24 : 12);
  addstrview(uitptr, aftertimeformat);
  uitptr += Tdatestringlocal(nu, 0, uitptr);
  const char *devicestart = uitptr + 33;
  addstrview(uitptr, aftercurrenttime);

  addstrview(uitptr, dMODEL);
  addstrview(uitptr, afterHardDescr);
  addstrview(uitptr, dMANUFACTURER);
  addstrview(uitptr, afterHardwareName);
  addstrview(uitptr, appstart);
  addar(uitptr, countries[country]);
  addstrview(uitptr, aftermodelName);
  //        addstrview(uitptr,dRELEASE);
  addint(uitptr, SDK_INT);
  addstrview(uitptr, afterosVersionName);

  addstrcont(uitptr, deviceID);
  int devicelen = uitptr - devicestart + 2;
  addstrview(uitptr, afterident);
  auto *startuitptr = uitptr;
  int currentsend=-1;
#ifdef __ANDROID__
  if (managedCurrent) {
    for (const auto &row:currentRows) {
      uitptr=onecurrent(currentsensor,row.data,row.slot,uitptr,row.viewed,row.raw);
      *uitptr++=',';
    }
  } else
#endif
  currentsend=addcurrents(uitptr,nu,currentsensor);
  bool currentToSend;
  if (uitptr != startuitptr) {
    --uitptr;
    currentToSend = true;
  } else
    currentToSend = false;
  addstrview(uitptr, aftercurrents);

  memcpy(uitptr, devicestart, devicelen);
  uitptr += devicelen;

  addstrview(uitptr, afterdevice2);
  {
    //Journal entries first, then the legacy store's. Each journal entry ends in a comma,
    //writeallfood drops its own last one, so only a journal-only array needs trimming.
    char *foodstart = uitptr;
    uitptr += libreviewJournalWrite(uitptr, libreviewJournalFood);
    uitptr += numbers.writeallfood(uitptr);
    if (uitptr > foodstart && uitptr[-1] == ',')
      --uitptr;
  }
  addstrview(uitptr, afterfood);
  const char *startptr = uitptr;
  uitptr += libreviewJournalWrite(uitptr, libreviewJournalNotes);
  uitptr += numbers.writeallnotes(uitptr);
  uitptr +=
      makesensorstarts(lists.data() + startsensor, senslen - startsensor, uitptr);
  if (uitptr != startptr)
    --uitptr;
  addstrview(uitptr, afterlocalstartime);
  LOGAR("before numbers.writeallinsulin(uitptr)");
  {
    char *insulinstart = uitptr;
    uitptr += libreviewJournalWrite(uitptr, libreviewJournalInsulin);
    uitptr += numbers.writeallinsulin(uitptr);
    if (uitptr > insulinstart && uitptr[-1] == ',')
      --uitptr;
  }
  LOGAR("after numbers.writeallinsulin(uitptr)");
  addstrview(uitptr, afterinsulin);

  if (histtotal) {
    uitptr =
        writelibrehists(lists.data() + startsensor, senslen - startsensor, uitptr);
  }
  addstrview(uitptr, afterhists);

  LOGGER("before getscans len=%ld\n", uitptr - uitbuf);

  std::vector<int> scanids(senslen,0);
  int scansiter = 0;
  {
    auto starttimeiter = starttime;
    char *wasuit = uitptr;
    for (int i = last; i >= startsensor; i--) {
      int index = sensints[i];
      SensorGlucoseData *sensdata = sensors->getSensorData(index);
      if (!sensdata) {
        scanids[i] = 0;
        continue;
      }

      if (!sensdata->getinfo()->libreviewsendall) {
#ifdef __ANDROID__
        if (managedScans[i].active) {
          const auto &batch=managedScans[i];
          if (batch.expectedId) starttimeiter=0;
          for (const auto &[id,row]:batch.rows) {
            uitptr=libreScanel(sensdata,row,int16_t(id),uitptr);
            *uitptr++=',';
            ++scansiter;
          }
          scanids[i]=batch.nextId;
          if (lists[i].size) starttimeiter=lists[i].list[lists[i].size-1].ti;
          continue;
        }
#endif
        auto scans = sensdata->getScandata();
        const ScanData *endscans = &scans[scans.size()];
        int scanoff = sensdata->getinfo()->scanoff;
        int startid = sensdata->getinfo()->libreviewScan;
        int id = startid;
        if (startid) {
          starttimeiter = 0;
        }
        LOGGER("scanoff=%d startid=%d end=%d\n", scanoff, startid,
               scans.size());
        // Scans past the official end stay unsent and the cursor stays on the first of
        // them, like the history, so switching the option off sends them.
        const uint32_t cutoff = libreviewCutoff(sensdata);
        for (const ScanData *iter = &scans[scanoff + startid]; iter < endscans;
             ++iter) {
          const bool valid = iter->valid();
          if (valid && iter->gettime() > cutoff)
            break;
          ++id;
          if (valid && iter->gettime() > starttimeiter) {
            uitptr = libreScanel(sensdata, *iter, id, uitptr);
            *uitptr++ = ',';
            ++scansiter;
          }
        }
        scanids[i] = id;
        if (lists[i].size) {
          starttimeiter = lists[i].list[lists[i].size - 1].ti;
        }
      }
    }
    if (uitptr > wasuit)
      --uitptr;
    LOGGER("scancount=%d after getscans len=%ld\n", scansiter, uitptr - uitbuf);
  }
  addstrview(uitptr, afterscans);
  LOGGER("usertoken=%d len=%ld\n", usertokenlen, uitptr - uitbuf);
  memcpy(uitptr, settings->data()->libreviewUserToken, usertokenlen);
  uitptr += usertokenlen;
  LOGGER("after usertoken len=%ld\n", uitptr - uitbuf);
  addstrview(uitptr, aftertoken);
  *uitptr++ = '\0';
  const int uitlen = uitptr - uitbuf - 1;
  //    write(STDOUT_FILENO,uitbuf,uitlen);
  LOGGER("uitlen=%d\n", uitlen);
  LOGGER("LibreView payload bytes=%d UOM=%.*s country=%d body=****\n",
         uitlen, (int)settings->getunitlabel().size(), settings->getunitlabel().data(), country);
  if (!currentToSend && scansiter == 0 && !histtotal && !bytesnumbers && !journalbytes) {
    LOGAR("Nothing to write to libreview");
    return true;
  }
// #define  NOREALSEND 1
#ifdef NOREALSEND
  bool datasend = false;
  LOGAR("libresendmeasurements not send");
#else
  bool datasend = libresendmeasurements(false, uitbuf, uitlen);
  if (datasend) {
    LOGAR("libresendmeasurements success");
    numbers.onSuccess();
    libreviewJournalCommit();
#ifdef __ANDROID__
    // Plan the current publication using the exact rows sent, but defer the
    // mapped write until all scan publication snapshots have been checked.
    const auto planCurrentPublication=[&]() -> bool {
      if (!managedCurrent || currentRows.empty()) return true;
      const auto *info=currentsensor->getinfo();
      const std::array<jlong,2> expected{expectedCurrent,expectedCurrentDate};
      const std::array<jlong,2> observed{info->libreCurrentIter,info->libreStarttime};
      const std::array<jlong,1> proposed{nextCurrent};
      std::vector<jint> uploaded;
      uploaded.reserve(currentRows.size());
      for (const auto &row:currentRows) uploaded.push_back(row.slot);
      const auto result=planGen1LibreViewPublication(0,expected,observed,proposed,uploaded);
      return result==jlong(nextCurrent) && info->libreCurrentIter==expectedCurrent &&
          info->libreStarttime==expectedCurrentDate;
    };
    if (!planCurrentPublication()) {
      LOGAR("GEN1 current acknowledgement deferred after cursor change or unavailable plan");
      return false;
    }
#endif
    if (currentsend > 0) {
      currentsensor->getinfo()->libreCurrentIter = currentsend + 1;
      currentsensor->getinfo()->sendsensorstart = true;
    }
    // Commit managed history before advancing shared upload watermarks or
    // marking earlier sensors complete. A rewind during network I/O must
    // leave the affected history pending, even after HTTP success.
#ifdef __ANDROID__
    // Validate scan snapshots before acknowledging history or scan offsets.
    for (int i=last;i>=startsensor;--i) {
      const auto &batch=managedScans[i];
      if (!batch.active) continue;
      auto *sens=sensors->getSensorData(sensints[i]);
      if (!sens) return false;
      const auto *info=sens->getinfo();
      const std::array<jlong,5> expected{batch.expectedId,batch.expectedOffset,batch.initialized,batch.expectedDate,0};
      const std::array<jlong,5> observed{info->libreviewScan,info->scanoff,bool(info->newscan),info->libreStarttime,bool(info->libreviewsendall)};
      const std::array<jlong,2> proposed{batch.nextId,batch.nextOffset};
      std::vector<jint> uploaded;
      uploaded.reserve(batch.rows.size());
      for (const auto &row:batch.rows) uploaded.push_back(row.first);
      const auto result=planGen1LibreViewPublication(1,expected,observed,proposed,uploaded);
      const auto packed=(jlong(uint16_t(batch.nextOffset))<<16)|batch.nextId;
      if (result!=packed || info->libreviewsendall || info->libreviewScan!=batch.expectedId ||
          info->scanoff!=batch.expectedOffset || bool(info->newscan)!=batch.initialized ||
          info->libreStarttime!=batch.expectedDate) {
        LOGAR("GEN1 scan acknowledgement deferred after cursor change or unavailable plan");
        return false;
      }
    }
    if (managedCurrent && !currentRows.empty()) {
      auto *info=currentsensor->getinfo();
      if (info->libreCurrentIter!=expectedCurrent || info->libreStarttime!=expectedCurrentDate) return false;
      const auto viewedSnapshot=currentsensor->viewed;
      std::vector<int> retained;
      if (!planGen1ViewedRetention(viewedSnapshot,expectedCurrent,nextCurrent,retained) ||
          info->libreCurrentIter!=expectedCurrent || info->libreStarttime!=expectedCurrentDate ||
          currentsensor->viewed!=viewedSnapshot) {
        LOGAR("GEN1 viewed acknowledgement deferred; retaining pending cursor");
        return false;
      }
      currentsensor->viewed.swap(retained);
      info->libreCurrentIter=nextCurrent;
      info->sendsensorstart=true;
    }
    for (int i=last;i>=startsensor;--i) {
      if (!lists[i].gen1Snapshot || !lists[i].size) continue;
      auto *sensdata=sensors->getSensorData(sensints[i]);
      if (!sensdata || !acknowledgeGen1LibreView(sensdata,lists[i])) {
        LOGAR("GEN1 history acknowledgement deferred; retaining shared upload watermarks");
        return false;
      }
    }
#endif
    // if(histtotal)
    {
      if (last >= startsensor) {
        SensorGlucoseData *previewsens = nullptr;
        int lastlibre2 = -1;
        for (int i = last; i >= startsensor; i--) {
          const int index = sensints[i];
          SensorGlucoseData *sensdata = sensors->getSensorData(index);
          if (!sensdata)
            continue;
          if (!sensdata->getinfo()->libreviewsendall) {
            if (sensdata->libreviewLibre2()) {
#ifdef __ANDROID__
              if (sensdata->hasLibrePatchInfo() && !sensdata->isAiDex() && sensdata->getsensorgen()==1) {
                // The acknowledged current prefix was retired with its cursor.
                // A history-only upload must not consume viewed rows.
              } else
#endif
              sensdata->viewed.clear();
              if (newcurrent == index ||
                  sensdata->getinfo()->libreviewScan != scanids[i] ||
                  lists[i].size) {
                sensdata->getinfo()->sendsensorstart = true;
                if (previewsens) {
                  previewsens->getinfo()->libreviewsendall = true;
                }
                lastlibre2 = i;
              }
#ifdef __ANDROID__
              if (managedScans[i].active) {
                const auto &batch=managedScans[i];
                auto *info=sensdata->getinfo();
                if (info->libreviewsendall || info->libreviewScan!=batch.expectedId ||
                    info->scanoff!=batch.expectedOffset || bool(info->newscan)!=batch.initialized ||
                    info->libreStarttime!=batch.expectedDate || scanids[i]!=batch.nextId) {
                  LOGAR("GEN1 scan publication deferred after history acknowledgement");
                  return false;
                }
                info->scanoff=batch.nextOffset;
                info->newscan=true;
                info->libreviewScan=batch.nextId;
              } else if (!(sensdata->hasLibrePatchInfo() && !sensdata->isAiDex() &&
                  sensdata->getsensorgen()==1))
#endif
              sensdata->getinfo()->libreviewScan = scanids[i];
              if (lists[i].size) {
#ifdef __ANDROID__
                if (!lists[i].gen1Snapshot)
#endif
                {
                if (lists[i].notsend)
                  sensdata->getinfo()->libreviewnotsend = lists[i].notsend;
                if (lists[i].notsendHistory)
                  sensdata->getinfo()->libreviewnotsendHistory =
                      lists[i].notsendHistory;
                setlibresend(sensdata, lists[i]);
                }
              }
              previewsens = sensdata;
            }
          }
        }

        for (int i = startsensor; i <= last; i++) {
          if (lists[i].size) {
            int lastitem = lists[i].size - 1;
            settings->data()->lastlibretime = lists[i].list[lastitem].ti;

#ifndef NOLOG
            time_t tim = settings->data()->lastlibretime;
            LOGGER("last item was %s", ctime(&tim));
#endif
            break;
          }
        }
        if (lastlibre2 >= 0) {
          settings->data()->startlibreview = sensints[lastlibre2];
        }
        LOGGER("settings->data()->startlibreview=%d\n",
               settings->data()->startlibreview);
      } else {
        LOGGER("last=%d startsensor=%d nothing send\n", last, startsensor);
      }
    }
  } else
    LOGAR("libresendmeasurements failure");
#endif
  return datasend;
}
#include <jni.h>
#include <sys/prctl.h>
extern JNIEnv *getenv();

#include "datbackup.hpp"

Backup::condvar_t librecondition;
void initlibreviewjni(JNIEnv *env) {
  const char librclassstr[] = "tk/glucodata/Libreview";
  if (jclass cl = env->FindClass(librclassstr)) {
    LOGGER("found %s\n", librclassstr);
    libreviewclass = (jclass)env->NewGlobalRef(cl);
    env->DeleteLocalRef(cl);
  } else {
    LOGGER("FindClass(%s) failed\n", librclassstr);
  }
  libreviewJournalInit(env);
}
static bool initlibreconfig(bool libre3, bool restart) {
  static jmethodID libreconfig =
      getenv()->GetStaticMethodID(libreviewclass, "libreconfig", "(ZZ)Z");
  return getenv()->CallStaticBooleanMethod(libreviewclass, libreconfig, libre3,
                                           restart);
}
/*
static bool putsensor(const char *sensorid) {
    JNIEnv *env=getenv();
    static jmethodID
putsensor=env->GetStaticMethodID(libreviewclass,"putsensor","(Ljava/lang/String;)Z");
    const jstring jsensorid= env->NewStringUTF(sensorid);
    bool res=env->CallStaticBooleanMethod(libreviewclass,putsensor,jsensorid);
        env->DeleteLocalRef(jsensorid);
    return res;
    } */
static bool putsensor(bool libre3, const char *sensorid) {
  JNIEnv *env = getenv();
  static jmethodID putsensor =
      env->GetStaticMethodID(libreviewclass, "putsensor", "(Z[B)Z");
  jbyteArray message = libre3 ? getlibre3puttext(env, sensorid)
                              : getlibre2puttext(env, sensorid);
  bool res =
      env->CallStaticBooleanMethod(libreviewclass, putsensor, libre3, message);
  env->DeleteLocalRef(message);
  return res;
}

static bool libreviewrunning = false;
static bool alwaysnewstatus = false;
static bool alwaysnewstatus3 = false;

static bool askforaccount = false;
extern bool networkpresent;
static int askhasnewcurrent2(time_t nu) {
  if (!settings->data()->LibreCurrentOnly) {
    LOGSTRING("LibreCurrentOnly==false\n");
    return -1;
  }
  const auto *lastsensor = sensors->getSensorData(-1);
  if (!lastsensor) {
    LOGAR("no sensor");
    return -1;
  }
  const int last = sensors->last();
  for (int i = settings->data()->startlibreview; i <= last; ++i) {
    const auto *sens = sensors->getSensorData(i);
    if (sens->getinfo()->libreviewsendall)
      continue;
    if (!sens->libreviewLibre2())
      continue;
    if (sens->getmaxtime() < nu || libreviewPastCutoff(sens, nu))
      continue;
    int start = sens->getinfo()->libreCurrentIter;
    const int pollstart = sens->getinfo()->pollstart;
    if (start < pollstart)
      start = pollstart;
    const int ends = sens->pollcount() - 1;
    if (start <= ends)
      return i;
    else {
      if (start > 0) {
        const int prev = start - 1;
        const ScanData *startstream = sens->beginpolls();
        const ScanData *el = startstream + prev;
        if (el->valid()) {
          auto ti = el->gettime();
          if ((nu - ti) < (5 * 60))
            return -1;
        }
      }
    }
  }
  return -1;
}
static int askhasnewcurrent3(time_t nu) {
  if (!settings->data()->LibreCurrentOnly) {
    LOGSTRING("LibreCurrentOnly==false\n");
    return -1;
  }
  const auto *lastsensor = sensors->getSensorData(-1);
  if (!lastsensor) {
    LOGAR("no sensor");
    return -1;
  }
  const int last = sensors->last();
  for (int i = settings->data()->startlibre3view; i <= last; ++i) {
    const auto *sens = sensors->getSensorData(i);
    if (sens->getinfo()->libreviewsendall)
      continue;
    if (!sens->libreviewLibre3())
      continue;
    if (sens->getmaxtime() < nu)
      continue;
    int start = sens->getinfo()->libreviewScan;
    const int pollstart = sens->getinfo()->pollstart;
    if (start < pollstart)
      start = pollstart;
    const int ends = sens->pollcount() - 1;
    if (start <= ends)
      return i;
    else {
      if (start > 0) {
        const int prev = start - 1;
        const ScanData *startstream = sens->beginpolls();
        const ScanData *el = startstream + prev;
        if (el->valid()) {
          auto ti = el->gettime();
          if ((nu - ti) < (5 * 60))
            return -1;
        }
      }
    }
  }
  return -1;
}
/*
int askhasnewcurrent(time_t nu) {
    if(!settings->data()->LibreCurrentOnly) {
        LOGSTRING("LibreCurrentOnly==false\n");
        return -1;
        }
    const auto *lastsensor=sensors->getSensorData(-1);
    if(!lastsensor)  {
        LOGAR("no sensor");
        return -1;
        }
    const int last=sensors->last();
    for(int i=last;i>=0;--i) {
        const auto *sens=sensors->getSensorData(i);
      if(sens->libreviewsendall)
         return -1;
      if(sens->isSibionics())
         continue;
         int
start=sens->libreviewLibre3()?sens->getinfo()->libreviewScan:sens->getinfo()->libreCurrentIter;
        int pollstart= sens->getinfo()->pollstart;
        if(start<pollstart)
            start=pollstart;
        const int        ends=sens->pollcount()-1;
        if(start<=ends)
            return i;
        if(sens->getmaxtime()<nu)
            return -1;
        }
    return -1;
    } */
void libreviewthread() {
  sensors->setversions();
  //    settings->data()->libreinit3=false;
  LOGGER("libreinit3=%d\n", settings->data()->libreinit3);
  libreviewrunning = true;
  const char view[]{"VIEW"};
  LOGGERN(view, sizeof(view) - 1);
  prctl(PR_SET_NAME, view, 0, 0, 0);
  int waitmin = 10;
  bool libre2SessionAuthenticated = false;
  while (true) {
    if (!networkpresent || !librecondition.dobackup) {
      if (!networkpresent) {
        librecondition.dobackup = 0;
        waitmin = 60;
      }
      std::unique_lock<std::mutex> lck(librecondition.backupmutex);
      LOGGER("VIEW before lock waitmin=%d\n", waitmin);
      auto now = std::chrono::system_clock::now();
#ifndef NOLOG
      auto status =
#endif
          librecondition.backupcond.wait_until(
              lck, now + std::chrono::minutes(waitmin));
      LOGGER("VIEW after lock %stimeout\n",
             (status == std::cv_status::no_timeout) ? "no-" : "");
    }
    if (!librecondition.dobackup)
      continue;
    if (librecondition.dobackup & Backup::wakeend) {
      librecondition.dobackup = 0;
      libreviewrunning = false;
      LOGAR("end libreviewthread");
      return;
    }
    const time_t nu = time(nullptr);
    const int newcurrent2 = askhasnewcurrent2(nu);
    const bool hasnewcurrent3 = askhasnewcurrent3(nu) >= 0;
    const bool hasnewcurrent = newcurrent2 >= 0 || hasnewcurrent3;
    if ((librecondition.dobackup & Backup::wakeall) ||
        (hasnewcurrent && (librecondition.dobackup & Backup::wakestream))) {
      librecondition.dobackup = 0;
      if (askforaccount || settings->data()->haslibre3) {
        LOGAR("Libreview: haslibre3");
        if ((!settings->data()->libreinit3)) {
          if (!(settings->data()->libreinit3 =
                    initlibreconfig(true, alwaysnewstatus3))) {
            alwaysnewstatus3 = false;
            LOGAR("initlibreconfig failed");
            // Edit 64b: Clear askforaccount on failure to prevent infinite
            // 10-minute retry loop. User can retry from the wizard button.
            if (askforaccount && !settings->data()->haslibre3) {
              askforaccount = false;
              LOGAR("askforaccount cleared after failure (no actual L3 sensors)");
            }
            continue;
          }
          LOGGER("initlibreconfig success %d\n", settings->data()->libreinit3);
          alwaysnewstatus3 = false;
        }
        if (!settings->data()->sendtolibreview) {
          askforaccount = false;
          settings->data()->uselibre = false;
          libreviewrunning = false;
          LOGAR("end libreview thread, account id only");
          return;
        }
        if (sendlibre3viewdata(hasnewcurrent3, nu)) {
          waitmin = 5 * 60;
        } else {
          waitmin = 15;
        }
      }
      if (settings->data()->haslibre2) {
        LOGAR("Libreview: haslibre2");
        if (!libre2SessionAuthenticated) settings->data()->libreinit = false;
        if (!settings->data()->libreinit) {
          if (!(settings->data()->libreinit =
                    initlibreconfig(false, alwaysnewstatus))) {
            alwaysnewstatus = false;
            LOGAR("initlibreconfig failed");
            continue;
          }
          alwaysnewstatus = false;
          libre2SessionAuthenticated = true;
        }
        if (!settings->data()->sendtolibreview) {
          askforaccount = false;
          settings->data()->uselibre = false;
          libreviewrunning = false;
          LOGAR("end libreview thread, account id only");
          return;
        }

        if (sendlibreviewdata(newcurrent2, nu)) {
          waitmin = 5 * 60;
        } else {
          waitmin = 15;
          continue;
        }
      }
    } else
      librecondition.dobackup = 0;
  }
}

extern void wakeaftermin(const int waitmin);
void wakeaftermin(const int waitmin) {
  if (!settings->data()->sendtolibreview) {
    return;
  }
  if (libreviewrunning) {
    if (waitmin) {
      uint32_t now = time(nullptr);
      uint32_t prevwake = settings->data()->lastlibretime;
      if ((now - prevwake) < 60 * waitmin) {
        LOGGER("wakeaftermin(%d) too early\n", waitmin);
        return;
      }
    }
    LOGGER("wakeaftermin(%d)\n", waitmin);
    librecondition.wakebackup(Backup::wakeall);
  } else {
    librecondition.dobackup = Backup::wakeall;
  }
}
void wakelibrecurrent() {
  if (libreviewrunning) {
    librecondition.wakebackup(Backup::wakestream);
  } else
    librecondition.dobackup = Backup::wakestream;
}

static void clearLibreNums() {
  settings->data()->libredeletednr = 0;
  for (Numdata *numdat : numdatas) {
    numdat->getlibrechangednr() = 0;
    numdat->getlibresend() = 0;
    numdat->getlibreSolid() = 0;
  }
  settings->data()->libre3NUMiter = 1;
  settings->data()->libre2NUMiter = 1;
}

static void clearLibreNumsUntil(uint32_t starttime) {
  settings->data()->libredeletednr = 0;
  int maxid = 0;
  for (Numdata *numdat : numdatas) {
    const int index = numdat->firstnotlessIndex(starttime);
    numdat->getlibresend() = index;
    numdat->getlibrechangednr() = 0;
    maxid = std::max(maxid, numdat->libreids[index].nr);
    numdat->getlibreSolid() = index;
  }
  settings->data()->libre3NUMiter = settings->data()->libre2NUMiter = maxid;
}

void clearfromDate(const uint32_t starttime, bool initall = true) {
  if (initall) {
    settings->data()->libreinit = false;
    settings->data()->libreinit3 = false;
  }
  settings->data()->lastlibretime = starttime;
  settings->data()->startlibretime = starttime;
  const int index = sensors->firstafter(starttime);
  settings->data()->startlibreview = index; // Heeft startlibreview wel effect?
  settings->data()->startlibre3view = index;
  const int lastsens = sensors->last();
#ifndef NOLOG
  const time_t tim = starttime;
  LOGGER("clearfromDate last sensor=%d starttime=%s", lastsens, ctime(&tim));
#endif
  if (lastsens >= 0) {
    for (int i = 0; i < index; i++) {
      if (auto *pre=sensors->getSensorData(i)) pre->getinfo()->libreviewsendall=true;
    }
    SensorGlucoseData *firstuse = sensors->getSensorData(index);
    if (!firstuse) { LOGAR("clearfromDate: missing selected sensor"); return; }
    auto *info = firstuse->getinfo();
    if (initall) {
      info->putsensor = false;
      info->sendsensorstart = false;
    }
#ifdef __ANDROID__
    if (firstuse->libreviewLibre2() && firstuse->hasLibrePatchInfo() && !firstuse->isAiDex() &&
        firstuse->getsensorgen()==1) {
      if (!resetGen1LibreViewDate(firstuse,starttime,false) &&
          !resetGen1LibreViewDate(firstuse,starttime,true)) {
        // Explicit resend request: prefer a conservative replay to a narrowed
        // or overflowing cursor. The requested date remains the filter.
        info->clearLibreSendAll();
        info->realHistory=false;
        info->libreviewnotsend=0;
        info->libreviewnotsendHistory=0;
        info->libreCurrentIter=0;
        info->libreviewScan=0;
        info->scanoff=0;
        info->libreStarttime=starttime;
        info->newscan=false;
        LOGAR("GEN1 date reset planner unavailable; retaining full replay");
      }
    } else
#endif
    {
    const int streampos = firstuse->getbackuptimestream(starttime);
    uint32_t histpos = firstuse->getbackuptimehistory(starttime);
    if (firstuse->isManagedLibre3()) {
      // History goes by five-minute lifeCount slot (managedlibre3history.hpp).
      const uint32_t activation = firstuse->managedLibre3Activation();
      info->libreviewnotsend =
          (activation && starttime > activation)
              ? std::min<uint32_t>((starttime - activation) / (5 * 60),
                                   managed_libre3_history::maxSlots)
              : 0;
      info->libreviewScan = streampos;
    } else if (firstuse->libreviewLibre3()) {
      info->libreviewnotsend = histpos; // Volgend history
      info->libreviewScan = streampos;  // geef waarde van Stream op startijd
#ifndef NOLOG
      LOGGER("clearfromDate Libre3 index=%d notsend=%d stream=%d from=%s",
             index, histpos, streampos, ctime(&tim));
#endif
    } else {
      if (firstuse->libreviewLibre2()) {
        info->clearLibreSendEnd(histpos);
        const int scanpos = firstuse->getbackuptimescan(starttime);
        info->realHistory = false;
        info->libreviewnotsend = streampos;
        info->libreCurrentIter = streampos;
        info->libreviewScan = scanpos;
        info->scanoff = 0;
        info->libreviewnotsendHistory = histpos;
#ifndef NOLOG
        const time_t tim = starttime;
        LOGGER("clearfromDate Libre2 index=%d notsend=%d stream=%d scanpos=%d "
               "from=%s",
               index, histpos, streampos, scanpos, ctime(&tim));
#endif
      }
    }

    }
    for (int i = index + 1; i <= lastsens; i++) {
      if (SensorGlucoseData *sens = sensors->getSensorData(i);
          sens && sens->isLibre()) {
        auto *info = sens->getinfo();
#ifdef __ANDROID__
        if (sens->libreviewLibre2() && sens->hasLibrePatchInfo() && !sens->isAiDex() &&
            sens->getsensorgen()==1 && resetGen1LibreViewDate(sens,0,true)) {
          info->putsensor=false;
          info->sendsensorstart=false;
          info->libreviewsendall=false;
          continue;
        }
#endif
        info->clearLibreSendAll();
        info->putsensor = false;
        info->libreviewScan = 0;
        info->sendsensorstart = false;
        info->libreviewnotsend = 0;
        info->libreviewnotsendHistory = 0;
        info->libreviewsendall = false;
        info->libreCurrentIter = 0;
        info->scanoff = 0;
#ifdef __ANDROID__
        if (sens->libreviewLibre2() && sens->hasLibrePatchInfo() && !sens->isAiDex() && sens->getsensorgen()==1) {
          info->realHistory=false;
          info->libreStarttime=0;
          info->newscan=false;
        }
#endif
      } else {
        LOGGER("No Libre or null: getSensorData(%d)\n", i);
      }
    };

    info->libreviewsendall = false;
  }
  sensors->setversions();
#ifdef LIBRE3ONLY
  settings->data()->haslibre2 = false;
#endif
#ifdef LIBRENUMBERS
  extern void clearLibreNumsUntil(uint32_t starttime);
  clearLibreNumsUntil(starttime);
#endif
}

static void clearlibregegs() {
  settings->data()->libreinit = false;
  settings->data()->libreinit3 = false;
  settings->data()->lastlibretime = 0;
  settings->data()->startlibretime = 0;

  settings->data()->startlibreview = 0;
  settings->data()->startlibre3view = 0;
  sensors->onallsensors([](SensorGlucoseData *sens) {
    if (sens->isLibre()) {
      auto *info = sens->getinfo();
#ifdef __ANDROID__
      if (sens->libreviewLibre2() && sens->hasLibrePatchInfo() && !sens->isAiDex() &&
          sens->getsensorgen()==1 && resetGen1LibreViewDate(sens,0,true)) {
        info->putsensor=false;
        info->sendsensorstart=false;
        info->libreviewsendall=false;
        return;
      }
#endif
      info->clearLibreSendAll();
      info->putsensor = false;
      info->libreviewScan = 0;
      info->sendsensorstart = false;
      info->libreviewnotsend = 0;
      info->libreviewnotsendHistory = 0;
      info->libreviewsendall = false;
      info->libreCurrentIter = 0;
      info->scanoff = 0;
#ifdef __ANDROID__
      if (sens->libreviewLibre2() && sens->hasLibrePatchInfo() && !sens->isAiDex() && sens->getsensorgen()==1) {
        info->realHistory=false;
        info->libreStarttime=0;
        info->newscan=false;
      }
#endif
      //        info->startedwithStreamhistory=0;
    }
  });
  sensors->setversions();
#ifdef LIBRE3ONLY
  settings->data()->haslibre2 = false;
#endif
#ifdef LIBRENUMBERS
  extern void clearLibreNums();
  clearLibreNums();
#endif
}
#include "fromjava.h"

extern "C" JNIEXPORT void JNICALL fromjava(clearlibreFromMSec)(JNIEnv *env,
                                                               jclass clazz,
                                                               jlong fromtime) {
  if (fromtime)
    clearfromDate(fromtime / 1000LL, true);
  else
    clearlibregegs();
}
extern "C" JNIEXPORT void JNICALL fromjava(wakelibreview)(JNIEnv *env,
                                                          jclass clazz,
                                                          int minutes) {
  if (networkpresent)
    wakeaftermin(minutes);
  else {
    LOGAR("wakelibreview netwerkpresent==false");
  }
}
/*
static bool started() {
        srand(time(nullptr));
    }
static bool isstarted=started();
*/
#include <thread>
#define srand(x)
void startlibrethread() {
  if (!libreviewrunning) {
    LOGAR("startlibrethread()");
    srand(time(nullptr));
    std::thread libre(libreviewthread);
    libre.detach();
  }
}
extern "C" JNIEXPORT void JNICALL fromjava(resetLibre2ViewAuth)(JNIEnv *env,
                                                                 jclass cl) {
  settings->data()->libreinit = false;
  if (sensors) sensors->onallsensors([](SensorGlucoseData *sensor) {
    if (sensor->libreviewLibre2()) sensor->getinfo()->putsensor = false;
  });
  alwaysnewstatus = true;
  startlibrethread();
  librecondition.wakebackup(Backup::wakeall);
}
void endlibrethread() {
  if (libreviewrunning) {
    librecondition.wakebackup(Backup::wakeend);
  }
}
extern "C" JNIEXPORT jboolean JNICALL fromjava(getuselibreview)(JNIEnv *env,
                                                                jclass cl) {
  //     return settings->data()->uselibre;
  return settings->data()->sendtolibreview;
}

extern "C" JNIEXPORT void JNICALL fromjava(setuselibreview)(JNIEnv *env,
                                                            jclass cl,
                                                            jboolean val) {
  alwaysnewstatus = true;
  if (settings->data()->sendtolibreview != val) {
    settings->data()->sendtolibreview = val;
    if (val) {
      settings->data()->uselibre = true;
      startlibrethread();
    } else
      settings->data()->uselibre = false;
  }
  //    else endlibrethread();
}

extern "C" JNIEXPORT void JNICALL fromjava(askServerforAccountID)(JNIEnv *env,
                                                                  jclass cl) {
  alwaysnewstatus = true;
  askforaccount = true;
  settings->data()->haslibre3 = true;
  settings->data()->uselibre = true;
  settings->data()->libreinit3 = false;
  startlibrethread();
  // Account ID lookup must wake immediately even when background LibreView
  // upload is currently disabled.
  librecondition.wakebackup(Backup::wakeall);
}
// std::string_view dRELEASE{};
int SDK_INT = 30;
std::string_view dMANUFACTURER{};
std::string_view dMODEL{};

std::string_view getjstring(JNIEnv *env, jstring jstr) {
  size_t strlen = env->GetStringUTFLength(jstr);
  jint jstrlen = env->GetStringLength(jstr);
  char *strbuf = new char[strlen + 1];
  env->GetStringUTFRegion(jstr, 0, jstrlen, strbuf);
  strbuf[strlen] = '\0';
  return {strbuf, strlen};
}
// extern "C" JNIEXPORT void JNICALL fromjava(setDevice) (JNIEnv *env, jclass
// clazz, jstring jMANUFACTURER, jstring jMODEL, jstring jRELEASE) {
extern "C" JNIEXPORT void JNICALL fromjava(setDevice)(JNIEnv *env, jclass clazz,
                                                      jstring jMANUFACTURER,
                                                      jstring jMODEL,
                                                      int SDK_INTin) {
  LOGAR("setDevice");
  if (jMANUFACTURER) {
    delete[] dMANUFACTURER.data(); // Ever called twice?
    dMANUFACTURER = getjstring(env, jMANUFACTURER);
  }
  if (jMODEL) {
    delete[] dMODEL.data();
    dMODEL = getjstring(env, jMODEL);
  }
  SDK_INT = SDK_INTin;
  /*
if(jRELEASE) {
  delete[] dRELEASE.data();
  dRELEASE=getjstring(env,jRELEASE);
  } */
}

/*
int makesensorstarts(const LibreHist *list,const int len,char *buf) {
    char *bufptr=buf;
    for(int i=len-1;;) {

        bufptr+=mksensorstart(list[i].histor,list[i].starttime,bufptr);
        if(i) {
            *bufptr++=',';
            --i;
            }
        else {
            break;
            }
        }
    return bufptr-buf;
    } */

#else
extern void wakeaftermin(const int waitmin);
void wakeaftermin(const int waitmin) {}
#endif
