# Libre 1/2 driver without the vendor library

Libre 1 and Libre 2 are read without any vendor library. There is no switch and no fallback:
the vendor library (`libcalibrate.so`/`libcalibrat2.so`), the screen that imported it from an
installed LibreLink app and the `libnative.so` test executable are gone from the app and the
build inputs.

| Part | Where it runs |
|---|---|
| Gen2 NFC activation, enable streaming, FRAM read | Kotlin (`drivers/libre2`) |
| Gen2 BLE login and frame decryption | Kotlin |
| Gen1 NFC activation, enable streaming, FRAM read and decryption | Kotlin (`Libre2Gen1Nfc`) |
| Gen1 BLE unlock payload and frame decryption | Kotlin (`Libre2Gen1Crypto`) |
| Gen1 sensor family, warm-up, wear and activation decisions | Kotlin, shared native store |
| Gen1 glucose, trend and history | Kotlin algorithms, shared native storage and publisher |
| Libre 1 / Gen2 numeric processing and shared state handling | open native backend |

The open native backend is `Common/src/main/cpp/libre2_imp`, taken from Juggluco 12
(`libre2_imp/backend.cpp` and `processing/`, GPL-3.0-or-later). Two things were left out: its
Gen2 JNI session layer, which the Kotlin code replaces, and the scan-trend field this fork's
result type does not have. `libre2.cpp` calls it directly.

The Gen1 connection lifecycle, reconnects and stream watchdog run in
`Libre2Gen1KotlinGattCallback`. The native backend keeps the NFC streaming-enable timestamp
in the same sensor record used for BLE unlock. It validates decoded scans and saves glucose
and history, using the existing sensor state and storage.

Libre 3 is separate. Its legacy path keeps `liblibre3extension.so`, `libcrl_dp.so` and
`libinit.so`; the Kotlin Libre 3 driver in PR #839 replaces them when it is on. Nothing here
touches either Libre 3 path.

## Sensors already running when the app is updated

- The open backend reads the algorithm state the vendor library saved, when its layout and
  wear length match. Streaming continues without a scan.
- A state it cannot use is rebuilt at the next NFC scan from the sensor memory and the saved
  start time. BLE frames wait for that scan, and a running stream then reads its next frame from
  the rebuilt state without a restart. When the state was missing altogether no BLE
  stream existed, so the scan that saves the rebuilt state also restarts Bluetooth with the
  saved login record, also when it shows no glucose (warm-up or a reading error).
- A saved state whose offsets point outside the file is treated as missing.
- The open backend marks each state it saves (flag slot = 2, `libre2_imp::open_backend_state`),
  so a copy on a watch or mirror carries its owner. Update the phone and the watch together:
  a build older than this change would hand that state to the vendor library.
- The vendor library's end-of-wear workaround is gone: no artificial restart in the last hour,
  and the stream no longer moves the start time by a day near the end of wear. The end of wear is
  a plain grace period now, see "End of wear".

The glucose values of the open backend can differ from the vendor library's. When it marks the
rate of change unreliable, the rate is reported as unknown and no trend arrow is shown.

## When a reading has no value

A reading is dropped only when there is no measurement to show:

- the sensor sent none: over BLE such a minute has no ADC value, only an error code; in a scan
  the sensor marks the record with its own error bits;
- the ADC value of the newest minute is at or below the sensor's baseline (checked on the
  minute itself, not only on the five-minute average);
- the result is not positive after the glucose curve, for the current reading and for each
  history point (it is not stored as a clipped low);
- the sensor has run for less than 10 minutes, or, until the end of the warm-up (60 minutes),
  the value before clipping is outside the display range (40-500 mg/dL); history points are
  checked the same way at their own minute.

The native rules used no data before minute 45 and showed nothing before minute 60. From
minute 10 a reading that looks like glucose now shows, and history from then on is kept.

Records the sensor marks with its own error bits in a scan stay dropped: their raw value comes
with flags whose meaning is not decoded.

