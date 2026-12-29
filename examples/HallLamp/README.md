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

1. On startup, the controller sends optical odometry before the lamp fades uniformly from black to idle over `BootDurationMillis`.

2. After the startup fade, the lamp enters Idle and the rotating overlay fades in.
3. A stable presence signal starts RampUp: the base color transitions linearly to the active color while the overlay fades out linearly.
4. In Active, continued presence resets the inactivity delay. When presence is absent for that delay, RampDown transitions the base color to idle and fades the overlay back in.
5. Presence during RampDown restarts RampUp.

The input is polled every 4 ms and must remain changed for 50 ms to be accepted. Current timing and color values are in `Model.h`; the rotating overlay's period and cycle count are configured there as well.

## Compact repeating framebuffer

`Device::Strip::LedCount` defaults to the physical strip length (143). `LedSkipCount = 3` and `LedEndSkipCount = 0` leave **140 lit pixels**, LEDs **3-142** inclusive. `PatternRepeatCount = 5` derives `PatternLedCount = 28`; the compact buffer stores the three prefix pixels and one tile (`BufferLedCount = 31`). Active LED counts do not need to divide evenly: the buffer uses a tile large enough for up to five repeats, and the transport truncates the final physical tile when needed. The unchanged IntegerRay engine draws only the compact HDR buffer and converts RGBW output in place. `Device::Strip::HardwareTransportType` uses Inertia's `RepeatingBitBangTransport` on D4, sending the prefix once and repeating the tile through the physical end. Prefix black pixels do not repeat as gaps between tiles. At the default size, the tiles cover LEDs 3-30, 31-58, 59-86, 87-114 and 115-142.

The HDR framebuffer falls from **858 to 186 bytes** (672 bytes saved), with no full-strip RGBW buffer or heap allocation. A standard Uno release build used **30,666 bytes flash and 1,538 bytes static SRAM**, leaving **510 bytes** for stack and runtime. Serial is disabled in release; it is enabled only for the odometry debug build. Debug builds require `-mcall-prologues` for C++ and `-mcall-prologues -Wl,--relax` for linking to fit on an Uno. These are not measured worst-case stack margins. This configuration is not deployment-ready until stack use and physical behavior have been verified.

The sine overlay draws one full wave per tile (`RotatingSegmentCycleCount = 1`), now exactly five waves across the default lit strip with no chopped final wave. The old five waves across 142 pixels had a 28.4-pixel period; trimming only two of those pixels gives a close 28-pixel period and loses about 1.4% of the previously illuminated length. State transitions, colors and temporal period are unchanged; the boot palette has been removed. Configure LED count, repeat count and end trims in `Device.h`; the lit region need not divide evenly into tiles, and any enabled optical layout must fit the compact buffer. The 71-pixel debug configuration keeps one skipped connector pixel and no end trim, deriving five 14-pixel tiles and a 15-pixel drawing buffer.

All chunks are transmitted with interrupts disabled across their boundaries and only one reset/latch delay at the end. This saves RAM and rendering work, **not** physical transmission time or interrupt blocking. Optical boot temporarily disables repetition: its 31-pixel compact frame is sent once, followed by black padding to 143 pixels, preserving the existing lane positions (including LEDs 0-1) and dark remainder. Normal-animation trims do not offset optical lanes. Repetition resumes only after the final black optical frame has been pushed. Mode changes must occur between frames, not while a converted frame is pending.

The Inertia repeating driver was reported tested on an Uno with a 288-LED strip. That test does not establish validation of HallLamp's 143-LED layout, optical handover, timing, power supply or worst-case stack use.

Run byte-exact host regressions in `Inertia`'s `Examples\Testing\UnitTesting\Light\RepeatingFrameTests`. Before deployment, scope the data signal at tile and padding boundaries to confirm no premature latch, verify the three black prefix pixels and five full waves through the final pixel, and test optical handover and presence transitions.

## Debugging without a presence sensor

Set `HALL_LAMP_SIMULATE_PRESENCE` to 1 in `Device.h`. The sensor pin is then ignored and presence repeats as 40 s absent, 10 s present, starting from clock start. Simulated presence is counted in the stored odometry. With the switch on, odometry is saved every 60 s instead of every 2 hours; leave the board running at least 2 minutes before resetting to see new activity in the report. Set it back to 0 before deployment.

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
- `OdometryLocatorDrawer.h` — steady-white lane rendering for the 200 ms scanner locator window.
- `StateController.h` — presence-signal filtering, lamp-state transitions, and boot transmission via `OdoLight::OpticalRayDrawer`.
- `Odometry/Model.h` — HallLamp metrics, record codec, and odometry configuration.
- `Odometry/Journal.h` — EEPROM journal layout, storage, and manager types.
- `Odometry/InstallationManager.h` — collects active time and presence detections.
- `Odometry/Report.h` — transport-agnostic builder for HallLamp's OdoLight CFS v1 installation report.
- `Odometry.h` — umbrella header for the HallLamp odometry components.
- `BootErrorOutput.h` — Inertia error-document builder and onboard optical sender.
- `HallLamp.ino` — driver and ray-engine setup, animator wiring, scheduler loop, and fail-stop clock-fault reporting.

