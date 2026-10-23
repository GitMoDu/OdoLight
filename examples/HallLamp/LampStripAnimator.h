#ifndef _LAMPSTRIPANIMATOR_h
#define _LAMPSTRIPANIMATOR_h

#include <IntegerRay.h>
#include "IAnimator.h"
#include "Model.h"

template<const uint16_t HuePeriodMillis, const uint16_t LedSkipCount = 0>
class LampStripAnimator final : public IntegerRay::IRayDrawer, public HallLamp::IAnimator
{
private:
	static constexpr uint32_t HuePeriodMicros = uint32_t(HuePeriodMillis) * 1000UL;
	using Component = IntegerRay::component_t;
	using Fraction = IntegerSignal::FixedPoint::ScalarFraction::UFraction16;

	Component WhiteIntensity = 0;
	Component RgbIntensity = 0;
	IntegerRay::Animation::FieldAnimator<Component> WhiteAnimator;
	IntegerRay::Animation::FieldAnimator<Component> RgbAnimator;

	static Component ToComponent(const uint8_t intensity)
	{
		return Fraction::GetScalar<uint8_t>(intensity, UINT8_MAX);
	}

public:
	LampStripAnimator()
		: IntegerRay::IRayDrawer()
		, WhiteAnimator(WhiteIntensity)
		, RgbAnimator(RgbIntensity)
	{}

	void AnimateTo(const uint32_t durationMillis, const uint8_t whiteIntensity, const uint8_t rgbIntensity) override
	{
		const uint32_t durationMicros = durationMillis * 1000UL;
		WhiteAnimator.AnimateTo(durationMicros, ToComponent(whiteIntensity));
		RgbAnimator.AnimateTo(durationMicros, ToComponent(rgbIntensity));
	}

	bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t timestamp, const uint16_t) override
	{
		WhiteAnimator.Step(timestamp);
		RgbAnimator.Step(timestamp);

		const uint32_t hueElapsed = timestamp % HuePeriodMicros;
		const IntegerSignal::FixedPoint::ScalarFraction::ufraction32_t hueProgress =
			IntegerSignal::FixedPoint::ScalarFraction::UFraction32::GetScalar<uint32_t>(hueElapsed, HuePeriodMicros);
		const IntegerSignal::Trigonometry::angle_t hue =
			IntegerSignal::FixedPoint::ScalarFraction::UFraction32::Fraction(
				hueProgress, IntegerSignal::Trigonometry::ANGLE_RANGE);

		for (uint16_t index = 0; index < buffer.GetCount(); ++index)
		{
			if (index < LedSkipCount)
			{
				buffer.Set(IntegerRay::COLOR_BLACK, index);
				continue;
			}

			IntegerRay::color_t color = IntegerSignal::RgbFraction16::ColorHsv(
				hue, IntegerRay::COMPONENT_MAX, RgbIntensity);
			color.red = IntegerSignal::MinValue(static_cast<Component>(color.red + WhiteIntensity), IntegerRay::COMPONENT_MAX);
			color.green = IntegerSignal::MinValue(static_cast<Component>(color.green + WhiteIntensity), IntegerRay::COMPONENT_MAX);
			color.blue = IntegerSignal::MinValue(static_cast<Component>(color.blue + WhiteIntensity), IntegerRay::COMPONENT_MAX);
			buffer.Set(color, index);
		}

		return true;
	}
};

#endif