The native rules dropped much more. JugglucoNG keeps the glucose in each of these cases and
leaves only the rate unknown where the rate is affected:

- the signal jumped by more than 608 ADC units between minutes, or moved more than 208 units
  per minute on average over five minutes (spike and noise flags);
- the slope estimates disagreed by more than 6 mg/dL per minute, or none was usable;
- the history moved more than 10 mg/dL per minute on average over the last hour (this also
  threw away the history);
- flagged history records around now, or a sensor error bit (0x01, 0x04, 0x40) on any one
  record in the last 16 minutes, which invalidated the whole trend window (the newest record
  keeps its own flags, so its minute still drops);
- skin temperature outside 20-40 °C ("too cold", "too hot"): compensation uses the measured
  temperature; with no valid temperature in the window it uses 32.5 °C, where compensation is
  neutral.

The algorithm still averages the raw signal over five minutes and blends each result with the
previous one; further smoothing is the app's.

A BLE frame without a current value still keeps the history it carries and the state it
advances. "Sensor error" shows once three received frames in a row had no value, not on a single
gap; a frame that never arrived does not count. "Replace sensor?" still follows after ten minutes.
Frames during the warm-up never count toward either. A frame the backend refuses (no usable saved
state, or a failed checksum or time check) says nothing about the sensor: it does not count and
does not end an error. The log names the reason. While frames arrive that no saved state fits, the
status is "Scan the sensor" until a scan has rebuilt it.

History points take the sample of their own quarter hour. The native code numbered the points by
position, so a new point computed in the first two minutes of a quarter hour got the sample of
15 minutes later. From about minute 495 on, the oldest of the 31 points has left the sensor's raw
window during those two minutes and is not filled then.

An NFC scan the backend cannot process asks for activation only when the data shows a verified,
not yet started sensor (phase, checksums, ring pointers and age 0).

## End of wear

For new managed Gen1 registrations with the standard 14-day footer type
`0x30` and factory clock `20880`, the NFC activation estimate now subtracts
the sensor age in seconds directly, consistent with the unit factory scale
and BLE minute estimate. The inherited extra factor 1.0075 otherwise moves
the estimated start earlier with increasing sensor age. Other clock/footer
profiles keep the existing conversion pending independent device evidence.
Existing stored starts are not rewritten; the sensor-minute/time admission
checks, nominal wear, grace periods, database format and non-Gen1 code are
unchanged. This is a targeted initial-time correction, not proof of device
parity or authority to extend sensor wear.

A Libre 2 sends frames for 12 hours past the nominal wear (14.5 days for a 14-day sensor,
`wear_grace_minutes`). A scan with the sensor's final readings is read for 24 hours past it
(`final_scan_grace`). The saved start and the nominal wear stay as they are, and the official and
expected ends the app shows do not move. A frame after the 12 hours is refused and counts as the
end of the sensor: three received frames show "Replace sensor?". The sensor's own minute counter
must be past the nominal wear too, so a wrong phone clock only refuses frames.

A stream history point past the mapped history is dropped instead of written.

Left alone: a scan whose newest reading is more than 3 minutes old finishes the sensor. That is
the sensor's own end (the age its footer caps the records at), not a clock here. The LibreView
switch that stops uploads at the official end stays.

## Evidence

**First sensor run (2026-11-17).** One Gen2 sensor (patch type `0x39`, root slot 1), Android 13,
signed build of PR head `f57d11e29` (run 43881832149). That build had the Kotlin Gen2 code and
the open backend, without the later in-file state marker (`9381bfec0`) and without this
removal. The same sensor read with the vendor library first:

- 15:25:56, vendor library: scan 4.6, first BLE frame 4.7 mmol/L (then 4.4, 4.3, 4.4).
- 15:33:06, open path: Kotlin FRAM read and enable streaming accepted; scan 4.6 mmol/L; Kotlin
  BLE login accepted; BLE frames 4.6 (15:33:42) and 4.7 mmol/L (15:34:42). No error, no vendor
  library load.

