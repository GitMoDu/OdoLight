#ifndef _OKLCH_PALETTE_h
#define _OKLCH_PALETTE_h

#include <IntegerRay.h>
#include "Model.h"
#include "ColorTuning.h"

// Oklch is too slow to evaluate while animating, so the hue circle of each colored mode is sampled once at boot.
class OklchPalette
{
private:
	static constexpr uint8_t IndexShift = 10;
	static constexpr uint8_t Size = 64;
	static constexpr uint16_t StepMask = (1 << IndexShift) - 1;

	static_assert(IntegerSignal::Trigonometry::ANGLE_RANGE == UINT16_MAX,
		"Palette indexing expects a 16 bit angle.");

	IntegerRay::color_t Dim[Size]{};
	IntegerRay::color_t Bright[Size]{};

public:
	void Build()
	{
		CouchLight::ColorTuning::Grader dimGrader{};
		CouchLight::ColorTuning::Configure(dimGrader, CouchLight::ColorTuning::Dim);

		for (uint8_t i = 0; i < Size; ++i)
		{
			const IntegerSignal::Trigonometry::angle_t hue = static_cast<IntegerSignal::Trigonometry::angle_t>(uint16_t(i) << IndexShift);

			Dim[i] = dimGrader.Grade(IntegerSignal::RgbFraction16::ColorOklchPastel(
				CouchLight::AnimationToColoredDim::BrightnessValue, CouchLight::AnimationToColoredDim::SaturationValue, hue), i);
			Bright[i] = IntegerSignal::RgbFraction16::ColorOklchRelative(
				CouchLight::AnimationToColoredBright::BrightnessValue, CouchLight::AnimationToColoredBright::SaturationValue, hue);
		}
	}

	// A bright blend of 0 is the dim palette, max is the bright palette.
	IntegerRay::color_t Get(const IntegerSignal::Trigonometry::angle_t hue, const IntegerRay::component_t brightBlend) const
	{
		if (brightBlend == 0)
		{
			return Sample(Dim, hue);
		}
		if (brightBlend == IntegerRay::ColorModel::Internal::COMPONENT_MAX)
		{
			return Sample(Bright, hue);
		}
		return IntegerSignal::RgbFraction16::ColorInterpolateLinear(Sample(Dim, hue), Sample(Bright, hue), brightBlend);
	}

private:
	static IntegerRay::color_t Sample(const IntegerRay::color_t(&table)[Size], const IntegerSignal::Trigonometry::angle_t hue)
	{
		const uint8_t index = static_cast<uint16_t>(hue) >> IndexShift;
		const IntegerSignal::FixedPoint::ScalarFraction::ufraction16_t fraction =
			(static_cast<uint16_t>(hue) & StepMask) << (15 - IndexShift);

		return IntegerSignal::RgbFraction16::ColorInterpolateLinear(table[index], table[(index + 1) % Size], fraction);
	}
};

#endif
