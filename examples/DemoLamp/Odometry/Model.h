#ifndef _DEMO_LAMP_ODOMETRY_MODEL_h_
#define _DEMO_LAMP_ODOMETRY_MODEL_h_

#include <InertiaModel.h>
#include "../Device.h"

#if !defined(INERTIA_HAS_AVR_TIMER1_CLOCK)
#error DemoLamp requires AVR Timer1 clock support.
#endif

namespace DemoLamp
{
	namespace Odometry
	{
		class IClockFaultHandler
		{
		public:
			virtual ~IClockFaultHandler() = default;
			virtual void OnClockFault(Inertia::Components::Clock::ClockResult result) = 0;
		};

		// Interrupt-backed AVR Timer1 monotonic clock (4 us ticks, 196.608 ms compare-A period at 16 MHz),
		// surviving WS2812B bit-bang interrupt blackouts cleanly without losing ticks.
		class Clock
		{
		private:
			using SourceType = Inertia::Drivers::Clock::AvrTimer1InterruptCounter;
			using ElapsedClockType = Inertia::Components::Clock::ElapsedClock<SourceType>;

			IClockFaultHandler* FaultHandler = nullptr;
			SourceType Source{};
			ElapsedClockType Elapsed{ Source };
			Inertia::Components::Clock::ClockResult LastResult = Inertia::Components::Clock::ClockResult::Success;

		public:
			Clock() = default;
			Clock(const Clock&) = delete;
			Clock& operator=(const Clock&) = delete;

			bool Begin(IClockFaultHandler& faultHandler)
			{
				FaultHandler = &faultHandler;
				LastResult = Source.StartResult(Inertia::Drivers::Clock::Timer1Hardware::DefaultPrescaler());
				if (LastResult != Inertia::Components::Clock::ClockResult::Success)
				{
					return false;
				}
				LastResult = Elapsed.Begin();
				if (LastResult != Inertia::Components::Clock::ClockResult::Success)
				{
					Source.Stop();
					return false;
				}
				return true;
			}

			void Stop()
			{
				Elapsed.Stop();
				Source.Stop();
			}

			Inertia::Components::Clock::ClockState GetState() const
			{
				return Elapsed.GetState();
			}

			Inertia::Components::Clock::ClockResult GetLastResult() const
			{
				return LastResult;
			}

			uint32_t Millis()
			{
				uint32_t value = 0;
				LastResult = Elapsed.ReadMillis(value);
				if (LastResult != Inertia::Components::Clock::ClockResult::Success) Fail();
				return value;
			}

			uint32_t Micros()
			{
				uint32_t value = 0;
				LastResult = Elapsed.ReadMicros(value);
				if (LastResult != Inertia::Components::Clock::ClockResult::Success) Fail();
				return value;
			}

		private:
			void Fail()
			{
				if (FaultHandler != nullptr) FaultHandler->OnClockFault(LastResult);
				// Never return a timestamp after a failed read, even if the handler returns.
				while (true) {}
			}
		};

		// Lamp-specific persistent metrics stored alongside Inertia's universal base odometry
		// (boot count, total uptime, and installation start date).
		struct Metrics
		{
			Inertia::Components::Odometry::duration_seconds_t ActiveSeconds;
			Inertia::Components::Odometry::counter_t ButtonPressCount;
		};

		using Codec = Inertia::Components::Odometry::Codec::StorageCodec<Metrics, 1>;
		using Record = Codec::StorageType;
		static constexpr uint16_t FormatVersion = Codec::FormatVersion;
		static constexpr size_t RecordSizeBytes = Codec::RecordSize;
		static_assert(FormatVersion != 1 || RecordSizeBytes == 44,
			"DemoLamp format v1 must retain its AVR layout; schema changes require a new version and migration.");

		static constexpr uint32_t WritePeriodMillis = Device::Storage::WritePeriodMillis;
		static constexpr uint32_t UpdatePeriodMillis = Device::Odometry::UpdatePeriodMillis;

		static constexpr size_t ReservedEnvelopeCapacityBytes = Device::Storage::OdometryEnvelopeCapacityBytes;
		static constexpr uint32_t JournalKey = Device::Storage::OdometryJournalKey;
		static constexpr uint32_t EepromCapacityBytes = Device::Storage::EepromCapacityBytes;
		static constexpr uint16_t EepromBaseAddress = Device::Storage::EepromBaseAddress;
	}
}

#endif