This confirms the full 19-byte NFC request, the session key derived from the login reply, and
the F002 nonce on real hardware. It covers one scan and two BLE frames in one minute. Long runs,
reconnects, restarts, root slot 2, Libre 1 and first-generation Libre 2 are untested. The first
GATT callback took 27 s on the open path against 0.4 s on the vendor path; repeat to see
whether that recurs.

**Second run (2026-11-20).** Same sensor, Samsung SM-S938B, Android 17, build
`1.3.3-Alpha-phoneDUB`, no other app connected. 28 minutes, all on the open path:

- The first scan read 3.8 mmol/L and enabled streaming. The connection came up at once, but the
  sensor ended it (status 19) before the login and then did not answer for a minute (status 147
  every 10 s). The tester removed the sensor and scanned again; BLE logged in 15 s after that
  scan.
- The first frame after the login had no current measurement (status `0x20` on the newest
  one-minute record, quality `0x8020`) and showed "Sensor error" until the next frame a minute
  later. Such a frame now keeps its history and no longer shows the error. The next 21 frames, 3.8 to 5.7 mmol/L, had no errors.
- After a link timeout the sensor did not answer for 70 s. The next connection lost the login:
  the challenge arrived before Android confirmed our request, the login write was refused as
  busy, and the sensor ended the link before the 100 ms retry. The next login, two minutes
  later, worked, and the frame history filled the gap. The login step now goes out as soon as
  Android confirms the previous write.

Tests:

- Gen2 Speck/KDF/CTR/CRC, the BLE login request and the NFC enable request reproduce the
  synthetic vectors from the reverse-engineering notes and Juggluco's cipher self test.
- Gen2 session-key derivation, frame decryption, FRAM block decryption and reply checks are
  also tested against a simulated sensor written from the same protocol description.
- First-generation payloads and BLE decryption (Kotlin) match the vendor-library fixtures in
  `Common/src/main/cpp` (`getStreamingPayload.h`, `getActivationPayload.h`,
  `getStreamingUnlockPayload.h`).

## Protocol choices

- The NFC request carries all 15 encrypted bytes, as Juggluco 12 does; a real sensor accepted
  it.
- Root slots 1 and 2 have keys. A stored slot of 0 or 0xFFFF, or a 10-byte record without a
  slot, uses slot 1. Any other slot stops with "unsupported root slot".
- Over BLE the last two bytes of the 25-byte login reply are not checked; no checksum for
  them is known. The seven-byte echo of our random value is checked.
- The existing 10/12-byte provisioning record in the sensor file is reused as is, so sensors
  paired by older builds log in without a new scan.

## GlucoKin Gen1 migration status

The managed Gen1 path runs sensor communication, checkpoint reading and writing, glucose and trend
evaluation, login-counter updates, and BLE/NFC record writes in Kotlin. JNI still supplies the
mapped fields and locks used by the shared database.

