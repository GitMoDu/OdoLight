#include <Arduino.h>
#include <string.h>
#include <OdoLight.h>
#include <../examples/HallLamp/Odometry/Report.h>

namespace
{
	using CfsDecoder = Inertia::Components::CompactFieldStream::Decoder;
	using CfsEntry = Inertia::Components::CompactFieldStream::EntryStruct;
	using CfsEntryType = Inertia::Components::CompactFieldStream::EntryTypeEnum;
	using CfsMeta = Inertia::Components::CompactFieldStream::MetaEnum;
	using CfsResult = Inertia::Components::CompactFieldStream::ResultEnum;
	using CfsConcept = Inertia::Components::CompactFieldStream::Vocabulary::ConceptEnum;
	using CfsNumeric = Inertia::Components::CompactFieldStream::Vocabulary::NumericEnum;

	bool ExpectBeginConcept(CfsDecoder& decoder, const CfsConcept concept)
	{
		CfsEntry entry{};
		return decoder.Next(entry) == CfsResult::Success
			&& entry.Type == CfsEntryType::Meta
			&& entry.Code == static_cast<uint8_t>(CfsMeta::StructureBeginId)
			&& entry.Parameter == static_cast<uint64_t>(concept);
	}

	bool ExpectEndStructure(CfsDecoder& decoder)
	{
		CfsEntry entry{};
		return decoder.Next(entry) == CfsResult::Success
			&& entry.Type == CfsEntryType::Meta
			&& entry.Code == static_cast<uint8_t>(CfsMeta::StructureEnd);
	}

	bool ExpectUnsigned(CfsDecoder& decoder, const CfsNumeric code, const uint64_t expected)
	{
		CfsEntry entry{};
		uint64_t actual = 0;
		return decoder.Next(entry) == CfsResult::Success
			&& entry.Type == CfsEntryType::Numeric
			&& entry.Code == static_cast<uint8_t>(code)
			&& CfsDecoder::ReadUnsigned(entry, actual) == CfsResult::Success
			&& actual == expected;
	}

	bool ExpectText(CfsDecoder& decoder, const char* expected)
	{
		CfsEntry entry{};
		const size_t expectedLen = strlen(expected);
		return decoder.Next(entry) == CfsResult::Success
			&& entry.Type == CfsEntryType::Bytes
			&& entry.Code == static_cast<uint8_t>(CfsNumeric::Utf8)
			&& entry.Size == expectedLen
			&& entry.Data != nullptr
			&& memcmp(entry.Data, expected, expectedLen) == 0;
	}

