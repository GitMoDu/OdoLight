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
		FanLightKit,
		GardenSpikeLight = 35,
		BulkheadOrPorchLight = 36
	};

	enum class LampLayoutEnum : uint8_t
	{
		Unknown = 0,
		Single = 1,
		DualParallel = 2,
		DualCornerL = 3,
		DualOpposite = 4,
		TripleOrCluster = 5,
		QuadOrGrid = 6,
		LinearRun = 7,
		PerimeterOrFullRadius = 8,
		Array = 9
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
		OnOffOnly = 1,
		MonoColor = 2,
		DualColor = 3,
		Rgb = 4,
		Rgbw = 5,
		Rgbcw = 6,
		AddressablePixel = 7,
		DimmableMono = 8
	};

	enum class PowerLifecycleEnum : uint8_t
	{
		Unknown = 0,
		AlwaysPowered = 1,
		HardPoweredOnDemand = 2
	};

	enum class ControlModeEnum : uint8_t
	{
		ManualOnly = 0,
		AutomaticOnly = 1,
		ManualAndAutomatic = 2
	};

	enum class AutoSensorEnum : uint8_t
	{
		None = 0,
		Pir = 1,
		RadarPresence = 2,
		CustomGpio = 3,
		PirAndRadar = 4,
		MultiSensor = 5,
		AmbientLight = 6,
		TimeOfFlight = 7,
		Ultrasonic = 8
	};
}

#endif
