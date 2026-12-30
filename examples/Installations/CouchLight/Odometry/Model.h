#ifndef _COUCH_LIGHT_ODOMETRY_MODEL_h_
#define _COUCH_LIGHT_ODOMETRY_MODEL_h_

#include <InertiaModel.h>
#include "../Device.h"
#include "../Model.h"

namespace CouchLight
{
	namespace Odometry
	{
		class Clock
		{
		private:
			using Result = Inertia::Components::Clock::ClockResult;
			using Counter = Inertia::Drivers::Clock::MapleRtcCounter;
			using Elapsed = Inertia::Components::Clock::ElapsedClock<Counter>;
			Counter Rtc{};
			Elapsed Raw{ Rtc };
			Inertia::Components::Clock::SmoothedClock<Elapsed> Adjusted{ Raw };
			Result LastResult = Result::NotRunning;
			uint32_t LastMaintenanceMillis = 0;

		public:
			Result Begin()
			{
				// The calibration tool uses the same LSI source and prescaler.
				LastResult = Rtc.StartResult(true);
				if (LastResult == Result::Success) LastResult = Raw.Begin();
				if (LastResult == Result::Success) LastResult = Adjusted.Begin();
				if (LastResult == Result::Success) LastResult = Adjusted.SetRatePpb(Device::Clock::RtcRatePpb);
				LastMaintenanceMillis = static_cast<uint32_t>(millis());
				return LastResult;
			}

			Result Maintain()
			{
				if (LastResult != Result::Success) return LastResult;
				const uint32_t now = static_cast<uint32_t>(millis());
				if (now - LastMaintenanceMillis >= Device::Clock::MaintenancePeriodMillis)
				{
					LastMaintenanceMillis = now;
					LastResult = Adjusted.Maintain();
				}
				return LastResult;
			}

			Result GetLastResult() const { return LastResult; }
			uint32_t Millis() const { return Adjusted.Millis(); }
			// The RTC has millisecond ticks; optical transmission and touch use finer timing.
			uint32_t Micros() const { return static_cast<uint32_t>(micros()); }
		};

		using Metrics = CouchLight::OdometryMetrics;
		using Codec = CouchLight::OdometryCodec;
		using Record = Codec::StorageType;
		static constexpr uint16_t FormatVersion = Codec::FormatVersion;
		static constexpr size_t RecordSizeBytes = Codec::RecordSize;
		static_assert(RecordSizeBytes <= Device::Storage::OdometryEnvelopeCapacityBytes,
			"CouchLight odometry record exceeds its fixed flash-journal envelope.");

		static constexpr uint32_t UpdatePeriodMillis = Device::Odometry::UpdatePeriodMillis;
		static constexpr uint32_t WritePeriodMillis = Device::Storage::WritePeriodMillis;
		static constexpr size_t ReservedEnvelopeCapacityBytes = Device::Storage::OdometryEnvelopeCapacityBytes;
	}
}

#endif
