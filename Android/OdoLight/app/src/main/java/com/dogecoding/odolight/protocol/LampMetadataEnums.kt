package com.dogecoding.odolight.protocol

/**
 * 6-bit packed lamp fixture enum (0..63), wire-exact with `OdoLight::LampFixtureEnum`
 * in `OdoLightMetadata.h`.
 */
enum class LampFixtureEnum(val code: Int, val displayName: String) {
    UNKNOWN(0, "Unknown Fixture"),

    // Ceiling (1..9)
    CEILING_LAMP(1, "Ceiling Lamp"),
    DOWNLIGHT(2, "Downlight"),
    SPOTLIGHT(3, "Spotlight"),
    CEILING_PANEL(4, "Ceiling Panel"),
    SHOP_LIGHT(5, "Shop Light"),
    PENDANT(6, "Pendant"),
    CHANDELIER(7, "Chandelier"),
    TRACK_LIGHT(8, "Track Light"),
    CEILING_FAN(9, "Ceiling Fan"),

    // Linear / Strip (10..13)
    LIGHT_BAR(10, "Light Bar"),
    LED_STRIP(11, "LED Strip"),
    BACKLIGHT(12, "Backlight"),
    UNDER_CABINET(13, "Under Cabinet"),

    // Wall (14..18)
    WALL_LAMP(14, "Wall Lamp"),
    UP_DOWN_LIGHT(15, "Up/Down Light"),
    PICTURE_LIGHT(16, "Picture Light"),
    MIRROR_LIGHT(17, "Mirror Light"),
    READING_LAMP(18, "Reading Lamp"),

    // Desk / Table / Floor (19..24)
    BULB(19, "Bulb"),
    DESK_LAMP(20, "Desk Lamp"),
    TABLE_LAMP(21, "Table Lamp"),
    PORTABLE_LAMP(22, "Portable Lamp"),
    FLOOR_LAMP(23, "Floor Lamp"),
    ARC_LAMP(24, "Arc Lamp"),

    // Outdoor / Accent (25..31)
    STEP_LIGHT(25, "Step Light"),
    POST_LIGHT(26, "Post Light"),
    FLOODLIGHT(27, "Floodlight"),
    STRING_LIGHTS(28, "String Lights"),
    NEON_LIGHT(29, "Neon Light"),
    GARDEN_SPIKE(30, "Garden Spike"),
    PORCH_LIGHT(31, "Porch Light");

