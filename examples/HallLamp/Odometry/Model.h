#ifndef _HALL_LAMP_ODOMETRY_MODEL_h_
#define _HALL_LAMP_ODOMETRY_MODEL_h_

#include <InertiaModel.h>
#include "../Device.h"

namespace HallLamp
{
	namespace Odometry
	{
		using ClockSource = Inertia::Components::DateTime::ArduinoMillisSource;
		using Clock = Inertia::Drivers::Light::LedStrip::FrameCompensatedClock<ClockSource>;

		struct Metrics
		{
			Inertia::Components::Odometry::duration_seconds_t ActiveSeconds;
			Inertia::Components::Odometry::counter_t PresenceDetectionCount;
		};

		using Codec = Inertia::Components::Odometry::Codec::StorageCodec<Metrics, 1>;
		using Record = Codec::StorageType;
		static constexpr uint16_t FormatVersion = Codec::FormatVersion;
		static constexpr size_t RecordSizeBytes = Codec::RecordSize;
		static_assert(FormatVersion != 1 || RecordSizeBytes == 44,
			"HallLamp format v1 must retain its AVR layout; schema changes require a new version and migration.");

		static constexpr uint32_t WritePeriodMillis = Device::Storage::WritePeriodMillis;
		static constexpr uint32_t UpdatePeriodMillis = Device::Odometry::UpdatePeriodMillis;

		static constexpr size_t ReservedEnvelopeCapacityBytes = Device::Storage::OdometryEnvelopeCapacityBytes;
		static constexpr uint32_t JournalKey = Device::Storage::OdometryJournalKey;
		static constexpr uint32_t EepromCapacityBytes = Device::Storage::EepromCapacityBytes;
		static constexpr uint16_t EepromBaseAddress = Device::Storage::EepromBaseAddress;
	}
}

#endif
