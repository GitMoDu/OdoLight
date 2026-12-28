#ifndef _ODOLIGHT_ERROR_REPORT_h_
#define _ODOLIGHT_ERROR_REPORT_h_

#include <InertiaModel.h>
#include "OdoLightReportCommon.h"

namespace OdoLight
{
	struct ErrorReport
	{
		using CfsEncoder = Inertia::Components::CompactFieldStream::Encoder;
		using CfsResult = Inertia::Components::CompactFieldStream::ResultEnum;
		using CfsConcept = Inertia::Components::CompactFieldStream::Vocabulary::ConceptEnum;
		using CfsNumeric = Inertia::Components::CompactFieldStream::Vocabulary::NumericEnum;
		using OdometryError = Inertia::Components::Odometry::OdometryErrorEnum;

		static constexpr uint32_t DocumentId = 0xA14D67DBUL; // CRC32("OdoLightError")
		static constexpr uint16_t SchemaVersion = 1;

		static bool BuildOdometryError(uint8_t* buffer, size_t capacity, size_t& outSize,
			uint32_t installationId, const char* installationName, OdometryError error)
		{
			outSize = 0;
			if (error == OdometryError::None || error >= OdometryError::EnumCount) return false;
			CfsEncoder encoder(buffer, capacity);
			if (!ReportDetail::WriteIdentity(encoder, DocumentId, SchemaVersion,
				installationId, installationName)) return false;
			if (encoder.BeginStructure(CfsConcept::Error) != CfsResult::Success) return false;
			if (encoder.WriteUnsigned(CfsNumeric::Code, static_cast<uint8_t>(error)) != CfsResult::Success) return false;
			if (encoder.EndStructure() != CfsResult::Success) return false;
			if (encoder.Finish() != CfsResult::Success) return false;
			outSize = encoder.GetSize();
			return true;
		}
	};
}

#endif
