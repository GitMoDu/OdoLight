# HallLamp

HallLamp is a presence-controlled, single-strip OdoLight installation built with IntegerRay, using an ATmega328P AVR, in Arduino Pro Micro form factor.
The lamp transitions between idle and active lighting, with a rotating sine-shaped color overlay in idle.

## Hardware and wiring

![HallLamp schematic](Media/Wiring.svg)
[Cirkit project](Media/HallLight.ckt)

- LED strip: 143 SK6812 RGBW pixels, driven by the AVR bit-bang driver; output data is on pin 4.
- Presence sensor: active-high signal on pin 2.
- Normal lighting leaves LEDs 0-2 black: the connector pixel plus two alignment trims at the start. There is no end trim.
- Use a suitable level shifter and an adequately rated external LED power supply; connect the controller and LED-strip grounds.

## Controls and lighting modes

[State machine (Mermaid)](Media/StateMachine.txt)

The active-high presence signal controls the lighting states:

1. On startup, the controller sends optical odometry before the lamp fades uniformly from black to idle over `BootDurationMillis`. Benchmark builds skip the optical transmission.
2. After the startup fade, the lamp enters Idle and the rotating overlay fades in.
3. A stable presence signal starts RampUp: the base color transitions linearly to the active color while the overlay fades out linearly.
4. In Active, continued presence resets the inactivity delay. When presence is absent for that delay, RampDown transitions the base color to idle and fades the overlay back in.
5. Presence during RampDown restarts RampUp.

The input is polled every 4 ms and must remain changed for 50 ms to be accepted. Current timing and color values are in `Model.h`; the rotating overlay's period and cycle count are configured there as well.

## Compact repeating framebuffer

`Device::Strip::LedCount` defaults to the physical strip length (143). `LedSkipCount = 3` and `LedEndSkipCount = 0` leave **140 lit pixels**, LEDs **3-142** inclusive. `PatternRepeatCount = 5` derives `PatternLedCount = 28`; the compact buffer stores the three prefix pixels and one tile (`BufferLedCount = 31`). Active LED counts do not need to divide evenly: the buffer uses a tile large enough for up to five repeats, and the transport truncates the final physical tile when needed. The unchanged IntegerRay engine draws only the compact HDR buffer and converts RGBW output in place. `Device::Strip::HardwareTransportType` uses Inertia's `RepeatingBitBangTransport` on D4, sending the prefix once and repeating the tile through the physical end. Prefix black pixels do not repeat as gaps between tiles. At the default size, the tiles cover LEDs 3-30, 31-58, 59-86, 87-114 and 115-142.

The HDR framebuffer falls from **858 to 186 bytes** (672 bytes saved), with no full-strip RGBW buffer or heap allocation. A previous 16 MHz Uno build with the startup benchmark disabled used **30,442 bytes flash and 1,464 bytes static SRAM**, leaving **584 bytes** for stack and runtime; this is not a measured worst-case stack margin. The debug build used 32,250 bytes flash and 1,594 bytes static SRAM, leaving only 6 bytes flash and 454 bytes for stack/runtime. Retain the report for the exact release build and measure stack use on hardware before deployment. Earlier builds used different report, animation and timing code.

The sine overlay draws one full wave per tile (`RotatingSegmentCycleCount = 1`), now exactly five waves across the default lit strip with no chopped final wave. The old five waves across 142 pixels had a 28.4-pixel period; trimming only two of those pixels gives a close 28-pixel period and loses about 1.4% of the previously illuminated length. State transitions, colors and temporal period are unchanged; the boot palette has been removed. Configure LED count, repeat count and end trims in `Device.h`; the lit region need not divide evenly into tiles, and any enabled optical layout must fit the compact buffer. The 71-pixel debug configuration keeps one skipped connector pixel and no end trim, deriving five 14-pixel tiles and a 15-pixel drawing buffer.

All chunks are transmitted with interrupts disabled across their boundaries and only one reset/latch delay at the end. This saves RAM and rendering work, **not** physical transmission time or interrupt blocking. Optical boot temporarily disables repetition: its 31-pixel compact frame is sent once, followed by black padding to 143 pixels, preserving the existing lane positions (including LEDs 0-1) and dark remainder. Normal-animation trims do not offset optical lanes. Repetition resumes only after the final black optical frame has been pushed. Mode changes must occur between frames, not while a converted frame is pending.

