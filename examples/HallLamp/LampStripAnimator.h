#ifndef _LAMP_STRIP_ANIMATOR_h
#define _LAMP_STRIP_ANIMATOR_h

#include "Model.h"

template<const uint16_t LedSkipCount = 0>
class LampStripAnimator final : public IntegerRay::IRayDrawer
{
private:
	using Component = IntegerRay::component_t;

private:
	static constexpr uint32_t PaletteSeed = (uint32_t(Device::Version::Major) << 24)
		| (uint32_t(Device::Version::Minor) << 16);

private:
	IntegerRay::color_t StartColor = IntegerRay::COLOR_BLACK;
	IntegerRay::color_t TargetColor = IntegerRay::COLOR_BLACK;
	IntegerRay::color_t CurrentColor = IntegerRay::COLOR_BLACK;

	Component Progress = 0;
	IntegerRay::Animation::FieldAnimator<Component> ProgressAnimator;
	IntegerRay::Animation::IAnimatorCurve* Curve = nullptr;
	uint32_t AnimationDurationMicros = 0;
	uint32_t AnimationStartedAtMicros = 0;
	bool AnimationTimingStarted = false;
	bool BootPaletteActive = false;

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
		BootPaletteActive = false;
		StartAnimation(durationMillis, targetColor, curve);
	}

	void AnimateBoot(const uint32_t durationMillis, const IntegerRay::color_t targetColor)
	{
		BootPaletteActive = true;
		StartAnimation(durationMillis, targetColor, nullptr);
	}

	bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t timestamp, const uint16_t) override
	{
		ProgressAnimator.Step(timestamp);
		CurrentColor = IntegerSignal::RgbFraction16::ColorInterpolate(
			StartColor,
			TargetColor,
			Progress);

		const uint16_t count = buffer.GetCount();
		const bool drawBootPalette = BootPaletteActive && Progress < IntegerRay::COMPONENT_MAX;
		Component bootValue = 0;
		Component colorTransitionProgress = 0;
		uint32_t hueShift = 0;
		if (drawBootPalette)
		{
			const Component bootMaximum = IntegerSignal::MaxValue(
				IntegerSignal::MaxValue(TargetColor.red, TargetColor.green),
				TargetColor.blue);
			const Component transitionStart = IntegerRay::COMPONENT_MAX / 2;
			const Component paletteProgress = Progress < transitionStart
				? Component(uint32_t(Progress) * 2)
				: IntegerRay::COMPONENT_MAX;
			bootValue = IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(
				paletteProgress, bootMaximum);
			if (Progress > transitionStart)
			{
				colorTransitionProgress = IntegerSignal::FixedPoint::ScalarFraction::UFraction16::GetScalar<Component>(
					Progress - transitionStart, transitionStart);
			}
			const uint32_t fullTurn = uint32_t(IntegerSignal::Trigonometry::ANGLE_RANGE) + 1;
			hueShift = (uint32_t(Progress) * fullTurn) / IntegerRay::COMPONENT_MAX;
		}

		for (uint16_t index = 0; index < count; ++index)
		{
			if (index < LedSkipCount)
			{
				buffer.Set(IntegerRay::COLOR_BLACK, index);
				continue;
			}

			if (!drawBootPalette)
			{
				buffer.Set(CurrentColor, index);
				continue;
			}

			const uint32_t palette = GetPaletteValue(index);
			const IntegerSignal::Trigonometry::angle_t hue = IntegerSignal::Trigonometry::angle_t(
				(palette >> 16) + hueShift);
			const Component saturation = Component(
				IntegerSignal::FixedPoint::ScalarFraction::UFraction16::FRACTION_1X / 2
				+ (palette & 0x3FFF));
			const IntegerRay::color_t paletteColor = IntegerSignal::RgbFraction16::ColorHsv(
				hue, saturation, bootValue);
			buffer.Set(IntegerSignal::RgbFraction16::ColorInterpolate(
				paletteColor, TargetColor, colorTransitionProgress), index);
		}

		return true;
	}

private:
	void StartAnimation(
		const uint32_t durationMillis,
		const IntegerRay::color_t targetColor,
		IntegerRay::Animation::IAnimatorCurve* curve)
	{
		StartColor = CurrentColor;
		TargetColor = targetColor;
		Progress = 0;
		AnimationDurationMicros = durationMillis * 1000UL;
		Curve = curve;
		AnimationTimingStarted = false;
		ProgressAnimator.SetCurve(curve);
		ProgressAnimator.AnimateTo(AnimationDurationMicros, IntegerRay::COMPONENT_MAX);
	}

	static uint32_t GetPaletteValue(const uint16_t pixelIndex)
	{
		uint32_t value = PaletteSeed
			^ (uint32_t(pixelIndex + 1) * 0x9E3779B9UL);
		value ^= value >> 16;
		value *= 0x7FEB352DUL;
		value ^= value >> 15;
		return value;
	}
};

#endif
