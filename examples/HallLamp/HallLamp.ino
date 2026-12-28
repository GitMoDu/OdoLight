
#define _TASK_OO_CALLBACKS
#define _TASK_SLEEP_ON_IDLE_RUN
#include <TScheduler.hpp>

#include <EmbeddedStorage.h>
#include <InertiaModel.h>
#include <InertiaDrivers.h>
#include <InertiaDriverWrappers.h>

#include "Device.h"
#include "Model.h"
#include "Odometry.h"
#include "LampStripAnimator.h"
#include "RotatingSegmentAnimator.h"
#include "LayeredRayDrawer.h"
#include "StateController.h"

#include "OdometryStatusTask.h" // Debug-only task for printing odometry status to the serial console.
#if HALL_LAMP_STARTUP_BENCHMARK
#include "StartupBenchmark.h"
#endif

// Scheduler instance.
TS::Scheduler SchedulerBase{};

// Application-owned AVR Timer1 compare-A interrupt vector for OdometryClock.
ISR(TIMER1_COMPA_vect)
{
	Inertia::Drivers::Clock::Timer1Hardware::OnCompare();
}

// Shared Timer1 monotonic clock, storage, and installation instances.
HallLamp::Odometry::Clock OdometryClock{};
HallLamp::Odometry::Storage OdometryStorage{};
HallLamp::Odometry::InstallationManager OdometryInstallation(OdometryClock);

uint32_t LightingMicros()
{
	return OdometryClock.Micros();
}

// Odometry manager task, for storage and tracking of odometry metrics.
HallLamp::Odometry::Manager OdometryManager(SchedulerBase, OdometryInstallation, OdometryStorage, OdometryClock);

#if defined(HALL_LAMP_ODOMETRY_DEBUG) 
// Debug-only task for printing odometry status to the serial console.
HallLamp::Odometry::StatusTask<HallLamp::Odometry::Manager, 1000> OdometryStatus(SchedulerBase, OdometryManager);
#endif

// Hardware and transport driver for the LED strip.
Device::Strip::HardwareTransportType HardwareStrip{};
Device::Strip::DriverType StripDriver(HardwareStrip);

// Ray engine for managing the LED strip animations.
IntegerRay::Engine::TemplateRayEngine<Device::Strip::DriverType::color_t,
	Device::Strip::BufferLedCount,
	IntegerRay::Engine::ConversionModeEnum::ReuseDrawBuffer,
	Device::Strip::DriverType> RayEngine(
		SchedulerBase, StripDriver, Device::Display::TargetPeriodMicros);

// Animator for controlling the LED strip animations.
using AnimatorType = LampStripAnimator<Device::Strip::LedSkipCount>;
using RotatingAnimatorType = RotatingSegmentAnimator<Device::Strip::LedSkipCount>;
AnimatorType Animator{};
RotatingAnimatorType RotatingAnimator{};
LayeredRayDrawer LayeredDrawer(Animator, RotatingAnimator);

// State controller for managing startup output and the lamp based on sensor input.
StateControllerTask<Device::Sensor::Pin, AnimatorType, RotatingAnimatorType, decltype(RayEngine)>
StateController(SchedulerBase, Animator, RotatingAnimator, OdometryInstallation, OdometryManager,
	OdometryClock, RayEngine, LayeredDrawer, StripDriver);

// Keep boot persistence scratch space off the long-running main stack frame.
void halt()
{
	while (true)
		;
	;
}

volatile Inertia::Components::Clock::ClockResult ClockFaultResult = Inertia::Components::Clock::ClockResult::Success;

[[noreturn]] void HallLamp::Odometry::OnClockFault(const Inertia::Components::Clock::ClockResult result)
{
	ClockFaultResult = result;
	pinMode(LED_BUILTIN, OUTPUT);
	digitalWrite(LED_BUILTIN, HIGH);
	while (true) {}
}

void setup()
{
#if defined(HALL_LAMP_ODOMETRY_DEBUG) || HALL_LAMP_STARTUP_BENCHMARK
	Serial.begin(115200);
#endif
#if HALL_LAMP_STARTUP_BENCHMARK
	{
		Device::Strip::HardwareTransportType benchmarkTransport;
		if (!benchmarkTransport.Start())
		{
			Serial.println(F("Benchmark failed: strip setup rejected."));
			Serial.flush();
			halt();
		}
		const bool benchmarkPassed = HallLamp::Benchmark::Run(benchmarkTransport);
		benchmarkTransport.Stop();
		if (!benchmarkPassed)
		{
			Serial.flush();
			halt();
		}
	}
#endif

	// Start the Timer1 monotonic clock after any startup benchmark finishes using Timer1.
	if (!OdometryClock.Begin())
	{
		HallLamp::Odometry::OnClockFault(OdometryClock.GetLastResult());
	}

	// The controller reports boot errors and waits for persistence before starting lighting.
	OdometryManager.OnBoot();

#if defined(HALL_LAMP_ODOMETRY_DEBUG)
	OdometryStatus.Start();
#endif

	// Initialize the strip driver.
	if (!StripDriver.Setup())
	{
		halt();
	}

	// Initialize the ray engine.
	if (!RayEngine.Setup() || !RayEngine.SetMicrosSource(LightingMicros))
	{
		halt();
	}

	// The controller polls the sensor while waiting for odometry readiness.
	StateController.Start();
}

void loop()
{
	SchedulerBase.execute();
}


