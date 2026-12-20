package com.dogecoding.homelight.protocol

enum class LampFixtureEnum(val code: Int, val displayName: String) {
    UNKNOWN(0, "Unknown Fixture"),
    FLUSH_MOUNT(1, "Flush Mount"),
    SEMI_FLUSH_MOUNT(2, "Semi-Flush Mount"),
    RECESSED_DOWNLIGHT(3, "Recessed Downlight"),
    ADJUSTABLE_GIMBAL_SPOT(4, "Adjustable Gimbal Spot"),
    TROFFER_OR_PANEL(5, "Troffer or Panel"),
    HIGH_BAY_OR_LOW_BAY(6, "High Bay or Low Bay"),
    PENDANT(7, "Pendant"),
    CHANDELIER(8, "Chandelier"),
    TRACK_LIGHT(9, "Track Light"),
    LINEAR_BAR_OR_BATTEN(10, "Linear Bar or Batten"),
    LED_STRIP_OR_TAPE(11, "LED Strip or Tape"),
    SHELF_STRIP_LIGHT(12, "Shelf Strip Light"),
    HEADER_OR_DOOR_STRIP(13, "Header or Door Strip"),
    PERIMETER_OR_EDGE_STRIP(14, "Perimeter or Edge Strip"),
    COVE_LIGHT(15, "Cove Light"),
    UNDER_CABINET_LIGHT(16, "Under Cabinet Light"),
    TOE_KICK_LIGHT(17, "Toe Kick Light"),
    WALL_SCONCE(18, "Wall Sconce"),
    UP_DOWN_WALL_WASHER(19, "Up/Down Wall Washer"),
    PICTURE_OR_ART_LIGHT(20, "Picture or Art Light"),
    VANITY_LIGHT(21, "Vanity Light"),
    BEDREST_OR_READING_LIGHT(22, "Bedrest or Reading Light"),
    DESK_TASK_LAMP(23, "Desk Task Lamp"),
    TABLE_OR_BEDSIDE_LAMP(24, "Table or Bedside Lamp"),
    PORTABLE_LAMP(25, "Portable Lamp"),
    TORCHIERE_FLOOR_LAMP(26, "Torchiere Floor Lamp"),
    ARC_FLOOR_LAMP(27, "Arc Floor Lamp"),
    COLUMN_OR_POLE_FLOOR_LAMP(28, "Column or Pole Floor Lamp"),
    STEP_OR_PATH_MARKER(29, "Step or Path Marker"),
    BOLLARD_OR_POST_LIGHT(30, "Bollard or Post Light"),
    FLOOD_OR_SECURITY_LIGHT(31, "Flood or Security Light"),
    STRING_OR_FESTOON_LIGHT(32, "String or Festoon Light"),
    NEON_OR_ACCENT_LIGHT(33, "Neon or Accent Light"),
    FAN_LIGHT_KIT(34, "Fan Light Kit");

