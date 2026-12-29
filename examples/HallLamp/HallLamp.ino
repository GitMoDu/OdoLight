
// Uncomment to debug without a presence sensor. Leave undefined for deployment.
// #define HALL_LAMP_SIMULATE_PRESENCE

// Destructive: uncomment for the first deployment upload, then comment out and upload again.
// #define HALL_LAMP_ERASE_EEPROM


#define _TASK_OO_CALLBACKS
//#define _TASK_SLEEP_ON_IDLE_RUN // Not needed, removing it saves ~1kb of flash.
#include <TScheduler.hpp>

#include <EmbeddedStorage.h>
#include <InertiaModel.h>

#include "Device.h"
#if defined(HALL_LAMP_ERASE_EEPROM)
#include <EEPROM.h>
#endif
#include "Model.h"
#include "Odometry.h"
#include "LampStripAnimator.h"
#include "RotatingSegmentAnimator.h"
#include "LayeredRayDrawer.h"
#include "StateController.h"
#include "OdometryStatusTask.h" // Debug-only task for printing odometry status to the serial console.

// Scheduler instance.
TS::Scheduler SchedulerBase{};

// Shared Timer1 monotonic clock.
HallLamp::Odometry::Clock OdometryClock{};

// Shared storage, and installation instances.
HallLamp::Odometry::Storage OdometryStorage{};
HallLamp::Odometry::InstallationManager OdometryInstallation(OdometryClock);

// Odometry manager task, for storage and tracking of odometry metrics.
HallLamp::Odometry::Manager OdometryManager(SchedulerBase, OdometryInstallation, OdometryStorage, OdometryClock);

#if defined(HALL_LAMP_ODOMETRY_DEBUG) 
// Debug-only task for printing odometry status to the serial console.
HallLamp::Odometry::StatusTask<HallLamp::Odometry::Manager, 1000> OdometryStatus(SchedulerBase, OdometryManager);
#endif

// Hardware and transport driver for the LED strip.
Device::Strip::HardwareTransportType HardwareStrip{};
Device::Strip::DriverType StripDriver(HardwareStrip);

// Ray engine type for managing the LED strip animations.
using RayEngineType = IntegerRay::Engine::TemplateRayEngine<Device::Strip::DriverType::color_t,
	Device::Strip::BufferLedCount,
	IntegerRay::Engine::ConversionModeEnum::ReuseDrawBuffer,
	Device::Strip::DriverType>;

// Ray engine instance, using the scheduler and the strip driver.
RayEngineType RayEngine(SchedulerBase, StripDriver, Device::Display::TargetPeriodMicros);

// Animator for controlling the LED strip animations.
using AnimatorType = LampStripAnimator<Device::Strip::LedSkipCount>;
using RotatingAnimatorType = RotatingSegmentAnimator<Device::Strip::LedSkipCount>;
AnimatorType Animator{};
RotatingAnimatorType RotatingAnimator{};
LayeredRayDrawer LayeredDrawer(Animator, RotatingAnimator);

// State controller for managing startup output and the lamp based on sensor input.
HallLamp::BootErrorOutput ErrorOutput{};
StateControllerTask<Device::Sensor::Pin, AnimatorType, RotatingAnimatorType, RayEngineType>
StateController(SchedulerBase, Animator, RotatingAnimator, OdometryInstallation, OdometryManager,
	OdometryClock, RayEngine, LayeredDrawer, StripDriver, ErrorOutput);

void setup()
{
#if defined(HALL_LAMP_ODOMETRY_DEBUG)
	Serial.begin(115200);
#endif

#if defined(HALL_LAMP_ERASE_EEPROM)
	for (uint16_t address = 0; address < EEPROM.length(); ++address)
	{
		EEPROM.update(address, 0xFF);
	}
	for (uint16_t address = 0; address < EEPROM.length(); ++address)
	{
		if (EEPROM.read(address) != 0xFF)
		{
			StateController.EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::StorageInitFailed);
		}
	}
#endif

	if (!OdometryClock.Begin(StateController))
	{
		StateController.OnClockFault(OdometryClock.GetLastResult());
	}

	uint16_t setupError = HallLamp::BootError::None;
	if (!StripDriver.Setup())
	{
		setupError = HallLamp::BootError::StripSetupFailed;
	}
	else if (!RayEngine.Setup() || !RayEngine.SetMicrosSource(LightingMicros))
	{
		setupError = HallLamp::BootError::EngineSetupFailed;
	}

	if (setupError == HallLamp::BootError::None)
	{
		OdometryManager.OnBoot();
#if defined(HALL_LAMP_ODOMETRY_DEBUG)
		OdometryStatus.Start();
#endif
	}

	// The controller polls the sensor while waiting for odometry readiness.
	StateController.Start(setupError);
}

void loop()
{
	SchedulerBase.execute();
}


uint32_t LightingMicros()
{
	return OdometryClock.Micros();
}

// Application-owned AVR Timer1 compare-A interrupt vector for OdometryClock.
ISR(TIMER1_COMPA_vect)
{
	Inertia::Drivers::Clock::Timer1Hardware::OnCompare();
}