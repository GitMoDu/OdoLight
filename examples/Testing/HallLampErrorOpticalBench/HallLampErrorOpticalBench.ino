#define _TASK_OO_CALLBACKS
#define _TASK_SLEEP_ON_IDLE_RUN
#include <TScheduler.hpp>
#include "Device.h"
#include <OdoLightOpticalRayDrawer.h>

namespace Clock = Inertia::Components::Clock;
namespace Optical = Inertia::Components::SmokeSignals::Optical;
namespace Documents = Inertia::Components::CompactFieldStream::Documents;

TS::Scheduler Scheduler{};
Inertia::Drivers::Clock::AvrTimer1InterruptCounter ClockSource{};
Clock::ElapsedClock<Inertia::Drivers::Clock::AvrTimer1InterruptCounter> Elapsed{ ClockSource };
Device::Transport StripTransport{};
Device::Driver StripDriver{ StripTransport };
IntegerRay::Engine::TemplateRayEngine<Device::Driver::color_t, Device::BufferLedCount,
	IntegerRay::Engine::ConversionModeEnum::ReuseDrawBuffer, Device::Driver> Engine{
		Scheduler, StripDriver, 1000 };

void Fail()
{
	pinMode(LED_BUILTIN, OUTPUT);
	digitalWrite(LED_BUILTIN, HIGH);
	while (true) {}
}

uint32_t ClockMicros()
{
	uint32_t value = 0;
	if (Elapsed.ReadMicros(value) != Clock::ClockResult::Success) Fail();
	return value;
}

struct BenchMicrosSource
{
	uint32_t Micros() const { return ClockMicros(); }
};

OdoLight::OpticalRayDrawer<2, Device::PayloadCapacity, 1, 4, Device::BufferLedCount,
	Optical::LaneModeEnum::Monochrome, BenchMicrosSource> StripSender{
	IntegerRay::ColorModel::Internal::FromRGB(20, 20, 20),
	IntegerRay::ColorModel::Internal::FromRGB(5, 5, 5) };
Optical::ProtocolDetail::ParallelTransmitter<1, 48> IndicatorSender{};
uint8_t Payload[Device::PayloadCapacity]{};
uint16_t PayloadSize = 0;
bool StripStarted = false;
bool WaitingForBlack = false;
uint32_t BlackFrameCount = 0;

ISR(TIMER1_COMPA_vect)
{
	Inertia::Drivers::Clock::Timer1Hardware::OnCompare();
}

void setup()
{
	pinMode(LED_BUILTIN, OUTPUT);
	if (ClockSource.StartResult(Inertia::Drivers::Clock::Timer1Hardware::DefaultPrescaler())
		!= Clock::ClockResult::Success || Elapsed.Begin() != Clock::ClockResult::Success) Fail();
	if (!StripDriver.Setup() || !Engine.Setup() || !Engine.SetMicrosSource(ClockMicros)) Fail();

	size_t size = 0;
	const Documents::ErrorReport::ErrorInfoStruct info{ Documents::BootErrorEnum::OdometryFailed };
	if (!Documents::ErrorReport::Build(Payload, 48, size, info, Device::InstallationId)) Fail();
	PayloadSize = static_cast<uint16_t>(size);
	StripTransport.SetRepeating(false);
}

void loop()
{
	if (!IndicatorSender.IsActive())
	{
		if (IndicatorSender.Start(Payload, PayloadSize) != Optical::ProtocolDetail::ErrorEnum::None) Fail();
	}
	IndicatorSender.Step(ClockMicros());
	digitalWrite(LED_BUILTIN, IndicatorSender.IsActive() && IndicatorSender.IsHigh(0) ? HIGH : LOW);

	if (!StripStarted || !StripSender.IsActive())
	{
		if (StripStarted && !WaitingForBlack)
		{
			BlackFrameCount = StripDriver.GetFrameCount();
			WaitingForBlack = true;
		}
		else if (!StripStarted || StripDriver.GetFrameCount() != BlackFrameCount)
		{
			if (StripSender.Start(Payload, PayloadSize) == Optical::ProtocolDetail::ErrorEnum::None)
			{
				if (!StripStarted) Engine.Start(&StripSender);
				StripStarted = true;
				WaitingForBlack = false;
			}
		}
	}
	Scheduler.execute();
}