    companion object {
        fun fromCode(code: Int): LampFixtureEnum =
            entries.firstOrNull { it.code == code } ?: UNKNOWN

        fun fromStoredName(raw: String?): LampFixtureEnum =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

/**
 * 6-bit packed installation place enum (0..63), wire-exact with `OdoLight::PlaceContextEnum`
 * in `OdoLightMetadata.h`.
 */
enum class PlaceContextEnum(val code: Int, val displayName: String) {
    UNKNOWN(0, "Unknown Location"),

    // Living (1..7)
    BEDROOM(1, "Bedroom"),
    LIVING_ROOM(2, "Living Room"),
    DINING_ROOM(3, "Dining Room"),
    KITCHEN(4, "Kitchen"),
    BATHROOM(5, "Bathroom"),
    OFFICE(6, "Office"),
    MEDIA_ROOM(7, "Media Room"),

    // Circulation & Utility (8..18)
    HALLWAY(8, "Hallway"),
    ENTRYWAY(9, "Entryway"),
    STAIRWELL(10, "Stairwell"),
    CLOSET(11, "Closet"),
    LAUNDRY(12, "Laundry"),
    GARAGE(13, "Garage"),
    WORKSHOP(14, "Workshop"),
    BASEMENT(15, "Basement"),
    ATTIC(16, "Attic"),
    CABINET(17, "Cabinet"),
    STORAGE(18, "Storage"),

    // Outdoor (19..25)
    GARDEN(19, "Garden"),
    PATIO(20, "Patio"),
    BALCONY(21, "Balcony"),
    PORCH(22, "Porch"),
    PATHWAY(23, "Pathway"),
    DRIVEWAY(24, "Driveway"),
    FACADE(25, "Facade");

    companion object {
        fun fromCode(code: Int): PlaceContextEnum =
            entries.firstOrNull { it.code == code } ?: UNKNOWN

        fun fromStoredName(raw: String?): PlaceContextEnum =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

/**
 * 4-bit packed spatial layout enum (0..15), wire-exact with `OdoLight::LampLayoutEnum`
 * in `OdoLightMetadata.h`.
 */
enum class LampLayoutEnum(val code: Int, val displayName: String) {
    UNKNOWN(0, "Unknown Layout"),
    SINGLE(1, "Single"),
    PARALLEL(2, "Parallel"),
    OPPOSITE(3, "Opposite"),
    L_SHAPE(4, "L-Shape"),
    U_SHAPE(5, "U-Shape"),
    ROW(6, "Row"),
    CLUSTER(7, "Cluster"),
    PERIMETER(8, "Perimeter"),
    RING(9, "Ring"),
    TIERED(10, "Tiered"),
    GRID(11, "Grid");

    companion object {
        fun fromCode(code: Int): LampLayoutEnum =
            entries.firstOrNull { it.code == code } ?: UNKNOWN

        fun fromStoredName(raw: String?): LampLayoutEnum =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

/**
 * 3-bit packed color channel capability enum (0..7), wire-exact with `OdoLight::ColorCapabilityEnum`
 * in `OdoLightMetadata.h`.
 */
enum class ColorCapabilityEnum(val code: Int, val displayName: String, val description: String) {
    UNKNOWN(0, "Unknown Color", "Unspecified color capability"),
    MONO(1, "Mono", "Single fixed color"),
    DUAL(2, "Dual", "Two-channel white or dual color"),
    RGB(3, "RGB", "Red, green, blue channels"),
    RGBW(4, "RGBW", "RGB + dedicated white channel");

    companion object {
        fun fromCode(code: Int): ColorCapabilityEnum =
            entries.firstOrNull { it.code == code } ?: UNKNOWN

        fun fromStoredName(raw: String?): ColorCapabilityEnum =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

/**
 * Control capability bitmask flags emitted in CFS `Controller { Flags }` (0 = Power-Switched).
 * Bit positions are wire-exact with `OdoLight::ControlFlags` in `OdoLightMetadata.h`.
 */
enum class ControlFlag(val bit: Int, val displayName: String) {
    MANUAL(0, "Manual"),
    AUTOMATIC(1, "Automatic"),
    IR(2, "IR"),
    RF(3, "RF"),
    BLE(4, "BLE"),
    WIFI(5, "Wi-Fi"),
    WIRED(6, "Wired");

    val mask: Long get() = 1L shl bit

    companion object {
        const val NONE: Long = 0L

        fun toMask(vararg flags: ControlFlag): Long =
            flags.fold(0L) { acc, flag -> acc or flag.mask }

        fun fromMask(mask: Long): Set<ControlFlag> =
            entries.filterTo(LinkedHashSet()) { (mask and it.mask) != 0L }

        fun formatMask(mask: Long): String {
            if (mask == 0L) return "Power-Switched"
            val parts = mutableListOf<String>()
            var knownBits = 0L
            for (flag in entries) {
                if ((mask and flag.mask) != 0L) {
                    parts += flag.displayName
                    knownBits = knownBits or flag.mask
                }
            }
            val unknown = mask and knownBits.inv()
            if (unknown != 0L) {
                parts += "0x%X".format(unknown)
            }
            return parts.joinToString(", ")
        }
    }
}

/**
 * Functional sensor capability bitmask flags emitted in CFS `Sensor { Flags }` (0 = None).
 * Bit positions are wire-exact with `OdoLight::SensorFlags` in `OdoLightMetadata.h`.
 */
enum class SensorFlag(val bit: Int, val displayName: String) {
    MOTION(0, "Motion"),
    PRESENCE(1, "Presence"),
    AMBIENT_LIGHT(2, "Ambient Light"),
    PROXIMITY(3, "Proximity"),
    TOUCH(4, "Touch"),
    CONTACT(5, "Contact");

    val mask: Long get() = 1L shl bit

    companion object {
        const val NONE: Long = 0L

        fun toMask(vararg flags: SensorFlag): Long =
            flags.fold(0L) { acc, flag -> acc or flag.mask }

        fun fromMask(mask: Long): Set<SensorFlag> =
            entries.filterTo(LinkedHashSet()) { (mask and it.mask) != 0L }

        fun hasMotionOrPresence(mask: Long): Boolean =
            (mask and (MOTION.mask or PRESENCE.mask or PROXIMITY.mask)) != 0L

        fun formatMask(mask: Long): String {
            if (mask == 0L) return "None"
            val parts = mutableListOf<String>()
            var knownBits = 0L
            for (flag in entries) {
                if ((mask and flag.mask) != 0L) {
                    parts += flag.displayName
                    knownBits = knownBits or flag.mask
                }
            }
            val unknown = mask and knownBits.inv()
            if (unknown != 0L) {
                parts += "0x%X".format(unknown)
            }
            return parts.joinToString(", ")
        }
    }
}