## Persistence and firmware upgrades

For the first deployment, set `HALL_LAMP_ERASE_EEPROM = 1` in `Device.h` and upload HallLamp. Before initialization, it writes all physical EEPROM bytes to `0xFF` and verifies them; verification failure enters the onboard-only `OdometryFailed` report. This destroys every EEPROM value, including existing counters and the stored start date. Initialization then seeds a fresh record from the configured date. After that boot succeeds, set the flag back to `0` and upload HallLamp again. **Every reset while the flag is enabled erases EEPROM again**; this is not a persistent once-only mechanism. The default is `0`, which compiles out erase logic. Disable simulated presence and finalize the installation date before either deployment upload. Do not interrupt the erase or first boot save.

The first deployment uses storage format **v1**; there are no production historical codecs yet. On this AVR, its native-layout record is 44 bytes. The EEPROM identity is fixed independently of that record: base address 0, 52-byte payload capacity, 54-byte envelope, checksum key **54**, 63-byte slots and 16 rotating slots (1008 bytes total). These match the preceding AVR layout; this change does not rewrite the on-storage format or reset existing valid counters. Do not change the capacity, base, key or slot geometry when adding fields. A record exceeding the reserved capacity fails compilation and requires a separate physical-layout migration, not merely a codec migration.

Only an entirely erased reserved region (all `0xFF`) may initialize new counters. A valid snapshot loads and increments the boot count; boot becomes active only after its asynchronous save succeeds. A damaged latest slot can recover the preceding valid committed snapshot. A committed but unsupported version, invalid encoded record, failed migration or unavailable/unreadable journal instead stops odometry and reports an error without resetting data or requesting a save. It does not silently choose an older supported record over a newer unsupported committed record. An interrupted first-ever save may leave non-erased data without any committed snapshot; this deliberately requires explicit maintenance rather than an automatic reset. The AVR byte-read API cannot identify every electrical/read fault; checksums catch detectable damage, but an all-`0xFF` hardware failure is indistinguishable from erased storage.

For a schema upgrade, retain the exact previous storage structs/codecs, increment the format version, implement each historical codec's `NextCodec` and `MigrateToNext(source, destination)`, and register every consecutive version in the `EepromStore` alias after the fixed key. Preserve the base date/counters explicitly and initialize new fields deliberately. Migration only decodes into RAM; the normal boot save commits the current version to the next slot, retaining the old snapshot until the new commit succeeds. Native structs are an AVR ABI format, not a cross-architecture wire format; changing compiler layout or CPU architecture also needs an explicit conversion.

Use `Inertia`'s `Examples/Testing/UnitTesting/Odometry/OdometryCompatibilityTests` at 115200 baud for RAM-only compatibility and every-byte power-cut checks. Its v1/v2/v3 schemas are synthetic fixtures, not claimed production legacy. The Inertia library must be updated alongside OdoLight. Error values 0-3 retain their meanings; new failures are 4 `LoadFailed`, 5 `UnsupportedVersion`, 6 `InvalidRecord`, and 7 `MigrationFailed`. Error recovery must be explicit; no automatic erase or destructive test runs on the installation.

## Timer1 monotonic time source

HallLamp uses Inertia's interrupt-backed AVR Timer1 clock (`AvrTimer1InterruptCounter` + `ElapsedClock`, wrapped by `HallLamp::Odometry::Clock`) as a single monotonic time source for odometry uptime, active time, presence state transitions, and IntegerRay animation/optical timestamps (`LightingMicros()`). EEPROM record format is unchanged.

At 16 MHz, `AvrTimer1InterruptCounter` runs Timer1 in CTC mode with prescaler `Divide64` (**4 us** ticks) and nominal period **49,152 ticks** (**196.608 ms** compare-A period). `HallLamp.ino` binds `ISR(TIMER1_COMPA_vect)` directly to `Inertia::Drivers::Clock::Timer1Hardware::OnCompare()`. Because the 143-pixel SK6812 RGBW bit-bang push masks interrupts for about **6.1 ms** — more than 30x shorter than the 196.608 ms compare period — Timer1 continues counting through every frame push and never loses a compare event. No per-frame loss estimate or transport-coupled clock compensation is needed for either repeating or optical-padding modes.