	bool ExpectCodeStructure(CfsDecoder& decoder, const CfsConcept concept, const uint8_t expectedCode)
	{
		return ExpectBeginConcept(decoder, concept)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, expectedCode)
			&& ExpectEndStructure(decoder);
	}

	bool TestBuildAndDecodeFullReport()
	{
		OdoLight::InstallationReport::Metadata meta{};
		meta.InstallationId = 0x48414C31UL;
		meta.InstallationName = "HallLamp";
		meta.Fixture = OdoLight::LampFixtureEnum::LedStripOrTape;
		meta.Layout = OdoLight::LampLayoutEnum::DualParallel;
		meta.PlaceContext = OdoLight::PlaceContextEnum::HallwayOrCorridor;
		meta.ColorCapability = OdoLight::ColorCapabilityEnum::Rgbw;
		meta.PowerLifecycle = OdoLight::PowerLifecycleEnum::AlwaysPowered;
		meta.ControlMode = OdoLight::ControlModeEnum::ManualAndAutomatic;
		meta.AutoSensor = OdoLight::AutoSensorEnum::Pir;

		OdoLight::InstallationReport::Odometry odo{};
		odo.BootCounter = 42;
		odo.UpTimeSeconds = 86400;
		odo.StartYear = 2026;
		odo.StartMonth = 10;
		odo.StartDay = 31;
		odo.HasLightMetrics = true;
		odo.ActiveSeconds = 12000;
		odo.PresenceDetectionCount = 35;

		uint8_t buffer[128];
		size_t reportSize = 0;
		if (!OdoLight::InstallationReport::BuildReport(buffer, sizeof(buffer), reportSize, meta, odo))
		{
			return false;
		}
		if (reportSize == 0 || reportSize > sizeof(buffer))
		{
			return false;
		}

		CfsDecoder decoder(buffer, reportSize);
		uint64_t version = 0;
		if (decoder.ReadVersion(version) != CfsResult::Success || version != 1) return false;

		if (!ExpectBeginConcept(decoder, CfsConcept::Id)) return false;
		if (!ExpectUnsigned(decoder, CfsNumeric::Code, 0x7F3D5EBFUL)) return false;
		if (!ExpectUnsigned(decoder, CfsNumeric::Version, 1)) return false;
		if (!ExpectEndStructure(decoder)) return false;

		if (!ExpectBeginConcept(decoder, CfsConcept::Installation)) return false;
		if (!ExpectUnsigned(decoder, CfsNumeric::Code, meta.InstallationId)) return false;
		if (!ExpectText(decoder, meta.InstallationName)) return false;
		if (!ExpectEndStructure(decoder)) return false;

		if (!ExpectCodeStructure(decoder, CfsConcept::Hardware, static_cast<uint8_t>(meta.Fixture))) return false;
		if (!ExpectCodeStructure(decoder, CfsConcept::Channel, static_cast<uint8_t>(meta.Layout))) return false;
		if (!ExpectCodeStructure(decoder, CfsConcept::Zone, static_cast<uint8_t>(meta.PlaceContext))) return false;
		if (!ExpectCodeStructure(decoder, CfsConcept::Color, static_cast<uint8_t>(meta.ColorCapability))) return false;
		if (!ExpectCodeStructure(decoder, CfsConcept::Power, static_cast<uint8_t>(meta.PowerLifecycle))) return false;
		if (!ExpectCodeStructure(decoder, CfsConcept::Mode, static_cast<uint8_t>(meta.ControlMode))) return false;
		if (!ExpectCodeStructure(decoder, CfsConcept::Sensor, static_cast<uint8_t>(meta.AutoSensor))) return false;

		if (!ExpectBeginConcept(decoder, CfsConcept::Odometer)) return false;
		if (!ExpectBeginConcept(decoder, CfsConcept::Boot)) return false;
		if (!ExpectUnsigned(decoder, CfsNumeric::Counter, odo.BootCounter)) return false;
		if (!ExpectEndStructure(decoder)) return false;
		if (!ExpectUnsigned(decoder, CfsNumeric::DurationSeconds, odo.UpTimeSeconds)) return false;

		CfsEntry dateEntry{};
		uint64_t ymd[3]{};
		if (decoder.Next(dateEntry) != CfsResult::Success
			|| dateEntry.Type != CfsEntryType::Layout
			|| dateEntry.Code != static_cast<uint8_t>(CfsNumeric::DateYMD)
			|| CfsDecoder::ReadUnsignedLayout(dateEntry, ymd, 3) != CfsResult::Success
			|| ymd[0] != odo.StartYear
			|| ymd[1] != odo.StartMonth
			|| ymd[2] != odo.StartDay)
		{
			return false;
		}
		if (!ExpectBeginConcept(decoder, CfsConcept::Light)) return false;
		if (!ExpectUnsigned(decoder, CfsNumeric::DurationSeconds, odo.ActiveSeconds)) return false;
		if (!ExpectUnsigned(decoder, CfsNumeric::Counter, odo.PresenceDetectionCount)) return false;
		if (!ExpectEndStructure(decoder) || !ExpectEndStructure(decoder)) return false;

		CfsEntry endEntry{};
		return decoder.Next(endEntry) == CfsResult::End;
	}

	bool TestBufferTooSmallFailsCleanly()
	{
		OdoLight::InstallationReport::Metadata meta{};
		meta.InstallationId = 1;
		meta.InstallationName = "Tiny";
		OdoLight::InstallationReport::Odometry odo{};

		uint8_t tiny[8];
		size_t outSize = 99;
		return !OdoLight::InstallationReport::BuildReport(tiny, sizeof(tiny), outSize, meta, odo)
			&& outSize == 0;
	}

	bool TestHallLampReport(const Inertia::Components::Odometry::OdometryErrorEnum error)
	{
		using Error = Inertia::Components::Odometry::OdometryErrorEnum;
		HallLamp::Odometry::Record record{};
		record.Base.OdometryStartDate = Inertia::Components::DateTime::TextDateStruct::Get(2024, 2, 29);
		record.Base.BootCounter = UINT64_MAX;
		record.Base.UpTimeSeconds = UINT64_MAX;
		record.Installation.ActiveSeconds = UINT64_MAX;
		record.Installation.PresenceDetectionCount = UINT64_MAX;
		uint8_t buffer[HallLamp::Odometry::Report::MaxPayloadBytes];
		size_t size = 0;
		if (!HallLamp::Odometry::Report::Build(buffer, sizeof(buffer), size, record, error)) return false;
		if (size == 0 || size > sizeof(buffer)) return false;
		size_t boundedSize = 99;
		if (HallLamp::Odometry::Report::Build(buffer, size - 1, boundedSize, record, error) || boundedSize != 0) return false;
		if (!HallLamp::Odometry::Report::Build(buffer, size, boundedSize, record, error) || boundedSize != size) return false;
		CfsDecoder decoder(buffer, size);
		uint64_t version = 0;
		if (decoder.ReadVersion(version) != CfsResult::Success || version != 1) return false;
		if (!ExpectBeginConcept(decoder, CfsConcept::Id)
			|| !ExpectUnsigned(decoder, CfsNumeric::Code, error == Error::None ? 0x7F3D5EBFUL : 0xA14D67DBUL)
			|| !ExpectUnsigned(decoder, CfsNumeric::Version, 1) || !ExpectEndStructure(decoder)) return false;
		if (!ExpectBeginConcept(decoder, CfsConcept::Installation)
			|| !ExpectUnsigned(decoder, CfsNumeric::Code, Device::Installation::Id)
			|| !ExpectText(decoder, Device::Installation::Name) || !ExpectEndStructure(decoder)) return false;
		if (error != Error::None)
		{
			CfsEntry end{};
			return ExpectCodeStructure(decoder, CfsConcept::Error, static_cast<uint8_t>(error))
				&& decoder.Next(end) == CfsResult::End;
		}
		if (!ExpectCodeStructure(decoder, CfsConcept::Hardware, static_cast<uint8_t>(OdoLight::LampFixtureEnum::LedStripOrTape))
			|| !ExpectCodeStructure(decoder, CfsConcept::Zone, static_cast<uint8_t>(OdoLight::PlaceContextEnum::HallwayOrCorridor))
			|| !ExpectCodeStructure(decoder, CfsConcept::Color, static_cast<uint8_t>(OdoLight::ColorCapabilityEnum::Rgbw))
			|| !ExpectCodeStructure(decoder, CfsConcept::Power, static_cast<uint8_t>(OdoLight::PowerLifecycleEnum::AlwaysPowered))
			|| !ExpectCodeStructure(decoder, CfsConcept::Mode, static_cast<uint8_t>(OdoLight::ControlModeEnum::ManualAndAutomatic))
			|| !ExpectCodeStructure(decoder, CfsConcept::Sensor, static_cast<uint8_t>(OdoLight::AutoSensorEnum::Pir))) return false;
		if (!ExpectBeginConcept(decoder, CfsConcept::Odometer)) return false;
		{
			if (!ExpectBeginConcept(decoder, CfsConcept::Boot)
				|| !ExpectUnsigned(decoder, CfsNumeric::Counter, UINT64_MAX) || !ExpectEndStructure(decoder)
				|| !ExpectUnsigned(decoder, CfsNumeric::DurationSeconds, UINT64_MAX)) return false;
			CfsEntry date{};
			uint64_t ymd[3]{};
			if (decoder.Next(date) != CfsResult::Success || date.Type != CfsEntryType::Layout
				|| date.Code != static_cast<uint8_t>(CfsNumeric::DateYMD)
				|| CfsDecoder::ReadUnsignedLayout(date, ymd, 3) != CfsResult::Success
				|| ymd[0] != 2024 || ymd[1] != 2 || ymd[2] != 29) return false;
			if (!ExpectBeginConcept(decoder, CfsConcept::Light)
				|| !ExpectUnsigned(decoder, CfsNumeric::DurationSeconds, UINT64_MAX)
				|| !ExpectUnsigned(decoder, CfsNumeric::Counter, UINT64_MAX)
				|| !ExpectEndStructure(decoder)) return false;
		}
		CfsEntry end{};
		return ExpectEndStructure(decoder) && decoder.Next(end) == CfsResult::End;
	}

	bool TestInvalidError()
	{
		using Error = Inertia::Components::Odometry::OdometryErrorEnum;
		OdoLight::InstallationReport::Metadata meta{};
		uint8_t buffer[128];
		size_t size = 1;
		if (OdoLight::ErrorReport::BuildOdometryError(buffer, sizeof(buffer), size, 1, "Tiny", Error::None) || size != 0) return false;
		size = 1;
		if (OdoLight::ErrorReport::BuildOdometryError(buffer, sizeof(buffer), size, 1, "Tiny", Error::EnumCount) || size != 0) return false;
		meta.DocumentId = 0;
		OdoLight::InstallationReport::Odometry odo{};
		size = 1;
		return !OdoLight::InstallationReport::BuildReport(buffer, sizeof(buffer), size, meta, odo) && size == 0;
	}

	bool TestHallLampReports()
	{
		using Error = Inertia::Components::Odometry::OdometryErrorEnum;
		for (uint8_t value = 0; value < static_cast<uint8_t>(Error::EnumCount); ++value)
			if (!TestHallLampReport(static_cast<Error>(value))) return false;
		return true;
	}

	bool TestMaximumPayload()
	{
		HallLamp::Odometry::Record record{};
		record.Base.OdometryStartDate.Year = UINT16_MAX;
		record.Base.OdometryStartDate.Month = UINT8_MAX;
		record.Base.OdometryStartDate.Day = UINT8_MAX;
		record.Base.BootCounter = UINT64_MAX;
		record.Base.UpTimeSeconds = UINT64_MAX;
		record.Installation.ActiveSeconds = UINT64_MAX;
		record.Installation.PresenceDetectionCount = UINT64_MAX;
		uint8_t buffer[HallLamp::Odometry::Report::MaxPayloadBytes];
		size_t size = 0;
		return HallLamp::Odometry::Report::Build(buffer, sizeof(buffer), size, record,
			Inertia::Components::Odometry::OdometryErrorEnum::None) && size <= sizeof(buffer);
	}
}

void setup()
{
	Serial.begin(115200);
	const bool pass = TestBuildAndDecodeFullReport() && TestBufferTooSmallFailsCleanly()
		&& TestHallLampReports() && TestInvalidError() && TestMaximumPayload();
	Serial.println(pass ? F("RESULT: PASS") : F("RESULT: FAIL"));
	Serial.flush();
}

void loop() {}
