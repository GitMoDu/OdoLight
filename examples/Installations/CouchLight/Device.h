#ifndef _DEVICE_h
#define _DEVICE_h

#include <Arduino.h>
#include <SPI.h>
#include <InertiaModel.h>
#include <InertiaDrivers.h>
#include <IntegerRay.h>
#include <OdoLight.h>
#include <OdoLightInertiaStripDriver.h>

namespace Device
{
	// Capacitive touch button pin. The button is active high, so it is pulled low when not pressed.
	namespace Button
	{
		static constexpr uint8_t Pin = PA3;
	}

	namespace StripTop
	{
		static constexpr uint16_t LedCount = 209;
		// End LEDs kept dark in the lighting modes.
		static constexpr uint16_t HiddenFirst = 0;
		static constexpr uint16_t HiddenLast = 1;

		auto& Spi = SPI;
		static constexpr uint8_t Pin = PA7;

		static constexpr auto ColorTemperature = IntegerRay::ColorModel::Whitepoint::Temperature::COOL_WHITE_6500K;
		// W output gain, lower it if reds look white.
		static constexpr auto WhiteGain = IntegerSignal::FixedPoint::FactorScale::GetFactor16(90, 100);


		using HardwareDriverType = Inertia::Drivers::Light::LedStrip::Sk6812::Stm32::SpiDmaRgbwDriver<LedCount>;

		using DriverType = OdoLight::InertiaStripDriver<HardwareDriverType,
			IntegerRay::ColorModel::Output::TemplateRgbw<
			IntegerRay::ColorModel::Output::Grbw,
			ColorTemperature, WhiteGain>,
			Inertia::Drivers::Light::LedStrip::Sk6812::OutputFormat::Rgbw,
			LedCount>;
	}

	namespace StripBottom
	{
		static constexpr uint16_t LedCount = 208;
		static constexpr uint16_t HiddenFirst = 1;
		static constexpr uint16_t HiddenLast = 0;

		auto Spi = SPIClass(2);
		static constexpr uint8_t Pin = PB15;

		static constexpr auto ColorTemperature = IntegerRay::ColorModel::Whitepoint::Temperature::NEUTRAL_WHITE_4000K + 250;
		static constexpr auto WhiteGain = IntegerSignal::FixedPoint::FactorScale::GetFactor16(85, 100);



		using HardwareDriverType = Inertia::Drivers::Light::LedStrip::Sk6812::Stm32::SpiDmaRgbwDriver<LedCount>;

		using DriverType = OdoLight::InertiaStripDriver<HardwareDriverType,
			IntegerRay::ColorModel::Output::TemplateRgbw<
			IntegerRay::ColorModel::Output::Grbw,
			ColorTemperature, WhiteGain>,
			Inertia::Drivers::Light::LedStrip::Sk6812::OutputFormat::Rgbw,
			LedCount>;
	}

	namespace Display
	{
		// Target period for the lights update loop in microseconds. This is used to calculate the target frame rate.
		static constexpr uint32_t TargetPeriodMicros = 16665;
	}

	namespace Installation
	{
		static constexpr uint32_t Id = 2956419046UL;
		static constexpr char Name[] = "CouchLight";
		static constexpr auto Fixture = OdoLight::LampFixtureEnum::LedStrip;
		static constexpr bool Dimmable = true;
		static constexpr bool MultiEmitter = true;
		static constexpr auto Place = OdoLight::PlaceContextEnum::LivingRoom;
		static constexpr auto Layout = OdoLight::LampLayoutEnum::Parallel;
		static constexpr auto Color = OdoLight::ColorCapabilityEnum::Rgbw;
		static constexpr auto Control = OdoLight::ControlFlags::Manual;
		static constexpr auto Sensors = OdoLight::SensorFlags::Touch;
	}

	namespace Optical
	{
		static constexpr uint16_t HighBrightness = 20;
		static constexpr uint16_t LowBrightness = 5;
		static_assert(LowBrightness > 0 && LowBrightness < HighBrightness && HighBrightness <= 255,
			"Optical brightness levels must satisfy 0 < low < high <= 255.");
		static constexpr uint16_t BlobLeds = 3;
		static constexpr uint16_t GapLeds = 3;
		static constexpr uint8_t LaneCount = 8;
		static constexpr uint8_t ReportTransmissionCount = 6;
		static constexpr uint32_t LocatorDurationMillis = 1500;
		static constexpr uint32_t TargetPeriodMicros = 10000;
	}

	namespace Odometry
	{
		static constexpr uint32_t UpdatePeriodMillis = 1000UL;
	}

	namespace Clock
	{
		// Calibrated against the default 40 kHz nominal Maple RTC configuration.
		static constexpr int32_t RtcRatePpb = -15097500L;
		static constexpr uint32_t MaintenancePeriodMillis = 10;
	}

	namespace Storage
	{
#if defined(COUCHLIGHT_TUNING)
		static constexpr uint32_t WritePeriodMillis = 1000UL * 60UL * 5UL;
#else
		static constexpr uint32_t WritePeriodMillis = 1000UL * 60UL * 60UL * 24UL;
#endif
		static constexpr Inertia::Components::DateTime::TextDateStruct OdometryStartDate =
			Inertia::Components::DateTime::TextDateStruct::Get(2026, 12, 29);

		// Keep journal pages and record envelope fixed after deployment; schema growth needs a managed reset.
		static constexpr uint16_t OdometryEnvelopeCapacityBytes = 96;
		static constexpr uint16_t JournalPageCount = 4;
		static constexpr uint32_t OdometryJournalKey = 104UL;
	}

	namespace Version
	{
		static constexpr uint8_t Major = 2;
		static constexpr uint8_t Minor = 1;
		static constexpr uint8_t Patch = 0;
		static constexpr Inertia::Components::CompactFieldStream::Documents::ErrorReport::FirmwareVersionStruct Firmware{
			Major, Minor, Patch
		};
		static_assert(!Firmware.IsEmpty(), "Firmware version must be non-zero.");
	}
}

#endif

