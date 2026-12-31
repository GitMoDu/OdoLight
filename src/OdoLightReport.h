#ifndef _ODOLIGHT_REPORT_h_
#define _ODOLIGHT_REPORT_h_

#include <InertiaModel.h>
#include "OdoLightMetadata.h"
#include "OdoLightReportCommon.h"

namespace OdoLight
{
	/**
	 * Specification & Template Helper for building a transport-agnostic, self-contained
	 * OdoLight Installation Report using CompactFieldStream (CFS) v1 encoding.
	 *
	 * Schema v1 (Id.Code = 0x7F3D5EBF, CRC32("OdoLight")):
	 * - Id           { Code, Version = 1 }
	 * - Installation { Code, Text? }
	 * - Firmware     { VersionMajor, VersionMinor, VersionPatch } (required, non-zero)
	 * - Hardware     { ByteArray(3) }               (always emitted: Fixture, Dimmable, MultiEmitter, Place, Layout, Color)
	 * - Controller   { Flags?, ... }                (optional root sibling; emitted when ControlFlags != None or controller extension present)
	 * - Sensor       { Flags }                      (optional root sibling; emitted when SensorFlags != None)
	 * - Odometer     { Boot { Counter }, DurationSeconds, DateYMD?, ... } (extensible inside Odometer)
	 * - ...          optional installation-specific structures at report root
	 *
	 * Extension points (reusing `CompactFieldStream::Schema::Fields`):
	 * - `InstallationReport::ExtendedOdometry<OdoExtra, Members...>`      (adds fields inside `Odometer { ... }`)
	 * - `InstallationReport::ExtendedController<CtrlExtra, Members...>`   (adds fields inside `Controller { Flags?, ... }`)
	 * - `InstallationReport::Extended<ReportExtra, Members...>`           (adds fields at report root)
	 * - `InstallationReport::Compose<OdoSection, ReportSection, CtrlSection = EmptySection>` (combines sections)
	 */
	struct InstallationReport
	{
		using CfsEncoder = Inertia::Components::CompactFieldStream::Encoder;
		using CfsResult = Inertia::Components::CompactFieldStream::ResultEnum;
		using CfsConcept = Inertia::Components::CompactFieldStream::Vocabulary::ConceptEnum;
		using CfsNumeric = Inertia::Components::CompactFieldStream::Vocabulary::NumericEnum;
		using FirmwareVersion = Inertia::Components::CompactFieldStream::Documents::ErrorReport::FirmwareVersionStruct;
		template<typename... Members>
		using CfsFields = Inertia::Components::CompactFieldStream::Schema::Fields<Members...>;
		static constexpr uint16_t SchemaVersion = 1;

		struct Metadata
		{
			uint32_t DocumentId = 0x7F3D5EBFUL; // CRC32("OdoLight") = 2134728383
			uint32_t InstallationId = 0;
			const char* InstallationName = "";
			FirmwareVersion Firmware{};
			LampFixtureEnum Fixture = LampFixtureEnum::Unknown;
			bool Dimmable = false;
			bool MultiEmitter = false;
			PlaceContextEnum Place = PlaceContextEnum::Unknown;
			LampLayoutEnum Layout = LampLayoutEnum::Unknown;
			ColorCapabilityEnum Color = ColorCapabilityEnum::Unknown;
			ControlFlags Control = ControlFlags::None;
			SensorFlags Sensors = SensorFlags::None;
		};

		struct Odometry
		{
			uint64_t BootCounter = 0;
			uint64_t UpTimeSeconds = 0;
			uint16_t StartYear = 0;
			uint8_t StartMonth = 0;
			uint8_t StartDay = 0;
		};

		template<typename ExtraType, typename... ExtraMembers>
		struct Section
		{
			using ValueType = ExtraType;
			using FieldsType = CfsFields<ExtraMembers...>;
			static constexpr bool HasFields = sizeof...(ExtraMembers) > 0;

			static bool Write(CfsEncoder& encoder, const ExtraType& value)
			{
				return FieldsType::Write(encoder, value).IsSuccess();
			}
		};

