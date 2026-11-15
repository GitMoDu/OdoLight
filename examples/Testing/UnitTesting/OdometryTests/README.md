# OdometryTests

`OdometryTests` validates storage-independent odometry manager behavior against interchangeable typed storage backends. It currently provides a RAM fake, AVR EEPROM journal tests, and STM32F1 Maple internal-flash journal tests. LittleFS and other platform-specific flash backends are not covered yet. It prints one `PASS` or `FAIL` line per check at 115200 baud.

`USE_RAM_EEPROM` is the single backend setting, explicitly defined near the top of `OdometryTests.ino`. Set it to `1` for the RAM fake or `0` for the selected target's physical backend. Invalid values, multiple matching physical backends, or selecting `0` without a supported backend are compile-time errors. Direct physical journal checks run regardless of the setting. AVR tests use the first four journal slots starting at address 0, so reserve that range; Maple uses four 1 KiB pages at the end of the declared flash map, with linked-image overlap checks. Manager failure-injection tests do not write to physical storage. Serial output reports platform/backend metadata, test results and durations, and a final summary.

## Checks

- Initialize a new typed odometry record, including odometry tracking start date and lamp metrics.
- Load a typed record and increment the lifetime boot count.
- Verify subsecond elapsed-time remainders carry across consume passes.
- Verify uptime and lamp metrics are persisted after a periodic update.
- Verify manager handling of rejected save requests and simulated async-save failures. Physical-backend failures are injected by the test adapter before hardware writes; they do not test hardware write failures.
- Verify manager failures report typed reasons.

## Typed persistence model

`OdometryManagerTask<Codec, Store, SaveTask>` works with typed records independently of the persistence medium. The manager owns odometry tracking start date, lifetime boot count, uptime accumulation, and lamp callbacks; each backend owns typed record persistence and its medium-specific behavior. Use a distinct `UpdatePeriodMillis` on the codec when a lamp needs a different persistence interval.

## Current backends

- **RAM fake:** `TestStore.h` provides a deterministic store for manager policy and failure-injection tests; it does not persist across resets.
- **AVR EEPROM:** `HomeLight::Odometry::Storage::EepromStore` composes Inertia's rotating EEPROM journal with its typed versioned-record wrapper. `EepromSaveTask` accepts a save immediately and rejects additional requests while active; rejected requests are not queued or overwritten. The journal stores checksummed, committed snapshots and rotates across its reserved slots. This fresh format does not migrate the former HomeLight byte-storage records. A failed typed read is treated as an uninitialized store under the fresh-install policy.
- **STM32F1 Maple flash:** Inertia's `VersionedRecordJournal<...>` composes the generic FlashJournal with the HomeLight odometry codec and Maple `InternalFlash`. Pair it with `AsyncVersionedRecordJournalTask` for manager saves; the task advances the journal operation incrementally through scheduler callbacks. The Maple driver is available only on Roger's STM32F1 Maple core.

## AVR EEPROM journal coverage

On supported AVR targets, the sketch directly checks that the journal starts empty, typed records round-trip with the expected sequence, corruption of the newest committed payload falls back to the previous valid snapshot, and saves rotate and recover across more than one complete slot cycle. These are physical EEPROM checks; injected hardware interruption is not simulated here. Power-loss and byte-store fault injection should be covered by the Inertia journal's controllable byte-store tests.

## STM32F1 Maple Mini flash journal coverage

When built with Roger's Maple core for STM32F1 (`ARDUINO_ARCH_STM32F1`, `__STM32F1__`, and without `STM32_CORE_VERSION`), the sketch composes Inertia's typed FlashJournal with its `InternalFlash` adapter. The test reserves four 1 KiB pages at the end of the declared 128 KiB flash map and checks empty state, typed round-trip, recovery after corrupting the newest payload, and rotation across pages. Before journal operations or test-only erase/corruption, the Maple flash driver checks `IsStorageRegionAvailable`, which rejects a region overlapping the linked image. Confirm the board's physical flash capacity and linker configuration before running; the configured maximum is 128 KiB.

STM32 flash journal tests run regardless of `USE_RAM_EEPROM`; with `USE_RAM_EEPROM=0`, manager tests also use Maple flash. AVR flash journaling beyond this Maple STM32F1 adapter and LittleFS are not covered yet. Common RAM-backed manager tests remain platform-independent.
