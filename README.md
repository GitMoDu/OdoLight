![OdoLight](media/Banner.jpg)

# OdoLight

## Arduino-based home lighting framework for managing a variety of lamps, offline or online.

- **Lamp and installation metadata** for fixture types, layouts, rooms, color capabilities, controls, and sensors
- **Lighting examples** built with IntegerRay
- **Optical odometry capture** through the Android companion app
- **Offline lamp management** with optional cloud sync
- **One app for managing a fleet of different lamps**
- **Arduino compatible**

---

## Android App

The companion app in [`Android/OdoLight`](Android/OdoLight/) supports lamp management, optical odometry capture, and optional sync with Google Drive or Microsoft OneDrive. Local lamp management and capture work offline.

![App screenshot 1](media/AppScreenshots.jpg)

See the [Android app README](Android/OdoLight/README.md) for build and cloud configuration details.

## Examples

- **[DemoLamp](examples/DemoLamp/)**: Showcase and starter reference for new lamp projects (Arduino Uno/Nano/Pro Mini + WS2812B strip + optional button, with IntegerRay animations, EEPROM odometry, optical reports, and boot error reporting).
- **[Installations](examples/Installations/)**: Real-world lamp installations built on OdoLight (such as [HallLamp](examples/Installations/HallLamp/)).

## Dependencies

- [Inertia](https://github.com/GitMoDu/Inertia) (requires [IntegerSignal](https://github.com/GitMoDu/IntegerSignal), [MicroPrimitive](https://github.com/GitMoDu/MicroPrimitive), and [TaskScheduler](https://github.com/arkhipenko/TaskScheduler))
- [IntegerRay](https://github.com/GitMoDu/IntegerRay)
- [EmbeddedStorage](https://github.com/GitMoDu/EmbeddedStorage) *(required by EEPROM-backed lamps)*

## License

[MIT](LICENSE)
