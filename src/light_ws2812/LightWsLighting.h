// LightWsLighting.h
// Depends on https://github.com/GitMoDu/light_ws2812
//  and some reshuffling to the source folder for the library to work.
// Update to mainline https://github.com/cpldcpu/light_ws2812 when RGBW is supported.


#ifndef _LIGHTWSLIGHTING_h
#define _LIGHTWSLIGHTING_h

#define USE_HSV

#include "ILighting.h"

#include <WS2812w.h>
#include "Illumination.h"



/// <summary>
/// 
/// OutPin - Digital output pin.
/// LedCount - Number of LEDs to drive.
/// </summary>
template<const uint8_t OutPin, const uint16_t LedCount>
class LightWsLighting : public virtual ILighting
{
private:
	// Disguised cRGBW.
	cRGB Value;

	WS2812W LedDriver;

public:
	LightWsLighting()
		: LedDriver(LedCount)
		, ILighting()
	{}

	void Setup()
	{
		//LedDriver.setOu
		LedDriver.setColorOrderRGBW();

		SetAllOff();
	}

	void SetIllumination(const uint16_t temperature, const uint16_t brightness) final
	{
		// Set all lights to the same RGBW value.
		Illumination::SetIlluminationRGBW(temperature, brightness, Value.r, Value.g, Value.b, Value.w);

		for (uint16_t i = 0; i < LedCount; i++)
		{
			LedDriver.set_crgb_at(i, Value);
		}
		LedDriver.sync();
	}

	void SetAllOff() final
	{
		Value.r = 0;
		Value.g = 0;
		Value.b = 0;
		Value.w = 0;

		for (uint16_t i = 0; i < LedCount; i++)
		{
			LedDriver.set_crgb_at(i, Value);
		}
		LedDriver.sync();
	}
};

#endif