| Area | Native responsibilities to review before removing the Gen1 dependency |
| --- | --- |
| Registration | Kotlin stages Gen1 roster records and validates the entire chronological chain before insertion. Android Gen1 registration rejects an invalid link plan instead of using the native insertion fallback. Native code still allocates slots, manages history-object lifetime and publishes validated links and main-sensor selection. |
| Synchronization | Kotlin commits Gen1 scan history cursors and Clone/LibreView rewinds, selects unsent real-history rows, plans complete 15-minute BLE history buckets, translates history-mode cursors and marks acknowledged history flags. Kotlin also aggregates complete buckets, selects time-dependent calibration and validates acknowledged flag/cursor batches. Android Gen1 does not fall back to native history selection when managed preparation fails. Storage-fit validation rejects unrepresentable bucket/cursor plans before upload. The transient upload batch carries the pre-send cursor/mode snapshot; a stale acknowledgement defers shared watermarks. Clone coefficient transmission uses a staged copy and defers acknowledgement when coefficients or cursors change. Native code still supplies shared exchange smoothing/view-mode resolution, network transport, cursor publication and bounded recovery. |
| Calibration | Gen1 coefficient fitting, reference/stream matching, live calibration, coefficient table mutations and Clone cursor rewinds run in Kotlin. The managed bridge performs coefficient edits atomically, including replacement at capacity and Clone rewinds when the final timestamp is unchanged. Android Gen1 does not retry failed fits or coefficient mutations in native code; unavailable fits leave existing coefficients intact. Native code supplies store snapshots, unit conversion, shared locks and read-only compatibility fallbacks; reference-entry eligibility, time-aware shared export calibration, latest-coefficient calibration and both graph policies also use Kotlin. Clone restart positions, outgoing coefficient suffix selection and downstream peer rewinds after receiving calibration updates are managed in Kotlin; the native store still publishes cursors and sends the unchanged wire format. |
| Compatibility | Android BLE JNI rejects real Gen1 sensors without the Kotlin-decoded frame and managed record callbacks; NFC requires the managed callbacks and checks supplied array dimensions. Both Android backend decoder entry points also reject unmanaged Gen1, and NFC rejects generation mismatches before opening sensor storage. Host decoder parity fixtures retain the original decoder. The shared numeric backend remains for Libre 1 and Gen2. Gen1 still has defensive metadata, read-only calibration and upload fallbacks. BLE poll, NFC scan, trend, timing and individual history records are staged and checked before publication. Append metadata uses a compact 4/8/12-byte snapshot, BLE companion fields share one Kotlin write, and history synchronization uses compact cursor snapshots rather than an entire native Info structure. The shared store publishes the validated values and preserves committed rows on bridge failure. The calibration table is staged outside the mapped Info structure; checkpoint and activation backup writes are bounded and serialized, and info record construction validates disjoint fields. Gen1 publication respects already-resolved glucose and rejects unsigned wraparound from invalid calibration results. See the validation status below for the tested commit and device coverage. |

**Android crypto boundary:** the public activation command/payload, short serial and BLE capability methods route Gen1 directly to Kotlin before JNI. Android's legacy BLE reservation, completion and rollback cannot mutate Gen1 activation records; classic native streaming command generation is excluded from Android. The remaining native activation crypto and numeric backend are shared with Libre 1/Gen2 or host parity fixtures. CMake still links `libre2_imp/backend.cpp` into `libg.so`; no independent Gen1 library was found to remove, and no APK size reduction is established.

**Host regression coverage:** `tools/test-libre2-gen1-host.sh` includes the user calibration and LibreView history suites, in addition to the prior six suites. Their presence in the runner does not establish a passing result. The shared 14-bit LibreView poll cursor saturates at 16383 records (not necessarily sensor minutes). Gen1 now replans from its requested date and consults the existing per-bucket acknowledgement flags at saturation; it no longer truncates an actual poll position to 14 bits. Switching to real history preserves its stored history checkpoint. A managed date-reset planner selects poll/history/scan positions from valid timestamps and avoids wrapping, using an absolute index for current readings and a relative index for synthesized history. The 20-day acknowledgement bitmap (1920 quarter-hour slots) remains a persistent-format constraint: the uploader can prepare its representable prefix, but defers history beyond that capacity. This is not support for 21/30-day export. An incompatible bitmap extension is deliberately not introduced; full extended-wear export remains open. The disk and wire format remain unchanged. Older clients may replay a saturated cursor; actual compatibility and concurrency need testing. New host regression cases cover saturation, prefix selection and date reset; no test has been executed in this migration batch.

