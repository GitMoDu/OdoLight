#ifndef _ROTATING_SEGMENT_ANIMATOR_h
#define _ROTATING_SEGMENT_ANIMATOR_h

#include <IntegerTrigonometry16.h>
#include <IntegerRay.h>
#include "Model.h"

template<const uint16_t LedSkipCount = 0>
class RotatingSegmentAnimator final : public IntegerRay::IRayDrawer
{
private:
	using Component = IntegerRay::component_t;

	static_assert(HallLamp::Animation::RotatingSegmentPeriodMillis > 0,
		"The rotating segment period must be greater than zero.");
	static_assert(HallLamp::Animation::RotatingSegmentCycleCount > 0,
		"The rotating segment cycle count must be greater than zero.");

	Component BlendProgress = 0;
	IntegerRay::Animation::FieldAnimator<Component> BlendProgressAnimator;

public:
	RotatingSegmentAnimator()
		: IntegerRay::IRayDrawer()
		, BlendProgressAnimator(BlendProgress)
	{}

	void AnimateBlendTo(
		const uint32_t durationMillis,
		const Component targetProgress,
		IntegerRay::Animation::IAnimatorCurve* curve = nullptr)
	{
		BlendProgressAnimator.SetCurve(curve);
		BlendProgressAnimator.AnimateTo(durationMillis * 1000UL, targetProgress);
	}

	bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t timestamp, const uint16_t) override
	{
		BlendProgressAnimator.Step(timestamp);
		if (BlendProgress == 0)
			return true;

		const uint16_t count = buffer.GetCount();
		if (count <= LedSkipCount)
			return true;

		const uint16_t activeCount = count - LedSkipCount;
		const uint32_t periodMicros = HallLamp::Animation::RotatingSegmentPeriodMillis * 1000UL;
		static constexpr uint32_t FullTurn = uint32_t(IntegerSignal::Trigonometry::ANGLE_RANGE) + 1;
		const IntegerSignal::Trigonometry::angle_t timeAngle = IntegerSignal::Trigonometry::angle_t(
			(uint64_t(timestamp % periodMicros) * FullTurn) / periodMicros);

		for (uint16_t index = LedSkipCount; index < count; ++index)
		{
			const uint16_t offset = index - LedSkipCount;
			const IntegerSignal::Trigonometry::angle_t spatialAngle = IntegerSignal::Trigonometry::angle_t(
				(uint64_t(offset) * HallLamp::Animation::RotatingSegmentCycleCount * FullTurn) / activeCount);
			const IntegerSignal::Trigonometry::angle_t angle = IntegerSignal::Trigonometry::angle_t(
				uint32_t(spatialAngle) - timeAngle);
			const IntegerSignal::FixedPoint::ScalarFraction::fraction32_t sine =
				IntegerSignal::Trigonometry::Sine32(angle);
			const int32_t boundedSine = IntegerSignal::LimitValue(sine,
				IntegerSignal::FixedPoint::ScalarFraction::Fraction32::FRACTION_1X_NEGATIVE,
				IntegerSignal::FixedPoint::ScalarFraction::Fraction32::FRACTION_1X);
			const uint32_t sineBlend = uint32_t(int64_t(boundedSine)
				+ IntegerSignal::FixedPoint::ScalarFraction::UFraction32::FRACTION_1X / 2);
			const IntegerRay::color_t sineColor{
				IntegerSignal::FixedPoint::ScalarFraction::UFraction32::Fraction(sineBlend, HallLamp::Animation::RotatingSegmentColor.red),
				IntegerSignal::FixedPoint::ScalarFraction::UFraction32::Fraction(sineBlend, HallLamp::Animation::RotatingSegmentColor.green),
				IntegerSignal::FixedPoint::ScalarFraction::UFraction32::Fraction(sineBlend, HallLamp::Animation::RotatingSegmentColor.blue)
			};
			const IntegerRay::color_t blendColor{
				IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(BlendProgress, sineColor.red),
				IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(BlendProgress, sineColor.green),
				IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(BlendProgress, sineColor.blue)
			};

			buffer.Add(blendColor, index);
		}

		return true;
	}
};

#endif
