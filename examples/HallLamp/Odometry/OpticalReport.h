#ifndef _HALL_LAMP_ODOMETRY_OPTICAL_REPORT_h_
#define _HALL_LAMP_ODOMETRY_OPTICAL_REPORT_h_

#include <HomeLight.h>
#include <InertiaModel.h>
#include <IntegerRay.h>
#include "Journal.h"

namespace HallLamp
{
	namespace Odometry
	{
		template<uint16_t BlobLeds, uint16_t MaxPayloadBytes, uint16_t GapLeds, uint8_t Lanes>
		class OpticalRayDrawer final : public IntegerRay::IRayDrawer
		{
			using SenderType = ::Inertia::Components::SmokeSignals::Optical::ParallelTransmitter<Lanes, MaxPayloadBytes>;
			using ErrorEnum = ::Inertia::Components::OpticalOutput::ErrorEnum;

			SenderType Sender;
			IntegerRay::color_t OnColor;
			IntegerRay::color_t LowColor;

		public:
			static constexpr uint8_t LaneCount = Lanes;
			static constexpr uint32_t RequiredLedCount = uint32_t(BlobLeds) * Lanes + uint32_t(GapLeds) * (Lanes - 1);

			explicit OpticalRayDrawer(
				const IntegerRay::color_t onColor = { 20, 20, 20 },
				const IntegerRay::color_t lowColor = { 5, 5, 5 })
				: OnColor(onColor), LowColor(lowColor) {}

			ErrorEnum Start(const uint8_t* payload, const uint16_t size)
			{
				if (Sender.IsActive()) { return Sender.Start(payload, size); }
				return Sender.Start(payload, size);
			}

			void Cancel() { Sender.Cancel(); }
			bool IsActive() const { return Sender.IsActive(); }
			ErrorEnum GetLastError() const { return Sender.GetLastError(); }

			bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t timestamp, const uint16_t) override
			{
				const uint16_t count = buffer.GetCount();
				if (Sender.IsActive())
				{
					if (count < RequiredLedCount) { Sender.Fail(ErrorEnum::BufferTooSmall); }
					else { Sender.Step(timestamp); }
				}

				const uint32_t stride = uint32_t(BlobLeds) + GapLeds;
				for (uint16_t index = 0; index < count; ++index)
				{
					IntegerRay::color_t color = IntegerRay::ColorModel::Internal::BLACK;
					if (Sender.IsActive() && index < RequiredLedCount && index % stride < BlobLeds)
					{
						const uint8_t lane = static_cast<uint8_t>(index / stride);
						color = Sender.IsHigh(lane) ? OnColor : LowColor;
					}
					buffer.Set(color, index);
				}
				return true;
			}
		};

		struct OpticalReport
		{
			using CfsEncoder = Inertia::Components::CompactFieldStream::Encoder;
			using CfsConcept = Inertia::Components::CompactFieldStream::CfsConcept;
			using CfsNumeric = Inertia::Components::CompactFieldStream::CfsNumeric;

			static constexpr uint16_t MaxPayloadBytes = 128;
			using Drawer = OpticalRayDrawer<Device::Optical::BlobLeds, MaxPayloadBytes,
				Device::Optical::GapLeds, Device::Optical::LaneCount>;

#if defined(ARDUINO_ARCH_AVR)
			__attribute__((noinline))
#endif
			static Inertia::Components::OpticalOutput::ErrorEnum Start(Drawer& drawer, const Record& record)
			{
				uint8_t payload[MaxPayloadBytes];
				CfsEncoder encoder(payload, MaxPayloadBytes);

				encoder.WriteVersion(1);

				// Installation identity structure
				encoder.BeginStructure(CfsConcept::Installation);
				encoder.WriteUnsigned(CfsNumeric::Flags, Device::Optical::InstallationId);
				encoder.WriteText(Device::Optical::Name);
				encoder.EndStructure();

				// Odometry base structure
				encoder.BeginStructure(CfsConcept::Odometer);
				encoder.BeginStructure(CfsConcept::Boot);
				encoder.WriteUnsigned(CfsNumeric::Counter, record.Base.BootCounter);
				encoder.EndStructure();
				encoder.WriteUnsigned(CfsNumeric::DurationSeconds, record.Base.UpTimeSeconds);
				if (Device::Storage::OdometryStartDate.Year > 0)
				{
					const uint64_t ymd[3] = { Device::Storage::OdometryStartDate.Year, Device::Storage::OdometryStartDate.Month, Device::Storage::OdometryStartDate.Day };
					encoder.WriteUnsignedLayout(CfsNumeric::DateYMD, ymd, 3);
				}

				// Installation metrics
				encoder.BeginStructure(CfsConcept::Light);
				encoder.WriteUnsigned(CfsNumeric::DurationSeconds, record.Installation.ActiveSeconds);
				encoder.WriteUnsigned(CfsNumeric::Counter, record.Installation.PresenceDetectionCount);
				encoder.EndStructure();

				encoder.EndStructure();
				encoder.Finish();

				return drawer.Start(payload, static_cast<uint16_t>(encoder.GetEncodedSize()));
			}
		};
	}
}
#endif