**Gen1 LibreView NFC scans:** Kotlin selects valid scan slots, preserves numbering across invalid slots, determines the signed scan offset and stops at the official wear cutoff. The uploader stages selected rows before sizing/serializing JSON and publishes the scan cursor only after HTTP success and a matching pre-send cursor/date snapshot. The obsolete direct history acknowledgement JNI entry point is removed. Native JSON encoding, transport, shared export smoothing and mapped-store publication remain. Snapshot checks are defensive, not a proof of atomicity under concurrent resets; host and device parity tests remain required.

**Gen1 LibreView current readings:** Kotlin selects the most recent eligible reading within the existing five-minute window, plus previously viewed valid rows in their original order, using absolute poll indices. Native code stages the selected rows and their raw counterparts before allocating the JSON buffer, and advances the current cursor only for a nonempty confirmed upload with an unchanged cursor/date snapshot. The shared export resolver and JSON wire format remain native. No build or parity test has been executed for this change.

**Calibration read/export boundary:** Kotlin uses one validated coefficient lookup policy for scalar values and the initial graph boundary. Graph results use primitive pair buffers; the native bridge stages a coefficient snapshot and original rows, rejecting changes detected across JNI. Real-history LibreView now requests a single Kotlin calibration batch before the unchanged shared exchange smoothing resolver. Scalar read-only recovery is retained until parity is established. Snapshot comparisons are not a synchronization lock and do not establish atomicity across concurrent Clone updates. No build or test run is claimed.

**Gen1 history publication:** the resolved NFC history batch runs on a private native snapshot; the returned commit mask and all bytes are validated before the selected 12-byte records are copied into shared storage. Kotlin returns synchronization ceilings from sentinel cursor inputs; the native publisher applies these ceilings to live Clone and LibreView cursors even if a cursor advanced during the managed call. Calibration edits likewise validate exact rewind boundaries while retaining the tail-deletion count notification. These checks do not replace a shared concurrency lock or device testing. Host fixtures cover malformed masks, unrelated writes and changed snapshots; no build or tests were run in this batch.

**Gen1 current replay and calibration capacity:** the current upload cursor now stops before the first valid measurement withheld by the official-wear cutoff. A history-only upload no longer clears pending Gen1 viewed records; successful current uploads retire only the acknowledged prefix. Upload preparation retains the original replay-date snapshot and uses scoped history buffers on all exit paths. A full Kotlin calibration table permits replacement of an existing timestamp without evicting other records, while rejecting new timestamps at capacity. Added regression tests cover both boundary cases. Isolated JVM checks of the two extracted functions passed locally; full host/native suites and Android APK still require CI confirmation. No persisted layout changes.

**Gen1 acknowledgement and JNI diagnostics:** history upload snapshots now include the full existing 1920-entry acknowledgement flag table, checked before and after the network round trip. Kotlin validates flag values and both history cursors against the actual capacity before modifying the staged view. Native publication checks the entire expected result; bounded post-HTTP recovery is retained. The shared uploader compares actual sensor indices rather than positions in its filtered sensor list. Calibration and LibreView JNI entry points are resolved independently with diagnostics for missing methods. Static source checks matched all 17 bridge descriptors to Kotlin declarations and found R8 keep entries by name; five isolated JVM acknowledgement checks passed using extracted methods. Full CI and device validation remain necessary. The on-disk format remains unchanged; snapshot checks do not replace a shared concurrency lock.

**Gen1 post-upload publication:** Kotlin now validates the current and NFC scan
acknowledgement snapshots, proposed cursors and exact uploaded row identifiers.
The native bridge retains final equality checks and mapped-store publication.
The current viewed prefix is retired with the confirmed current cursor, not
after an unrelated history acknowledgement. This changes neither disk layout
nor the wire format. A stale snapshot or missing managed planner defers the
publication. The previous history acknowledgement recovery remains. New JVM
cases cover stale dates/cursors, empty current batches, invalid slots, signed
scan offsets and out-of-order scan identifiers. Concurrency and sensor parity
still require integration/device verification.

