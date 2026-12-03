#pragma once
#include <cstdint>
#include <array>
struct LibreHistEl {
	uint32_t ti;
	uint16_t mgdL;
	uint16_t id;
	};
	

struct LibreHist {
	int64_t histor;
	LibreHistEl *list;
	int32_t size;
	uint32_t starttime;
	int msec;
	uint32_t notsend;
	uint32_t notsendHistory;
	bool sendstart;
	// Ephemeral upload snapshot, not part of the persisted sensor format.
	bool gen1Snapshot=false;
	uint32_t expectedPoll=0;
	uint32_t expectedHistory=0;
	bool expectedReal=false;
	uint32_t expectedStartDate=0;
	// Transient only: capture acknowledgement flags before network I/O.
	std::array<uint8_t,20*24*4> expectedFlags{};
	};
