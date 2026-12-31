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

	bool ExpectHardwareDescriptor(CfsDecoder& decoder, const OdoLight::HardwareDescriptor& expected)
	{
		const OdoLight::HardwareDescriptor::PackedBytes expectedBytes = expected.Pack();

		CfsEntry entry{};
		if (!ExpectBeginConcept(decoder, CfsConcept::Hardware)) return false;
		if (decoder.Next(entry) != CfsResult::Success
			|| entry.Type != CfsEntryType::Bytes
			|| entry.Code != static_cast<uint8_t>(CfsNumeric::ByteArray)
			|| entry.Size != OdoLight::HardwareDescriptor::PackedSize
			|| entry.Data == nullptr
			|| memcmp(entry.Data, expectedBytes.Data, OdoLight::HardwareDescriptor::PackedSize) != 0)
		{
			return false;
		}
		if (!ExpectEndStructure(decoder)) return false;

		OdoLight::HardwareDescriptor unpacked{};
		if (!OdoLight::HardwareDescriptor::TryUnpack(entry.Data, entry.Size, unpacked)) return false;
		return unpacked.Fixture == expected.Fixture
			&& unpacked.Dimmable == expected.Dimmable
			&& unpacked.MultiEmitter == expected.MultiEmitter
			&& unpacked.Place == expected.Place
			&& unpacked.Layout == expected.Layout
			&& unpacked.Color == expected.Color;
	}

	bool ExpectFlagsStructure(CfsDecoder& decoder, const CfsConcept concept, const uint64_t expectedFlags)
	{
		return ExpectBeginConcept(decoder, concept)
			&& ExpectUnsigned(decoder, CfsNumeric::Flags, expectedFlags)
			&& ExpectEndStructure(decoder);
	}

	bool ExpectFirmwareVersion(CfsDecoder& decoder, const OdoLight::InstallationReport::FirmwareVersion& expected)
	{
		return ExpectBeginConcept(decoder, CfsConcept::Firmware)
			&& ExpectUnsigned(decoder, CfsNumeric::VersionMajor, expected.Major)
			&& ExpectUnsigned(decoder, CfsNumeric::VersionMinor, expected.Minor)
			&& ExpectUnsigned(decoder, CfsNumeric::VersionPatch, expected.Patch)
			&& ExpectEndStructure(decoder);
	}

	bool TestBuildAndDecodeFullReport()
	{
		OdoLight::InstallationReport::Metadata meta{};
		meta.InstallationId = 0x48414C31UL;
		meta.InstallationName = "HallLamp";
		meta.Firmware = { 2, 2, 1 };
		meta.Fixture = OdoLight::LampFixtureEnum::LedStrip;
		meta.Dimmable = true;
		meta.MultiEmitter = true;
		meta.Place = OdoLight::PlaceContextEnum::Hallway;
		meta.Layout = OdoLight::LampLayoutEnum::Parallel;
		meta.Color = OdoLight::ColorCapabilityEnum::Rgbw;
		meta.Control = OdoLight::ControlFlags::Manual | OdoLight::ControlFlags::Automatic | OdoLight::ControlFlags::Ble;
		meta.Sensors = OdoLight::SensorFlags::Motion | OdoLight::SensorFlags::AmbientLight;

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
		if (!ExpectUnsigned(decoder, CfsNumeric::Code, meta.InstallationId)) return false;
		if (!ExpectText(decoder, meta.InstallationName)) return false;
		if (!ExpectEndStructure(decoder)) return false;

		if (!ExpectFirmwareVersion(decoder, meta.Firmware)) return false;

		OdoLight::HardwareDescriptor expectedHw{};
		expectedHw.Fixture = meta.Fixture;
		expectedHw.Dimmable = meta.Dimmable;
		expectedHw.MultiEmitter = meta.MultiEmitter;
		expectedHw.Place = meta.Place;
		expectedHw.Layout = meta.Layout;
		expectedHw.Color = meta.Color;
		if (!ExpectHardwareDescriptor(decoder, expectedHw)) return false;
		if (!ExpectFlagsStructure(decoder, CfsConcept::Controller, OdoLight::ToMask(meta.Control))) return false;
		if (!ExpectFlagsStructure(decoder, CfsConcept::Sensor, OdoLight::ToMask(meta.Sensors))) return false;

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
		meta.Firmware = { 1, 0, 0 };
		OdoLight::InstallationReport::Odometry odo{};

		uint8_t tiny[8];
		size_t outSize = 99;
		return !OdoLight::InstallationReport::BuildReport(tiny, sizeof(tiny), outSize, meta, odo)
			&& outSize == 0;
	}

	bool TestMissingFirmwareVersionFails()
	{
		OdoLight::InstallationReport::Metadata meta{};
		meta.InstallationId = 1;
		meta.InstallationName = "NoVersion";
		OdoLight::InstallationReport::Odometry odo{};

		uint8_t buffer[128];
		size_t outSize = 99;
		return !OdoLight::InstallationReport::BuildReport(buffer, sizeof(buffer), outSize, meta, odo)
			&& outSize == 0;
	}

	struct SampleExtendedMetrics
	{
		struct LightSection
		{
			uint64_t ActiveSeconds;
		};
		struct SensorSection
		{
			uint64_t DetectionCount;
		};

		LightSection Light;
		SensorSection Sensor;
	};

	using SampleExtendedReport = OdoLight::InstallationReport::ExtendedOdometry<
		SampleExtendedMetrics,
		Inertia::Components::CompactFieldStream::Schema::Structure<
			SampleExtendedMetrics,
			SampleExtendedMetrics::LightSection,
			&SampleExtendedMetrics::Light,
			static_cast<uint64_t>(CfsConcept::Light),
			Inertia::Components::CompactFieldStream::Schema::Scalar<
				SampleExtendedMetrics::LightSection,
				uint64_t,
				&SampleExtendedMetrics::LightSection::ActiveSeconds,
				static_cast<uint8_t>(CfsNumeric::DurationSeconds)>>,
		Inertia::Components::CompactFieldStream::Schema::Structure<
			SampleExtendedMetrics,
			SampleExtendedMetrics::SensorSection,
			&SampleExtendedMetrics::Sensor,
			static_cast<uint64_t>(CfsConcept::Sensor),
			Inertia::Components::CompactFieldStream::Schema::Scalar<
				SampleExtendedMetrics::SensorSection,
				uint64_t,
				&SampleExtendedMetrics::SensorSection::DetectionCount,
				static_cast<uint8_t>(CfsNumeric::Counter)>>>;

	bool TestExtendedOdometryReport()
	{
		OdoLight::InstallationReport::Metadata meta{};
		meta.InstallationId = 0x12345678UL;
		meta.InstallationName = "TestLamp";
		meta.Firmware = { 3, 0, 0 };
		meta.Fixture = OdoLight::LampFixtureEnum::LedStrip;
		meta.Dimmable = true;
		meta.MultiEmitter = true;
		meta.Place = OdoLight::PlaceContextEnum::Entryway;
		meta.Layout = OdoLight::LampLayoutEnum::Single;
		meta.Color = OdoLight::ColorCapabilityEnum::Rgbw;
		meta.Control = OdoLight::ControlFlags::Automatic;
		meta.Sensors = OdoLight::SensorFlags::Presence;

		OdoLight::InstallationReport::Odometry odo{};
		odo.StartYear = 2024;
		odo.StartMonth = 2;
		odo.StartDay = 29;
		odo.BootCounter = UINT64_MAX;
		odo.UpTimeSeconds = UINT64_MAX;

		const SampleExtendedMetrics extra{ { UINT64_MAX }, { UINT64_MAX } };

		uint8_t buffer[136];
		size_t size = 0;
		if (!SampleExtendedReport::BuildReport(buffer, sizeof(buffer), size, meta, odo, extra)) return false;
		if (size == 0 || size > sizeof(buffer)) return false;
		size_t boundedSize = 99;
		if (SampleExtendedReport::BuildReport(buffer, size - 1, boundedSize, meta, odo, extra) || boundedSize != 0)
		{
			return false;
		}
		if (!SampleExtendedReport::BuildReport(buffer, size, boundedSize, meta, odo, extra) || boundedSize != size)
		{
			return false;
		}

		CfsDecoder decoder(buffer, size);
		uint64_t version = 0;
		if (decoder.ReadVersion(version) != CfsResult::Success || version != 1) return false;
		if (!ExpectBeginConcept(decoder, CfsConcept::Id)
			|| !ExpectUnsigned(decoder, CfsNumeric::Code, 0x7F3D5EBFUL)
			|| !ExpectUnsigned(decoder, CfsNumeric::Version, 1) || !ExpectEndStructure(decoder)) return false;
		if (!ExpectBeginConcept(decoder, CfsConcept::Installation)
			|| !ExpectUnsigned(decoder, CfsNumeric::Code, meta.InstallationId)
			|| !ExpectText(decoder, meta.InstallationName) || !ExpectEndStructure(decoder)) return false;
		if (!ExpectFirmwareVersion(decoder, meta.Firmware)) return false;

		OdoLight::HardwareDescriptor expectedHw{};
		expectedHw.Fixture = meta.Fixture;
		expectedHw.Dimmable = meta.Dimmable;
		expectedHw.MultiEmitter = meta.MultiEmitter;
		expectedHw.Place = meta.Place;
		expectedHw.Layout = meta.Layout;
		expectedHw.Color = meta.Color;
		if (!ExpectHardwareDescriptor(decoder, expectedHw)
			|| !ExpectFlagsStructure(decoder, CfsConcept::Controller, OdoLight::ToMask(meta.Control))
			|| !ExpectFlagsStructure(decoder, CfsConcept::Sensor, OdoLight::ToMask(meta.Sensors)))
		{
			return false;
		}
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
				|| !ExpectEndStructure(decoder)) return false;
			if (!ExpectBeginConcept(decoder, CfsConcept::Sensor)
				|| !ExpectUnsigned(decoder, CfsNumeric::Counter, UINT64_MAX)
				|| !ExpectEndStructure(decoder)) return false;
		}
		CfsEntry end{};
		return ExpectEndStructure(decoder) && decoder.Next(end) == CfsResult::End;
	}

	bool TestInvalidDocumentId()
	{
		OdoLight::InstallationReport::Metadata meta{};
		uint8_t buffer[128];
		meta.DocumentId = 0;
		meta.Firmware = { 1, 0, 0 };
		OdoLight::InstallationReport::Odometry odo{};
		size_t size = 1;
		return !OdoLight::InstallationReport::BuildReport(buffer, sizeof(buffer), size, meta, odo) && size == 0;
	}

	bool TestBootErrorReport()
	{
		using ErrorReport = Inertia::Components::CompactFieldStream::Documents::ErrorReport;
		using BootErrorEnum = Inertia::Components::CompactFieldStream::Documents::BootErrorEnum;
		using IndicatorSender = Inertia::Components::SmokeSignals::Optical::ProtocolDetail::ParallelTransmitter<1, 48>;
		using OpticalError = Inertia::Components::SmokeSignals::Optical::ProtocolDetail::ErrorEnum;

		static constexpr uint32_t TestDeviceId = 0x12345678UL;
		static constexpr ErrorReport::FirmwareVersionStruct TestFirmware{ 3, 0, 0 };

		uint8_t buffer[48];
		size_t size = 0;
		const ErrorReport::ErrorInfoStruct info{ BootErrorEnum::StorageInitFailed };
		if (!ErrorReport::Build(buffer, sizeof(buffer), size, info, TestDeviceId, TestFirmware))
		{
			return false;
		}
		if (size == 0 || size > sizeof(buffer)) return false;

		CfsDecoder decoder(buffer, size);
		uint64_t version = 0;
		CfsEntry logEntry{};
		CfsEntry end{};
		const bool decodedOk = decoder.ReadVersion(version) == CfsResult::Success && version == 1
			&& ExpectBeginConcept(decoder, CfsConcept::Id)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, ErrorReport::DocumentId)
			&& ExpectUnsigned(decoder, CfsNumeric::Version, ErrorReport::SchemaVersion)
			&& ExpectEndStructure(decoder)
			&& ExpectBeginConcept(decoder, CfsConcept::Device)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, TestDeviceId)
			&& ExpectEndStructure(decoder)
			&& ExpectFirmwareVersion(decoder, TestFirmware)
			&& ExpectBeginConcept(decoder, CfsConcept::Error)
			&& ExpectBeginConcept(decoder, CfsConcept::Boot)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, static_cast<uint8_t>(BootErrorEnum::StorageInitFailed))
			&& ExpectEndStructure(decoder)
			&& ExpectEndStructure(decoder)
			&& ExpectBeginConcept(decoder, CfsConcept::Log)
			&& decoder.Next(logEntry) == CfsResult::Success
			&& logEntry.Type == CfsEntryType::Bytes
			&& logEntry.Code == static_cast<uint8_t>(CfsNumeric::LogEntries)
			&& logEntry.Size == 0
			&& ExpectEndStructure(decoder)
			&& decoder.Next(end) == CfsResult::End;
		if (!decodedOk) return false;

		IndicatorSender sender{};
		if (sender.Start(buffer, static_cast<uint16_t>(size)) != OpticalError::None || !sender.IsActive())
		{
			return false;
		}
		sender.Step(0);
		return sender.GetLastError() == OpticalError::None;
	}

	bool TestMaximumPayload()
	{
		OdoLight::InstallationReport::Metadata meta{};
		meta.InstallationId = UINT32_MAX;
		meta.InstallationName = "MaxPayloadLamp";
		meta.Firmware = { UINT8_MAX, UINT8_MAX, UINT8_MAX };
		meta.Fixture = OdoLight::LampFixtureEnum::LedStrip;
		meta.Dimmable = true;
		meta.MultiEmitter = true;
		meta.Place = OdoLight::PlaceContextEnum::Entryway;
		meta.Layout = OdoLight::LampLayoutEnum::Single;
		meta.Color = OdoLight::ColorCapabilityEnum::Rgbw;
		meta.Control = OdoLight::ControlFlags::Automatic;
		meta.Sensors = OdoLight::SensorFlags::Presence;

		OdoLight::InstallationReport::Odometry odo{};
		odo.StartYear = UINT16_MAX;
		odo.StartMonth = UINT8_MAX;
		odo.StartDay = UINT8_MAX;
		odo.BootCounter = UINT64_MAX;
		odo.UpTimeSeconds = UINT64_MAX;

		const SampleExtendedMetrics extra{ { UINT64_MAX }, { UINT64_MAX } };
		uint8_t buffer[136];
		size_t size = 0;
		return SampleExtendedReport::BuildReport(buffer, sizeof(buffer), size, meta, odo, extra)
			&& size <= sizeof(buffer);
	}

	bool TestDefaultMetadataOmitsEmptyFlags()
	{
		OdoLight::InstallationReport::Metadata meta{};
		meta.Firmware = { 1, 0, 0 };
		OdoLight::InstallationReport::Odometry odo{};
		uint8_t buffer[128];
		size_t size = 0;
		if (!OdoLight::InstallationReport::BuildReport(buffer, sizeof(buffer), size, meta, odo)) return false;

		const OdoLight::HardwareDescriptor defaultHw{};
		CfsDecoder decoder(buffer, size);
		uint64_t version = 0;
		CfsEntry end{};
		return decoder.ReadVersion(version) == CfsResult::Success && version == 1
			&& ExpectBeginConcept(decoder, CfsConcept::Id)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, 0x7F3D5EBFUL)
			&& ExpectUnsigned(decoder, CfsNumeric::Version, 1)
			&& ExpectEndStructure(decoder)
			&& ExpectBeginConcept(decoder, CfsConcept::Installation)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, 0)
			&& ExpectEndStructure(decoder)
			&& ExpectFirmwareVersion(decoder, meta.Firmware)
			&& ExpectHardwareDescriptor(decoder, defaultHw)
			&& ExpectBeginConcept(decoder, CfsConcept::Odometer)
			&& ExpectBeginConcept(decoder, CfsConcept::Boot)
			&& ExpectUnsigned(decoder, CfsNumeric::Counter, 0)
			&& ExpectEndStructure(decoder)
			&& ExpectUnsigned(decoder, CfsNumeric::DurationSeconds, 0)
			&& ExpectEndStructure(decoder)
			&& decoder.Next(end) == CfsResult::End;
	}

	bool TestComposedExtensions()
	{
		struct ButtonExtra
		{
			struct ButtonSection { uint32_t Presses; };
			ButtonSection Button;
		};
		struct DriverExtra
		{
			struct DriverSection { uint16_t TempCentiK; };
			DriverSection Driver;
		};

		namespace CfsSchema = Inertia::Components::CompactFieldStream::Schema;
		using ButtonField = CfsSchema::Structure<
			ButtonExtra, ButtonExtra::ButtonSection, &ButtonExtra::Button,
			static_cast<uint64_t>(CfsConcept::Button),
			CfsSchema::Scalar<ButtonExtra::ButtonSection, uint32_t, &ButtonExtra::ButtonSection::Presses,
				static_cast<uint8_t>(CfsNumeric::Counter)>>;
		using DriverField = CfsSchema::Structure<
			DriverExtra, DriverExtra::DriverSection, &DriverExtra::Driver,
			static_cast<uint64_t>(CfsConcept::Driver),
			CfsSchema::Scalar<DriverExtra::DriverSection, uint16_t, &DriverExtra::DriverSection::TempCentiK,
				static_cast<uint8_t>(CfsNumeric::TemperatureCentiKelvin)>>;

		using ComposedReport = OdoLight::InstallationReport::Compose<
			OdoLight::InstallationReport::Section<ButtonExtra, ButtonField>,
			OdoLight::InstallationReport::Section<DriverExtra, DriverField>>;

		OdoLight::InstallationReport::Metadata meta{};
		meta.Firmware = { 1, 2, 0 };
		OdoLight::InstallationReport::Odometry odo{};
		odo.BootCounter = 3;
		odo.UpTimeSeconds = 500;
		const ButtonExtra odoExtra{ { 17 } };
		const DriverExtra reportExtra{ { 31155 } };

		uint8_t buffer[128];
		size_t size = 0;
		if (!ComposedReport::BuildReport(buffer, sizeof(buffer), size, meta, odo, odoExtra, reportExtra)) return false;

		const OdoLight::HardwareDescriptor defaultHw{};
		CfsDecoder decoder(buffer, size);
		uint64_t version = 0;
		CfsEntry end{};
		return decoder.ReadVersion(version) == CfsResult::Success && version == 1
			&& ExpectBeginConcept(decoder, CfsConcept::Id)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, 0x7F3D5EBFUL)
			&& ExpectUnsigned(decoder, CfsNumeric::Version, 1)
			&& ExpectEndStructure(decoder)
			&& ExpectBeginConcept(decoder, CfsConcept::Installation)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, 0)
			&& ExpectEndStructure(decoder)
			&& ExpectFirmwareVersion(decoder, meta.Firmware)
			&& ExpectHardwareDescriptor(decoder, defaultHw)
			&& ExpectBeginConcept(decoder, CfsConcept::Odometer)
			&& ExpectBeginConcept(decoder, CfsConcept::Boot)
			&& ExpectUnsigned(decoder, CfsNumeric::Counter, 3)
			&& ExpectEndStructure(decoder)
			&& ExpectUnsigned(decoder, CfsNumeric::DurationSeconds, 500)
			&& ExpectBeginConcept(decoder, CfsConcept::Button)
			&& ExpectUnsigned(decoder, CfsNumeric::Counter, 17)
			&& ExpectEndStructure(decoder)
			&& ExpectEndStructure(decoder)
			&& ExpectBeginConcept(decoder, CfsConcept::Driver)
			&& ExpectUnsigned(decoder, CfsNumeric::TemperatureCentiKelvin, 31155)
			&& ExpectEndStructure(decoder)
			&& decoder.Next(end) == CfsResult::End;
	}

	bool TestExtendedController()
	{
		struct BleControllerExtra
		{
			struct BleSection
			{
				uint8_t Mac[6];
			};
			BleSection Ble;
		};

		struct MacCodec
		{
			static Inertia::Components::CompactFieldStream::Schema::Result Write(
				Inertia::Components::CompactFieldStream::Encoder& encoder,
				const uint8_t (&mac)[6])
			{
				return Inertia::Components::CompactFieldStream::Schema::FromCodec(
					encoder.WriteByteArray(mac, sizeof(mac)));
			}
		};

		namespace CfsSchema = Inertia::Components::CompactFieldStream::Schema;
		using BleField = CfsSchema::Structure<
			BleControllerExtra, BleControllerExtra::BleSection, &BleControllerExtra::Ble,
			static_cast<uint64_t>(CfsConcept::Ble),
			CfsSchema::Custom<BleControllerExtra::BleSection, uint8_t[6], &BleControllerExtra::BleSection::Mac, MacCodec>>;

		using BleReport = OdoLight::InstallationReport::ExtendedController<BleControllerExtra, BleField>;

		OdoLight::InstallationReport::Metadata meta{};
		meta.Firmware = { 1, 3, 4 };
		meta.Control = OdoLight::ControlFlags::Manual | OdoLight::ControlFlags::Ble;
		OdoLight::InstallationReport::Odometry odo{};
		odo.BootCounter = 2;
		odo.UpTimeSeconds = 120;
		const BleControllerExtra ctrlExtra{ { { 0xAA, 0xBB, 0xCC, 0xDD, 0xEE, 0xFF } } };

		uint8_t buffer[128];
		size_t size = 0;
		if (!BleReport::BuildReport(buffer, sizeof(buffer), size, meta, odo, ctrlExtra)) return false;

		const OdoLight::HardwareDescriptor defaultHw{};
		CfsDecoder decoder(buffer, size);
		uint64_t version = 0;
		CfsEntry macEntry{};
		CfsEntry end{};
		const bool extendedOk = decoder.ReadVersion(version) == CfsResult::Success && version == 1
			&& ExpectBeginConcept(decoder, CfsConcept::Id)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, 0x7F3D5EBFUL)
			&& ExpectUnsigned(decoder, CfsNumeric::Version, 1)
			&& ExpectEndStructure(decoder)
			&& ExpectBeginConcept(decoder, CfsConcept::Installation)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, 0)
			&& ExpectEndStructure(decoder)
			&& ExpectFirmwareVersion(decoder, meta.Firmware)
			&& ExpectHardwareDescriptor(decoder, defaultHw)
			&& ExpectBeginConcept(decoder, CfsConcept::Controller)
			&& ExpectUnsigned(decoder, CfsNumeric::Flags, OdoLight::ToMask(meta.Control))
			&& ExpectBeginConcept(decoder, CfsConcept::Ble)
			&& decoder.Next(macEntry) == CfsResult::Success
			&& macEntry.Type == CfsEntryType::Bytes
			&& macEntry.Code == static_cast<uint8_t>(CfsNumeric::ByteArray)
			&& macEntry.Size == 6
			&& macEntry.Data != nullptr
			&& memcmp(macEntry.Data, ctrlExtra.Ble.Mac, 6) == 0
			&& ExpectEndStructure(decoder)
			&& ExpectEndStructure(decoder)
			&& ExpectBeginConcept(decoder, CfsConcept::Odometer)
			&& ExpectBeginConcept(decoder, CfsConcept::Boot)
			&& ExpectUnsigned(decoder, CfsNumeric::Counter, 2)
			&& ExpectEndStructure(decoder)
			&& ExpectUnsigned(decoder, CfsNumeric::DurationSeconds, 120)
			&& ExpectEndStructure(decoder)
			&& decoder.Next(end) == CfsResult::End;
		if (!extendedOk) return false;

		// Compose with ControllerSection and ControlFlags::None omits Flags while keeping Controller { Ble { ... } }
		using ComposedCtrlOnly = OdoLight::InstallationReport::Compose<
			OdoLight::InstallationReport::EmptySection,
			OdoLight::InstallationReport::EmptySection,
			OdoLight::InstallationReport::Section<BleControllerExtra, BleField>>;

		meta.Control = OdoLight::ControlFlags::None;
		const OdoLight::InstallationReport::EmptySection::EmptyValue empty{};
		size = 0;
		if (!ComposedCtrlOnly::BuildReport(buffer, sizeof(buffer), size, meta, odo, empty, empty, ctrlExtra))
		{
			return false;
		}

		CfsDecoder decoder2(buffer, size);
		version = 0;
		macEntry = CfsEntry{};
		end = CfsEntry{};
		return decoder2.ReadVersion(version) == CfsResult::Success && version == 1
			&& ExpectBeginConcept(decoder2, CfsConcept::Id)
			&& ExpectUnsigned(decoder2, CfsNumeric::Code, 0x7F3D5EBFUL)
			&& ExpectUnsigned(decoder2, CfsNumeric::Version, 1)
			&& ExpectEndStructure(decoder2)
			&& ExpectBeginConcept(decoder2, CfsConcept::Installation)
			&& ExpectUnsigned(decoder2, CfsNumeric::Code, 0)
			&& ExpectEndStructure(decoder2)
			&& ExpectFirmwareVersion(decoder2, meta.Firmware)
			&& ExpectHardwareDescriptor(decoder2, defaultHw)
			&& ExpectBeginConcept(decoder2, CfsConcept::Controller)
			&& ExpectBeginConcept(decoder2, CfsConcept::Ble)
			&& decoder2.Next(macEntry) == CfsResult::Success
			&& macEntry.Type == CfsEntryType::Bytes
			&& macEntry.Code == static_cast<uint8_t>(CfsNumeric::ByteArray)
			&& macEntry.Size == 6
			&& macEntry.Data != nullptr
			&& memcmp(macEntry.Data, ctrlExtra.Ble.Mac, 6) == 0
			&& ExpectEndStructure(decoder2)
			&& ExpectEndStructure(decoder2)
			&& ExpectBeginConcept(decoder2, CfsConcept::Odometer)
			&& ExpectBeginConcept(decoder2, CfsConcept::Boot)
			&& ExpectUnsigned(decoder2, CfsNumeric::Counter, 2)
			&& ExpectEndStructure(decoder2)
			&& ExpectUnsigned(decoder2, CfsNumeric::DurationSeconds, 120)
			&& ExpectEndStructure(decoder2)
			&& decoder2.Next(end) == CfsResult::End;
	}

	bool TestLightModeDurationFields()
	{
		if (OdoLight::IsEmitting(OdoLight::LightModeEnum::Unknown)
			|| OdoLight::IsEmitting(OdoLight::LightModeEnum::Off)
			|| OdoLight::IsEmitting(OdoLight::LightModeEnum::Standby)
			|| !OdoLight::IsEmitting(OdoLight::LightModeEnum::On)
			|| !OdoLight::IsEmitting(OdoLight::LightModeEnum::White)
			|| !OdoLight::IsEmitting(OdoLight::LightModeEnum::ColorDim)
			|| !OdoLight::IsEmitting(OdoLight::LightModeEnum::Fireplace))
		{
			return false;
		}

		struct MultiModeExtra
		{
			struct LightSection
			{
				uint64_t OffSeconds;
				uint64_t ColorDimSeconds;
				uint64_t FireplaceSeconds;
			};

			LightSection Light;
		};

		namespace CfsSchema = Inertia::Components::CompactFieldStream::Schema;
		using LightMode = OdoLight::LightModeEnum;
		using LightField = CfsSchema::Structure<
			MultiModeExtra, MultiModeExtra::LightSection, &MultiModeExtra::Light,
			static_cast<uint64_t>(CfsConcept::Light),
			OdoLight::InstallationReport::LightModeDurationField<MultiModeExtra::LightSection, LightMode::Off, &MultiModeExtra::LightSection::OffSeconds>,
			OdoLight::InstallationReport::LightModeDurationField<MultiModeExtra::LightSection, LightMode::ColorDim, &MultiModeExtra::LightSection::ColorDimSeconds>,
			OdoLight::InstallationReport::LightModeDurationField<MultiModeExtra::LightSection, LightMode::Fireplace, &MultiModeExtra::LightSection::FireplaceSeconds>>;

		using MultiModeReport = OdoLight::InstallationReport::ExtendedOdometry<MultiModeExtra, LightField>;

		OdoLight::InstallationReport::Metadata meta{};
		meta.Firmware = { 1, 4, 0 };
		OdoLight::InstallationReport::Odometry odo{};
		odo.BootCounter = 5;
		odo.UpTimeSeconds = 1000;
		const MultiModeExtra extra{ { 600, 250, 150 } };

		uint8_t buffer[128];
		size_t size = 0;
		if (!MultiModeReport::BuildReport(buffer, sizeof(buffer), size, meta, odo, extra)) return false;

		const OdoLight::HardwareDescriptor defaultHw{};
		CfsDecoder decoder(buffer, size);
		uint64_t version = 0;
		CfsEntry end{};
		return decoder.ReadVersion(version) == CfsResult::Success && version == 1
			&& ExpectBeginConcept(decoder, CfsConcept::Id)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, 0x7F3D5EBFUL)
			&& ExpectUnsigned(decoder, CfsNumeric::Version, 1)
			&& ExpectEndStructure(decoder)
			&& ExpectBeginConcept(decoder, CfsConcept::Installation)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, 0)
			&& ExpectEndStructure(decoder)
			&& ExpectFirmwareVersion(decoder, meta.Firmware)
			&& ExpectHardwareDescriptor(decoder, defaultHw)
			&& ExpectBeginConcept(decoder, CfsConcept::Odometer)
			&& ExpectBeginConcept(decoder, CfsConcept::Boot)
			&& ExpectUnsigned(decoder, CfsNumeric::Counter, 5)
			&& ExpectEndStructure(decoder)
			&& ExpectUnsigned(decoder, CfsNumeric::DurationSeconds, 1000)
			&& ExpectBeginConcept(decoder, CfsConcept::Light)
			&& ExpectBeginConcept(decoder, CfsConcept::Mode)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, OdoLight::ToCode(LightMode::Off))
			&& ExpectUnsigned(decoder, CfsNumeric::DurationSeconds, 600)
			&& ExpectEndStructure(decoder)
			&& ExpectBeginConcept(decoder, CfsConcept::Mode)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, OdoLight::ToCode(LightMode::ColorDim))
			&& ExpectUnsigned(decoder, CfsNumeric::DurationSeconds, 250)
			&& ExpectEndStructure(decoder)
			&& ExpectBeginConcept(decoder, CfsConcept::Mode)
			&& ExpectUnsigned(decoder, CfsNumeric::Code, OdoLight::ToCode(LightMode::Fireplace))
			&& ExpectUnsigned(decoder, CfsNumeric::DurationSeconds, 150)
			&& ExpectEndStructure(decoder)
			&& ExpectEndStructure(decoder)
			&& ExpectEndStructure(decoder)
			&& decoder.Next(end) == CfsResult::End;
	}
}

void setup()
{
	Serial.begin(115200);
	const bool pass = TestBuildAndDecodeFullReport() && TestBufferTooSmallFailsCleanly()
		&& TestMissingFirmwareVersionFails() && TestExtendedOdometryReport() && TestInvalidDocumentId()
		&& TestBootErrorReport() && TestMaximumPayload()
		&& TestDefaultMetadataOmitsEmptyFlags() && TestComposedExtensions()
		&& TestExtendedController() && TestLightModeDurationFields();
	Serial.println(pass ? F("RESULT: PASS") : F("RESULT: FAIL"));
	Serial.flush();
}

void loop() {}