**Gen1 reset and history-mode publication:** Kotlin now resolves the absolute
current replay index together with the legacy relative history cursor, and
validates mode transitions against the persisted cursor capacities. Native
publication checks the observed cursor/date/mode and dimensions again before
writing. The explicit date-reset full replay recovery is retained. History
acknowledgement now requires a valid staged Kotlin result; it no longer
advances flags/cursors using the native recovery after a rejected or missing
plan. If the server already accepted a batch and JNI fails, a later replay is
possible; this deliberately prefers pending data over an unverified cursor.
No disk or wire layout changes. Host tests and Android build are triggered by
this commit; results and device verification remain separate.

**Gen1 Clone calibration acknowledgement:** Kotlin checks the transmitted
suffix, coefficient count, peer cursor and equality of the coefficient
snapshot after transport. Native code owns byte comparison and final cursor
publication, rechecking after JNI. Failed or stale plans leave the cursor
pending. Shared wire and disk formats remain unchanged. Host regression
cases cover deletion, empty tables and changed snapshots. Paired-device
testing is still required.

**Gen1 history lane and viewed queue:** Kotlin now selects the upload history
lane from the persisted marker and derives the retained viewed queue after
successful current upload. Native code validates the ordered result, guards
against a changed queue/cursor and publishes the snapshot. Duplicate viewed slots are removed during selection, preserving first occurrence
order; duplicate current upload identifiers are rejected during acknowledgement. Scan publication rechecks the prepared
snapshot immediately before writing, including after history acknowledgement;
Gen1 does not consume an unplanned legacy scan cursor. The database and wire
formats are unchanged. This is defensive snapshot validation, not a shared
transaction across all writers.

CI on 54767e0b completed successfully: 139 Gen1 JVM tests, native fixtures,
ARM64 debug APK and the selected widget regressions. Physical Gen1 and paired
Clone/LibreView parity have not been established by CI.

**Gen1 replay metadata:** Kotlin now produces the full replay cursor state for
both date-filtered and full replay, including the scan initialization flag,
offset and mode. Android routes the selected sensor, subsequent sensors and
explicit full resets through the managed planner. JNI validates the output
and observed store before applying it. The conservative full reset remains
available if JNI cannot prepare a plan, preserving the explicit resend
request. The existing on-disk fields and upload encoding are unchanged.
Snapshot validation does not establish a transaction across all writers.

CI on dd4c28d2 completed successfully: 141 host Kotlin tests, native fixtures,
ARM64 debug build and the selected widget tests. Device parity is still open.

**Gen1 bounded append publication:** the Kotlin writer now checks the
capacity of the parallel mapped files together with the expected record count.
BLE and NFC append metadata is staged before copying the record and companion
bytes. A refused plan or changed count/metadata does not publish a new row;
the native store retains physical bounds checks and publishes the count last.
The compact message is internal only; no persisted layout changes. Host tests
cover full capacity, stale counts and unsigned limits. This is defensive
validation, not a new cross-writer lock. Real-device tests remain necessary.

**Real history range admission:** Gen1 Kotlin now decides whether the
real-history export has a readable range, is exhausted or exceeds the
persisted acknowledgement bitmap. JNI validates the result against mapped
storage and rejects stale cursor/end snapshots. No new disk fields or
upload encoding; the 20-day bitmap capacity and explicit replay policy
are retained. Regression tests cover empty, exhausted, saturated and
malformed ranges.

**Coordinated agent review (2026-12-01):** DeepSeek's real-history cursor-only
tail policy is integrated into the Kotlin planner with an updated JNI descriptor,
explicit R8 keep rule and native cursor/end snapshot recheck. The existing
bitmap capacity and nonempty prefix behavior are preserved. Nemotron's storage
proposal was reviewed against existing tests; duplicated cases were omitted and
the unsigned-capacity assumption corrected. Hy4's read-only audit identifies
remaining shared calibration read fallbacks, official-end cutoff policy, JNI
descriptor coverage and concurrent publication validation as review targets.
Its restricted snapshot omitted native fixture headers and the full host
runner; absence from that snapshot is not evidence that the full tree lacks
tests. No hardware parity or successful build for this change is claimed.