		struct EmptySection
		{
			struct EmptyValue {};
			using ValueType = EmptyValue;
			using FieldsType = CfsFields<>;
			static constexpr bool HasFields = false;

			static bool Write(CfsEncoder&, const EmptyValue&)
			{
				return true;
			}
		};

		/**
		 * Reusable schema field helper that writes a `Mode { Code, DurationSeconds }` entry
		 * inside a `Light { ... }` structure using the shared `OdoLight::LightModeEnum` vocabulary.
		 */
		template<typename OwnerType, LightModeEnum Mode, uint64_t OwnerType::*DurationMember>
		struct LightModeDurationField
		{
			static Inertia::Components::CompactFieldStream::Schema::Result Write(
				CfsEncoder& encoder, const OwnerType& value)
			{
				CfsResult result = encoder.BeginStructure(CfsConcept::Mode);
				if (result == CfsResult::Success)
				{
					result = encoder.WriteUnsigned(CfsNumeric::Code, ToCode(Mode));
				}
				if (result == CfsResult::Success)
				{
					result = encoder.WriteUnsigned(CfsNumeric::DurationSeconds, value.*DurationMember);
				}
				if (result == CfsResult::Success)
				{
					result = encoder.EndStructure();
				}
				return Inertia::Components::CompactFieldStream::Schema::FromCodec(result);
			}
		};

		template<
			typename OdometrySection = EmptySection,
			typename ReportSection = EmptySection,
			typename ControllerSection = EmptySection>
		static bool BuildSections(
			uint8_t* buffer,
			const size_t capacity,
			size_t& outSize,
			const Metadata& meta,
			const Odometry& odo,
			const typename OdometrySection::ValueType& odometryExtra,
			const typename ReportSection::ValueType& reportExtra,
			const typename ControllerSection::ValueType& controllerExtra)
		{
			outSize = 0;
			if (meta.DocumentId == 0 || meta.Firmware.IsEmpty()) return false;
			CfsEncoder encoder(buffer, capacity);
			if (!ReportDetail::WriteIdentity(encoder, meta.DocumentId, SchemaVersion,
				meta.InstallationId, meta.InstallationName))
			{
				return false;
			}
			if (!ReportDetail::WriteFirmware(encoder, meta.Firmware)) return false;

			// 3. Hardware Self-Description: 3-byte packed physical descriptor + optional Control/Sensor structures
			HardwareDescriptor hardware{};
			hardware.Fixture = meta.Fixture;
			hardware.Dimmable = meta.Dimmable;
			hardware.MultiEmitter = meta.MultiEmitter;
			hardware.Place = meta.Place;
			hardware.Layout = meta.Layout;
			hardware.Color = meta.Color;
			if (!ReportDetail::WriteHardware(encoder, hardware)) return false;

			if (HasAny(meta.Control) || ControllerSection::HasFields)
			{
				if (encoder.BeginStructure(CfsConcept::Controller) != CfsResult::Success) return false;
				if (HasAny(meta.Control)
					&& encoder.WriteUnsigned(CfsNumeric::Flags, ToMask(meta.Control)) != CfsResult::Success)
				{
					return false;
				}
				if (ControllerSection::HasFields && !ControllerSection::Write(encoder, controllerExtra))
				{
					return false;
				}
				if (encoder.EndStructure() != CfsResult::Success) return false;
			}
			if (HasAny(meta.Sensors)
				&& !ReportDetail::WriteFlagsStructure(encoder, CfsConcept::Sensor, ToMask(meta.Sensors)))
			{
				return false;
			}

			// 4. Odometry snapshot (universal base + optional installation-specific odometry fields)
			if (!ReportDetail::BeginBaseOdometry(encoder, odo.BootCounter, odo.UpTimeSeconds,
				odo.StartYear, odo.StartMonth, odo.StartDay))
			{
				return false;
			}
			if (OdometrySection::HasFields && !OdometrySection::Write(encoder, odometryExtra)) return false;
			if (encoder.EndStructure() != CfsResult::Success) return false;

			if (ReportSection::HasFields && !ReportSection::Write(encoder, reportExtra)) return false;

			if (encoder.Finish() != CfsResult::Success) return false;

			outSize = encoder.GetSize();
			return true;
		}

