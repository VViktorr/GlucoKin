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

#include "logprivacy.hpp"
#include <string>
#include <regex>
#include <mutex>
#include <map>

namespace {
struct PrivacyState {
    std::mutex mutex;
    std::map<std::string, std::string> identities;
    std::map<std::string, std::string> slots;
};

PrivacyState &privacyState() {
    // Other translation units log from global constructors (e.g. persimages).
    // Construct the map before first use, not in this translation unit's init order.
    // Keep it alive for process lifetime: global destructors also write logs.
    static PrivacyState *const state = new PrivacyState;
    return *state;
}
}
extern "C" void privacy_log_identity(const char *identity, const char *alias) {
    if (!identity || !*identity || !alias) return;
    auto &state = privacyState();
    std::lock_guard<std::mutex> lock(state.mutex);
    const std::string value(identity);
    const bool slot = value.size() <= 3 && value.find_first_not_of("0123456789") == std::string::npos;
    (slot ? state.slots : state.identities)[value] = alias;
}
extern "C" const char *privacy_log_message(const char *message, size_t length) {
    static thread_local std::string safe;
    safe.assign(message ? message : "", message ? length : 0);
    static const std::regex secret(R"(passcode|password|\buser[_ -]?token\b|authenticationdata|sensdorident|sensorident|unlockpayload|unlockkey|(?:access|refresh|auth)[_ -]?token|\btoken\b|\buid\b|\bdataptr\b|\b(?:key|auth|credentials?|authorization)\b|(?:session|shared)[_ -]?key|(?:challenge|response|payload|secret)\s*[:=]\s*(?!omitted))", std::regex::icase);
    if (std::regex_search(safe, secret)) {
        safe = "[sensitive log omitted]\n";
        return safe.c_str();
    }
    {
        auto &state = privacyState();
        std::lock_guard<std::mutex> lock(state.mutex);
        for (const auto &entry : state.identities) {
            size_t at = 0;
            while ((at = safe.find(entry.first, at)) != std::string::npos) {
                safe.replace(at, entry.first.size(), entry.second);
                at += entry.second.size();
            }
        }
    }
    static const std::regex mac(R"((?:[0-9a-f]{2}:){5}[0-9a-f]{2})", std::regex::icase);
    static const std::regex serial(R"(\b[0-9][A-Z0-9]{10,12}\b)");
    static const std::regex pointer(R"(0x[0-9a-f]{6,})", std::regex::icase);
    static const std::regex hex(R"(\b[0-9a-f]{12,}\b|(?:\b[0-9a-f]{2}[ ,]){7,}[0-9a-f]{2}\b)", std::regex::icase);
    safe = std::regex_replace(safe, mac, "[device]");
    safe = std::regex_replace(safe, serial, "[sensor]");
    safe = std::regex_replace(safe, pointer, "[address omitted]");
    safe = std::regex_replace(safe, hex, "[bytes omitted]");
    // As in LogPrivacy.java, do not rewrite digits inside longer tokens or sensor-N.
    {
        auto &state = privacyState();
        std::lock_guard<std::mutex> lock(state.mutex);
        const auto token = [](char c) {
            return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
        };
        const auto numericPart = [](char separator, char digit) {
            return (separator == ':' || separator == '.' || separator == '-') && digit >= '0' && digit <= '9';
        };
        for (const auto &entry : state.slots) {
            size_t at = 0;
            while ((at = safe.find(entry.first, at)) != std::string::npos) {
                const size_t end = at + entry.first.size();
                if ((at && token(safe[at - 1])) || (end < safe.size() && token(safe[end])) ||
                    (at >= 2 && numericPart(safe[at - 1], safe[at - 2])) ||
                    (end + 1 < safe.size() && numericPart(safe[end], safe[end + 1])) ||
                    (at >= 7 && safe.compare(at - 7, 7, "sensor-") == 0)) {
                    at = end;
                    continue;
                }
                safe.replace(at, entry.first.size(), entry.second);
                at += entry.second.size();
            }
        }
    }
    return safe.c_str();
}

#include "config.h"
#if !defined(NOLOG )&&!defined(LOGCAT)
//#if 1 
#undef _GNU_SOURCE
#define _GNU_SOURCE
#include <dlfcn.h>
#include <algorithm>
#include <string.h>
#include <charconv>
#include <sys/uio.h>

//#undef NOLOG
#include "logs.hpp"
#include "inout.hpp"
//bool mute=true;
/*
void setbuffer(char * buf) {
	syscall(511,buf);
LOGGER("bufaddress: %p: %s",buf,buf);

 } */
