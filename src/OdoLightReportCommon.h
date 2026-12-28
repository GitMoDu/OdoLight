#ifndef _ODOLIGHT_REPORT_COMMON_h_
#define _ODOLIGHT_REPORT_COMMON_h_

#include <string.h>
#include <InertiaModel.h>

namespace OdoLight
{
	namespace ReportDetail
	{
		using Encoder = Inertia::Components::CompactFieldStream::Encoder;
		using Result = Inertia::Components::CompactFieldStream::ResultEnum;
		using Concept = Inertia::Components::CompactFieldStream::Vocabulary::ConceptEnum;
		using Numeric = Inertia::Components::CompactFieldStream::Vocabulary::NumericEnum;

#if defined(ARDUINO_ARCH_AVR)
		__attribute__((noinline))
#endif
		inline bool WriteIdentity(Encoder& encoder, uint32_t documentId, uint16_t schemaVersion,
			uint32_t installationId, const char* installationName)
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
	}
}

#endif
