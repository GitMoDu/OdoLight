# HallLamp

HallLamp is a presence-controlled, single-strip HomeLight installation built with IntegerRay, using an ATmega328P AVR, in Arduino Pro Micro form factor.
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

`Device::Strip::LedCount` remains the physical strip length (143). `LedSkipCount = 3` and `LedEndSkipCount = 0` leave **140 lit pixels**, LEDs **3-142** inclusive. `PatternRepeatCount = 5` derives `PatternLedCount = 28`; a compile-time check rejects layouts that would leave a partial tile. `BufferLedCount = 31` stores three prefix pixels and one tile. The unchanged IntegerRay engine draws only those 31 HDR pixels and converts RGBW output in place. The HomeLight `Drivers\Avr\RepeatingBitBangTransport.h` reuses Inertia's existing byte sender, sends the prefix once, then repeats five complete tiles through the physical end. Prefix black pixels do not repeat as gaps between tiles. The tiles cover LEDs 3-30, 31-58, 59-86, 87-114 and 115-142.

The HDR framebuffer falls from **858 to 186 bytes** (672 bytes saved), with no full-strip RGBW buffer or heap allocation. A 16 MHz Uno build with the startup benchmark disabled uses **1,291 bytes static SRAM**, leaving **757 bytes** for stack/runtime use; flash is **25,322 bytes**. Earlier full-buffer firmware used 1,877 bytes static SRAM; those builds also differ in animation and timing code. Exact totals depend on compiler and features. This is not a measured worst-case stack margin. The transport depends on Inertia's internal `Detail::SendArrayMask`; recompile and recheck wire timing when upgrading Inertia.

The sine overlay draws one full wave per tile (`RotatingSegmentCycleCount = 1`), now exactly five waves across the lit strip with no chopped final wave. The old five waves across 142 pixels had a 28.4-pixel period; trimming only two of those pixels gives a close 28-pixel period and loses about 1.4% of the previously illuminated length. State transitions, colors and temporal period are unchanged; the boot palette has been removed. Configure repeat count and end trims in `Device.h`; the lit region must divide evenly into tiles and any enabled optical layout must fit the compact buffer. The 71-pixel debug configuration keeps one skipped connector pixel and no end trim, deriving five 14-pixel tiles and a 15-pixel drawing buffer.

All chunks are transmitted with interrupts disabled across their boundaries and only one reset/latch delay at the end. This saves RAM and rendering work, **not** physical transmission time or interrupt blocking. Optical boot temporarily disables repetition: its 31-pixel compact frame is sent once, followed by black padding to 143 pixels, preserving the existing lane positions (including LEDs 0-1) and dark remainder. Normal-animation trims do not offset optical lanes. Repetition resumes only after the final black optical frame has been pushed. Mode changes must occur between frames, not while a converted frame is pending.

Run byte-exact host regressions in `Inertia`'s `Examples\Testing\UnitTesting\Light\RepeatingFrameTests`. Before deployment, scope the data signal at tile and padding boundaries to confirm no premature latch, verify the three black prefix pixels and five full waves through the final pixel, test optical handover and presence transitions, and recalibrate missed time with this transport (including its black-padding mode).

## Debug startup timing benchmark

Compile with `-DHALL_LAMP_STARTUP_BENCHMARK=1` and open serial at **115200 baud**, then reset to capture the report. This flag is independent of `HALL_LAMP_ODOMETRY_DEBUG`: leave the latter undefined to measure the installed **143-pixel** layout. Check `Device.h` for the configured default; setting it to 0 excludes the benchmark and restores optical startup. With the benchmark enabled, optical startup and its drawer are omitted to save flash and RAM. The benchmark runs once before odometry boot and scheduler activity; the benchmark itself does not erase or change EEPROM. The strip displays 16 temporary idle frames with the sine overlay fully enabled, then black frames during the automatic clock-loss trials. The controller then waits for odometry boot persistence and starts normal lighting without an optical burst. Boot odometry errors are printed to serial and normal lighting proceeds. These trials add several seconds to startup. Do not enable it when temporary illumination or using serial pins 0/1 is unacceptable.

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