//extern pathconcat logbasedir; pathconcat logfile(logbasedir, LASTDIR ".log");


#ifndef NOTAPP
#include <android/log.h>
#define anlog(...)  __android_log_print(ANDROID_LOG_INFO,"logs",__VA_ARGS__)

extern int getlogfile();
int getlogfile() {
	static int handle=-1;
        if(handle!=-1) 
                return handle;
	if(sys_mkdir(BASEDIR,0700)!=0&&errno!=EEXIST) {
extern		pathconcat logbasedir;
extern          pathconcat logfile;
		if(logbasedir.data()) {
			
	//		pathconcat file(logbasedir,LASTDIR ".log");
			if(logfile.data())
				handle=sys_opener( logfile.data(),O_APPEND|O_CREAT|O_WRONLY, S_IRUSR |S_IWUSR);
			else
				return STDERR_FILENO;
			}
		else {
			return STDERR_FILENO;
			}
		}
	else {
		#define LOGBASE BASEDIR "/logs"
		if(sys_mkdir(LOGBASE,0700)!=0&&errno!=EEXIST)
			return STDERR_FILENO;
		if(sys_mkdir(LOGBASE,0700)!=0&&errno!=EEXIST)
			return STDERR_FILENO;
		  const char logfile[]= LOGBASE "/" LASTDIR ".log";
         	handle=sys_opener( logfile,O_APPEND|O_CREAT|O_WRONLY, S_IRUSR |S_IWUSR);
	 	}
        // int handle=open( logfile,O_APPEND|O_CREAT|O_WRONLY, S_IRUSR |S_IWUSR);
	 if(handle<0) {
		  return STDERR_FILENO;
		  }
         if(dup2(handle,STDERR_FILENO)<0) {
		LOGAR("dup2(handle,STDERR_FILENO) failed");
		}
         if(dup2(handle,STDOUT_FILENO)<0) {
		LOGAR("dup2(handle,STDOUT_FILENO) failed");
		}
	time_t tim=time(NULL);
	char *timestr=ctime(&tim);

	pid_t pid= syscall(SYS_getpid);
	constexpr const int maxbuf=120;
	char buf[maxbuf];	
	int buflen=std::snprintf(buf,maxbuf,"%.24s %d Start logging %d "
#ifdef NDEBUG
""
#else
"not"
#endif

" NDEBUG "

#ifdef NDK_DEBUG
""
#else
"not"
#endif
" NDK_DEBUG\n" ,timestr, (int)syscall(SYS_gettid),pid);

       sys_write(handle, buf,buflen);
       return handle;
       }
       #endif
struct logging {   
thread_local	inline static   bool log=false;
	logging()  { log=true; };
	~logging() {
		log=false;
		}
	};
/*
int timestring(time_t tim,char *buf,int max) {
struct tm tms;
if(!localtime_r(&tim,&tms)) {
	lerror("localtime_r");
	return 0;
	}
return strftime(buf, max, "%Y-%m-%d-%H:%M:%S", &tms);
}
*/
extern bool dolog;
bool dolog=true;

static bool contains_substr(const char *buf, int len, const char *needle) {
    if (!buf || !needle) {
        return false;
    }
    const int nlen = ::strlen(needle);
    if (nlen <= 0 || len < nlen) {
        return false;
    }
    for (int i = 0; i <= (len - nlen); ++i) {
        if (buf[i] == needle[0] && ::memcmp(buf + i, needle, nlen) == 0) {
            return true;
        }
    }
    return false;
}

static bool should_drop_log(const char *buf, int len) {
    return contains_substr(buf, len, "streaminterval()=") ||
           contains_substr(buf, len, "end getlaststream") ||
           contains_substr(buf, len, "watchvalue:");
}

void logwriter(const char *buf,const int len) {
	if(dolog) {
		if (should_drop_log(buf, len)) {
			return;
		}
		static int handle=STDERR_FILENO;
	#ifndef NOTAPP
		 if(handle==STDERR_FILENO)
			handle=getlogfile();
	#endif
	       const char *safe = privacy_log_message(buf, len);
	       sys_write(handle,safe,strlen(safe));
       	}
	}

//ssize_t writev(int fd, const struct iovec *iov, int iovcnt);

static void logwritev(const struct iovec *iov, int iovcnt) {
	if(dolog) {
		for (int i = 0; i < iovcnt; ++i) {
			if (should_drop_log(reinterpret_cast<const char *>(iov[i].iov_base), static_cast<int>(iov[i].iov_len))) {
				return;
			}
		}
		static int handle=STDERR_FILENO;
	#ifndef NOTAPP
		 if(handle==STDERR_FILENO)
			handle=getlogfile();
	#endif
	       std::string joined;
               for (int i = 0; i < iovcnt; ++i)
                   joined.append(static_cast<const char *>(iov[i].iov_base), iov[i].iov_len);
               const char *safe = privacy_log_message(joined.data(), joined.size());
               sys_write(handle, safe, strlen(safe));
       	}
	}


