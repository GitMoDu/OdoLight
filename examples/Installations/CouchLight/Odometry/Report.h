#ifndef _COUCH_LIGHT_ODOMETRY_REPORT_h_
#define _COUCH_LIGHT_ODOMETRY_REPORT_h_

#include <OdoLight.h>
#include "Model.h"

namespace CouchLight
{
	namespace Odometry
	{
		struct Report
		{
			static constexpr uint16_t MaxPayloadBytes = 192;

			struct ExtraMetrics
			{
				struct LightSection
				{
					uint64_t OffSeconds;
					uint64_t ColoredDimSeconds;
					uint64_t ColoredBrightSeconds;
					uint64_t WhiteLightingSeconds;
					uint64_t FireplaceSeconds;
				};
				struct ButtonSection
				{
					uint64_t ButtonPressCount;
				};

				LightSection Light;
				ButtonSection Button;
			};

			using CfsConcept = OdoLight::InstallationReport::CfsConcept;
			using CfsNumeric = OdoLight::InstallationReport::CfsNumeric;
			using Encoder = OdoLight::InstallationReport::CfsEncoder;

			template<uint8_t ModeCode, uint64_t ExtraMetrics::LightSection::*DurationMember>
			struct ModeDurationField
			{
				static Inertia::Components::CompactFieldStream::Schema::Result Write(
					Encoder& encoder, const ExtraMetrics::LightSection& value)
				{
					using ResultEnum = OdoLight::InstallationReport::CfsResult;
					ResultEnum result = encoder.WriteMeta(
						Inertia::Components::CompactFieldStream::MetaEnum::StructureBeginId,
						static_cast<uint64_t>(CfsConcept::Mode));
					if (result == ResultEnum::Success)
					{
						result = encoder.WriteUnsigned(CfsNumeric::Code, ModeCode);
					}
					if (result == ResultEnum::Success)
					{
						result = encoder.WriteUnsigned(CfsNumeric::DurationSeconds, value.*DurationMember);
					}
					if (result == ResultEnum::Success)
					{
						result = encoder.WriteMeta(Inertia::Components::CompactFieldStream::MetaEnum::StructureEnd);
					}
					return Inertia::Components::CompactFieldStream::Schema::FromCodec(result);
				}
			};

			using LightField = Inertia::Components::CompactFieldStream::Schema::Structure<
				ExtraMetrics,
				ExtraMetrics::LightSection,
				&ExtraMetrics::Light,
				static_cast<uint64_t>(CfsConcept::Light),
				ModeDurationField<static_cast<uint8_t>(CouchLight::LightStateEnum::Off), &ExtraMetrics::LightSection::OffSeconds>,
				ModeDurationField<static_cast<uint8_t>(CouchLight::LightStateEnum::ColoredDim), &ExtraMetrics::LightSection::ColoredDimSeconds>,
				ModeDurationField<static_cast<uint8_t>(CouchLight::LightStateEnum::ColoredBright), &ExtraMetrics::LightSection::ColoredBrightSeconds>,
				ModeDurationField<static_cast<uint8_t>(CouchLight::LightStateEnum::WhiteLighting), &ExtraMetrics::LightSection::WhiteLightingSeconds>,
				ModeDurationField<static_cast<uint8_t>(CouchLight::LightStateEnum::Fireplace), &ExtraMetrics::LightSection::FireplaceSeconds>>;

			using ButtonField = Inertia::Components::CompactFieldStream::Schema::Structure<
				ExtraMetrics,
				ExtraMetrics::ButtonSection,
				&ExtraMetrics::Button,
				static_cast<uint64_t>(CfsConcept::Button),
				Inertia::Components::CompactFieldStream::Schema::Scalar<
					ExtraMetrics::ButtonSection,
					uint64_t,
					&ExtraMetrics::ButtonSection::ButtonPressCount,
					static_cast<uint8_t>(CfsNumeric::Counter)>>;

			using ExtendedReport = OdoLight::InstallationReport::ExtendedOdometry<
				ExtraMetrics, LightField, ButtonField>;

			static bool Build(uint8_t* buffer, const size_t capacity, size_t& outSize, const Record& record)
			{
				OdoLight::InstallationReport::Metadata meta{};
				meta.InstallationId = Device::Installation::Id;
				meta.InstallationName = Device::Installation::Name;
				meta.Firmware = Device::Version::Firmware;
				meta.Fixture = Device::Installation::Fixture;
				meta.Dimmable = Device::Installation::Dimmable;
				meta.MultiEmitter = Device::Installation::MultiEmitter;
				meta.Place = Device::Installation::Place;
				meta.Layout = Device::Installation::Layout;
				meta.Color = Device::Installation::Color;
				meta.Control = Device::Installation::Control;
				meta.Sensors = Device::Installation::Sensors;

				OdoLight::InstallationReport::Odometry odo{};
				odo.BootCounter = record.Base.BootCounter;
				odo.UpTimeSeconds = record.Base.UpTimeSeconds;
				odo.StartYear = record.Base.OdometryStartDate.Year;
				odo.StartMonth = record.Base.OdometryStartDate.Month;
				odo.StartDay = record.Base.OdometryStartDate.Day;

				const ExtraMetrics extra{
					{
						record.Installation.OffSeconds,
						record.Installation.ColoredDimSeconds,
						record.Installation.ColoredBrightSeconds,
						record.Installation.WhiteLightingSeconds,
						record.Installation.FireplaceSeconds
					},
					{ record.Installation.ButtonPressCount }
				};

				return ExtendedReport::BuildReport(buffer, capacity, outSize, meta, odo, extra);
			}
		};
	}
}

#endif
