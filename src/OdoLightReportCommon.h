#ifndef _ODOLIGHT_REPORT_COMMON_h_
#define _ODOLIGHT_REPORT_COMMON_h_

#include <string.h>
#include <InertiaModel.h>
#include "OdoLightMetadata.h"

namespace OdoLight
{
	namespace ReportDetail
	{
		using Encoder = Inertia::Components::CompactFieldStream::Encoder;
		using Result = Inertia::Components::CompactFieldStream::ResultEnum;
		using Concept = Inertia::Components::CompactFieldStream::Vocabulary::ConceptEnum;
		using Numeric = Inertia::Components::CompactFieldStream::Vocabulary::NumericEnum;
		using FirmwareVersion = Inertia::Components::CompactFieldStream::Documents::ErrorReport::FirmwareVersionStruct;

		inline bool WriteIdentity(Encoder& encoder, const uint32_t documentId, const uint16_t schemaVersion,
			const uint32_t installationId, const char* installationName)
		{
			if (encoder.WriteVersion(1) != Result::Success) return false;
			if (encoder.BeginStructure(Concept::Id) != Result::Success) return false;
			if (encoder.WriteUnsigned(Numeric::Code, documentId) != Result::Success) return false;
			if (encoder.WriteUnsigned(Numeric::Version, schemaVersion) != Result::Success) return false;
			if (encoder.EndStructure() != Result::Success) return false;
			if (encoder.BeginStructure(Concept::Installation) != Result::Success) return false;
			if (encoder.WriteUnsigned(Numeric::Code, installationId) != Result::Success) return false;
			if (installationName != nullptr && installationName[0] != '\0')
			{
				if (encoder.WriteText(installationName, strlen(installationName)) != Result::Success) return false;
			}
			return encoder.EndStructure() == Result::Success;
		}

		inline bool WriteFirmware(Encoder& encoder, const FirmwareVersion& firmware)
		{
			return encoder.BeginStructure(Concept::Firmware) == Result::Success
				&& encoder.WriteUnsigned(Numeric::VersionMajor, firmware.Major) == Result::Success
				&& encoder.WriteUnsigned(Numeric::VersionMinor, firmware.Minor) == Result::Success
				&& encoder.WriteUnsigned(Numeric::VersionPatch, firmware.Patch) == Result::Success
				&& encoder.EndStructure() == Result::Success;
		}

		inline bool WriteHardware(Encoder& encoder, const HardwareDescriptor& hardware)
		{
			const HardwareDescriptor::PackedBytes packed = hardware.Pack();
			return encoder.BeginStructure(Concept::Hardware) == Result::Success
				&& encoder.WriteByteArray(packed.Data, HardwareDescriptor::PackedSize) == Result::Success
				&& encoder.EndStructure() == Result::Success;
		}

		inline bool WriteFlagsStructure(Encoder& encoder, const Concept concept, const uint64_t flags)
		{
			return encoder.BeginStructure(concept) == Result::Success
				&& encoder.WriteUnsigned(Numeric::Flags, flags) == Result::Success
				&& encoder.EndStructure() == Result::Success;
		}

		inline bool BeginBaseOdometry(Encoder& encoder, const uint64_t bootCounter, const uint64_t upTimeSeconds,
			const uint16_t startYear, const uint8_t startMonth, const uint8_t startDay)
		{
			if (encoder.BeginStructure(Concept::Odometer) != Result::Success) return false;
			if (encoder.BeginStructure(Concept::Boot) != Result::Success) return false;
			if (encoder.WriteUnsigned(Numeric::Counter, bootCounter) != Result::Success) return false;
			if (encoder.EndStructure() != Result::Success) return false;
			if (encoder.WriteUnsigned(Numeric::DurationSeconds, upTimeSeconds) != Result::Success) return false;
			if (startYear > 0)
			{
				const uint64_t ymd[3] = { startYear, startMonth, startDay };
				if (encoder.WriteUnsignedLayout(Numeric::DateYMD, ymd, 3) != Result::Success) return false;
			}
			return true;
		}
	}
}

#endif