The engine reads `OdometryClock.Micros()` for frame deadlines, animation timestamps, and optical symbol timing; `StateControllerTask`, `OdometryManager`, and `InstallationManager` read `OdometryClock.Millis()`. Arduino `millis()`/`micros()` themselves, TaskScheduler cadence, and EEPROM write scheduling still use Timer0; task dispatch cadence can therefore still lag slightly in real time while elapsed accounting remains monotonic. Timer1 is owned exclusively by `OdometryClock` after `setup()` starts it; do not add other Timer1 consumers such as `Servo` or the AVR sampling profiler.

If the clock cannot start or any read fails, HallLamp stops the ray engine and leaves normal scheduler and odometry processing instead of using stale timestamps or saving further odometry. The sketch attaches `StateController` to the clock's `IClockFaultHandler` interface in `Begin(StateController)` before any time reads. The controller implements the interface and routes failures to its existing boot-error state; main implements no interface and there is no global fault hook. The clock retains the result in `GetLastResult()` for inspection. Failed reads never return a timestamp. Arduino's Timer0-based `micros()` drives a repeating clock-fault report on the onboard LED only. Strip frames are no longer pushed: their interrupt blackouts would disrupt Timer0 optical timing. The strip retains its last displayed frame. No emergency Timer2 clock is used. If interrupts are disabled or the error document cannot be built, the onboard LED stays on instead. A Timer0 failure can also prevent a report. Reset or repair the fault before resuming; unsaved increments can be lost. This only detects failures reported by the clock API, not a timer that stops advancing while still returning successful reads.

A clock fault may enter this loop deep in a callback without unwinding its stack; worst-case stack headroom is unverified. Validate the actual clock-fault path and onboard optical timing on hardware before deployment. Every boot failure uses this same stopped, onboard-only reporting path.

## Experimental optical boot output

Optical odometry is part of the controller's normal startup sequence, without a separate boot feature flag or task. Optical output does not need serial on the installation. Resetting the board starts a new boot sequence; there is no serial command interface. The initial odometry load still runs synchronously in `setup()` before the controller starts; only the boot save is asynchronous. No separate bootloader-readiness interface is connected to this controller.

After the asynchronous boot EEPROM save completes, the lane LEDs show steady white at `HighBrightness` for at least 200 ms (`Device::Optical::LocatorDurationMillis`), with gaps and other pixels black, to help the scanner locate the lanes. Timing starts after the first locator frame has been pushed. This locator window occurs once before the first of two separate discovery and payload bursts containing the same boot odometry snapshot; it does not change optical discovery or looping onboard error reports. The count is configured by `Device::Optical::BootTransmissionCount`. Each burst uses compact discovery v1 and the configured parallel-lane payload with a Fletcher-16 link checksum. The payload is a CFS document, not an envelope containing a packed EEPROM record; Android must be updated for the document schemas below before relying on its interpretation. The default `Device::Optical::LaneCount` is 4: LEDs 0-1, 3-4, 6-7 and 9-10 are lanes 0-3. The strip uses monochrome on/off keying: each of the 4 lanes is one white stream switching between the low and high levels. Gaps and the remaining LEDs are black. This test layout includes LED 0, even though the normal animation skips it. `HighBrightness` defaults to 20/255 and `LowBrightness` to 5/255 before the existing RGBW conversion. Participating LEDs stay at least LOW throughout discovery, handover, payload and trailing guard. Tune optical levels, lane count, and layout in `Device::Optical`, and set the stable numeric installation ID (`3688327997`), name and lamp metadata in `Device::Installation`. Verify that both levels survive conversion and are camera-distinguishable, and validate timing, RAM and camera resolution for each configuration.

Boot waits for initialization and forks directly to either normal odometry reporting or the boot-error state. Odometry, strip setup, engine setup, report encoding and initial optical-start failures stop normal lighting. Every boot failure enters the same stopped boot-error state and repeatedly transmits Inertia's separate error report on the onboard LED only, using Arduino `micros()`. The ray engine stops and scheduler processing does not resume; no error report is sent to the strip. If the error document cannot be encoded, the onboard LED stays on and no document is transmitted. Strip or engine setup failure uses that same onboard output. The optical layout must fit the drawing buffer at compile time. Clock failures enter the same boot-error path as described above, and no bootloader-readiness interface is connected. For normal odometry, a black frame must be successfully pushed after each burst before the next starts, and after the last successful burst before the uniform startup fade to idle begins. This is a transport handover detail, not a separate lamp state. Sensor polling and presence counting continue during transmission, but normal lighting and its active-time accounting wait until optical output releases the LEDs. Optical output is never layered with normal animation. A transmission or repeat-start failure during the boot report also enters boot error; normal lighting does not resume. `StateController.GetOpticalError()` retains the odometry optical result; `ErrorOutput.GetOutputError()` retains onboard error-output failures for debugger inspection. Reset does not repair an underlying boot fault.

