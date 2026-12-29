# DemoLamp

DemoLamp is a complete OdoLight showcase and starter reference for building new lamps on an ATmega328P AVR board (Arduino Uno, Nano, or Pro Mini 5V / 16 MHz).

It demonstrates the full OdoLight stack in a clean, single-strip layout:

- **IntegerRay animations**: fixed-point HDR transitions between a rotating HSV gradient (`Ambient`), warm functional light (`WarmWhite`), and `Off`, with eased fades and wipe-in.
- **Inertia monotonic clock**: AVR Timer1 interrupt-backed clock surviving WS2812B bit-bang interrupt blackouts.
- **Wear-leveled EEPROM odometry**: persistent boot counter, total uptime, lit duration, and button press count.
- **OdoLight CFS v1 optical reports**: self-describing installation metadata, firmware version, and odometry transmitted on startup for capture with the Android companion app.
- **Fail-stop boot error reporting**: separate CFS error document transmitted on `LED_BUILTIN` if startup fails.

## Hardware and wiring

- **Board**: Arduino Uno / Nano / Pro Mini (ATmega328P, 5V / 16 MHz).
- **LED strip**: 30 WS2812B RGB (GRB) pixels with data on **pin 4** (connect via a 330–470 Ω series resistor; use an external 5V supply with shared GND for longer or brighter strips).
- **Button** *(optional)*: momentary push button wired between **pin 2** and **GND** (`INPUT_PULLUP`, active-low).

> **No button wired?** Uncomment `#define DEMO_LAMP_SIMULATE_BUTTON` in `DemoLamp.ino` to automatically cycle modes every 10 seconds and save odometry every 60 seconds.

## Controls and lighting modes

1. **Startup**: after the boot odometry save succeeds, the strip displays four steady-white optical locator blobs for 1.5 s, transmits the optical installation report twice, and fades into **Ambient**.
2. **Short press**: cycles `Ambient` → `WarmWhite` → `Off` → `Ambient`.
3. **Long press** (≥ 800 ms): turns the lamp **Off** from any lit mode.

Button debounce, hold thresholds, colors, and animation durations are configured in [Model.h](Model.h).

## Optical reports

### Odometry: strip only

On every boot, four monochrome lane blobs on LEDs `0-1`, `3-4`, `6-7`, and `9-10` hold steady white for `Device::Optical::LocatorDurationMillis` (1500 ms), then transmit the CFS v1 installation report twice with black handover frames between bursts.

The report carries installation identity, firmware version (`1.0.0`), hardware self-description (`LedStrip`, `Rgb`, `Single`, `Dimmable`, `MultiEmitter`, `Workshop`, `Manual`), start date, boot count, uptime, lit time (`Light { DurationSeconds }`), and button presses (`Button { Counter }`). Point the OdoLight Android app at the first 11 LEDs and press reset on the board to capture a fresh snapshot.

### Boot errors: onboard LED only

Any boot failure (clock fault, strip/engine init, EEPROM odometry failure, or report encoding failure) halts normal lighting and repeatedly transmits an Inertia CFS `ErrorReport` tagged with `Device::Installation::Id` and `Device::Version::Firmware` on `LED_BUILTIN`.

## Persistence

EEPROM stores the start date and counters in a wear-leveled journal ([Odometry/Journal.h](Odometry/Journal.h)). The configured date in `Device::Storage::OdometryStartDate` only seeds an erased journal; periodic saves run every 2 hours (or every 60 seconds when `DEMO_LAMP_SIMULATE_BUTTON` is enabled).

For a fresh board, uncomment `#define DEMO_LAMP_ERASE_EEPROM` in [DemoLamp.ino](DemoLamp.ino), upload, wait for the first boot to finish, then comment it out and upload again.

## Starting a new lamp project

Copy the `DemoLamp` folder and customize in this order:

1. **[Device.h](Device.h)**:
   - Generate a new random 32-bit `Device::Installation::Id` and set `Device::Installation::Name`.
   - Set `Fixture`, `Place`, `Layout`, `Color`, `Control`, `Sensors`, `Dimmable`, and `MultiEmitter`.
   - Update `Device::Strip` pins, `LedCount`, and driver (for example, swap `Ws2812b::Avr::BitBangDriver` + `Output::Grb` for `Sk6812::Avr::BitBangRgbwDriver` + `Output::TemplateRgbw<Output::Grbw, ...>`).
   - Set `Device::Storage::OdometryStartDate` to the installation date and pick a distinct `OdometryJournalKey`.
   - Keep `Device::Version::Firmware` up to date on every release.
2. **[Model.h](Model.h)** & **[LampDrawer.h](LampDrawer.h)**: replace the lighting modes, colors, and `IRayDrawer` animation with your lamp's behavior.
3. **[Odometry/Model.h](Odometry/Model.h)**, **[Odometry/InstallationManager.h](Odometry/InstallationManager.h)** & **[Odometry/Report.h](Odometry/Report.h)**: adjust `Metrics` and the `ExtendedOdometry` CFS fields to match your sensors or controls (see [HallLamp](../Installations/HallLamp/) for a presence-sensor example).
4. **[StateController.h](StateController.h)**: wire your sensor or control inputs while keeping the `Boot` → `LocatingOdometry` → `SendingOdometry` → `Running` / `BootError` flow intact.

> Timer1 is reserved for `OdometryClock` and lighting frame timing; do not share it with other peripherals.

## Arduino dependencies

- [IntegerSignal](https://github.com/GitMoDu/IntegerSignal)
- [MicroPrimitive](https://github.com/GitMoDu/MicroPrimitive)
- [IntegerRay](https://github.com/GitMoDu/IntegerRay)
- [Inertia](https://github.com/GitMoDu/Inertia)
- [EmbeddedStorage](https://github.com/GitMoDu/EmbeddedStorage)
- [TaskScheduler](https://github.com/arkhipenko/TaskScheduler)

The CFS installation report format is defined in [OdoLightReport.h](../../src/OdoLightReport.h).
