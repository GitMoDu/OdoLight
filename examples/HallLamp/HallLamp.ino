
#define _TASK_OO_CALLBACKS
#define _TASK_SLEEP_ON_IDLE_RUN
#include <TScheduler.hpp>

#include "Device.h"
#include "Model.h"
#include "LampStripAnimator.h"
#include "RotatingSegmentAnimator.h"
#include "LayeredRayDrawer.h"
#include "StateController.h"

// Scheduler instance.
TS::Scheduler SchedulerBase{};

// Hardware driver and adapter for the LED strip.
Device::Strip::HardwareDriverType HardwareStrip{};
Device::Strip::DriverType StripDriver(HardwareStrip);

// Ray engine for managing the LED strip animations.
IntegerRay::Engine::TemplateRayEngine<Device::Strip::DriverType::color_t,
	Device::Strip::LedCount,
	IntegerRay::Engine::ConversionModeEnum::ReuseDrawBuffer,
	Device::Strip::DriverType> RayEngine(
		SchedulerBase, StripDriver, Device::Display::TargetPeriodMicros);

// Animator for controlling the LED strip animations.
LampStripAnimator<Device::Strip::LedSkipCount> Animator{};
RotatingSegmentAnimator<Device::Strip::LedSkipCount> RotatingAnimator{};
LayeredRayDrawer LayeredDrawer(Animator, RotatingAnimator);

// State controller for managing the lamp based on sensor input.
StateControllerTask<Device::Sensor::Pin, decltype(Animator), decltype(RotatingAnimator)> StateController(
	SchedulerBase, Animator, RotatingAnimator);

void halt();

void setup()
{
	pinMode(LED_BUILTIN, OUTPUT);
	digitalWrite(LED_BUILTIN, LOW);

	if (!StripDriver.Setup() || !RayEngine.Setup())
	{
		halt();
	}

	RayEngine.Start(&LayeredDrawer);
	StateController.Start();
}

void loop()
{
	SchedulerBase.execute();
}

void halt()
{
	while (true)
		;;
}
