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
	 * - Hardware     { ByteArray(3) }               (always emitted: Fixture, Dimmable, MultiEmitter, Place, Layout, Color)
	 * - Controller   { Flags?, ... }                (optional root sibling; emitted when ControlFlags != 0 or controller extension present)
	 * - Sensor       { Flags }                      (optional root sibling; emitted when SensorFlags != 0)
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
		template<typename... Members>
		using CfsFields = Inertia::Components::CompactFieldStream::Schema::Fields<Members...>;
		static constexpr uint16_t SchemaVersion = 1;

		struct Metadata
		{
			uint32_t DocumentId = 0x7F3D5EBFUL; // CRC32("OdoLight") = 2134728383
			uint32_t InstallationId = 0;
			const char* InstallationName = "";
			LampFixtureEnum Fixture = LampFixtureEnum::Unknown;
			bool Dimmable = false;
			bool MultiEmitter = false;
			PlaceContextEnum Place = PlaceContextEnum::Unknown;
			LampLayoutEnum Layout = LampLayoutEnum::Unknown;
			ColorCapabilityEnum Color = ColorCapabilityEnum::Unknown;
			uint8_t Control = ControlFlags::None;
			uint8_t Sensors = SensorFlags::None;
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
			using Fields = CfsFields<ExtraMembers...>;
			static constexpr bool HasFields = sizeof...(ExtraMembers) > 0;

			static bool WriteThunk(CfsEncoder& encoder, const void* context)
			{
				return Fields::Write(encoder, *static_cast<const ExtraType*>(context)).IsSuccess();
			}
		};

		struct EmptySection
		{
			struct EmptyValue {};
			using ValueType = EmptyValue;
			using Fields = CfsFields<>;
			static constexpr bool HasFields = false;

			static bool WriteThunk(CfsEncoder&, const void*)
			{
				return true;
			}
		};

		using WriterCallback = bool (*)(CfsEncoder&, const void*);

		static bool WriteFlagsStructure(CfsEncoder& encoder, const CfsConcept concept, const uint64_t flags)
		{
			return encoder.BeginStructure(concept) == CfsResult::Success
				&& encoder.WriteUnsigned(CfsNumeric::Flags, flags) == CfsResult::Success
				&& encoder.EndStructure() == CfsResult::Success;
		}

		static bool BuildCustom(
			uint8_t* buffer,
			size_t capacity,
			size_t& outSize,
			const Metadata& meta,
			const Odometry& odo,
			WriterCallback odometryWriter = nullptr,
			const void* odometryContext = nullptr,
			WriterCallback reportWriter = nullptr,
			const void* reportContext = nullptr,
			WriterCallback controllerWriter = nullptr,
			const void* controllerContext = nullptr)
		{
			outSize = 0;
			if (meta.DocumentId == 0) return false;
			CfsEncoder encoder(buffer, capacity);
			if (!ReportDetail::WriteIdentity(encoder, meta.DocumentId, SchemaVersion,
				meta.InstallationId, meta.InstallationName)) return false;

			// 3. Hardware Self-Description: 3-byte packed physical descriptor + optional Control/Sensor structures
			HardwareDescriptor hardware{};
			hardware.Fixture = meta.Fixture;
			hardware.Dimmable = meta.Dimmable;
			hardware.MultiEmitter = meta.MultiEmitter;
			hardware.Place = meta.Place;
			hardware.Layout = meta.Layout;
			hardware.Color = meta.Color;
			uint8_t packedHardware[HardwareDescriptor::PackedSize]{};
			hardware.Pack(packedHardware);

			if (encoder.BeginStructure(CfsConcept::Hardware) != CfsResult::Success) return false;
			if (encoder.WriteByteArray(packedHardware, HardwareDescriptor::PackedSize) != CfsResult::Success) return false;
			if (encoder.EndStructure() != CfsResult::Success) return false;

			if (meta.Control != ControlFlags::None || controllerWriter != nullptr)
			{
				if (encoder.BeginStructure(CfsConcept::Controller) != CfsResult::Success) return false;
				if (meta.Control != ControlFlags::None
					&& encoder.WriteUnsigned(CfsNumeric::Flags, meta.Control) != CfsResult::Success)
				{
					return false;
				}
				if (controllerWriter != nullptr && !controllerWriter(encoder, controllerContext))
				{
					return false;
				}
				if (encoder.EndStructure() != CfsResult::Success) return false;
			}
			if (meta.Sensors != SensorFlags::None
				&& !WriteFlagsStructure(encoder, CfsConcept::Sensor, meta.Sensors))
			{
				return false;
			}

			// 4. Odometry snapshot (universal base + optional installation-specific odometry fields)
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
			if (odometryWriter != nullptr && !odometryWriter(encoder, odometryContext)) return false;
			if (encoder.EndStructure() != CfsResult::Success) return false;

			if (reportWriter != nullptr && !reportWriter(encoder, reportContext)) return false;

			if (encoder.Finish() != CfsResult::Success) return false;

			outSize = encoder.GetSize();
			return true;
		}

		static bool BuildReport(
			uint8_t* buffer,
			size_t capacity,
			size_t& outSize,
			const Metadata& meta,
			const Odometry& odo)
		{
			return BuildCustom(buffer, capacity, outSize, meta, odo);
		}

		template<typename OdometrySection, typename ReportSection, typename ControllerSection = EmptySection>
		struct Compose
		{
			using OdometryFields = typename OdometrySection::Fields;
			using ReportFields = typename ReportSection::Fields;
			using ControllerFields = typename ControllerSection::Fields;

			static bool BuildReport(
				uint8_t* buffer,
				size_t capacity,
				size_t& outSize,
				const Metadata& meta,
				const Odometry& odo,
				const typename OdometrySection::ValueType& odometryExtra,
				const typename ReportSection::ValueType& reportExtra)
			{
				return BuildCustom(
					buffer, capacity, outSize, meta, odo,
					OdometrySection::HasFields ? &OdometrySection::WriteThunk : nullptr,
					&odometryExtra,
					ReportSection::HasFields ? &ReportSection::WriteThunk : nullptr,
					&reportExtra);
			}

			static bool BuildReport(
				uint8_t* buffer,
				size_t capacity,
				size_t& outSize,
				const Metadata& meta,
				const Odometry& odo,
				const typename OdometrySection::ValueType& odometryExtra,
				const typename ReportSection::ValueType& reportExtra,
				const typename ControllerSection::ValueType& controllerExtra)
			{
				return BuildCustom(
					buffer, capacity, outSize, meta, odo,
					OdometrySection::HasFields ? &OdometrySection::WriteThunk : nullptr,
					&odometryExtra,
					ReportSection::HasFields ? &ReportSection::WriteThunk : nullptr,
					&reportExtra,
					ControllerSection::HasFields ? &ControllerSection::WriteThunk : nullptr,
					&controllerExtra);
			}
		};

		template<typename ExtraType, typename... ExtraMembers>
		struct ExtendedOdometry
		{
			using OdometrySection = Section<ExtraType, ExtraMembers...>;
			using OdometryFields = typename OdometrySection::Fields;

			static bool BuildReport(
				uint8_t* buffer,
				size_t capacity,
				size_t& outSize,
				const Metadata& meta,
				const Odometry& odo,
				const ExtraType& odometryExtra)
			{
				return BuildCustom(
					buffer, capacity, outSize, meta, odo,
					OdometrySection::HasFields ? &OdometrySection::WriteThunk : nullptr,
					&odometryExtra);
			}
		};

		template<typename ExtraType, typename... ExtraMembers>
		struct ExtendedController
		{
			using ControllerSection = Section<ExtraType, ExtraMembers...>;
			using ControllerFields = typename ControllerSection::Fields;

			static bool BuildReport(
				uint8_t* buffer,
				size_t capacity,
				size_t& outSize,
				const Metadata& meta,
				const Odometry& odo,
				const ExtraType& controllerExtra)
			{
				return BuildCustom(
					buffer, capacity, outSize, meta, odo,
					nullptr, nullptr,
					nullptr, nullptr,
					ControllerSection::HasFields ? &ControllerSection::WriteThunk : nullptr,
					&controllerExtra);
			}
		};

		template<typename ExtraType, typename... ExtraMembers>
		struct Extended
		{
			using ReportSection = Section<ExtraType, ExtraMembers...>;
			using ExtraFields = typename ReportSection::Fields;

			static bool BuildReport(
				uint8_t* buffer,
				size_t capacity,
				size_t& outSize,
				const Metadata& meta,
				const Odometry& odo,
				const ExtraType& extra)
			{
				return BuildCustom(
					buffer, capacity, outSize, meta, odo,
					nullptr, nullptr,
					ReportSection::HasFields ? &ReportSection::WriteThunk : nullptr,
					&extra);
			}
		};
	};
}

#endif
