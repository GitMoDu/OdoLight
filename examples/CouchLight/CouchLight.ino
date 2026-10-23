/*
* Couch Light for shelfs.
*
* Target: STM32F103C8T6 (Maple Mini, Roger's Core)
*/


//#define DEBUG
#define SERIAL_BAUD_RATE 115200

// Using Archipenko's TaskScheduler library for Arduino.
#define _TASK_OO_CALLBACKS
#define _TASK_SLEEP_ON_IDLE_RUN
#include <TScheduler.hpp>


#include <IntegerRay.h>
#include <InertiaDrivers.h>
#include <IntegerRayInertia.h>

#include "Device.h"
#include "Model.h"
#include "StripDrawer.h"
#include "StateController.h"


// Process scheduler.
TS::Scheduler SchedulerBase{};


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

// Strip drawers for the top and bottom LED strips.
StripDrawer TopDrawer{};
StripDrawer BottomDrawer{};

// State controller task for handling button input and controlling the light state of the top and bottom drawers.
StateControllerTask<Device::Button::Pin> StateController(
	SchedulerBase,
	TopDrawer,
	BottomDrawer);

void halt();

void setup()
{
#if defined(DEBUG)
	Serial.begin(SERIAL_BAUD_RATE);
	while (!Serial)
		;;
	delay(1000);
	Serial.println();
	delay(1000);

	Serial.println(F("Serial On"));
	Serial.println(F("Couch light setup begin"));
#endif
	SPI.end();
	Device::StripBottom::Spi.onTransmit(OnStripBottomTransmitComplete);
	Device::StripTop::Spi.onTransmit(OnStripTopTransmitComplete);

	if (!StripBottomDriver.Setup()
		|| !StripTopDriver.Setup())
	{
#if defined(DEBUG)
		Serial.println(F("StripDriver setup failed."));
#endif
		halt();
	}

	if (!BottomEngine.Setup()
		|| !TopEngine.Setup())
	{
#if defined(DEBUG)
		Serial.println(F("RayEngine setup failed."));
#endif
		halt();
	}

	BottomEngine.Start(&BottomDrawer);
	TopEngine.Start(&TopDrawer);

	StateController.Start();
#if defined(DEBUG)
	Serial.println(F("Couch light setup complete."));
#endif
}


void loop()
{
	SchedulerBase.execute();
}

void halt()
{
#if defined(DEBUG)
	Serial.println(F("Setup Failed."));
#endif
	while (true)
		;
}

void OnStripTopTransmitComplete()
{
	StripTopTransport.HandleTransmitComplete();
}

void OnStripBottomTransmitComplete()
{
	StripBottomTransport.HandleTransmitComplete();
}