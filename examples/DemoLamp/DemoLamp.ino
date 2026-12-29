// DemoLamp - Showcase and starter reference for an OdoLight lamp installation.
//
// Features demonstrated:
// - IntegerRay fixed-point HDR animations (rotating HSV gradient + smooth warm-white crossfade)
// - Inertia AVR Timer1 monotonic clock surviving WS2812B bit-bang interrupt blackouts
// - Wear-leveled EEPROM odometry tracking boots, uptime, lit duration, and button presses
// - OdoLight CFS v1 optical installation report on startup (scan with the Android companion app)
// - Fail-stop CFS boot error reporting over LED_BUILTIN

// Uncomment to cycle modes automatically without wiring a push button (also saves every 60 s).
// #define DEMO_LAMP_SIMULATE_BUTTON

// Uncomment for basic serial diagnostics at 115200 baud.
// #define DEMO_LAMP_SERIAL_DEBUG

// Destructive: uncomment for the initial upload on a fresh board to seed EEPROM,
// let the first boot complete, then comment out and upload again.
// #define DEMO_LAMP_ERASE_EEPROM

#define _TASK_OO_CALLBACKS
#include <TScheduler.hpp>

#include <EmbeddedStorage.h>
#include <InertiaModel.h>

#include "Device.h"
#if defined(DEMO_LAMP_ERASE_EEPROM)
#include <EEPROM.h>
#endif
#include "Model.h"
#include "Odometry.h"
#include "LampDrawer.h"
#include "StateController.h"

// Cooperative task scheduler.
TS::Scheduler SchedulerBase{};

// Shared AVR Timer1 monotonic clock.
DemoLamp::Odometry::Clock OdometryClock{};

// Wear-leveled EEPROM journal, installation metrics tracker, and odometry manager task.
DemoLamp::Odometry::Storage OdometryStorage{};
DemoLamp::Odometry::InstallationManager OdometryInstallation(OdometryClock);
DemoLamp::Odometry::Manager OdometryManager(SchedulerBase, OdometryInstallation, OdometryStorage, OdometryClock);

// WS2812B hardware transport and OdoLight/IntegerRay strip adapter.
Device::Strip::HardwareTransportType HardwareStrip{};
Device::Strip::DriverType StripDriver(HardwareStrip);

// IntegerRay engine driving the strip at ~60 Hz during normal lighting (1 kHz during optical output).
using RayEngineType = IntegerRay::Engine::TemplateRayEngine<
	Device::Strip::DriverType::color_t,
	Device::Strip::LedCount,
	IntegerRay::Engine::ConversionModeEnum::ReuseDrawBuffer,
	Device::Strip::DriverType>;

RayEngineType RayEngine(SchedulerBase, StripDriver, Device::Display::TargetPeriodMicros);

// Normal lighting drawer, boot error indicator, and state controller task.
DemoLamp::LampDrawer NormalDrawer{};
DemoLamp::BootErrorOutput ErrorOutput{};
DemoLamp::StateControllerTask<Device::Button::Pin, RayEngineType> StateController(
	SchedulerBase,
	NormalDrawer,
	OdometryInstallation,
	OdometryManager,
	OdometryClock,
	RayEngine,
	StripDriver,
	ErrorOutput);

uint32_t LightingMicros()
{
	return OdometryClock.Micros();
}

void setup()
{
#if defined(DEMO_LAMP_SERIAL_DEBUG)
	Serial.begin(115200);
#endif

#if defined(DEMO_LAMP_ERASE_EEPROM)
	for (uint16_t address = 0; address < EEPROM.length(); ++address)
	{
		EEPROM.update(address, 0xFF);
	}
	for (uint16_t address = 0; address < EEPROM.length(); ++address)
	{
		if (EEPROM.read(address) != 0xFF)
		{
			StateController.EnterBootError(
				Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::StorageInitFailed);
		}
	}
#endif

	if (!OdometryClock.Begin(StateController))
	{
		StateController.OnClockFault(OdometryClock.GetLastResult());
	}

	uint16_t setupError = DemoLamp::BootError::None;
	if (!StripDriver.Setup())
	{
		setupError = DemoLamp::BootError::StripSetupFailed;
	}
	else if (!RayEngine.Setup() || !RayEngine.SetMicrosSource(LightingMicros))
	{
		setupError = DemoLamp::BootError::EngineSetupFailed;
	}

	if (setupError == DemoLamp::BootError::None)
	{
		OdometryManager.OnBoot();
	}

	StateController.Start(setupError);
}

void loop()
{
	SchedulerBase.execute();
}

// Application-owned AVR Timer1 compare-A interrupt vector for OdometryClock.
ISR(TIMER1_COMPA_vect)
{
	Inertia::Drivers::Clock::Timer1Hardware::OnCompare();
}
