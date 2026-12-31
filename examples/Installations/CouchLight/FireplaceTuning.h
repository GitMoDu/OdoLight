#ifndef _FIREPLACE_TUNING_h
#define _FIREPLACE_TUNING_h

#include <stdint.h>

namespace CouchLight
{
	namespace FireplaceTuning
	{
		struct Settings
		{
			uint8_t Speed;       // Flame and spark motion, 100 is fast.
			uint8_t Contrast;    // Flicker depth. Lower is calmer, higher is wilder.
			uint8_t BottomGlow;  // Always-on ember layer over the whole strip, 0-100.
			uint8_t TopGlow;
			uint8_t BottomWidth; // Centred flame width, % of the strip.
			uint8_t TopWidth;
			uint8_t Sparks;      // Chance of each spark slot firing, 0-100.
			uint8_t Brightness;  // % of full output.
			uint8_t SparkBrightness;
		};

		// ---- Edit these. ----
		static constexpr Settings Default{
			60,  // Speed
			150, // Contrast
			22,  // BottomGlow
			16,  // TopGlow
			80,  // BottomWidth
			30,  // TopWidth
			35,  // Sparks
			35,  // Brightness
			70   // SparkBrightness
		};

#if defined(COUCHLIGHT_TUNING)
		// Adjustable over USB serial while running.
		static Settings Live = Default;
#else
		static constexpr Settings Live = Default;
#endif
	}
}

#endif
