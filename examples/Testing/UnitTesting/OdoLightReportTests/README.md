# OdoLightReportTests

Transport-agnostic unit tests for `OdoLight::InstallationReport::BuildReport` (CompactFieldStream v1 encoding and round-trip decoding of document signature, installation identity, hardware metadata, odometry counters/start date, and buffer bounds handling). Does not use optical hardware or EEPROM.

Install OdoLight and its Inertia dependency. Open `OdoLightReportTests.ino`, select **Arduino Uno**, upload, and open Serial Monitor at **115200 baud**. Reset to run again; success prints `RESULT: PASS`.

```powershell
arduino-cli compile --fqbn arduino:avr:uno examples\Testing\UnitTesting\OdoLightReportTests
```
