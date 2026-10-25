# CouchLight

CouchLight is a two-strip HomeLight installation built with IntegerRay. Each strip has its own engine, while both share the same lighting state. A capacitive touch sensor controls the modes.

## Hardware and wiring

![CouchLight schematic](Media/Wiring.svg)

- Board: Maple Mini with Roger’s Core, configured for STM32F103CB (128 KiB flash).
- Top strip: 207 warm-white SK6812 RGBW pixels (3000 K) using SPI DMA on `SPIClass(2)`; data output on `PB15`.
- Bottom strip: 209 neutral-white SK6812 RGBW pixels (4500 K) using SPI DMA on the default SPI peripheral; data output on `PA7`.
- Touch sensor: active-high input on `PA3` with an internal pull-down.
- The strip data lines use a level shifter.
- Each strip has its own independent 5 V power supply.

## Controls and lighting modes

![CouchLight state machine](Media/StateDiagram.svg)
[Mermaid Diagram](Media/StateMachine.txt)

A short touch cycles through the lighting modes:

1. Colored dim
2. Colored bright
3. White lighting
4. Colored dim

A long touch turns both strips off. A short touch from off starts colored dim. Colored bright and white lighting are reached from colored dim.

Animation timing and color settings are in `Model.h`; per-strip pixel rendering is in `StripDrawer.h`.

The schematic is available in [Cirkit Designer](https://app.cirkitdesigner.com/project/1b86eb59-9a2f-410b-a4ee-c4058eb3bb3f).

## Main configuration files

- `Device.h` — board pins, SPI peripherals, pixel counts, gamma strength, and top-strip red-blue balance.
- `Model.h` — lighting modes, button timing, animation durations, colors, and brightness/saturation targets.
- `StripDrawer.h` — per-pixel rendering and animation state.
- `StateController.h` — touch input parsing and lighting-state transitions.
- `CouchLight.ino` — driver and engine setup, callbacks, and startup.
