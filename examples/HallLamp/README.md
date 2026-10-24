# HallLamp

HallLamp is a presence-controlled, single-strip HomeLight installation built with IntegerRay, using an ATmega328P AVR, in Arduino Pro Micro form factor.
The lamp transitions between idle and active lighting, with a rotating sine-shaped color overlay in idle.

## Hardware and wiring

![HallLamp schematic](Media/Wiring.svg)
[Cirkit project](Media/HallLight.ckt)

- LED strip: 143 SK6812 RGBW pixels, driven by the AVR bit-bang driver; output data is on pin 4.
- Presence sensor: active-high signal on pin 2.
- The first strip pixel is skipped by the animators.
- Use a suitable level shifter and an adequately rated external LED power supply; connect the controller and LED-strip grounds.

## Controls and lighting modes

![HallLamp state machine](Media/StateMachineDiagram.svg)
[Mermaid Diagram](Media/StateMachine.txt)

The active-high presence signal controls the lighting states:

1. On startup, each pixel displays a deterministic pseudo-random color seeded from the project version until halfway through boot; during the second half it blends into idle.
2. After the boot animation, the lamp enters Idle and the rotating overlay fades in.
3. A stable presence signal starts RampUp: the base color transitions linearly to the active color while the overlay fades out linearly.
4. In Active, continued presence resets the inactivity delay. When presence is absent for that delay, RampDown transitions the base color to idle and fades the overlay back in.
5. Presence during RampDown restarts RampUp.

The input is polled every 4 ms and must remain changed for 50 ms to be accepted. Current timing and color values are in `Model.h`; the rotating overlay's period and cycle count are configured there as well.


## Arduino dependencies

- [IntegerSignal](https://github.com/GitMoDu/IntegerSignal)
- [IntegerRay](https://github.com/GitMoDu/IntegerRay)
- [Inertia](https://github.com/GitMoDu/Inertia)
- [TaskScheduler](https://github.com/arkhipenko/TaskScheduler)

## Main configuration files

- `Device.h` — sensor and LED-strip pins, pixel count, driver, RGBW channel order.
- `Model.h` — HallLamp semantic version, sensor timing, lamp-state delays, animation durations, colors, and rotating-overlay settings.
- `LampStripAnimator.h` — base-color animation, boot palette rendering, and animation progress tracking.
- `RotatingSegmentAnimator.h` — sine-shaped rotating overlay and its blend animation.
- `LayeredRayDrawer.h` — draws the base layer before the overlay.
- `StateController.h` — presence-signal filtering and lamp-state transitions.
- `HallLamp.ino` — driver and ray-engine setup, animator wiring, and scheduler loop.
