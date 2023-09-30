// ColorConverter.h

#ifndef _COLORCONVERTER_h
#define _COLORCONVERTER_h

#include <stdint.h>

class ColorConverter
{
private:
	// Divide the color wheel into four sections, 64 elements each
	static const uint8_t HSV_SECTION_4 = 0x40;

public:
	struct CHSV {
		union {
			struct {
				union {
					/// Color hue. 
					/// This is an 8-bit value representing an angle around
					/// the color wheel. Where 0 is 0°, and 255 is 358°.
					uint8_t hue;
					uint8_t h;  ///< @copydoc hue
				};
				union {
					/// Color saturation. 
					/// This is an 8-bit value representing a percentage.
					uint8_t saturation;
					uint8_t sat;  ///< @copydoc saturation
					uint8_t s;    ///< @copydoc saturation
				};
				union {
					/// Color value (brightness). 
					/// This is an 8-bit value representing a percentage.
					uint8_t value;
					uint8_t val;  ///< @copydoc value
					uint8_t v;    ///< @copydoc value
				};
			};
			/// Access the hue, saturation, and value data as an array. 
			/// Where:
			/// * `raw[0]` is the hue
			/// * `raw[1]` is the saturation
			/// * `raw[2]` is the value
			uint8_t raw[3];
		};

		/// Assign new HSV values
		/// @param ih input hue
		/// @param is input saturation
		/// @param iv input value
		void setHSV(uint8_t ih, uint8_t is, uint8_t iv)
		{
			h = ih;
			s = is;
			v = iv;
		}
	};

	/// Representation of an RGB pixel (Red, Green, Blue)
	struct CRGB {
		union {
			struct {
				union {
					uint8_t r;    ///< Red channel value
					uint8_t red;  ///< @copydoc r
				};
				union {
					uint8_t g;      ///< Green channel value
					uint8_t green;  ///< @copydoc g
				};
				union {
					uint8_t b;     ///< Blue channel value
					uint8_t blue;  ///< @copydoc b
				};
			};
			/// Access the red, green, and blue data as an array. 
			/// Where:
			/// * `raw[0]` is the red value
			/// * `raw[1]` is the green value
			/// * `raw[2]` is the blue value
			uint8_t raw[3];
		};
	};

public:



	static void HsvToRgb(const CHSV& hsv, CRGB& rgb)
	{
		// Convert hue, saturation and brightness ( HSV/HSB ) to RGB
		// "Dimming" is used on saturation and brightness to make
		// the output more visually linear.

		// Apply dimming curves
		const uint8_t value = hsv.val;
		const uint8_t saturation = hsv.sat;

		// The brightness floor is minimum number that all of
		// R, G, and B will be set to.
		const uint8_t invsat = 255 - saturation;
		const uint8_t brightness_floor = (value * invsat) / 256;

		// The color amplitude is the maximum amount of R, G, and B
		// that will be added on top of the brightness_floor to
		// create the specific hue desired.
		const uint8_t color_amplitude = value - brightness_floor;

		// Figure out which section of the hue wheel we're in,
		// and how far offset we are withing that section
		const uint8_t section = hsv.hue / HSV_SECTION_4; // 0..2
		const uint8_t offset = hsv.hue % HSV_SECTION_4;  // 0..63

		const uint8_t rampup = offset; // 0..63
		const uint8_t rampdown = (HSV_SECTION_4 - 1) - offset; // 63..0

		// We now scale rampup and rampdown to a 0-255 range -- at least
		// in theory, but here's where architecture-specific decsions
		// come in to play:
		// To scale them up to 0-255, we'd want to multiply by 4.
		// But in the very next step, we multiply the ramps by other
		// values and then divide the resulting product by 256.
		// So which is faster?
		//   ((ramp * 4) * othervalue) / 256
		// or
		//   ((ramp    ) * othervalue) /  64
		// It depends on your processor architecture.
		// On 8-bit AVR, the "/ 256" is just a one-cycle register move,
		// but the "/ 64" might be a multicycle shift process. So on AVR
		// it's faster do multiply the ramp values by four, and then
		// divide by 256.
		// On ARM, the "/ 256" and "/ 64" are one cycle each, so it's
		// faster to NOT multiply the ramp values by four, and just to
		// divide the resulting product by 64 (instead of 256).
		// Moral of the story: trust your profiler, not your insticts.

		// Since there's an AVR assembly version elsewhere, we'll
		// assume what we're on an architecture where any number of
		// bit shifts has roughly the same cost, and we'll remove the
		// redundant math at the source level:

		//  // scale up to 255 range
		//  //rampup *= 4; // 0..252
		//  //rampdown *= 4; // 0..252

		// compute color-amplitude-scaled-down versions of rampup and rampdown
		const uint8_t rampup_amp_adj = (rampup * color_amplitude) / (256 / 4);
		const uint8_t rampdown_amp_adj = (rampdown * color_amplitude) / (256 / 4);

		// add brightness_floor offset to everything
		const uint8_t rampup_adj_with_floor = rampup_amp_adj + brightness_floor;
		const uint8_t rampdown_adj_with_floor = rampdown_amp_adj + brightness_floor;


		if (section) {
			if (section == 1) {
				// section 1: 0x40..0x7F
				rgb.r = brightness_floor;
				rgb.g = rampdown_adj_with_floor;
				rgb.b = rampup_adj_with_floor;
			}
			else {
				// section 2; 0x80..0xBF
				rgb.r = rampup_adj_with_floor;
				rgb.g = brightness_floor;
				rgb.b = rampdown_adj_with_floor;
			}
		}
		else {
			// section 0: 0x00..0x3F
			rgb.r = rampdown_adj_with_floor;
			rgb.g = rampup_adj_with_floor;
			rgb.b = brightness_floor;
		}
	}
};
#endif