The five clock-loss estimates (us/frame, 64 pushes each) were **4,961, 4,976, 4,977, 4,976, 5,008** for repeating output (mean/min/max **4,980/4,961/5,008**) and **5,313, 5,279, 5,296, 5,376, 5,279** for optical padding (**5,309/5,279/5,376**). These are black-frame estimates, not measured normal-workload accuracy. The configured correction remains **4,939 us per successful push** for both modes; compare against an independent clock under real workloads before changing it.

ATmega328P **Timer1** is temporarily used in free-running mode at `F_CPU/64` (4-us resolution at 16 MHz), so it measures real elapsed push time even while interrupts are blocked. Arduino `micros()` alone would under-report that interval. Timer1 configuration and counter are restored afterward; its overflow flag is cleared. Timer1 must not have active interrupts or PWM outputs; detected conflicts and timing overflow (about 262 ms per stage at 16 MHz) report an error and halt rather than printing invalid success metrics. Run at startup only, without another Timer1 consumer such as Servo. Interrupts remain enabled during normal drawing; Timer0/serial ISR time may therefore appear in samples. Results still require physical validation of timing and worst-case stack use. The temporary compact buffers are stack-local and released before normal operation. The full-strip Uno benchmark build uses **29,714 bytes flash and 1,279 bytes static SRAM**, leaving **769 bytes** for stack/runtime use; actual stack headroom is not measured. Benchmark helpers are deliberately not inlined so their scratch storage does not stay on the startup stack. Simulated checks are not hardware performance measurements.

## Arduino dependencies

