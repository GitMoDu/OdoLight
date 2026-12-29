#ifndef _HALL_LAMP_ODOMETRY_REPORT_h_
#define _HALL_LAMP_ODOMETRY_REPORT_h_

#include <OdoLight.h>
#include "Model.h"

namespace HallLamp
{
	namespace Odometry
	{
		/**
		 * Transport-agnostic builder for HallLamp's OdoLight Installation Report (CFS v1).
		 * The encoded byte buffer can be sent over any transport (Optical, Serial, BLE, etc.).
		 */
		struct Report
		{
			static constexpr uint16_t MaxPayloadBytes = 136;

			struct ExtraMetrics
			{
				struct LightSection
				{
					uint64_t ActiveSeconds;
				};
				struct SensorSection
				{
					uint64_t PresenceDetectionCount;
				};

				LightSection Light;
				SensorSection Sensor;
			};

			using CfsConcept = OdoLight::InstallationReport::CfsConcept;
			using CfsNumeric = OdoLight::InstallationReport::CfsNumeric;
			using LightField = Inertia::Components::CompactFieldStream::Schema::Structure<
				ExtraMetrics,
				ExtraMetrics::LightSection,
				&ExtraMetrics::Light,
				static_cast<uint64_t>(CfsConcept::Light),
				Inertia::Components::CompactFieldStream::Schema::Scalar<
					ExtraMetrics::LightSection,
					uint64_t,
					&ExtraMetrics::LightSection::ActiveSeconds,
					static_cast<uint8_t>(CfsNumeric::DurationSeconds)>>;
			using SensorField = Inertia::Components::CompactFieldStream::Schema::Structure<
				ExtraMetrics,
				ExtraMetrics::SensorSection,
				&ExtraMetrics::Sensor,
				static_cast<uint64_t>(CfsConcept::Sensor),
				Inertia::Components::CompactFieldStream::Schema::Scalar<
					ExtraMetrics::SensorSection,
					uint64_t,
					&ExtraMetrics::SensorSection::PresenceDetectionCount,
					static_cast<uint8_t>(CfsNumeric::Counter)>>;
			using ExtendedReport = OdoLight::InstallationReport::ExtendedOdometry<
				ExtraMetrics,
				LightField,
				SensorField>;

			static bool Build(uint8_t* buffer, const size_t capacity, size_t& outSize, const Record& record)
			{
				OdoLight::InstallationReport::Metadata meta{};
				meta.InstallationId = Device::Installation::Id;
				meta.InstallationName = Device::Installation::Name;
				meta.Firmware = Device::Version::Firmware;
				meta.Fixture = Device::Installation::Fixture;
				meta.Dimmable = Device::Installation::Dimmable;
				meta.MultiEmitter = Device::Installation::MultiEmitter;
				meta.Place = Device::Installation::Place;
				meta.Layout = Device::Installation::Layout;
				meta.Color = Device::Installation::Color;
				meta.Control = Device::Installation::Control;
				meta.Sensors = Device::Installation::Sensors;

				OdoLight::InstallationReport::Odometry odo{};
				odo.BootCounter = record.Base.BootCounter;
				odo.UpTimeSeconds = record.Base.UpTimeSeconds;
				odo.StartYear = record.Base.OdometryStartDate.Year;
				odo.StartMonth = record.Base.OdometryStartDate.Month;
				odo.StartDay = record.Base.OdometryStartDate.Day;

				const ExtraMetrics extra{
					{ record.Installation.ActiveSeconds },
					{ record.Installation.PresenceDetectionCount }
				};

				return ExtendedReport::BuildReport(buffer, capacity, outSize, meta, odo, extra);
			}
		};
	}
}

#endif
