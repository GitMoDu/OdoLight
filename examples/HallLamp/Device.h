#ifndef _DEVICE_h
#define _DEVICE_h

#include <Arduino.h>
#include <InertiaModel.h>
#include <IntegerRay.h>

#ifndef HALL_LAMP_STARTUP_BENCHMARK
#define HALL_LAMP_STARTUP_BENCHMARK 0
#endif
#if HALL_LAMP_STARTUP_BENCHMARK != 0 && HALL_LAMP_STARTUP_BENCHMARK != 1
#error HALL_LAMP_STARTUP_BENCHMARK must be 0 or 1.
#endif

namespace Device
{
	namespace Sensor
	{
		enum class PinEnum : uint8_t
		{
			Pin = 2,
			SerialRx = 0,
			SerialTx = 1
		};

		// Presence sensor pin, high when presence is detected, low when no presence is detected.
		static constexpr uint8_t Pin = static_cast<uint8_t>(PinEnum::Pin);
	}

	namespace Strip
	{
		static constexpr uint8_t OutputPin = 4;

#if defined(HALL_LAMP_ODOMETRY_DEBUG)
		static constexpr uint16_t LedCount = 143 / 2; // Use half the LED count for debugging to reduce RAM usage.
#else 
		static constexpr uint16_t LedCount = 143;
#endif

#if defined(HALL_LAMP_ODOMETRY_DEBUG)
		static constexpr uint16_t LedSkipCount = 1;
		static constexpr uint16_t LedEndSkipCount = 0;
#else
		static constexpr uint16_t LedSkipCount = 3; // Connector pixel plus two alignment trim pixels.
		static constexpr uint16_t LedEndSkipCount = 0;
#endif
		static constexpr uint16_t PatternRepeatCount = 5;
		static constexpr uint16_t ActiveLedCount = LedCount - LedSkipCount - LedEndSkipCount;
		static constexpr uint16_t PatternLedCount = ActiveLedCount / PatternRepeatCount;
		static constexpr uint16_t BufferLedCount = LedSkipCount + PatternLedCount;
		static_assert(ActiveLedCount % PatternRepeatCount == 0,
			"The active strip must contain an exact number of pattern repeats.");

		// Strip is neutral-white RGBW.
		static constexpr auto ColorTemperature = IntegerRay::ColorModel::Whitepoint::Temperature::NEUTRAL_WHITE_4500K;

		using HardwareTransportType = ::Inertia::Drivers::Light::LedStrip::Transport::Avr::RepeatingBitBangTransport<
			OutputPin, LedCount, PatternLedCount, LedSkipCount,
			::Inertia::Drivers::Light::LedStrip::Sk6812::OutputFormat::Rgbw,
			::Inertia::Drivers::Light::LedStrip::Sk6812::Timing::BitBang, LedEndSkipCount>;
		using ClockType = ::Inertia::Drivers::Light::LedStrip::FrameCompensatedClock<
			::Inertia::Components::DateTime::ArduinoMillisSource>;
		using TransportDriverType = ::Inertia::Drivers::Light::LedStrip::FrameNotifyingTransport<
			HardwareTransportType, ClockType>;

		using DriverType = IntegerRay::Adapters::Inertia::StripDriver<TransportDriverType,
			IntegerRay::ColorModel::Output::TemplateRgbw<
			IntegerRay::ColorModel::Output::Grbw,
			ColorTemperature>,
			::Inertia::Drivers::Light::LedStrip::Sk6812::OutputFormat::Rgbw,
			BufferLedCount>;
	}

	namespace Display
	{
		static constexpr uint32_t TargetPeriodMicros = 16667;
	}

	namespace Installation
	{
		static constexpr uint32_t Id = 0x48414C31UL; // HAL1; assign a different ID for another lamp.
		static constexpr char Name[] = "HallLamp";
	}

	namespace Optical
	{
		static constexpr uint16_t HighBrightness = 20;
		static constexpr uint16_t LowBrightness = 5;
		static_assert(LowBrightness > 0 && LowBrightness < HighBrightness && HighBrightness <= 255,
			"Optical brightness levels must satisfy 0 < low < high <= 255.");
		static constexpr uint16_t BlobLeds = 2;
		static constexpr uint16_t GapLeds = 1;
		static constexpr uint8_t LaneCount = 4;
		static constexpr uint8_t BootTransmissionCount = 3;
		static constexpr uint32_t TargetPeriodMicros = 1000;
	}

	namespace Odometry
	{
#if defined(HALL_LAMP_ODOMETRY_DEBUG)
		static constexpr uint32_t UpdatePeriodMillis = 1000UL * 1UL;
#else 
		static constexpr uint32_t UpdatePeriodMillis = 1000UL * 30UL;
#endif
		// One reference Uno measurement; other configurations require their own calibration.
		static constexpr uint32_t MissedMicrosecondsPerFrame =
			F_CPU == 16000000UL && Strip::LedCount == 143 ? 4939UL : 0UL;
	}

	namespace Storage
	{
		// Commit odometry data to EEPROM every 2 hours.
#if defined(HALL_LAMP_ODOMETRY_DEBUG)
		static constexpr uint32_t WritePeriodMillis = 1000UL * 10UL;
#else
		static constexpr uint32_t WritePeriodMillis = 1000UL * 60UL * 60UL * 2UL;
#endif

		// Odometry started counting on this date.
		::Inertia::Components::DateTime::TextDateStruct OdometryStartDate =
			::Inertia::Components::DateTime::TextDateStruct::Get(2026, 10, 31);

		// AVR EEPROM constexpr values.
		static constexpr uint32_t EepromCapacityBytes = 1024;
		static constexpr uint16_t EepromBaseAddress = 0;

		// Persistent storage identity: do not derive these from the current record schema.
		static constexpr uint16_t OdometryEnvelopeCapacityBytes = 52;
		static constexpr uint32_t OdometryJournalKey = 54UL;

		template<typename Entry, uint16_t SlotCount>
		using EepromJournal = Inertia::Drivers::Storage::Eeprom::Journal<
			Entry, EepromBaseAddress, SlotCount, OdometryJournalKey>;
	}

	namespace Version
	{
		static constexpr uint8_t Major = 2;
		static constexpr uint8_t Minor = 1;
	}
}

#endif