    companion object {
        fun fromCode(code: Int): LampFixtureEnum =
            entries.firstOrNull { it.code == code } ?: UNKNOWN

        fun fromStoredName(raw: String?): LampFixtureEnum =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

enum class LampLayoutEnum(val code: Int, val displayName: String) {
    SINGLE(0, "Single Strip"),
    DUAL_PARALLEL(1, "Dual Parallel"),
    DUAL_CORNER_L(2, "Dual Corner (L)"),
    DUAL_OPPOSITE(3, "Dual Opposite"),
    TRIPLE_OR_CLUSTER(4, "Triple / Cluster"),
    QUAD_OR_GRID(5, "Quad / Grid"),
    LINEAR_RUN(6, "Linear Run"),
    PERIMETER_OR_FULL_RADIUS(7, "Perimeter / Radius"),
    ARRAY(8, "Array");

    companion object {
        fun fromCode(code: Int): LampLayoutEnum =
            entries.firstOrNull { it.code == code } ?: SINGLE

        fun fromStoredName(raw: String?): LampLayoutEnum =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SINGLE
    }
}

enum class PlaceContextEnum(val code: Int, val displayName: String) {
    UNSPECIFIED(0, "Unspecified Location"),
    BEDROOM(1, "Bedroom"),
    LIVING_ROOM(2, "Living Room"),
    DINING_ROOM(3, "Dining Room"),
    KITCHEN(4, "Kitchen"),
    BATHROOM(5, "Bathroom"),
    HALLWAY_OR_CORRIDOR(6, "Hallway or Corridor"),
    DOORWAY_OR_HEADER(7, "Doorway or Header"),
    SHELF_OR_FURNITURE(8, "Shelf or Furniture"),
    STAIRWELL_OR_LANDING(9, "Stairwell or Landing"),
    ENTRYWAY_OR_FOYER(10, "Entryway or Foyer"),
    CLOSET_OR_PANTRY(11, "Closet or Pantry"),
    STUDY_OR_HOME_OFFICE(12, "Study or Home Office"),
    GARAGE_OR_WORKSHOP(13, "Garage or Workshop"),
    BASEMENT_OR_ATTIC(14, "Basement or Attic"),
    NURSERY_OR_KIDS_ROOM(15, "Nursery or Kids Room"),
    LOUNGE_OR_MEDIA_ROOM(16, "Lounge or Media Room"),
    COMMERCIAL_OFFICE(17, "Commercial Office"),
    RETAIL_OR_SHOWROOM(18, "Retail or Showroom"),
    HOSPITALITY_OR_LOBBY(19, "Hospitality or Lobby"),
    HEALTHCARE_OR_WARD(20, "Healthcare or Ward"),
    FACTORY_OR_ASSEMBLY_BAY(21, "Factory or Assembly Bay"),
    WAREHOUSE_OR_AISLE(22, "Warehouse or Aisle"),
    CONTROL_ROOM_OR_CABINET(23, "Control Room or Cabinet"),
    YARD_OR_GARDEN(24, "Yard or Garden"),
    PATIO_OR_DECK(25, "Patio or Deck"),
    PATHWAY_OR_DRIVEWAY(26, "Pathway or Driveway"),
    FACADE_OR_PERIMETER(27, "Facade or Perimeter"),
    VEHICLE_OR_CABIN(28, "Vehicle or Cabin");

    companion object {
        fun fromCode(code: Int): PlaceContextEnum =
            entries.firstOrNull { it.code == code } ?: UNSPECIFIED

        fun fromStoredName(raw: String?): PlaceContextEnum =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNSPECIFIED
    }
}

enum class ColorCapabilityEnum(val code: Int, val displayName: String, val description: String) {
    UNKNOWN(0, "Unknown Color", "Unspecified color capability"),
    ON_OFF_ONLY(1, "On/Off Only", "Simple switched output, no color or brightness channel"),
    MONO_COLOR(2, "Mono Color", "Single fixed color"),
    DUAL_COLOR(3, "Dual Color (CCT)", "Two channels / tunable pair (e.g. Warm White + Cool White)"),
    RGB(4, "RGB", "Red, green, blue channels"),
    RGBW(5, "RGBW", "RGB + dedicated white channel");

    companion object {
        fun fromCode(code: Int): ColorCapabilityEnum =
            entries.firstOrNull { it.code == code } ?: UNKNOWN

        fun fromStoredName(raw: String?): ColorCapabilityEnum =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

enum class PowerLifecycleEnum(val code: Int, val displayName: String, val description: String) {
    UNKNOWN(0, "Unknown Power", "Unspecified power lifecycle"),
    ALWAYS_POWERED(1, "Always Powered", "Standby / always-on rail ready for commands/events"),
    HARD_POWERED_ON_DEMAND(2, "Hard Powered On Demand", "Switched / gated rail energized only when active/needed");

    companion object {
        fun fromCode(code: Int): PowerLifecycleEnum =
            entries.firstOrNull { it.code == code } ?: UNKNOWN

        fun fromStoredName(raw: String?): PowerLifecycleEnum =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

enum class ControlModeEnum(val code: Int, val displayName: String, val description: String) {
    MANUAL_ONLY(0, "Manual Only", "Manual control only"),
    AUTOMATIC_ONLY(1, "Automatic Only", "Fully automatic control"),
    MANUAL_AND_AUTOMATIC(2, "Manual & Automatic", "Auto triggers with manual override/fallback");

    companion object {
        fun fromCode(code: Int): ControlModeEnum =
            entries.firstOrNull { it.code == code } ?: MANUAL_ONLY

        fun fromStoredName(raw: String?): ControlModeEnum =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MANUAL_ONLY
    }
}

enum class PhysicalUiEnum(val code: Int, val displayName: String) {
    NONE(0, "None"),
    SINGLE_BUTTON(1, "Single Button"),
    MULTI_BUTTON_OR_PADDLE(2, "Multi-Button / Paddle"),
    ROTARY_OR_DIMMER(3, "Rotary / Dimmer"),
    TOUCH_OR_CAPACITIVE(4, "Touch / Capacitive"),
    BUTTON_AND_DIMMER(5, "Button & Dimmer");

    companion object {
        fun fromCode(code: Int): PhysicalUiEnum =
            entries.firstOrNull { it.code == code } ?: NONE

        fun fromStoredName(raw: String?): PhysicalUiEnum =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

enum class AutoSensorEnum(val code: Int, val displayName: String) {
    NONE(0, "None"),
    PIR(1, "PIR Motion"),
    RADAR_PRESENCE(2, "Radar Presence"),
    CUSTOM_GPIO(3, "Custom GPIO"),
    PIR_AND_RADAR(4, "PIR & Radar"),
    MULTI_SENSOR(5, "Multi-Sensor");

    companion object {
        fun fromCode(code: Int): AutoSensorEnum =
            entries.firstOrNull { it.code == code } ?: NONE

        fun fromStoredName(raw: String?): AutoSensorEnum =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}