- [IntegerSignal](https://github.com/GitMoDu/IntegerSignal)
- [IntegerRay](https://github.com/GitMoDu/IntegerRay)
- [Inertia](https://github.com/GitMoDu/Inertia)
- [TaskScheduler](https://github.com/arkhipenko/TaskScheduler)

## Main configuration files

- `Device.h` — sensor and LED-strip pins, pixel count, driver, RGBW channel order.
- `Model.h` — HallLamp semantic version, sensor timing, lamp-state delays, animation durations, colors, and rotating-overlay settings.
- `LampStripAnimator.h` — uniform base-color animation and animation progress tracking.
- `RotatingSegmentAnimator.h` — sine-shaped rotating overlay and its blend animation.
- `LayeredRayDrawer.h` — draws the base layer before the overlay.
- `StateController.h` — presence-signal filtering and lamp-state transitions.
- `Odometry/Model.h` — HallLamp metrics, record codec, and odometry configuration.
- `Odometry/Journal.h` — EEPROM journal layout, storage, and manager types.
- `Odometry/InstallationManager.h` — collects active time and presence detections.
- `Odometry/OpticalRecord.h` — serializes the HallLamp-specific odometry record.
- `Odometry/OpticalReport.h` — builds the HomeLight report payload and starts the generic IntegerRay optical drawer.
- `Odometry.h` — umbrella header for the HallLamp odometry components.
- `HallLamp.ino` — driver and ray-engine setup, animator wiring, and scheduler loop.

## Persistence and firmware upgrades

The first deployment uses storage format **v1**; there are no production historical codecs yet. On this AVR, its native-layout record is 44 bytes. The EEPROM identity is fixed independently of that record: base address 0, 52-byte payload capacity, 54-byte envelope, checksum key **54**, 63-byte slots and 16 rotating slots (1008 bytes total). These match the preceding AVR layout; this change does not rewrite the on-storage format or reset existing valid counters. Do not change the capacity, base, key or slot geometry when adding fields. A record exceeding the reserved capacity fails compilation and requires a separate physical-layout migration, not merely a codec migration.

Only an entirely erased reserved region (all `0xFF`) may initialize new counters. A valid snapshot loads and increments the boot count; boot becomes active only after its asynchronous save succeeds. A damaged latest slot can recover the preceding valid committed snapshot. A committed but unsupported version, invalid encoded record, failed migration or unavailable/unreadable journal instead stops odometry and reports an error without resetting data or requesting a save. It does not silently choose an older supported record over a newer unsupported committed record. An interrupted first-ever save may leave non-erased data without any committed snapshot; this deliberately requires explicit maintenance rather than an automatic reset. The AVR byte-read API cannot identify every electrical/read fault; checksums catch detectable damage, but an all-`0xFF` hardware failure is indistinguishable from erased storage.

For a schema upgrade, retain the exact previous storage structs/codecs, increment the format version, implement each historical codec's `NextCodec` and `MigrateToNext(source, destination)`, and register every consecutive version in the `EepromStore` alias after the fixed key. Preserve the base date/counters explicitly and initialize new fields deliberately. Migration only decodes into RAM; the normal boot save commits the current version to the next slot, retaining the old snapshot until the new commit succeeds. Native structs are an AVR ABI format, not a cross-architecture wire format; changing compiler layout or CPU architecture also needs an explicit conversion.

Use `Inertia`'s `Examples/Testing/UnitTesting/Odometry/OdometryCompatibilityTests` at 115200 baud for RAM-only compatibility and every-byte power-cut checks. Its v1/v2/v3 schemas are synthetic fixtures, not claimed production legacy. The Inertia library must be updated alongside HomeLight. Error values 0-3 retain their meanings; new failures are 4 `LoadFailed`, 5 `UnsupportedVersion`, 6 `InvalidRecord`, and 7 `MigrationFailed`. Error recovery must be explicit; no automatic erase or destructive test runs on the installation.

## Compensated time source

HallLamp uses one `FrameCompensatedClock` for odometry uptime and active time. The transport adds the estimated missed time after each successful frame push, retaining fractional milliseconds. Failed or skipped pushes add nothing, so correction follows the actual number of frames rather than an assumed frame rate. EEPROM record format is unchanged.

The 16 MHz, 143-pixel SK6812 RGBW bit-bang configuration uses **4,939 microseconds per push** and **0 ppm** rate correction. This is an estimate from one reference Uno run using output pin 12, not a calibration of the installed board on pin 4. In that run, 5,996 pushes produced about 29.6 seconds of unreported time; verification was approximately 13 ms fast over 89.6 seconds against the browser clock. USB, serial and browser timing add unknown uncertainty. Timer phase, push spacing, oscillator differences and the actual application workload can change the result. The 71-pixel debug build and mismatched clock frequencies use zero frame correction until calibrated separately. Change the estimate in `Device.h` if the transport or hardware changes.

The 4,939-microsecond setting is retained as an initial estimate, not a calibration of the new repeating transport. Chunk overhead differs between normal repeating output and optical black padding; validate both modes and update the estimate before relying on timing accuracy.

The engine now uses `micros()` plus the accumulated per-push correction for frame deadlines and animation timestamps; the lighting state controller uses the compensated millisecond clock for boot, presence settling and state transitions. Arduino `millis()`/`micros()` themselves, TaskScheduler cadence and EEPROM write scheduling remain uncorrected; dispatch can therefore still be delayed in real time. Microsecond engine timing uses per-frame offsets only, not the millisecond clock's optional ppm adjustment. The 16,667 µs target is close to the measured 15,572 µs maximum sampled work, leaving about 1.1 ms for overhead; actual 60 FPS is not guaranteed. Compensation cannot speed the hardware.

The startup benchmark automatically measures missed time in **five trials of 64 black-frame pushes for each transport mode**. It compares Timer1 elapsed time with `micros()` elapsed time and subtracts a separately measured 64-sample empty-interval overhead. Trial spacing is 47, 258, 469, 680 and 891 microseconds; the report lists each rounded per-frame estimate and its mean/min/max in microseconds. The modes use the actual repeating and optical-padding transport paths. Serial output is flushed between trials to reduce interference; Timer0 phase and other interrupts can still affect the estimates. This test does not model normal drawing, optical data content or scheduler workload. Timer1 and Timer0 share the board's oscillator, so the results do not independently calibrate oscillator accuracy. Averaging reduces phase noise, not systematic bias; verify accuracy independently before relying on it. The report does **not** change the configured correction: the same 4,939 µs estimate remains in use for both modes. Do not replace it with the measured full 6.09 ms push duration: some time is already counted by `micros()`.

For other uses, construct `CompensatedClock` or `FrameCompensatedClock` with a source providing `uint32_t Millis()` that outlives the clock. `ArduinoMillisSource` wraps Arduino `millis()`. An optional initial timestamp avoids reading the source during global construction; call `Reset()` after runtime initialization and before accounting begins. `Reset()` synchronizes the timestamp and clears fractional corrections, retaining the configured rate; on a frame clock it does not reset the frame count, accumulated microsecond offset or per-frame setting. Timestamps and offsets wrap at 32 bits; read the source at least once per rollover. The clock is not interrupt-safe.

`SetRatePpm()` accepts values greater than -1000000 and at most 1000000; positive values speed up the clock. `ForwardMillis()` and `ForwardMicroseconds()` add offsets without rate-adjusting them. `FrameNotifyingTransport` invokes `OnFramePushed()` only after its wrapped `Push()` succeeds. Frame correction represents the estimated *unreported* time, not the full transmission duration.

## Experimental optical boot output

When `HALL_LAMP_STARTUP_BENCHMARK=0`, optical odometry is part of the controller's normal startup sequence, without a separate boot feature flag or task. Benchmark builds omit it. Use the **16 MHz, full 143-pixel configuration** for optical output; the uncalibrated 71-pixel `HALL_LAMP_ODOMETRY_DEBUG` optical build intentionally fails its timing configuration check until calibrated. Optical output does not need serial on the installation. Resetting the board starts a new boot sequence; there is no serial command interface.

After the asynchronous boot EEPROM save completes, the lamp sends three separate discovery and payload bursts containing the same boot odometry snapshot. The count is configured by `Device::Optical::BootTransmissionCount`. Each burst uses compact discovery v1 and the configured parallel-lane payload. Android must be updated to discovery v1 and envelope v2 with Fletcher-16 checksums. The default `Device::Optical::LaneCount` is 4: LEDs 0-1, 3-4, 6-7 and 9-10 are lanes 0-3. Gaps and the remaining LEDs are black. This test layout includes LED 0, even though the normal animation skips it. `HighBrightness` defaults to 20/255 and `LowBrightness` to 5/255 before the existing RGBW conversion. Participating LEDs stay at least LOW throughout discovery, handover, payload and trailing guard. Tune both levels, lane count, layout and stable numeric installation ID in `Device::Optical`; `0x48414C31` (HAL1) identifies this HallLamp, not all lamps of this type. Verify that both levels survive conversion and are camera-distinguishable, and validate timing, RAM and camera resolution for each configuration.

A black frame must be successfully pushed after each burst before the next starts, and after the last burst before the uniform startup fade to idle begins. Sensor polling and presence counting continue during transmission, but normal lighting and its active-time accounting wait until optical output releases the LEDs. Optical output is never layered with normal animation. A boot odometry error sends diagnostic-only envelopes with the existing `OdometryErrorEnum` value, no record and no log; normal lighting then proceeds even if odometry has stopped. Optical timing/build failures stop the sequence, remain available through `StateController.GetOpticalError()` for debugger inspection, and return to normal lighting after black is pushed; physical strip setup failures still halt. This is a fixed boot sequence, not a recovery/retry mechanism. `StateControllerTask` handles persistence readiness, the bursts and the final handover along with normal lighting states.

The library optical drawer receives the engine's compensated wrapping microsecond timestamps, as do normal animations. The engine's target period is temporarily 1 ms for optical output; actual frames take longer, and discovery enforces its 12.5 ms lateness limit. Every successful push, including black/optical frames, receives the same estimated correction. Normal animation returns to its original target period and compensated timing. The reference-board correction is an estimate; full-strip rendering, EEPROM activity, timer phase and the camera need physical validation. Do not equate synthetic checks with receiver reliability.

To conserve SRAM, optical packet capacity is bounded to 44 record bytes, eight name bytes and no text log. The task retains one record snapshot so all three reports match even if live odometry changes; the sender owns its packet copy. The optical drawer and normal animators are separate, statically allocated objects that remain alive throughout execution. The drawer uses the engine's ordinary draw buffer, not its stopped-buffer borrowing API. Handover changes the engine's drawer pointer and transport repetition mode; there is no placement new, shared object storage, runtime construction/destruction, second frame buffer or heap allocation. Startup scratch arrays are kept out of the permanent main stack frame. Narrow driver includes also remove unused I2C buffer linkage. Compact rendering leaves more stack headroom: still check the compiler's RAM report and exercise repeated resets, captures and presence transitions on a bench before deploying.

### HallLamp optical record format 0x0101

All fields are explicitly serialized little-endian, without native padding or EEPROM journal metadata. The 44-byte record is compatible with the receiver's packed versioned-record base parser; its 16-byte installation payload is active seconds followed by presence detections. Storage layout and storage version are unchanged.

| Offset | Bytes | Field |
|---|---:|---|
| 0 | 4 | Fletcher32 over bytes 4-43, using little-endian 16-bit words |
| 4 | 2 | Record version = 1 |
| 6 | 2 | Data length = 36 |
| 8 | 2 | Odometry start year |
| 10 | 1 | Start month |
| 11 | 1 | Start day |
| 12 | 8 | Boot count (including this boot) |
| 20 | 8 | Uptime seconds |
| 28 | 8 | Active seconds |
| 36 | 8 | Presence detections |

### Bench checks

The host regression in `examples\Testing\UnitTesting\HallLampOpticalBootTests` exercises controller sequencing and failures with simulated hardware; it does not validate optical timing. From a Visual Studio developer command prompt at the repository root, run `cl /EHsc /std:c++14 /DHALL_LAMP_STARTUP_BENCHMARK=0 /Iexamples\Testing\UnitTesting\HallLampOpticalBootTests examples\Testing\UnitTesting\HallLampOpticalBootTests\controller_tests.cpp` and then `controller_tests.exe`. Repeat with `HALL_LAMP_STARTUP_BENCHMARK=1` to exercise the benchmark-mode startup.

1. Compile the sketch with `HALL_LAMP_STARTUP_BENCHMARK=0` and retain the build memory report. Do not erase EEPROM for this test.
2. With the Android camera already armed, reset the full-strip board. Confirm discovery/capture succeeds, the packet identifies HallLamp / `0x48414C31` / format `0x0101`, and the date/counters are plausible. Each 68-byte packet takes approximately 9.55 seconds nominally with four lanes; allow three bursts plus boot persistence and real frame/symbol delays.
3. Confirm black frames separate the three bursts, and a final black frame and uniform fade to idle follow them, with no multicolor palette. Confirm presence still ramps the lamp up/down; repeat with presence high during the optical bursts.
4. Reset repeatedly: the boot count should advance, previous totals should remain, and each boot should transmit the same snapshot three times. Test sensor activity and long-running animation afterward for stack corruption or resets.
5. If capture fails, inspect `StateController.GetOpticalError()` (`None` = 0, `TimingOverrun` = 7), verify configuration/calibration and camera alignment, and retry by reset. Optical success only means generation and final push completed, not camera acknowledgment. This trial is not deployment approval.