**Checkpoint and recovery batch #25:** all three free OpenCode roles completed on
5c63da7; both migration and audit reports found no justified Gen1-only native
decision to move without touching shared Libre 1/Gen2 behavior or defensive
validation. Their snapshot excluded some shared backend sources. No generated
patch was produced. Added independent regression tests based on the findings:
NFC recovery actions and unsigned/future timestamps, one-shot Bluetooth backup
consumption including malformed lengths, and the exact compact checkpoint size
boundary.

The current Gen1 Kotlin BLE callback arms the checkpoint schedule after the
first accepted reading. It offers the writer after one hour on the monotonic
clock. A successful write schedules another hour; a failed write schedules a
retry after one minute. The writer is offered to native processing on a later
frame, so there is no separate timer that writes while frames are absent.
Keep the existing safety
fallbacks and verify paired-device behavior before considering their removal.

**Remaining boundary:** do not count a retained C++ database, memory-map accessor, shared publisher or network transport as a second Gen1 algorithm. The [Gen1 debug run on `0474bb7`](https://github.com/VViktorr/JugglucoNG-personal/actions/runs/46949742359) passed 203 host Kotlin tests, native fixtures, the widget regression, and the ARM64 Debug and Compact R8 builds. First activation on hardware, live BLE recovery and end-to-end LibreView/Clone behavior still require device verification.

The host Libre 2 fixtures check processing, history and state recovery. Before removing a fallback,
repeat the device checklist below with an already paired Gen1 sensor and verify that a second
device receives history after an NFC scan fills a BLE gap.

## Test checklist

Send the "Libre2Managed", "Gen2" and "Libre2GattCallback" log lines with each failure. They
carry no keys, unlock payloads or glucose values.

1. Update with a Gen2 sensor running: BLE readings continue without a scan.
2. Leave it streaming for several hours; compare with a second reader or app.
3. Toggle Bluetooth, walk out of range and back, restart the app: BLE logs in again each time
   ("Kotlin Gen2 session"); the status line never shows "Kotlin: …".
4. Activate a new Gen2 sensor.
5. First generation and Libre 1: scan, enable streaming, BLE reconnects and history.
6. Two sensors at once, one of each generation if available.
7. Delete or corrupt the sensor's saved state, scan: the state is rebuilt, no crash.
8. Stream and scan in the last hour of wear and after: frames read for 12 hours, then "Replace
   sensor?"; a final scan reads for 24 hours; the shown start and ends do not move.
9. Phone and watch both on this build, watch connected directly to the sensor.

## Calibration and Clone review – batch #26

All three free agents completed against bb4c3e7 with no proposed source patch.
Their reports agree that coefficient choice, fitting, export rounding and Clone
cursor policy are managed. Native snapshot capture, shared hole timestamp repair,
JNI marshaling, locks and read-only compatibility fallbacks must remain pending
reference and physical-device parity. The audit's filtered snapshot lacked some
native headers; do not infer missing tests from that restriction. Added three
independent regression tests covering unsigned timestamps, coefficient capacity,
stale Clone acknowledgements and whole-batch rejection on overflow. No numerical
formula or native storage change. See issue #26 and run 46637443707.

## LibreView cutoff and range review – batch #28

All three free OpenCode roles completed on 8720552 (run 46646718264).
Reviewed their actual reports; no source patch was proposed. The official end
calculation is shared with non-Gen1 sensors; Gen1 inclusive cutoff application,
current/scans selection and range admission are already managed. Native snapshot
and defensive validations remain intentionally. Integrated three independent
regression tests from the reviewed recommendations for unsigned timestamp limits,
exact bitmap exhaustion and the inclusive five-minute current age boundary.
No change to upload policy, glucose calculations, shared storage or wire format.