		static bool BuildReport(
			uint8_t* buffer,
			const size_t capacity,
			size_t& outSize,
			const Metadata& meta,
			const Odometry& odo)
		{
			const EmptySection::EmptyValue empty{};
			return BuildSections<>(buffer, capacity, outSize, meta, odo, empty, empty, empty);
		}

		template<typename OdometrySection, typename ReportSection, typename ControllerSection = EmptySection>
		struct Compose
		{
			using OdometryFields = typename OdometrySection::FieldsType;
			using ReportFields = typename ReportSection::FieldsType;
			using ControllerFields = typename ControllerSection::FieldsType;

			static bool BuildReport(
				uint8_t* buffer,
				const size_t capacity,
				size_t& outSize,
				const Metadata& meta,
				const Odometry& odo,
				const typename OdometrySection::ValueType& odometryExtra,
				const typename ReportSection::ValueType& reportExtra)
			{
				const EmptySection::EmptyValue emptyController{};
				return BuildSections<OdometrySection, ReportSection, EmptySection>(
					buffer, capacity, outSize, meta, odo,
					odometryExtra, reportExtra, emptyController);
			}

			static bool BuildReport(
				uint8_t* buffer,
				const size_t capacity,
				size_t& outSize,
				const Metadata& meta,
				const Odometry& odo,
				const typename OdometrySection::ValueType& odometryExtra,
				const typename ReportSection::ValueType& reportExtra,
				const typename ControllerSection::ValueType& controllerExtra)
			{
				return BuildSections<OdometrySection, ReportSection, ControllerSection>(
					buffer, capacity, outSize, meta, odo,
					odometryExtra, reportExtra, controllerExtra);
			}
		};

		template<typename ExtraType, typename... ExtraMembers>
		struct ExtendedOdometry
		{
			using OdometrySection = Section<ExtraType, ExtraMembers...>;
			using OdometryFields = typename OdometrySection::FieldsType;

			static bool BuildReport(
				uint8_t* buffer,
				const size_t capacity,
				size_t& outSize,
				const Metadata& meta,
				const Odometry& odo,
				const ExtraType& odometryExtra)
			{
				const EmptySection::EmptyValue empty{};
				return BuildSections<OdometrySection, EmptySection, EmptySection>(
					buffer, capacity, outSize, meta, odo,
					odometryExtra, empty, empty);
			}
		};

		template<typename ExtraType, typename... ExtraMembers>
		struct ExtendedController
		{
			using ControllerSection = Section<ExtraType, ExtraMembers...>;
			using ControllerFields = typename ControllerSection::FieldsType;

			static bool BuildReport(
				uint8_t* buffer,
				const size_t capacity,
				size_t& outSize,
				const Metadata& meta,
				const Odometry& odo,
				const ExtraType& controllerExtra)
			{
				const EmptySection::EmptyValue empty{};
				return BuildSections<EmptySection, EmptySection, ControllerSection>(
					buffer, capacity, outSize, meta, odo,
					empty, empty, controllerExtra);
			}
		};

		template<typename ExtraType, typename... ExtraMembers>
		struct Extended
		{
			using ReportSection = Section<ExtraType, ExtraMembers...>;
			using ExtraFields = typename ReportSection::FieldsType;

			static bool BuildReport(
				uint8_t* buffer,
				const size_t capacity,
				size_t& outSize,
				const Metadata& meta,
				const Odometry& odo,
				const ExtraType& extra)
			{
				const EmptySection::EmptyValue empty{};
				return BuildSections<EmptySection, ReportSection, EmptySection>(
					buffer, capacity, outSize, meta, odo,
					empty, extra, empty);
			}
		};
	};
}

#endif
