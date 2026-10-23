
#define _TASK_OO_CALLBACKS
#define _TASK_SLEEP_ON_IDLE_RUN
#include <TScheduler.hpp>

#include "Device.h"
#include "Model.h"
#include "LampStripAnimator.h"
#include "LampStateTask.h"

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
LampStripAnimator<HallLamp::Animation::HuePeriodMillis, Device::Strip::LedSkipCount> Animator{};

// Lamp state task for managing the lamp's state based on sensor input.
LampStateTask<Device::Sensor::Pin> LampManager(SchedulerBase, Animator);

void halt();

void setup()
{
	pinMode(LED_BUILTIN, OUTPUT);
	digitalWrite(LED_BUILTIN, LOW);

	if (!StripDriver.Setup() || !RayEngine.Setup())
	{
		halt();
	}

	RayEngine.Start(&Animator);

	attachInterrupt(digitalPinToInterrupt(Device::Sensor::Pin), onSensorInterrupt, CHANGE);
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

void onSensorInterrupt()
{
	LampManager.onSensorInterrupt();
}