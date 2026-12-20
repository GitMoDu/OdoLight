# HallLampOpticalRecordTests

This installation-specific test checks HallLamp's optical odometry serializer against an independent 44-byte Fletcher32 golden vector and verifies full-width counter encoding. It does not initialize or write EEPROM.

Install HomeLight and its Inertia dependency. Open `HallLampOpticalRecordTests.ino`, select **Arduino Uno**, upload, and open Serial Monitor at **115200 baud**. Reset to run again; success prints `RESULT: PASS`.

```powershell
arduino-cli compile --fqbn arduino:avr:uno examples\Testing\UnitTesting\HallLampOpticalRecordTests
```
