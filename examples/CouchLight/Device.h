#ifndef _DEVICE_h
#define _DEVICE_h

#include <Arduino.h>
#include <SPI.h>
#include <IntegerRayInertia.h>

namespace Device
{
	// Capacitive touch button pin. The button is active high, so it is pulled low when not pressed.
	namespace Button
	{
		static constexpr uint8_t Pin = PA3;
	}

	namespace StripTop
	{
		static constexpr uint16_t LedCount = 207;

		auto Spi = SPIClass(2);
		static constexpr uint8_t Pin = PB15;

		static constexpr auto ColorTemperature = IntegerRay::ColorModel::Whitepoint::Temperature::WARM_WHITE_3000K;

		using HardwareDriverType = Inertia::Drivers::Light::LedStrip::Sk6812::Stm32::SpiDmaRgbwDriver<LedCount>;

		using DriverType = IntegerRay::Adapters::Inertia::StripDriver<HardwareDriverType,
			IntegerRay::Adapters::Inertia::IntegerRayFormat::TemplateRgbw<
			IntegerRay::ColorModel::Output::Grbw,
			ColorTemperature>,
			IntegerRay::Adapters::Inertia::OutputFormat::Rgbw,
			LedCount>;

		static constexpr int16_t RedBlueBalance = 0;
	}

	namespace StripBottom
	{
		static constexpr uint16_t LedCount = 209;

		auto& Spi = SPI;
		static constexpr uint8_t Pin = PA7;

		static constexpr auto ColorTemperature = IntegerRay::ColorModel::Whitepoint::Temperature::NEUTRAL_WHITE_4500K;

		using HardwareDriverType = Inertia::Drivers::Light::LedStrip::Sk6812::Stm32::SpiDmaRgbwDriver<LedCount>;

		using DriverType = IntegerRay::Adapters::Inertia::StripDriver<HardwareDriverType,
			IntegerRay::Adapters::Inertia::IntegerRayFormat::TemplateRgbw<
			IntegerRay::ColorModel::Output::Grbw,
			ColorTemperature>,
			IntegerRay::Adapters::Inertia::OutputFormat::Rgbw,
			LedCount>;
	}

	namespace Display
	{
		// Target period for the lights update loop in microseconds. This is used to calculate the target frame rate.
		static constexpr uint32_t TargetPeriodMicros = 4000;
	}
}

#endif

