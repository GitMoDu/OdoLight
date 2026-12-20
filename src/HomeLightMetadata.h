#ifndef _HOMELIGHT_METADATA_h_
#define _HOMELIGHT_METADATA_h_

#include <stdint.h>

namespace HomeLight
{
	enum class LampFixtureEnum : uint8_t
	{
		Unknown = 0,
		FlushMount,
		SemiFlushMount,
		RecessedDownlight,
		AdjustableGimbalSpot,
		TrofferOrPanel,
		HighBayOrLowBay,
		Pendant,
		Chandelier,
		TrackLight,
		LinearBarOrBatten,
		LedStripOrTape,
		ShelfStripLight,
		HeaderOrDoorStrip,
		PerimeterOrEdgeStrip,
		CoveLight,
		UnderCabinetLight,
		ToeKickLight,
		WallSconce,
		UpDownWallWasher,
		PictureOrArtLight,
		VanityLight,
		BedrestOrReadingLight,
		DeskTaskLamp,
		TableOrBedsideLamp,
		PortableLamp,
		TorchiereFloorLamp,
		ArcFloorLamp,
		ColumnOrPoleFloorLamp,
		StepOrPathMarker,
		BollardOrPostLight,
		FloodOrSecurityLight,
		StringOrFestoonLight,
		NeonOrAccentLight,
		FanLightKit
	};

	enum class LampLayoutEnum : uint8_t
	{
		Single = 0,
		DualParallel,
		DualCornerL,
		DualOpposite,
		TripleOrCluster,
		QuadOrGrid,
		LinearRun,
		PerimeterOrFullRadius,
		Array
	};

	enum class PlaceContextEnum : uint8_t
	{
		Unspecified = 0,
		Bedroom,
		LivingRoom,
		DiningRoom,
		Kitchen,
		Bathroom,
		HallwayOrCorridor,
		DoorwayOrHeader,
		ShelfOrFurniture,
		StairwellOrLanding,
		EntrywayOrFoyer,
		ClosetOrPantry,
		StudyOrHomeOffice,
		GarageOrWorkshop,
		BasementOrAttic,
		NurseryOrKidsRoom,
		LoungeOrMediaRoom,
		CommercialOffice,
		RetailOrShowroom,
		HospitalityOrLobby,
		HealthcareOrWard,
		FactoryOrAssemblyBay,
		WarehouseOrAisle,
		ControlRoomOrCabinet,
		YardOrGarden,
		PatioOrDeck,
		PathwayOrDriveway,
		FacadeOrPerimeter,
		VehicleOrCabin
	};

	enum class ColorCapabilityEnum : uint8_t
	{
		Unknown = 0,
		OnOffOnly,       // Simple switched output, no color or brightness channel
		MonoColor,       // Single fixed color (may still support dimming if PWM/driver allows)
		DualColor,       // Two channels / tunable pair (e.g., warm white + cool white / CCT)
		Rgb,             // Red, green, blue channels
		Rgbw             // RGB + dedicated white channel
	};

	enum class PowerLifecycleEnum : uint8_t
	{
		Unknown = 0,
		AlwaysPowered,       // Standby / always-on rail ready for commands/events
		HardPoweredOnDemand  // Switched / gated rail energized only when active/needed
	};

	enum class ControlModeEnum : uint8_t
	{
		ManualOnly = 0,
		AutomaticOnly,
		ManualAndAutomatic   // Auto triggers with manual override/fallback
	};

	enum class PhysicalUiEnum : uint8_t
	{
		None = 0,
		SingleButton,
		MultiButtonOrPaddle,
		RotaryOrDimmer,
		TouchOrCapacitive,
		ButtonAndDimmer
	};

	enum class AutoSensorEnum : uint8_t
	{
		None = 0,
		Pir,
		RadarPresence,
		CustomGpio,
		PirAndRadar,
		MultiSensor
	};
}

#endif