int vloggert( const char *format, va_list args) {
	if(dolog) {
		if(logging::log	)
			return -1;
		logging now;
		constexpr const int size=4096;
		char str[size];
		int start=std::sprintf(str,"%lu %ld ",time(nullptr), (long)syscall(SYS_gettid));
	       int ret= std::vsnprintf(str+start, size-start, format, args);
	       if(ret<=0) {
			return ret;
			}
		ret+=start;
		logwriter(str,std::min(ret,size));

		return ret;
		}
	else
		return 0;
        }
	/*
int timetidlogprint(const char *format, ...) {
	if(dolog)	 {
		constexpr const int size=4096;
		char str[size];
		va_list args;
		va_start(args, format);
	       int ret= vsnprintf(str, size, format, args);
		va_end(args); 
		logwriter(str,std::min(ret,size));
		return ret;
		}
	else
		return 0;
	} */
int logprint(const char *format, ...) {
	if(dolog) {
		if(logging::log	)
			return -1;
		logging now;
		constexpr const int size=4096;
		char str[size];
		va_list args;
		va_start(args, format);
	       int ret= vsnprintf(str, size, format, args);
		va_end(args); 
		logwriter(str,std::min(ret,size));
		return ret;
		}
	else
		return 0;
	}

int loggert(const char *format, ...) {
	if(dolog)	 {
		va_list args;
		va_start(args, format);
		int ret= vloggert(format,args);
		va_end(args); 
		return ret;
		}
	else
		return 0;
	}

void flerror(const char* fmt, ...){
	if(logging::log	)
		return ;
	logging now;
	int waser=errno;
	const int maxbuf=100;
	char buf[maxbuf];
        va_list args;
        va_start(args, fmt);
	vsnprintf(buf,maxbuf, fmt, args);
	va_end(args);
	constexpr const int maxuitbuf=200;
	char uitbuf[maxuitbuf];
	int len=snprintf(uitbuf,maxuitbuf,"%lu %ld %s: %s\n",::time(nullptr), syscall(SYS_gettid), buf,strerror(waser));
	logwriter(uitbuf,len);
	}

void LOGGERNO(const char *buf,int len,bool endl) {
	if(dolog)	 {
		if(logging::log	)
			return ;
		logging now;
        char timegitbuf[50];
        const size_t start=snprintf(timegitbuf,50,"%lu %ld ",time(nullptr), (long)syscall(SYS_gettid));
        static char nl[]{"\n"};
        const int arlen=2+endl; 
         const struct iovec ar[3] {{( void*)timegitbuf,start},{( void*)buf,(size_t)len},{( void*)nl,sizeof(nl)-1}};
        logwritev(ar,arlen);
        }
    }
    /*
void LOGGERNO(const char *buf,int len,bool endl) {
	if(dolog)	 {
		if(logging::log	)
			return ;
		logging now;
		if(len<1024) {
			char allbuf[len+50];
			int start=sprintf(allbuf,"%lu %ld ",time(nullptr), (long)syscall(SYS_gettid));
			memcpy(allbuf+start,buf,len);
			if(endl)
				allbuf[start+len++]='\n';
			logwriter(allbuf,start+len);
			}
		else {
			char allbuf[50];
			int start=sprintf(allbuf,"%lu %ld ",time(nullptr), (long)syscall(SYS_gettid));
			logwriter(allbuf,start);
			logwriter(buf,len);
			if(endl)
				logwriter("\n",1);
			}
		}
	}
*/


void LOGGERN(const char *buf,int len) {
	LOGGERNO(buf,len,true);
	}


#else

#ifdef __APPLE__
#include <pthread.h>
#include <unistd.h>
#else
#ifndef INCLUDE_NR
#define INCLUDE_NR
#include <asm-generic/unistd.h> /*Headers in this order*/
#include <sys/syscall.h>
#endif

#include <unistd.h>
#endif
extern bool dolog;
bool dolog=false;
extern "C" pid_t getTid();
#endif
pid_t getTid() {
#ifdef __APPLE__
	uint64_t tid = 0;
	if (pthread_threadid_np(nullptr, &tid) == 0) {
		return static_cast<pid_t>(tid);
	}
	return getpid();
#else
	return syscall(SYS_gettid);
#endif
	}
