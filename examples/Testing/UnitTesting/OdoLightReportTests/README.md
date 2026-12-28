# OdoLightReportTests

Unit tests for CFS v1 encoding of OdoLight odometry report schema 1 and the separate error document schema 1, including identity, metadata, counters, persisted date mapping, document separation, maximum counter values and buffer bounds. The HallLamp reports are built from a synthetic record; the test does not use optical hardware or EEPROM.

Install the HallLamp dependencies. Open `OdoLightReportTests.ino`, select **Arduino Uno**, upload, and open Serial Monitor at **115200 baud**. Reset to run again; success prints `RESULT: PASS`.

```powershell
arduino-cli compile --fqbn arduino:avr:uno examples\Testing\UnitTesting\OdoLightReportTests
```
