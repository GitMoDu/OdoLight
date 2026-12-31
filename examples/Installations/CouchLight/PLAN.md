# CouchLight migration status

CouchLight now uses the current OdoLight report and optical-output interfaces, Inertia odometry management, and Inertia's Maple internal-flash journal. No external storage backend is used. Four 1 KiB flash pages and a 96-byte versioned-record envelope are reserved; changing that geometry after deployment requires an application-managed reset.

## Implemented

- Tracks button presses and time spent in Off, ColoredDim, ColoredBright, WhiteLighting, and Fireplace.
- Saves versioned odometry through Inertia's Maple `InternalFlash` `FlashJournal`; reports reject unavailable flash and journal/codec failures rather than initializing a replacement record.
- At boot, waits for the first odometry save and enters normal lighting operation. Holding the button continuously for 6 seconds starts a locator plus six OdoLight installation-report transmissions on the bottom strip. Reporting can be interrupted with a new touch.
- Repeats boot/clock/storage/odometry/optical errors on the onboard LED and stops normal operation.
- Preserves the existing dim, bright, and white modes; adds an integer-only animated fireplace mode. A short touch cycles the modes; a long touch turns both strips off.
- Updates the Mermaid state-machine source and CouchLight README.

The old CouchLight implementation did not have persistent odometry, so there is no prior CouchLight record to migrate. The configured start date only seeds a new record.

## Timekeeping

- Odometry and idle timeouts use Inertia's Maple RTC with the in-situ calibration candidate of -15097500 ppb. Optical output and button timing retain Arduino's microsecond clock.
- [ ] Verify the applied calibration over a longer hardware measurement; RTC accuracy can vary with conditions.

## Before final deploy

- [x] Disable `COUCHLIGHT_TUNING` in `CouchLight.ino` to restore 8-hourly odometry saves.
- [x] Upload the deployment build after a recent tuning-mode save to minimize unsaved odometry loss.

## Remaining verification

- [x] Build for Maple Mini with Roger's core; the image leaves the 4 KiB flash reservation free.
- [x] On hardware, boot with the journal available, scan the onboard LED boot error report, and confirm the lamp responds.
- [x] On hardware, recover and read odometry after an upload.
- [ ] On hardware, verify counter/duration accuracy over a longer interval, recovery after a periodic save, and all six report transmissions.
- [x] On hardware, verify all touch transitions; fireplace effect accepted for this deployment.
- [x] Regenerate `Media/StateDiagram.svg` from `Media/StateMachine.txt`.

## Next deployment

- [ ] Improve the fireplace effect: two-layer flame with sparks implemented; verify on the lamp.
