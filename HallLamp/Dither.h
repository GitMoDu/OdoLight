// Dither.h

#ifndef _DITHER_h
#define _DITHER_h

struct Dither
{
	/// <summary>
	/// 
	/// </summary>
	/// <param name="progress"></param>
	/// <param name="scaleLow"></param>
	/// <param name="scaleHigh"></param>
	/// <returns>Dither scale from low to high.</returns>
	static const uint8_t GetDitherScales(const uint16_t progress, uint8_t& scaleLow, uint8_t& scaleHigh)
	{
		const uint16_t floored = (progress / UINT8_MAX) * UINT8_MAX;
		const int16_t delta = progress - floored;

		if (delta > 0)
		{
			scaleLow = floored / UINT8_MAX;
			scaleHigh = scaleLow + 1;

			return delta;
		}
		else if (delta < 0)
		{
			scaleHigh = floored / UINT8_MAX;
			scaleLow = scaleHigh - 1;

			return UINT8_MAX + delta;
		}
		else
		{
			scaleHigh = progress / UINT8_MAX;
			scaleLow = progress / UINT8_MAX;

			return UINT8_MAX;
		}
	}
};

template<class PixelType, const uint8_t Size>
class DitherPalette
{
public:
	PixelType Palette[Size]{};

public:
	void GetPixelColor(const uint8_t index, PixelType& pixel)
	{
		pixel = Palette[index % Size];
	}
};
#endif

