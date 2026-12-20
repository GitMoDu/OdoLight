#ifndef _HOMELIGHT_REPORT_h_
#define _HOMELIGHT_REPORT_h_

#include <InertiaModel.h>
#include "HomeLightMetadata.h"

namespace HomeLight
{
	/**
	 * Specification & Template Helper for building a unified, self-contained
	 * HomeLight Installation Report using CompactFieldStream (CFS) v1 encoding.
	 */
	struct InstallationReport
	{
		using CfsEncoder = Inertia::Components::CompactFieldStream::Encoder;
		using CfsConcept = Inertia::Components::CompactFieldStream::CfsConcept;
		using CfsNumeric = Inertia::Components::CompactFieldStream::CfsNumeric;

		struct Metadata
		{
			uint32_t DocumentId = 54293084UL; // CRC32("HomeLight") = 0x033C719C
			uint16_t SchemaVersion = 1;
			uint32_t InstallationId = 0;
			const char* InstallationName = "";
			LampFixtureEnum Fixture = LampFixtureEnum::Unknown;
			LampLayoutEnum Layout = LampLayoutEnum::Single;
			PlaceContextEnum PlaceContext = PlaceContextEnum::Unspecified;
			ColorCapabilityEnum ColorCapability = ColorCapabilityEnum::Unknown;
			PowerLifecycleEnum PowerLifecycle = PowerLifecycleEnum::Unknown;
			ControlModeEnum ControlMode = ControlModeEnum::ManualOnly;
			AutoSensorEnum AutoSensor = AutoSensorEnum::None;
		};

		struct Odometry
		{
			uint64_t BootCounter = 0;
			uint64_t UpTimeSeconds = 0;
			uint16_t StartYear = 0;
			uint8_t StartMonth = 0;
			uint8_t StartDay = 0;
		};

		static bool BuildReport(
			uint8_t* buffer,
			size_t capacity,
			size_t& outSize,
			const Metadata& meta,
			const Odometry& odo)
		{
			CfsEncoder encoder(buffer, capacity);
			if (encoder.WriteVersion(1) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;

			// 1. Mandatory Document Signature Structure
			if (meta.DocumentId != 0)
			{
				if (encoder.BeginStructure(CfsConcept::Id) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
				encoder.WriteUnsigned(CfsNumeric::Code, meta.DocumentId);
				encoder.WriteUnsigned(CfsNumeric::Version, meta.SchemaVersion);
				encoder.EndStructure();
			}

			// 2. Physical Installation Identity Structure
			if (encoder.BeginStructure(CfsConcept::Installation) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
			encoder.WriteUnsigned(CfsNumeric::Flags, meta.InstallationId);
			if (meta.InstallationName && meta.InstallationName[0] != '\0')
			{
				encoder.WriteText(meta.InstallationName);
			}
			encoder.EndStructure();

			// 3. Hardware Self-Description Metadata Structures (Uniform CfsNumeric::Code)
			if (meta.Fixture != LampFixtureEnum::Unknown)
			{
				if (encoder.BeginStructure(CfsConcept::Hardware) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
				encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.Fixture));
				encoder.EndStructure();
			}

			if (meta.Layout != LampLayoutEnum::Single)
			{
				if (encoder.BeginStructure(CfsConcept::Channel) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
				encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.Layout));
				encoder.EndStructure();
			}

			if (meta.PlaceContext != PlaceContextEnum::Unspecified)
			{
				if (encoder.BeginStructure(CfsConcept::Zone) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
				encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.PlaceContext));
				encoder.EndStructure();
			}

			if (meta.ColorCapability != ColorCapabilityEnum::Unknown)
			{
				if (encoder.BeginStructure(CfsConcept::Color) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
				encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.ColorCapability));
				encoder.EndStructure();
			}

			if (meta.PowerLifecycle != PowerLifecycleEnum::Unknown)
			{
				if (encoder.BeginStructure(CfsConcept::Power) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
				encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.PowerLifecycle));
				encoder.EndStructure();
			}

			if (meta.ControlMode != ControlModeEnum::ManualOnly)
			{
				if (encoder.BeginStructure(CfsConcept::Mode) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
				encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.ControlMode));
				encoder.EndStructure();
			}

			if (meta.AutoSensor != AutoSensorEnum::None)
			{
				if (encoder.BeginStructure(CfsConcept::Sensor) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
				encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.AutoSensor));
				encoder.EndStructure();
			}

			// 4. Mandatory Odometry Base Structure
			if (encoder.BeginStructure(CfsConcept::Odometer) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
			if (encoder.BeginStructure(CfsConcept::Boot) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
			encoder.WriteUnsigned(CfsNumeric::Counter, odo.BootCounter);
			encoder.EndStructure();
			encoder.WriteUnsigned(CfsNumeric::DurationSeconds, odo.UpTimeSeconds);
			if (odo.StartYear > 0)
			{
				const uint64_t ymd[3] = { odo.StartYear, odo.StartMonth, odo.StartDay };
				encoder.WriteUnsignedLayout(CfsNumeric::DateYMD, ymd, 3);
			}
			encoder.EndStructure();

			if (encoder.Finish() != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;

			outSize = encoder.GetEncodedSize();
			return true;
		}
	};
}

#endif
