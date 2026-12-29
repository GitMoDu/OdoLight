# HallLamp error optical bench

This standalone Uno sketch repeatedly transmits the same synthetic Inertia CFS boot-error report on the onboard LED and the HallLamp-compatible strip at the same time. It does not read or write EEPROM and does not run the HallLamp state controller or odometry. Uploading it replaces the currently installed sketch.

- Strip: 143 SK6812 RGBW pixels on D4, with external power and common ground. Four optical lanes use pixels 0-1, 3-4, 6-7 and 9-10. High and low brightness are 20 and 5, respectively, before RGBW conversion; other pixels are black.
- Onboard LED: D13, one monochrome lane. The two transmitters repeat independently and are not synchronized.
- Expected report: Inertia error document `0x9284FC9C`, schema 1, device `3688327997`, synthetic `OdometryFailed` boot category (16), empty log. This is a test payload, not a diagnosis of the Uno.
- A continuously lit onboard LED indicates setup, clock or sender-start failure. A normal transmission repeatedly changes the LED level.

The sketch uses Timer1, the HallLamp strip layout and the same Inertia transmitter and OdoLight optical drawer, but has a smaller memory footprint and does not exercise HallLamp's full boot-error controller, Timer0-based onboard-only clock-fault path or worst-case stack. Successful captures alone do not validate those paths or establish deployment readiness.
