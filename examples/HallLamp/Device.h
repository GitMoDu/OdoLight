#ifndef _DEVICE_h
#define _DEVICE_h

#include <Arduino.h>
#include <EmbeddedStorage.h>
#include <InertiaModel.h>
#include <Drivers/Clock/AvrTimer1InterruptCounter.h>
#include <Drivers/Light/LedStrip/Sk6812/Model.h>
#include <Drivers/Light/LedStrip/Transport/Avr/RepeatingBitBangTransport.h>
#include <Drivers/Storage/Eeprom/Journal.h>
#include <Drivers/Storage/Eeprom/VersionedRecordJournalStore.h>
#include <IntegerRay.h>
#include <OdoLightInertiaStripDriver.h>
#include <OdoLightMetadata.h>

// Set to 1 to debug without a presence sensor. Keep 0 for deployment.
#ifndef HALL_LAMP_SIMULATE_PRESENCE
#define HALL_LAMP_SIMULATE_PRESENCE 0
#endif
#if HALL_LAMP_SIMULATE_PRESENCE != 0 && HALL_LAMP_SIMULATE_PRESENCE != 1
#error HALL_LAMP_SIMULATE_PRESENCE must be 0 or 1.
#endif

// Destructive: enable for the first deployment upload, then disable and upload again.
#ifndef HALL_LAMP_ERASE_EEPROM
#define HALL_LAMP_ERASE_EEPROM 0
#endif
#if HALL_LAMP_ERASE_EEPROM != 0 && HALL_LAMP_ERASE_EEPROM != 1
#error HALL_LAMP_ERASE_EEPROM must be 0 or 1.
#endif

namespace Device
{
	namespace Sensor
	{
		enum class PinEnum : uint8_t
		{
			Pin = 2,
			SerialRx = 0, // Unused
			SerialTx = 1  // Unused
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
		static_assert(PatternRepeatCount > 0, "The repeating pattern count must be greater than zero.");
		static_assert(uint32_t(LedSkipCount) + LedEndSkipCount < LedCount,
			"The strip must contain at least one active LED.");
		static constexpr uint16_t ActiveLedCount = LedCount - LedSkipCount - LedEndSkipCount;
		static constexpr uint16_t PatternLedCount = static_cast<uint16_t>(
			(uint32_t(ActiveLedCount) + PatternRepeatCount - 1) / PatternRepeatCount);
		static constexpr uint16_t BufferLedCount = LedSkipCount + PatternLedCount;

		// Strip is neutral-white RGBW.
		static constexpr auto ColorTemperature = IntegerRay::ColorModel::Whitepoint::Temperature::NEUTRAL_WHITE_4500K;

		using HardwareTransportType = ::Inertia::Drivers::Light::LedStrip::Transport::Avr::RepeatingBitBangTransport<
			OutputPin, LedCount, PatternLedCount, LedSkipCount,
			::Inertia::Drivers::Light::LedStrip::Sk6812::OutputFormat::Rgbw,
			::Inertia::Drivers::Light::LedStrip::Sk6812::Timing::BitBang, LedEndSkipCount>;

		using DriverType = OdoLight::InertiaStripDriver<HardwareTransportType,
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
		static constexpr uint32_t Id = 3688327997UL; // Random; assign a different ID for another lamp.
		static constexpr char Name[] = "HallLamp";

		// Single addressable RGBW LED strip above the entryway, mmWave presence sensor, automatic only.
		static constexpr auto Fixture = OdoLight::LampFixtureEnum::LedStrip;
		static constexpr bool Dimmable = true;
		static constexpr bool MultiEmitter = true;
		static constexpr auto Place = OdoLight::PlaceContextEnum::Entryway;
		static constexpr auto Layout = OdoLight::LampLayoutEnum::Single;
		static constexpr auto Color = OdoLight::ColorCapabilityEnum::Rgbw;
		static constexpr uint8_t Control = OdoLight::ControlFlags::Automatic;
		static constexpr uint8_t Sensors = OdoLight::SensorFlags::Presence;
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
		static constexpr uint8_t BootTransmissionCount = 2;
		static constexpr uint32_t LocatorDurationMillis = 200;
		static constexpr uint32_t TargetPeriodMicros = 1000;
	}

	namespace Odometry
	{
		// Also delays boot: the manager only checks the boot save once per period.
		static constexpr uint32_t UpdatePeriodMillis = 1000UL;
	}

	namespace Storage
	{
		// Commit odometry data to EEPROM every 2 hours.
#if defined(HALL_LAMP_ODOMETRY_DEBUG)
		static constexpr uint32_t WritePeriodMillis = 1000UL * 10UL;
#elif HALL_LAMP_SIMULATE_PRESENCE
		// Dev board: save often enough to see activity in the next boot's report.
		static constexpr uint32_t WritePeriodMillis = 1000UL * 60UL;
#else
		static constexpr uint32_t WritePeriodMillis = 1000UL * 60UL * 60UL * 2UL;
#endif

		// Placeholder: set to the installation date before the installed board's first boot.
		// Only seeds a new record; the date stored in EEPROM is the master.
		Inertia::Components::DateTime::TextDateStruct OdometryStartDate =
			Inertia::Components::DateTime::TextDateStruct::Get(2026, 12, 29);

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
		static constexpr uint8_t Minor = 2;
	}
}

#endif
