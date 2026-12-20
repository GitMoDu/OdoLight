#ifndef _LAMP_STRIP_ANIMATOR_h
#define _LAMP_STRIP_ANIMATOR_h

#include "Model.h"

template<const uint16_t LedSkipCount = 0>
class LampStripAnimator final : public IntegerRay::IRayDrawer
{
private:
	using Component = IntegerRay::component_t;

	IntegerRay::color_t StartColor = IntegerRay::COLOR_BLACK;
	IntegerRay::color_t TargetColor = IntegerRay::COLOR_BLACK;
	IntegerRay::color_t CurrentColor = IntegerRay::COLOR_BLACK;

	Component Progress = 0;
	IntegerRay::Animation::FieldAnimator<Component> ProgressAnimator;

public:
	LampStripAnimator()
		: IntegerRay::IRayDrawer()
		, ProgressAnimator(Progress)
	{}

	void AnimateTo(
		const uint32_t durationMillis,
		const IntegerRay::color_t targetColor,
		IntegerRay::Animation::IAnimatorCurve* curve = nullptr)
	{
		StartColor = CurrentColor;
		TargetColor = targetColor;
		Progress = 0;
		ProgressAnimator.SetCurve(curve);
		ProgressAnimator.AnimateTo(durationMillis * 1000UL, IntegerRay::COMPONENT_MAX);
	}

	bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t timestamp, const uint16_t) override
	{
		ProgressAnimator.Step(timestamp);
		CurrentColor = IntegerSignal::RgbFraction16::ColorInterpolate(
			StartColor,
			TargetColor,
			Progress);

		const uint16_t count = buffer.GetCount();
		for (uint16_t index = 0; index < count; ++index)
			buffer.Set(index < LedSkipCount ? IntegerRay::COLOR_BLACK : CurrentColor, index);

		return true;
	}
};

#endif
