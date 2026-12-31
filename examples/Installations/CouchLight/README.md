# CouchLight

CouchLight is a two-strip OdoLight installation for a Maple Mini running Roger's STM32F1 core. Each strip has its own engine and shares the same lighting mode. An active-high capacitive touch input controls the lamp.

## Hardware and wiring

![CouchLight schematic](Media/Wiring.svg)

The schematic may not reflect the current strip assignments; use `Device.h` for the firmware configuration.

- Board: Maple Mini with an STM32F103C8T6 clone that has 128 KiB flash but reports 64 KiB.
- Top strip: 209 SK6812 RGBW pixels, SPI DMA on the default SPI peripheral, data on `PA7`. The last pixel is dark in lighting modes.
- Bottom strip: 208 SK6812 RGBW pixels, SPI DMA on `SPIClass(2)`, data on `PB15`. The first pixel is dark in lighting modes.
- Touch sensor: active-high input on `PA3` with an internal pull-down.
- Use a level shifter on both strip data lines and separate 5 V strip power supplies.
- RGBW conversion is configured per strip with IntegerRay `ColorTemperature` and `WhiteGain` in `Device.h`.

## Startup, controls, and modes

[State machine source](Media/StateMachine.txt)

![State machine diagram](Media/StateDiagram.svg)

At startup, CouchLight waits for the initial odometry save, then enters normal lighting operation without an optical report. Hold the touch button continuously for 6 seconds to start odometry output: the 1-second hold first turns the light off, then the bottom strip shows an eight-lane locator and sends the same odometry snapshot six times. The light remains off after transmission. A new short touch interrupts reporting and starts Colored dim; a 1-second hold interrupts reporting and leaves the light off. A boot, clock, storage, odometry, or optical-output failure stops normal operation and repeatedly sends an error report on the onboard LED until reset.

A short touch cycles through **Colored dim → Colored bright → Fireplace → White lighting → Colored dim**. A long touch turns both strips off; a short touch from off starts Colored dim. Fireplace is an integer-only animated flame (`FireplaceFlame.h`) seen by both strips: a centred bed covering about 80% of the bottom strip, tongues reaching the middle 30% of the top one a moment later, and rising sparks. Both strips are assumed to start at the same end. Tune it in `FireplaceTuning.h`; a `COUCHLIGHT_TUNING` build also accepts `name value` (or `?` to list) from the Serial Monitor at 115200 baud. Copy the values you like back into the header.

Timeouts count from the last button press: White lighting falls back to Colored bright after 2 hours; Colored bright and Fireplace fall back to Colored dim after 8 hours; the lamp turns off after 24 hours. Button thresholds and animation settings are in `Model.h`; pixel rendering is in `StripDrawer.h` and transitions are in `StateController.h`.

## Odometry and flash storage

CouchLight records button presses and time spent in off, colored dim, colored bright, white lighting, and fireplace states. Inertia's Maple internal-flash journal stores the versioned record in four 1 KiB pages at the end of flash. `Odometry/Flash.h` adapts the driver to this board: it bounds the region by 128 KiB instead of the reported size, and still rejects unaligned regions or overlap with the firmware image. Do not use it on a board with only 64 KiB. Allow this reserved 4 KiB when sizing firmware. Periodic saves occur every 8 hours in deployment; power loss or upload can lose readings accumulated since the last save. The start date in `Device.h` seeds a new journal only.

Odometry and idle timeouts use Inertia's Maple RTC with the in-situ correction of -15097500 ppb in `Device.h`. This calibration applies to this board and the driver's default nominal LSI frequency; accuracy can change with conditions. Optical output and button timing use Arduino's higher-resolution microsecond clock.

Keep the four-page journal allocation and 96-byte record envelope fixed after deployment. A future schema that exceeds the envelope requires a deliberate data reset and application-managed migration. The previous CouchLight implementation did not persist odometry, so there is no old CouchLight journal to migrate.

## Configuration

- `Device.h` — pins, strips, installation metadata, firmware version, optical settings, flash allocation, and save period.
- `Model.h` — light modes, touch thresholds, odometry record, animation constants, and separate white-lighting colors for each strip.
- `ColorTuning.h` — global grading for both strips and dim-only grading baked into the palette at startup.
- `Odometry/` — timing/accounting, flash journal, and OdoLight report mapping.
- `BootErrorOutput.h` — repeated error report on the onboard LED.
- `CouchLight.ino` — strip, journal, and scheduler startup.

The schematic is available in [Cirkit Designer](https://app.cirkitdesigner.com/project/1b86eb59-9a2f-410b-a4ee-c4058eb3bb3f).

## Validation

Build with Roger's core, board `Arduino_STM32:STM32F1:mapleMini`. Development flags in `CouchLight.ino` are disabled for deployment: `COUCHLIGHT_DEBUG` prints error codes over USB serial; `COUCHLIGHT_DEBUG_ERROR_BLINKS` replaces the optical boot error report with counted LED pulses; and `COUCHLIGHT_TUNING` changes odometry saves to every five minutes and allows performance logging when separately enabled. Counted LED pulses cannot be read by the optical scanner.