Run byte-exact host regressions in `Inertia`'s `Examples\Testing\UnitTesting\Light\RepeatingFrameTests`. Before deployment, scope the data signal at tile and padding boundaries to confirm no premature latch, verify the three black prefix pixels and five full waves through the final pixel, and test optical handover and presence transitions.

## Debug startup timing benchmark

Compile with `-DHALL_LAMP_STARTUP_BENCHMARK=1` and open serial at **115200 baud**, then reset to capture the report. This flag is independent of `HALL_LAMP_ODOMETRY_DEBUG`: leave the latter undefined to measure the installed **143-pixel** layout. Check `Device.h` for the configured default; setting it to 0 excludes the benchmark and restores optical startup. With the benchmark enabled, optical startup and its drawer are omitted to save flash and RAM. The benchmark runs once before `OdometryClock.Begin()`, odometry boot, and scheduler activity; the benchmark itself does not erase or change EEPROM. The strip displays 16 temporary idle frames with the sine overlay fully enabled, then a black frame. The controller then starts the Timer1 monotonic clock, waits for odometry boot persistence, and starts normal lighting without an optical burst. Boot odometry errors are printed to serial and normal lighting proceeds. Do not enable it when temporary illumination or using serial pins 0/1 is unacceptable.

The report includes physical/buffer LED counts, average/maximum microseconds for **clear+draw**, **in-place RGBW conversion**, **physical push including latch**, and their combined work. It prints the configured target period and FPS (**16,667 us / approximately 60 FPS**), work-only throughput ceilings from average/slowest sampled frames, and whether the slowest sampled work fits the target budget. Samples span one sine rotation, using separate local animators so normal state is unaffected. Conversion mirrors the current engine with no color grader. This is a startup microbenchmark, **not actual scheduler FPS**: task dispatch, sensor/EEPROM work, engine scheduling, optical output and serial logging overhead are excluded. It neither changes the target nor claims a measured 5x total speedup. The sine's per-pixel work drops approximately fivefold, but full-strip transmission still costs the same order of time.

### Live measurement, 2026-12-07

The supplied startup report for **143 physical / 31 buffer LEDs** measured 16 idle-plus-overlay frames:

| Stage | Average (us) | Maximum (us) |
|---|---:|---:|
| Draw + clear | 5,674 | 5,680 |
| RGBW conversion | 3,807 | 3,816 |
| Physical push + latch | 6,085 | 6,092 |
| Combined work | 15,566 | 15,572 |

Against the 16,667-us target, the slowest sampled work leaves **1,095 us (about 6.6%)** for all omitted overhead. The reported work-only ceiling is 64.24 FPS on average and 64.22 FPS for the slowest sample. This makes 60 FPS plausible, not demonstrated stable: measure actual push-to-push intervals over time under normal scheduler, presence, odometry and EEPROM activity, including worst-case intervals and missed deadlines.

ATmega328P **Timer1** is temporarily used in free-running mode at `F_CPU/64` (4-us resolution at 16 MHz) during the startup benchmark before `OdometryClock.Begin()` claims Timer1 for monotonic timekeeping, so it measures real elapsed push time even while interrupts are blocked. Arduino `micros()` alone would under-report that interval. Timer1 configuration and counter are restored afterward and its overflow flag is cleared before `OdometryClock.Begin()` configures CTC compare-A interrupts. Timer1 must not have active interrupts or PWM outputs when the benchmark runs; detected conflicts and timing overflow (about 262 ms per stage at 16 MHz) report an error and halt rather than printing invalid success metrics. Run at startup only, without another Timer1 consumer such as Servo. Interrupts remain enabled during normal drawing; Timer0/serial ISR time may therefore appear in samples. Results still require physical validation of timing and worst-case stack use. The temporary compact buffers are stack-local and released before normal operation. Benchmark helpers are deliberately not inlined so their scratch storage does not stay on the startup stack. Simulated checks are not hardware performance measurements.

## Arduino dependencies

