#ifndef _DEVICE_h
#define _DEVICE_h

#include <Arduino.h>
#include <IntegerRayInertia.h>

namespace Device
{
	namespace Sensor
	{
		// Presence sensor pin, high when presence is detected, low when no presence is detected.
		static constexpr uint8_t Pin = 2;
	}

	namespace Strip
	{
		static constexpr uint16_t LedCount = 143;
		static constexpr uint16_t LedSkipCount = 1;
		static constexpr uint8_t OutputPin = 4;

		static constexpr auto ColorTemperature = IntegerRay::ColorModel::Whitepoint::Temperature::NEUTRAL_WHITE_4500K;

		using HardwareDriverType = ::Inertia::Drivers::Light::LedStrip::Sk6812::Avr::BitBangRgbwDriver<OutputPin, LedCount>;

		using DriverType = IntegerRay::Adapters::Inertia::StripDriver<HardwareDriverType,
			IntegerRay::Adapters::Inertia::IntegerRayFormat::TemplateRgbw<
			IntegerRay::ColorModel::Output::Grbw,
			ColorTemperature>,
			IntegerRay::Adapters::Inertia::OutputFormat::Rgbw,
			LedCount>;
	}

	namespace Display
	{
		static constexpr uint32_t TargetPeriodMicros = 10000;
	}

	namespace Version
	{
		static constexpr uint8_t Major = 2;
		static constexpr uint8_t Minor = 0;
	}
}

#endif
