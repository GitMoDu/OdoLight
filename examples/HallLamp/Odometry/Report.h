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
			static constexpr uint16_t MaxPayloadBytes = 128;

#if defined(ARDUINO_ARCH_AVR)
			__attribute__((noinline))
#endif
			static bool Build(uint8_t* buffer, const size_t capacity, size_t& outSize, const Record& record,
				const Inertia::Components::Odometry::OdometryErrorEnum error)
			{
				OdoLight::InstallationReport::Metadata meta{};
				meta.InstallationId = Device::Installation::Id;
				meta.InstallationName = Device::Installation::Name;
				meta.Fixture = OdoLight::LampFixtureEnum::LedStripOrTape;
				meta.Layout = OdoLight::LampLayoutEnum::Single;
				meta.PlaceContext = OdoLight::PlaceContextEnum::HallwayOrCorridor;
				meta.ColorCapability = OdoLight::ColorCapabilityEnum::Rgbw;
				meta.PowerLifecycle = OdoLight::PowerLifecycleEnum::AlwaysPowered;
				meta.ControlMode = OdoLight::ControlModeEnum::ManualAndAutomatic;
				meta.AutoSensor = OdoLight::AutoSensorEnum::Pir;

				if (error != Inertia::Components::Odometry::OdometryErrorEnum::None)
					return OdoLight::ErrorReport::BuildOdometryError(buffer, capacity, outSize,
						Device::Installation::Id, Device::Installation::Name, error);

				OdoLight::InstallationReport::Odometry odo{};
				odo.BootCounter = record.Base.BootCounter;
				odo.UpTimeSeconds = record.Base.UpTimeSeconds;
				odo.StartYear = record.Base.OdometryStartDate.Year;
				odo.StartMonth = record.Base.OdometryStartDate.Month;
				odo.StartDay = record.Base.OdometryStartDate.Day;
				odo.HasLightMetrics = true;
				odo.ActiveSeconds = record.Installation.ActiveSeconds;
				odo.PresenceDetectionCount = record.Installation.PresenceDetectionCount;

				return OdoLight::InstallationReport::BuildReport(buffer, capacity, outSize, meta, odo);
			}
		};
	}
}

#endif