- [IntegerSignal](https://github.com/GitMoDu/IntegerSignal)
- [IntegerRay](https://github.com/GitMoDu/IntegerRay)
- [Inertia](https://github.com/GitMoDu/Inertia)
- [EmbeddedStorage](https://github.com/GitMoDu/EmbeddedStorage)
- [TaskScheduler](https://github.com/arkhipenko/TaskScheduler)

## Main configuration files

- `Device.h` — sensor and LED-strip pins, pixel count, driver, RGBW channel order.
- `Model.h` — HallLamp semantic version, sensor timing, lamp-state delays, animation durations, colors, and rotating-overlay settings.
- `LampStripAnimator.h` — uniform base-color animation and animation progress tracking.
- `RotatingSegmentAnimator.h` — sine-shaped rotating overlay and its blend animation.
- `LayeredRayDrawer.h` — draws the base layer before the overlay.
- `StateController.h` — presence-signal filtering, lamp-state transitions, and boot transmission via `OdoLight::OpticalRayDrawer`.
- `Odometry/Model.h` — HallLamp metrics, record codec, and odometry configuration.
- `Odometry/Journal.h` — EEPROM journal layout, storage, and manager types.
- `Odometry/InstallationManager.h` — collects active time and presence detections.
- `Odometry/Report.h` — transport-agnostic builder for HallLamp's OdoLight CFS v1 installation report.
- `Odometry.h` — umbrella header for the HallLamp odometry components.
- `HallLamp.ino` — driver and ray-engine setup, animator wiring, and scheduler loop.

## Persistence and firmware upgrades

The first deployment uses storage format **v1**; there are no production historical codecs yet. On this AVR, its native-layout record is 44 bytes. The EEPROM identity is fixed independently of that record: base address 0, 52-byte payload capacity, 54-byte envelope, checksum key **54**, 63-byte slots and 16 rotating slots (1008 bytes total). These match the preceding AVR layout; this change does not rewrite the on-storage format or reset existing valid counters. Do not change the capacity, base, key or slot geometry when adding fields. A record exceeding the reserved capacity fails compilation and requires a separate physical-layout migration, not merely a codec migration.

Only an entirely erased reserved region (all `0xFF`) may initialize new counters. A valid snapshot loads and increments the boot count; boot becomes active only after its asynchronous save succeeds. A damaged latest slot can recover the preceding valid committed snapshot. A committed but unsupported version, invalid encoded record, failed migration or unavailable/unreadable journal instead stops odometry and reports an error without resetting data or requesting a save. It does not silently choose an older supported record over a newer unsupported committed record. An interrupted first-ever save may leave non-erased data without any committed snapshot; this deliberately requires explicit maintenance rather than an automatic reset. The AVR byte-read API cannot identify every electrical/read fault; checksums catch detectable damage, but an all-`0xFF` hardware failure is indistinguishable from erased storage.

For a schema upgrade, retain the exact previous storage structs/codecs, increment the format version, implement each historical codec's `NextCodec` and `MigrateToNext(source, destination)`, and register every consecutive version in the `EepromStore` alias after the fixed key. Preserve the base date/counters explicitly and initialize new fields deliberately. Migration only decodes into RAM; the normal boot save commits the current version to the next slot, retaining the old snapshot until the new commit succeeds. Native structs are an AVR ABI format, not a cross-architecture wire format; changing compiler layout or CPU architecture also needs an explicit conversion.

Use `Inertia`'s `Examples/Testing/UnitTesting/Odometry/OdometryCompatibilityTests` at 115200 baud for RAM-only compatibility and every-byte power-cut checks. Its v1/v2/v3 schemas are synthetic fixtures, not claimed production legacy. The Inertia library must be updated alongside OdoLight. Error values 0-3 retain their meanings; new failures are 4 `LoadFailed`, 5 `UnsupportedVersion`, 6 `InvalidRecord`, and 7 `MigrationFailed`. Error recovery must be explicit; no automatic erase or destructive test runs on the installation.

## Timer1 monotonic time source

HallLamp uses Inertia's interrupt-backed AVR Timer1 clock (`AvrTimer1InterruptCounter` + `ElapsedClock`, wrapped by `HallLamp::Odometry::Clock`) as a single monotonic time source for odometry uptime, active time, presence state transitions, and IntegerRay animation/optical timestamps (`LightingMicros()`). EEPROM record format is unchanged.

At 16 MHz, `AvrTimer1InterruptCounter` runs Timer1 in CTC mode with prescaler `Divide64` (**4 us** ticks) and nominal period **49,152 ticks** (**196.608 ms** compare-A period). `HallLamp.ino` binds `ISR(TIMER1_COMPA_vect)` directly to `Inertia::Drivers::Clock::Timer1Hardware::OnCompare()`. Because the 143-pixel SK6812 RGBW bit-bang push masks interrupts for about **6.1 ms** — more than 30x shorter than the 196.608 ms compare period — Timer1 continues counting through every frame push and never loses a compare event. No per-frame loss estimate or transport-coupled clock compensation is needed for either repeating or optical-padding modes.

The engine reads `OdometryClock.Micros()` for frame deadlines, animation timestamps, and optical symbol timing; `StateControllerTask`, `OdometryManager`, and `InstallationManager` read `OdometryClock.Millis()`. Arduino `millis()`/`micros()` themselves, TaskScheduler cadence, and EEPROM write scheduling still use Timer0; task dispatch cadence can therefore still lag slightly in real time while elapsed accounting remains monotonic. Timer1 is owned exclusively by `OdometryClock` after `setup()` starts it (after any `HALL_LAMP_STARTUP_BENCHMARK` run); do not add other Timer1 consumers such as `Servo` or the AVR sampling profiler.

If the clock cannot start or any read fails, HallLamp stops the scheduler instead of using stale timestamps or saving further odometry. It lights `LED_BUILTIN` and retains the `ClockResult` in `ClockFaultResult` for a debugger. Optical diagnostics cannot be timed reliably after a clock failure; the last strip frame remains latched. Reset or repair the clock fault before resuming; unsaved increments can be lost. This fail-stop behavior is distinct from a storage error report. It only detects failures reported by the clock API, not a timer that stops advancing while still returning successful reads.

## Experimental optical boot output

When `HALL_LAMP_STARTUP_BENCHMARK=0`, optical odometry is part of the controller's normal startup sequence, without a separate boot feature flag or task. Benchmark builds omit it. Optical output does not need serial on the installation. Resetting the board starts a new boot sequence; there is no serial command interface.

After the asynchronous boot EEPROM save completes, the lamp sends three separate discovery and payload bursts containing the same boot odometry snapshot. The count is configured by `Device::Optical::BootTransmissionCount`. Each burst uses compact discovery v1 and the configured parallel-lane payload with a Fletcher-16 link checksum. The payload is a CFS document, not an envelope containing a packed EEPROM record; Android must be updated for the document schemas below before relying on its interpretation. The default `Device::Optical::LaneCount` is 4: LEDs 0-1, 3-4, 6-7 and 9-10 are lanes 0-3. Gaps and the remaining LEDs are black. This test layout includes LED 0, even though the normal animation skips it. `HighBrightness` defaults to 20/255 and `LowBrightness` to 5/255 before the existing RGBW conversion. Participating LEDs stay at least LOW throughout discovery, handover, payload and trailing guard. Tune optical levels, lane count, and layout in `Device::Optical`, and set the stable numeric installation ID (`0x48414C31` / HAL1) and name in `Device::Installation`. Verify that both levels survive conversion and are camera-distinguishable, and validate timing, RAM and camera resolution for each configuration.

A black frame must be successfully pushed after each burst before the next starts, and after the last burst before the uniform startup fade to idle begins. Sensor polling and presence counting continue during transmission, but normal lighting and its active-time accounting wait until optical output releases the LEDs. Optical output is never layered with normal animation. A boot odometry error sends a diagnostic-only CFS report with the `OdometryErrorEnum` value and no counters; normal lighting then proceeds even if odometry has stopped. Optical timing/build failures stop the sequence and remain available through `StateController.GetOpticalError()` for debugger inspection; if transmission has begun, normal lighting resumes after a black push. Physical strip setup failures still halt. This is a fixed boot sequence, not a recovery/retry mechanism.

The library optical drawer receives the engine's Timer1 wrapping microsecond timestamps, as do normal animations. The engine's target period is temporarily 1 ms for optical output; actual frames take longer, and discovery enforces its 12.5 ms lateness limit. Normal animation returns to its original target period. Full-strip rendering, EEPROM activity, and the camera still need physical validation; do not equate synthetic checks with receiver reliability.

The optical sender and the report scratch buffer each reserve 128 payload bytes. The task retains one record and error snapshot so all three reports match even if live odometry changes; the sender owns its packet copy. The optical drawer and normal animators are separate statically allocated objects. Handover changes the engine's drawer pointer and transport repetition mode; there is no second frame buffer or heap allocation. Check the compiler's RAM report and measure worst-case stack use, repeated resets, captures and presence transitions on a bench before deploying.

### CFS installation report schema 1

The optical payload is a CFS v1 document; schema version 1 below is the OdoLight document schema, independent of both CFS's wire version and EEPROM storage version. Unsigned scalars use CFS unsigned varints, not native AVR structs. The payload contains the following ordered structures (numeric names are CFS vocabulary):

- `Id`: `Code` = `0x7F3D5EBF`, `Version` = 1.
- `Installation`: `Code` = installation ID, followed by UTF-8 name when nonempty. The ID is **not** hardware `Flags`.
- Optional metadata structures `Hardware`, `Channel`, `Zone`, `Color`, `Power`, `Mode`, `Sensor`: each contains a `Code`. Default or unknown values are omitted by the builder; HallLamp omits the single-channel layout.
- `Odometer`: `Boot` / `Counter`, uptime `DurationSeconds`, optional `DateYMD` (year, month, day), and HallLamp `Light` / (`DurationSeconds` active, `Counter` presence detections). HallLamp uses the date stored with the counters, not the current configuration date. A zero metric is encoded as zero, not omitted. Error information is never included in this document.

### CFS error report schema 1

An odometry boot failure sends a separate error document, not an odometry report. Its ordered root structures are `Id` (`Code` = `0xA14D67DB`, `Version` = 1), `Installation` (`Code` = installation ID, optional UTF-8 name), and `Error` / `Code`. The distinct document ID identifies this as the OdoLight error document; it has no `Odometer` or counter snapshot. Schema 1 currently defines the code as an `OdometryErrorEnum`: 1 invalid start date, 2 save request failed, 3 save failed, 4 load failed, 5 unsupported version, 6 invalid record, 7 migration failed. It does not define other error domains or an error log. Receivers must distinguish documents by ID and schema before interpreting fields.

The snapshot follows a successful boot save and includes that boot. Presence changes during the optical bursts are accumulated for later updates, not retroactively included in the frozen boot snapshot. Periodic saves are two hours apart; power loss can discard unsaved increments. The 44-byte EEPROM record, reserved capacity, journal geometry and storage version remain unchanged.

### Bench checks

The `examples\Testing\UnitTesting\OdoLightReportTests` sketch checks report encoding and HallLamp's record mapping without touching EEPROM. The host-only `examples\Testing\UnitTesting\HallLampClockTests\clock_tests.cpp` checks successful and failed millisecond and microsecond reads with a fake clock and fault handler. Neither test validates the real Timer1, optical timing or controller sequencing.

1. Compile the sketch with `HALL_LAMP_STARTUP_BENCHMARK=0` and retain the build memory report. Do not erase EEPROM for this test.
2. Once a receiver supports the current schema 1 definition, arm its camera and reset the full-strip board. Confirm discovery/capture succeeds, the report identifies HallLamp / `0x48414C31` / schema 1, and the date and all counters are plausible. Allow for three bursts plus boot persistence and real frame/symbol delays; payload duration varies with the encoded counter values.
3. Confirm black frames separate the three bursts, and a final black frame and uniform fade to idle follow them, with no multicolor palette. Confirm presence still ramps the lamp up/down; repeat with presence high during the optical bursts.
4. Reset repeatedly: the boot count should advance, previous totals should remain, and each boot should transmit the same snapshot three times. Test sensor activity and long-running animation afterward for stack corruption or resets.
5. If capture fails, inspect `StateController.GetOpticalError()` (`None` = 0, `TimingOverrun` = 7), verify configuration/calibration and camera alignment, and retry by reset. Optical success only means generation and final push completed, not camera acknowledgment. This trial is not deployment approval.
