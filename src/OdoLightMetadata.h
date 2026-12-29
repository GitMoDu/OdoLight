#ifndef _ODOLIGHT_METADATA_h_
#define _ODOLIGHT_METADATA_h_

#include <stddef.h>
#include <stdint.h>

namespace OdoLight
{
	// 6-bit packed enum (0..63), stored in HardwareDescriptor Byte 0 bits 0..5.
	enum class LampFixtureEnum : uint8_t
	{
		Unknown = 0,

		// Ceiling (1..9)
		CeilingLamp = 1,
		Downlight = 2,
		Spotlight = 3,
		CeilingPanel = 4,
		ShopLight = 5,
		Pendant = 6,
		Chandelier = 7,
		TrackLight = 8,
		CeilingFan = 9,

		// Linear / Strip (10..13)
		LightBar = 10,
		LedStrip = 11,
		Backlight = 12,
		UnderCabinet = 13,

		// Wall (14..18)
		WallLamp = 14,
		UpDownLight = 15,
		PictureLight = 16,
		MirrorLight = 17,
		ReadingLamp = 18,

		// Desk / Table / Floor (19..24)
		Bulb = 19,
		DeskLamp = 20,
		TableLamp = 21,
		PortableLamp = 22,
		FloorLamp = 23,
		ArcLamp = 24,

		// Outdoor / Accent (25..31)
		StepLight = 25,
		PostLight = 26,
		Floodlight = 27,
		StringLights = 28,
		NeonLight = 29,
		GardenSpike = 30,
		PorchLight = 31
	};

	// 6-bit packed enum (0..63), stored in HardwareDescriptor Byte 1 bits 0..5.
	enum class PlaceContextEnum : uint8_t
	{
		Unknown = 0,

		// Living (1..7)
		Bedroom = 1,
		LivingRoom = 2,
		DiningRoom = 3,
		Kitchen = 4,
		Bathroom = 5,
		Office = 6,
		MediaRoom = 7,

		// Circulation & Utility (8..18)
		Hallway = 8,
		Entryway = 9,
		Stairwell = 10,
		Closet = 11,
		Laundry = 12,
		Garage = 13,
		Workshop = 14,
		Basement = 15,
		Attic = 16,
		Cabinet = 17,
		Storage = 18,

		// Outdoor (19..25)
		Garden = 19,
		Patio = 20,
		Balcony = 21,
		Porch = 22,
		Pathway = 23,
		Driveway = 24,
		Facade = 25
	};

	// 4-bit packed enum (0..15), stored in HardwareDescriptor Byte 2 bits 0..3.
	enum class LampLayoutEnum : uint8_t
	{
		Unknown = 0,
		Single = 1,
		Parallel = 2,
		Opposite = 3,
		LShape = 4,
		UShape = 5,
		Row = 6,
		Cluster = 7,
		Perimeter = 8,
		Ring = 9,
		Tiered = 10,
		Grid = 11
	};

	// 3-bit packed enum (0..7), stored in HardwareDescriptor Byte 2 bits 4..6.
	enum class ColorCapabilityEnum : uint8_t
	{
		Unknown = 0,
		Mono = 1,
		Dual = 2,
		Rgb = 3,
		Rgbw = 4
	};

	// Bitmask emitted in CFS `Controller { Flags }` (omitted when None / power-switched).
	namespace ControlFlags
	{
		static constexpr uint8_t None = 0x00;
		static constexpr uint8_t Manual = 1u << 0;
		static constexpr uint8_t Automatic = 1u << 1;
		static constexpr uint8_t Ir = 1u << 2;
		static constexpr uint8_t Rf = 1u << 3;
		static constexpr uint8_t Ble = 1u << 4;
		static constexpr uint8_t Wifi = 1u << 5;
		static constexpr uint8_t Wired = 1u << 6;
	}

	// Bitmask emitted in CFS `Sensor { Flags }` (omitted when None).
	namespace SensorFlags
	{
		static constexpr uint8_t None = 0x00;
		static constexpr uint8_t Motion = 1u << 0;
		static constexpr uint8_t Presence = 1u << 1;
		static constexpr uint8_t AmbientLight = 1u << 2;
		static constexpr uint8_t Proximity = 1u << 3;
		static constexpr uint8_t Touch = 1u << 4;
		static constexpr uint8_t Contact = 1u << 5;
	}

	/**
	 * 3-byte compact physical hardware descriptor emitted inside CFS `Hardware { ByteArray(3) }`:
	 * - Byte 0: [7: MultiEmitter] [6: Dimmable] [5..0: Fixture (6b)]
	 * - Byte 1: [7..6: Reserved]                [5..0: Place   (6b)]
	 * - Byte 2: [7: Reserved]     [6..4: Color (3b)] [3..0: Layout (4b)]
	 */
	struct HardwareDescriptor
	{
		static constexpr size_t PackedSize = 3;

		LampFixtureEnum Fixture = LampFixtureEnum::Unknown;
		bool Dimmable = false;
		bool MultiEmitter = false;
		PlaceContextEnum Place = PlaceContextEnum::Unknown;
		LampLayoutEnum Layout = LampLayoutEnum::Unknown;
		ColorCapabilityEnum Color = ColorCapabilityEnum::Unknown;

		void Pack(uint8_t out[PackedSize]) const
		{
			out[0] = static_cast<uint8_t>(
				(static_cast<uint8_t>(Fixture) & 0x3Fu)
				| (Dimmable ? 0x40u : 0x00u)
				| (MultiEmitter ? 0x80u : 0x00u));
			out[1] = static_cast<uint8_t>(static_cast<uint8_t>(Place) & 0x3Fu);
			out[2] = static_cast<uint8_t>(
				(static_cast<uint8_t>(Layout) & 0x0Fu)
				| ((static_cast<uint8_t>(Color) & 0x07u) << 4));
		}

		static HardwareDescriptor Unpack(const uint8_t data[PackedSize])
		{
			HardwareDescriptor desc{};
			desc.Fixture = static_cast<LampFixtureEnum>(data[0] & 0x3Fu);
			desc.Dimmable = (data[0] & 0x40u) != 0;
			desc.MultiEmitter = (data[0] & 0x80u) != 0;
			desc.Place = static_cast<PlaceContextEnum>(data[1] & 0x3Fu);
			desc.Layout = static_cast<LampLayoutEnum>(data[2] & 0x0Fu);
			desc.Color = static_cast<ColorCapabilityEnum>((data[2] >> 4) & 0x07u);
			return desc;
		}
	};
}

#endif
