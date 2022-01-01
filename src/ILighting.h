// ILighting.h

#ifndef _ILIGHTING_h
#define _ILIGHTING_h

#include <stdint.h>

class ILighting
{
public:
	/// <summary>
	/// Turn on illumination mode, with parameters.
	/// </summary>
	/// <param name="temperature">Color temperature in Kelvin.</param>
	/// <param name="brightness">Relative integer brightness, from 0 to UINT16_MAX</param>
	virtual void SetIllumination(const uint16_t temperature, const uint16_t brightness) {}

	/// <summary>
	/// Turn all lights off.
	/// </summary>
	virtual void SetAllOff() {}
};



#endif

