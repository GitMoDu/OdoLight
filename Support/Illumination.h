// Illumination.h
// Depends on https://github.com/GitMoDu/IntegerResponseCurve


#ifndef _ILLUMINATION_h
#define _ILLUMINATION_h

#include <RootCurve.h>


class Illumination
{
private:
	static Root2CurveU16 RootU16;

public:
	/// <summary>
	/// Set the RGBW values for a single light.
	/// </summary>
	/// <param name="temperature">Color temperature in Kelvin.</param>
	/// <param name="brightness">Relative integer brightness, from 0 to UINT16_MAX</param>
	/// <param name="RGBW value">Reference to value channels to be written.</param>
	static void SetIlluminationRGBW(const uint16_t temperature,
		const uint16_t brightness,
		uint8_t& r,
		uint8_t& g,
		uint8_t& b,
		uint8_t& w) {

		// W channel is only applied brightness curve, scaled to the square root.
		w = RootU16.Process((brightness * UINT8_MAX)) / UINT16_MAX;

		// Fixed color for now, missing stuff.
		const uint8_t rRaw = UINT8_MAX;
		const uint8_t gRaw = rRaw / 4;
		const uint8_t bRaw = gRaw / 4;


		// Apply brightness curve.
		r = ((brightness * rRaw) / UINT16_MAX);
		g = ((brightness * gRaw) / UINT16_MAX);
		b = ((brightness * bRaw) / UINT16_MAX);
	}
};
#endif

