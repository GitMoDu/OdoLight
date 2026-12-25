#include <Arduino.h>
#include <string.h>
#include <OdoLight.h>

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
		if (!ExpectUnsigned(decoder, CfsNumeric::Flags, meta.InstallationId)) return false;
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
		if (!ExpectEndStructure(decoder)) return false;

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
}

void setup()
{
	Serial.begin(115200);
	const bool pass = TestBuildAndDecodeFullReport() && TestBufferTooSmallFailsCleanly();
	Serial.println(pass ? F("RESULT: PASS") : F("RESULT: FAIL"));
	Serial.flush();
}

void loop() {}
