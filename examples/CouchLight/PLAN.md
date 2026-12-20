# CouchLight plan

This plan is specific to the CouchLight installation. The HomeLight library and other examples have their own plans; coordinate dependencies without treating their work as part of this plan.

## Baseline and design

- [ ] Review CouchLight's current two-strip rendering, touch controls, odometry definitions, configuration, and available tests.
- [ ] Define the intended odometry metrics, optical-output behavior and user interface, and fireplace effect before implementation. Identify dependencies on shared components and track those separately.
- [ ] Record the current CouchLight build and test baseline and the hardware needed for validation.

## Odometry revamp

- [ ] Review the existing button-count and per-mode duration metrics in `Model.h`, and decide what CouchLight should measure and persist, including time spent in fireplace mode.
- [ ] Design accounting, storage, timing accuracy, error reporting, and record versioning and migration as appropriate for the installation. Preserve existing data where applicable and surface failures rather than silently resetting it.
- [ ] Implement and test accounting, persistence, rollover, recovery, serialization, and compatibility as applicable. Validate timing and persistence on the CouchLight hardware.

## Optical-output state and UI

- [ ] Define how the touch interface enters and exits optical output, what feedback it provides, and how completion, cancellation, and errors return the lamp to normal operation.
- [ ] Decide how the two strips participate, how odometry is captured, and how optical output interacts with lighting and accounting. Reuse shared optical facilities where appropriate.
- [ ] Implement the CouchLight state and its user interface. Verify transitions and failure paths, then test repeated captures with a compatible receiver on the installation.

## Fireplace mode

- [ ] Define the effect, brightness and color limits, behavior across both strips, control sequence, and transitions to and from other modes.
- [ ] Implement the mode in CouchLight's state controller and strip rendering, including its odometry accounting, while preserving the intended existing touch and off behavior.
- [ ] Test mode selection, transitions, off behavior, timing and resource limits, and appearance on the actual strips.

## State-machine diagrams and documentation

- [ ] Inventory all CouchLight state-machine diagrams and their source/rendered pairs, including `Media/StateMachine.txt` and `Media/StateDiagram.svg`.
- [ ] Update all applicable CouchLight diagrams to reflect the implemented controls, optical-output state, fireplace mode, and transitions; regenerate rendered assets and check them against the code.
- [ ] Update the CouchLight README and other affected CouchLight documentation for controls, configuration, odometry, optical output, compatibility, build instructions, and hardware checks. Distinguish implemented features from planned behavior.

## Completion criteria

- [ ] The CouchLight scope decisions and any deferred work are documented.
- [ ] Relevant CouchLight builds and automated tests pass, with any environment blockers recorded.
- [ ] Hardware checks cover odometry timing and persistence, optical capture and recovery, and fireplace transitions on both strips; results and limitations are documented.
- [ ] CouchLight diagrams and documentation match the implemented behavior.
