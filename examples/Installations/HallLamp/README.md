# HallLamp

HallLamp is a presence-controlled, single-strip OdoLight installation built with IntegerRay, using an ATmega328P AVR in Arduino Pro Mini (5V / 16 MHz) form factor.
The lamp transitions between idle and active lighting, with a rotating sine-shaped color overlay in idle.

## Hardware and wiring

![HallLamp schematic](Media/Wiring.svg)
[Cirkit project](Media/HallLight.ckt)

- LED strip: 143 SK6812 RGBW pixels, driven by the AVR bit-bang driver; output data is on pin 4.
- Presence sensor: active-high signal on pin 2.
- Normal lighting leaves LEDs 0-2 black: the connector pixel plus two alignment trims at the start. There is no end trim.
- Use a suitable level shifter and an adequately rated external LED power supply; connect the controller and LED-strip grounds.

## Controls and lighting modes

![State machine diagram](Media/StateMachineDiagram.svg)
[State machine (Mermaid)](Media/StateMachine.txt)


The active-high presence signal controls the lighting states:

1. On startup, the controller sends optical odometry before the lamp fades uniformly from black to idle over `BootDurationMillis`.
2. After the startup fade, the lamp enters Idle and the rotating overlay fades in.
3. A stable presence signal starts RampUp: the base color transitions linearly to the active color while the overlay fades out linearly.
4. In Active, continued presence resets the inactivity delay. When presence is absent for that delay, RampDown transitions the base color to idle and fades the overlay back in.
5. Presence during RampDown restarts RampUp.

The input is polled every 4 ms and must remain changed for 50 ms to be accepted. Current timing and color values are in `Model.h`; the rotating overlay's period and cycle count are configured there as well.

## Configuration

- `Device.h`: hardware, installation metadata, firmware version, optical settings, and storage settings.
- `Model.h`: lighting colors, animation durations, and presence timing.
- Normal lighting repeats a 28-pixel tile five times across LEDs 3-142, using a compact framebuffer.
- Timer1 is reserved for odometry and lighting timing; do not share it with other consumers.

## Debugging without a presence sensor

Uncomment `#define HALL_LAMP_SIMULATE_PRESENCE` in `HallLamp.ino` to ignore the sensor pin and simulate 40 s absent, then 10 s present. Simulation contributes to odometry and enables 60 s saves. Leave the board running at least two minutes before resetting to read saved activity. Leave this flag undefined for deployment.

## Arduino dependencies

- [IntegerSignal](https://github.com/GitMoDu/IntegerSignal)
- [IntegerRay](https://github.com/GitMoDu/IntegerRay)
- [Inertia](https://github.com/GitMoDu/Inertia)
- [EmbeddedStorage](https://github.com/GitMoDu/EmbeddedStorage)
- [TaskScheduler](https://github.com/arkhipenko/TaskScheduler)

## Persistence

EEPROM stores the start date and counters; the configured date only seeds an erased journal. Saves occur every two hours.

`HALL_LAMP_ERASE_EEPROM` (in `HallLamp.ino`) erases all EEPROM on every boot while defined. Use it for the initial upload, let the first boot finish before resetting, then undefine it and upload again.

The installed board can only be programmed through **USBasp/ICSP**; its serial pins are already wired to peripherals. Program **EESAVE (HFUSE bit 3 = 0)** so chip erase preserves EEPROM and odometry counters during firmware upgrades. This does not prevent explicit EEPROM writes or erasure by `HALL_LAMP_ERASE_EEPROM`.

## Optical reports

### Odometry: strip only

After the boot save succeeds, the four lane blobs show steady white for `Device::Optical::LocatorDurationMillis` (1500 ms), then send the same odometry snapshot twice. The lanes use LEDs 0-1, 3-4, 6-7 and 9-10 with monochrome on/off keying; all other pixels stay black. Black frames separate the bursts, then normal lighting begins.

The report includes installation identity, firmware version, lamp metadata, start date, boot count, uptime, active time, and presence detections. It is a boot snapshot, not a live report. Reset the board to capture a new one. Optical settings are in `Device::Optical`.

### Boot errors: onboard LED only

Any boot failure stops normal processing and repeatedly sends a separate error report on the onboard LED, timed with `micros()`. No error report is sent to the strip. If reporting is unavailable, the onboard LED stays on. Repair the fault and reset to retry.

The CFS installation format is defined in [OdoLightReport.h](../../src/OdoLightReport.h); HallLamp's metric mapping is in [Odometry/Report.h](Odometry/Report.h). Error reports use Inertia's separate error-document format.
