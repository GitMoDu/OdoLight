#ifndef _DEVICE_h
#define _DEVICE_h

#include <Arduino.h>
#include <SPI.h>
#include <InertiaModel.h>
#include <InertiaDrivers.h>
#include <IntegerRay.h>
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
		static constexpr uint16_t LedCount = 207;

		auto Spi = SPIClass(2);
		static constexpr uint8_t Pin = PB15;

		static constexpr auto ColorTemperature = IntegerRay::ColorModel::Whitepoint::Temperature::WARM_WHITE_3000K;

		using HardwareDriverType = Inertia::Drivers::Light::LedStrip::Sk6812::Stm32::SpiDmaRgbwDriver<LedCount>;

		using DriverType = OdoLight::InertiaStripDriver<HardwareDriverType,
			IntegerRay::ColorModel::Output::TemplateRgbw<
			IntegerRay::ColorModel::Output::Grbw,
			ColorTemperature>,
			Inertia::Drivers::Light::LedStrip::Sk6812::OutputFormat::Rgbw,
			LedCount>;
	}

	namespace StripBottom
	{
		static constexpr uint16_t LedCount = 209;

		auto& Spi = SPI;
		static constexpr uint8_t Pin = PA7;

		static constexpr auto ColorTemperature = IntegerRay::ColorModel::Whitepoint::Temperature::NEUTRAL_WHITE_4500K;

		using HardwareDriverType = Inertia::Drivers::Light::LedStrip::Sk6812::Stm32::SpiDmaRgbwDriver<LedCount>;

		using DriverType = OdoLight::InertiaStripDriver<HardwareDriverType,
			IntegerRay::ColorModel::Output::TemplateRgbw<
			IntegerRay::ColorModel::Output::Grbw,
			ColorTemperature>,
			Inertia::Drivers::Light::LedStrip::Sk6812::OutputFormat::Rgbw,
			LedCount>;
	}

	namespace Display
	{
		// Target period for the lights update loop in microseconds. This is used to calculate the target frame rate.
		static constexpr uint32_t TargetPeriodMicros = 4000;
	}
}

#endif

