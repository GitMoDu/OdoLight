#ifndef _DEMO_LAMP_DEVICE_h_
#define _DEMO_LAMP_DEVICE_h_

#include <Arduino.h>
#include <EmbeddedStorage.h>
#include <InertiaModel.h>
#include <Drivers/Clock/AvrTimer1InterruptCounter.h>
#include <Drivers/Light/LedStrip/Ws2812b/Avr/BitBangDriver.h>
#include <Drivers/Storage/Eeprom/Journal.h>
#include <Drivers/Storage/Eeprom/VersionedRecordJournalStore.h>
#include <IntegerRay.h>
#include <OdoLightInertiaStripDriver.h>
#include <OdoLightMetadata.h>

// Target board: Arduino Uno / Nano / Pro Mini (ATmega328P AVR, 5V / 16 MHz).
// Customize this file first when creating a new OdoLight lamp project.
namespace Device
{
	namespace Button
	{
		// Momentary push button wired between Pin and GND (uses internal pull-up; active-low).
		static constexpr uint8_t Pin = 2;
	}

	namespace Strip
	{
		static constexpr uint8_t OutputPin = 4;
		static constexpr uint16_t LedCount = 30;
		static_assert(LedCount > 0, "The strip must contain at least one LED.");

		using HardwareTransportType = ::Inertia::Drivers::Light::LedStrip::Ws2812b::Avr::BitBangDriver<
			OutputPin, LedCount>;

		using DriverType = OdoLight::InertiaStripDriver<
			HardwareTransportType,
			IntegerRay::ColorModel::Output::Grb,
			::Inertia::Drivers::Light::LedStrip::Ws2812b::OutputFormat::Grb,
			LedCount>;
	}

	namespace Display
	{
		// ~60 Hz frame pacing for smooth normal lighting animations.
		static constexpr uint32_t TargetPeriodMicros = 16667;
	}

	namespace Installation
	{
		// Assign a unique random 32-bit ID for every new lamp installation.
		static constexpr uint32_t Id = 2530818088UL;
		static constexpr char Name[] = "DemoLamp";

		// Self-describing hardware metadata included in every optical installation report.
		static constexpr auto Fixture = OdoLight::LampFixtureEnum::LedStrip;
		static constexpr bool Dimmable = true;
		static constexpr bool MultiEmitter = true;
		static constexpr auto Place = OdoLight::PlaceContextEnum::Workshop;
		static constexpr auto Layout = OdoLight::LampLayoutEnum::Single;
		static constexpr auto Color = OdoLight::ColorCapabilityEnum::Rgb;
		static constexpr auto Control = OdoLight::ControlFlags::Manual;
		static constexpr auto Sensors = OdoLight::SensorFlags::None;
	}

	namespace Optical
	{
		static constexpr uint16_t HighBrightness = 20;
		static constexpr uint16_t LowBrightness = 5;
		static_assert(LowBrightness > 0 && LowBrightness < HighBrightness && HighBrightness <= 255,
			"Optical brightness levels must satisfy 0 < low < high <= 255.");

		// 4 monochrome lanes on LEDs 0-1, 3-4, 6-7 and 9-10 (default Android app layout).
		static constexpr uint16_t BlobLeds = 2;
		static constexpr uint16_t GapLeds = 1;
		static constexpr uint8_t LaneCount = 4;
		static constexpr uint8_t BootTransmissionCount = 2;
		static constexpr uint32_t LocatorDurationMillis = 1500;
		static constexpr uint32_t TargetPeriodMicros = 1000;
	}

	namespace Odometry
	{
		// Manager tick interval; also governs how quickly the initial boot save is polled.
		static constexpr uint32_t UpdatePeriodMillis = 1000UL;
	}

	namespace Storage
	{
#if defined(DEMO_LAMP_SIMULATE_BUTTON)
		// Bench demo mode: save every 60 s so activity shows up quickly after a reset.
		static constexpr uint32_t WritePeriodMillis = 1000UL * 60UL;
#else
		// Commit odometry data to EEPROM every 2 hours for multi-decade wear leveling.
		static constexpr uint32_t WritePeriodMillis = 1000UL * 60UL * 60UL * 2UL;
#endif

		// Set to the installation date before the lamp's first boot.
		// Only seeds an erased journal; the date stored in EEPROM is the master thereafter.
		static constexpr Inertia::Components::DateTime::TextDateStruct OdometryStartDate =
			Inertia::Components::DateTime::TextDateStruct::Get(2026, 1, 1);

		// AVR ATmega328P internal EEPROM layout (1024 bytes).
		static constexpr uint32_t EepromCapacityBytes = 1024;
		static constexpr uint16_t EepromBaseAddress = 0;

		// Persistent storage identity: keep these fixed once deployed so firmware upgrades
		// preserve existing EEPROM records.
		static constexpr uint16_t OdometryEnvelopeCapacityBytes = 52;
		static constexpr uint32_t OdometryJournalKey = 101UL;

		template<typename Entry, uint16_t SlotCount>
		using EepromJournal = Inertia::Drivers::Storage::Eeprom::Journal<
			Entry, EepromBaseAddress, SlotCount, OdometryJournalKey>;
	}

	namespace Version
	{
		static constexpr uint8_t Major = 1;
		static constexpr uint8_t Minor = 0;
		static constexpr uint8_t Patch = 0;
		static constexpr Inertia::Components::CompactFieldStream::Documents::ErrorReport::FirmwareVersionStruct Firmware{
			Major, Minor, Patch
		};
		static_assert(!Firmware.IsEmpty(), "Firmware version must be non-zero.");
	}
}

#endif
