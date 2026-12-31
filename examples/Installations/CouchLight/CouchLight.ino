/*
* Couch Light for shelfs.
*
* Target: Maple Mini (STM32F103C8T6 clone with 128 KiB flash), Roger's Core.
*/

// Development flags.
//#define COUCHLIGHT_DEBUG // Error codes over USB serial.
//#define COUCHLIGHT_DEBUG_ERROR_BLINKS // Counted LED pulses instead of the optical boot error report.
//#define COUCHLIGHT_TUNING // Save odometry every 5 minutes and tune the fireplace over USB serial. Disable for the final deploy.

#if defined(COUCHLIGHT_TUNING)
//#define INTEGERRAY_PERFORMANCE_LOG
#endif

// TaskScheduler includes this inside its namespace when sleep-on-idle is enabled.
#include <libmaple/pwr.h>

// Using Archipenko's TaskScheduler library for Arduino.
#define _TASK_OO_CALLBACKS
#define _TASK_SLEEP_ON_IDLE_RUN
#include <TScheduler.hpp>

#include <InertiaModel.h>
#include <IntegerRay.h>
#include <InertiaDrivers.h>

#include "Device.h"
#include "Model.h"
#include "Odometry.h"
#include "BootErrorOutput.h"
#include "StripDrawer.h"
#include "StateController.h"
#include "FireplaceTuningTask.h"


// Process scheduler and persistent odometry state.
TS::Scheduler SchedulerBase{};
CouchLight::Odometry::Clock OdometryClock{};
CouchLight::Odometry::Storage OdometryStorage{};
CouchLight::Odometry::InstallationManager OdometryTracker(OdometryClock);
CouchLight::Odometry::Manager OdometryManager(
	SchedulerBase, OdometryTracker, OdometryStorage, OdometryClock);
CouchLight::BootErrorOutput ErrorOutput{};

// LED strip drivers.
Device::StripTop::HardwareDriverType StripTopTransport(Device::StripTop::Spi);
Device::StripBottom::HardwareDriverType StripBottomTransport(Device::StripBottom::Spi);
Device::StripTop::DriverType StripTopDriver(StripTopTransport);
Device::StripBottom::DriverType StripBottomDriver(StripBottomTransport);


// Strip engines for the top and bottom LED strips, using the native color type and the number of LEDs in each strip.
IntegerRay::Engine::TemplateRayEngine<Device::StripTop::DriverType::color_t, Device::StripTop::LedCount,
	IntegerRay::Engine::ConversionModeEnum::SeparateOutputBuffer, Device::StripTop::DriverType> TopEngine(
		SchedulerBase,
		StripTopDriver,
		Device::Display::TargetPeriodMicros);
IntegerRay::Engine::TemplateRayEngine<Device::StripBottom::DriverType::color_t, Device::StripBottom::LedCount,
	IntegerRay::Engine::ConversionModeEnum::SeparateOutputBuffer, Device::StripBottom::DriverType> BottomEngine(
		SchedulerBase,
		StripBottomDriver,
		Device::Display::TargetPeriodMicros);

#if defined(INTEGERRAY_PERFORMANCE_LOG)
IntegerRay::Engine::PerformanceLogTask<> TopPerformanceLog(SchedulerBase, TopEngine, Serial, "Top");
IntegerRay::Engine::PerformanceLogTask<> BottomPerformanceLog(SchedulerBase, BottomEngine, Serial, "Bottom");
#endif

#if defined(COUCHLIGHT_TUNING)
FireplaceTuningTask FireplaceTuner(SchedulerBase, Serial);
#endif

// Colored mode palette, shared by both strips.
OklchPalette Palette{};
CouchLight::ColorTuning::Grader GlobalGrader{};

// The strips are the upper and lower layers of the fireplace flame.
StripDrawer TopDrawer(Palette, true,
	Device::StripTop::HiddenFirst, Device::StripTop::HiddenLast,
	CouchLight::AnimationToWhiteLighting::TopColorValue);
StripDrawer BottomDrawer(Palette, false,
	Device::StripBottom::HiddenFirst, Device::StripBottom::HiddenLast,
	CouchLight::AnimationToWhiteLighting::BottomColorValue);

// State controller task for boot reporting, touch input, and both lighting drawers.
StateControllerTask<Device::Button::Pin, decltype(TopEngine), decltype(BottomEngine)> StateController(
	SchedulerBase,
	TopDrawer,
	BottomDrawer,
	OdometryTracker,
	OdometryManager,
	OdometryClock,
	TopEngine,
	BottomEngine,
	StripBottomDriver,
	ErrorOutput);

void setup()
{
#if defined(COUCHLIGHT_DEBUG) || defined(COUCHLIGHT_TUNING) || defined(INTEGERRAY_PERFORMANCE_LOG)
	Serial.begin(115200);
#endif
#if defined(COUCHLIGHT_TUNING)
	FireplaceTuner.Start();
#endif
#if defined(INTEGERRAY_PERFORMANCE_LOG)
	TopPerformanceLog.Start();
	BottomPerformanceLog.Start();
#endif
	uint16_t setupError = CouchLight::BootError::None;
	if (OdometryClock.Begin() != Inertia::Components::Clock::ClockResult::Success)
	{
		setupError = CouchLight::BootError::ClockFailed;
	}
	if (setupError == CouchLight::BootError::None
		&& !CouchLight::Odometry::Flash::IsStorageRegionAvailable(
			CouchLight::Odometry::Journal::GetJournalStartAddress(),
			CouchLight::Odometry::Journal::GetJournalEndAddress()))
	{
		setupError = CouchLight::BootError::StorageInitFailed;
	}

	SPI.end();
	Device::StripBottom::Spi.onTransmit(OnStripBottomTransmitComplete);
	Device::StripTop::Spi.onTransmit(OnStripTopTransmitComplete);

	if (setupError == CouchLight::BootError::None
		&& (!StripBottomDriver.Setup() || !StripTopDriver.Setup()))
	{
		setupError = CouchLight::BootError::StripSetupFailed;
	}

	if (setupError == CouchLight::BootError::None
		&& (!BottomEngine.Setup() || !TopEngine.Setup()))
	{
		setupError = CouchLight::BootError::EngineSetupFailed;
	}

	if (setupError == CouchLight::BootError::None)
	{
		Palette.Build();
		// Grading costs time per LED, so it is only attached when tuned.
		if (!CouchLight::ColorTuning::IsNeutral(CouchLight::ColorTuning::Global))
		{
			CouchLight::ColorTuning::Configure(GlobalGrader, CouchLight::ColorTuning::Global);
			BottomEngine.SetColorGrader(GlobalGrader);
			TopEngine.SetColorGrader(GlobalGrader);
		}
		BottomEngine.Start(&BottomDrawer);
		TopEngine.Start(&TopDrawer);
		if (!OdometryManager.OnBoot())
			setupError = CouchLight::BootError::OdometryFailed;
	}

	StateController.Start(setupError);
}


void loop()
{
	if (OdometryClock.GetLastResult() == Inertia::Components::Clock::ClockResult::Success
		&& OdometryClock.Maintain() != Inertia::Components::Clock::ClockResult::Success)
	{
		StateController.ClockFailed();
	}
	SchedulerBase.execute();
}

void OnStripTopTransmitComplete()
{
	StripTopTransport.HandleTransmitComplete();
}

void OnStripBottomTransmitComplete()
{
	StripBottomTransport.HandleTransmitComplete();
}