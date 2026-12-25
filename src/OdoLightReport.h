#ifndef _ODOLIGHT_REPORT_h_
#define _ODOLIGHT_REPORT_h_

#include <string.h>
#include <InertiaModel.h>
#include "OdoLightMetadata.h"

namespace OdoLight
{
	/**
	 * Specification & Template Helper for building a transport-agnostic, self-contained
	 * OdoLight Installation Report using CompactFieldStream (CFS) v1 encoding.
	 */
	struct InstallationReport
	{
		using CfsEncoder = Inertia::Components::CompactFieldStream::Encoder;
		using CfsResult = Inertia::Components::CompactFieldStream::ResultEnum;
		using CfsConcept = Inertia::Components::CompactFieldStream::Vocabulary::ConceptEnum;
		using CfsNumeric = Inertia::Components::CompactFieldStream::Vocabulary::NumericEnum;

		struct Metadata
		{
			uint32_t DocumentId = 0x7F3D5EBFUL; // CRC32("OdoLight") = 2134728383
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
			outSize = 0;
			CfsEncoder encoder(buffer, capacity);
			if (encoder.WriteVersion(1) != CfsResult::Success) return false;

			// 1. Mandatory Document Signature Structure
			if (meta.DocumentId != 0)
			{
				if (encoder.BeginStructure(CfsConcept::Id) != CfsResult::Success) return false;
				if (encoder.WriteUnsigned(CfsNumeric::Code, meta.DocumentId) != CfsResult::Success) return false;
				if (encoder.WriteUnsigned(CfsNumeric::Version, meta.SchemaVersion) != CfsResult::Success) return false;
				if (encoder.EndStructure() != CfsResult::Success) return false;
			}

			// 2. Physical Installation Identity Structure
			if (encoder.BeginStructure(CfsConcept::Installation) != CfsResult::Success) return false;
			if (encoder.WriteUnsigned(CfsNumeric::Flags, meta.InstallationId) != CfsResult::Success) return false;
			if (meta.InstallationName && meta.InstallationName[0] != '\0')
			{
				if (encoder.WriteText(meta.InstallationName, strlen(meta.InstallationName)) != CfsResult::Success) return false;
			}
			if (encoder.EndStructure() != CfsResult::Success) return false;

			// 3. Hardware Self-Description Metadata Structures (Uniform CfsNumeric::Code)
			if (meta.Fixture != LampFixtureEnum::Unknown)
			{
				if (encoder.BeginStructure(CfsConcept::Hardware) != CfsResult::Success) return false;
				if (encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.Fixture)) != CfsResult::Success) return false;
				if (encoder.EndStructure() != CfsResult::Success) return false;
			}

			if (meta.Layout != LampLayoutEnum::Single)
			{
				if (encoder.BeginStructure(CfsConcept::Channel) != CfsResult::Success) return false;
				if (encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.Layout)) != CfsResult::Success) return false;
				if (encoder.EndStructure() != CfsResult::Success) return false;
			}

			if (meta.PlaceContext != PlaceContextEnum::Unspecified)
			{
				if (encoder.BeginStructure(CfsConcept::Zone) != CfsResult::Success) return false;
				if (encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.PlaceContext)) != CfsResult::Success) return false;
				if (encoder.EndStructure() != CfsResult::Success) return false;
			}

			if (meta.ColorCapability != ColorCapabilityEnum::Unknown)
			{
				if (encoder.BeginStructure(CfsConcept::Color) != CfsResult::Success) return false;
				if (encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.ColorCapability)) != CfsResult::Success) return false;
				if (encoder.EndStructure() != CfsResult::Success) return false;
			}

			if (meta.PowerLifecycle != PowerLifecycleEnum::Unknown)
			{
				if (encoder.BeginStructure(CfsConcept::Power) != CfsResult::Success) return false;
				if (encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.PowerLifecycle)) != CfsResult::Success) return false;
				if (encoder.EndStructure() != CfsResult::Success) return false;
			}

			if (meta.ControlMode != ControlModeEnum::ManualOnly)
			{
				if (encoder.BeginStructure(CfsConcept::Mode) != CfsResult::Success) return false;
				if (encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.ControlMode)) != CfsResult::Success) return false;
				if (encoder.EndStructure() != CfsResult::Success) return false;
			}

			if (meta.AutoSensor != AutoSensorEnum::None)
			{
				if (encoder.BeginStructure(CfsConcept::Sensor) != CfsResult::Success) return false;
				if (encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(meta.AutoSensor)) != CfsResult::Success) return false;
				if (encoder.EndStructure() != CfsResult::Success) return false;
			}

			// 4. Mandatory Odometry Base Structure
			if (encoder.BeginStructure(CfsConcept::Odometer) != CfsResult::Success) return false;
			if (encoder.BeginStructure(CfsConcept::Boot) != CfsResult::Success) return false;
			if (encoder.WriteUnsigned(CfsNumeric::Counter, odo.BootCounter) != CfsResult::Success) return false;
			if (encoder.EndStructure() != CfsResult::Success) return false;
			if (encoder.WriteUnsigned(CfsNumeric::DurationSeconds, odo.UpTimeSeconds) != CfsResult::Success) return false;
			if (odo.StartYear > 0)
			{
				const uint64_t ymd[3] = { odo.StartYear, odo.StartMonth, odo.StartDay };
				if (encoder.WriteUnsignedLayout(CfsNumeric::DateYMD, ymd, 3) != CfsResult::Success) return false;
			}
			if (encoder.EndStructure() != CfsResult::Success) return false;

			if (encoder.Finish() != CfsResult::Success) return false;

			outSize = encoder.GetSize();
			return true;
		}
	};
}

#endif