The library optical drawer receives the engine's Timer1 wrapping microsecond timestamps, as do normal animations. The engine's target period is temporarily 1 ms for optical output; the drawer only pushes strip frames when a cell step is due (or idle/blackout), and discovery enforces its 6.25 ms lateness limit. Normal animation returns to its original target period. Full-strip rendering, EEPROM activity, and the camera still need physical validation; do not equate synthetic checks with receiver reliability.

The shared report buffer and strip optical sender each reserve 136 payload bytes; the separate onboard sender reserves 48. Boot encodes the record once into the shared buffer, and every odometry burst uses those same bytes even if live odometry changes; each sender owns its packet copy. The optical drawer and normal animators are separate statically allocated objects. Handover changes the engine's drawer pointer and transport repetition mode; there is no second strip frame buffer or heap allocation. Check the compiler's RAM report and measure worst-case stack use, repeated resets, captures and presence transitions on a bench before deploying.

### Inertia boot-error report

The error payload is Inertia's CFS error report, document ID `0x9284FC9C`, schema version 1. Its `Device` code is the configured installation ID, not a hardware identifier. It includes a boot-error category and an empty log; no log repository or firmware version is supplied. Strip setup maps to `ActuatorInitFailed`, other engine setup to `PeripheralInitFailed`, odometry boot failure to `OdometryFailed`, report preparation to `CommsInitFailed`, and clock failures to `ClockFault`. Error output uses one monochrome lane on the onboard LED only. The strip's four lanes are exclusively for the normal boot odometry report. Onboard error timing has not been validated on this installation.

### CFS installation report schema 1

The optical payload is a CFS v1 document; schema version 1 below is the OdoLight document schema, independent of both CFS's wire version and EEPROM storage version. Unsigned scalars use CFS unsigned varints, not native AVR structs. The payload contains the following ordered structures (numeric names are CFS vocabulary):

- `Id`: `Code` = `0x7F3D5EBF`, `Version` = 1.
- `Installation`: `Code` = installation ID, followed by UTF-8 name when nonempty. The ID is **not** hardware `Flags`.
- `Hardware`: `ByteArray(3)` packing `Fixture` (6 b), `Dimmable` (1 b), `MultiEmitter` (1 b), `Place` (6 b), `Layout` (4 b), and `Color` (3 b). Always emitted.
- `Controller` / `Sensor` (optional root siblings): each carries `Flags` (ULEB128 bitmask) and is omitted when `0`.
- `Odometer`: `Boot` / `Counter`, uptime `DurationSeconds`, optional `DateYMD` (year, month, day), plus HallLamp's installation-specific extensions `Light` / `DurationSeconds` (active time) and `Sensor` / `Counter` (presence detections). HallLamp uses the date stored with the counters, not the current configuration date. A zero metric is encoded as zero, not omitted. Error information is never included in this document.

The snapshot follows a successful boot save and includes that boot. Presence changes during the optical bursts are accumulated for later updates, not retroactively included in the frozen boot snapshot. Periodic saves are two hours apart (60 s with simulated presence); power loss can discard unsaved increments. The 44-byte EEPROM record, reserved capacity, journal geometry and storage version remain unchanged.

### Bench checks

The `examples\Testing\UnitTesting\OdoLightReportTests` sketch checks report encoding and HallLamp's record mapping without touching EEPROM. The boot-error path and emergency timer have no checked-in tests; real timers, optical timing and stack headroom need hardware validation.

1. Compile the sketch and retain the build memory report. Do not erase EEPROM for this test.
2. Once a receiver supports the current schema 1 definition, arm its camera and reset the full-strip board. Confirm discovery/capture succeeds, the report identifies HallLamp / `3688327997` / schema 1, and the date and all counters are plausible. Allow for two bursts plus boot persistence and real frame/symbol delays; payload duration varies with the encoded counter values.
3. Confirm a black frame separates the two bursts, and a final black frame and uniform fade to idle follow them, with no multicolor palette. Confirm presence still ramps the lamp up/down; repeat with presence high during the optical bursts.
4. Reset repeatedly: the boot count should advance, previous totals should remain, and each boot should transmit the same snapshot twice. Test sensor activity and long-running animation afterward for stack corruption or resets.
5. If capture fails, inspect `StateController.GetOpticalError()`, verify configuration/calibration and camera alignment, and retry by reset. Optical success only means generation and final push completed, not camera acknowledgment. This trial is not deployment approval.
