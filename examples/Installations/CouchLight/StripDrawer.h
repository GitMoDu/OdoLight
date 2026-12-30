#ifndef _STRIP_DRAWER_h
#define _STRIP_DRAWER_h

#include <IntegerRay.h>
#include "Model.h"
#include "OklchPalette.h"


class StripDrawer : public IntegerRay::IRayDrawer
{
private:
	using LightStateEnum = CouchLight::LightStateEnum;


private:
	const OklchPalette& Palette;
	IntegerRay::component_t BaseLevel = 0;
	IntegerRay::component_t FilterEnd = 0;
	IntegerRay::component_t WhiteBlend = 0;
	IntegerRay::component_t FireplaceBlend = 0;
	IntegerRay::component_t BrightBlend = 0; // 0 is the dim palette, max is the bright palette.
	uint32_t FireplacePhaseOffsetMicros;
	const uint16_t HiddenFirst;
	const uint16_t HiddenLast;
	const IntegerRay::color_t& WhiteColor;
	LightStateEnum LightState = LightStateEnum::Off;
	IntegerRay::Animation::FieldAnimator<IntegerRay::component_t> AnimatorBaseLevel;
	IntegerRay::Animation::FieldAnimator<IntegerRay::component_t> AnimatorFilterEnd;
	IntegerRay::Animation::FieldAnimator<IntegerRay::component_t> AnimatorWhiteBlend;
	IntegerRay::Animation::FieldAnimator<IntegerRay::component_t> AnimatorFireplaceBlend;
	IntegerRay::Animation::FieldAnimator<IntegerRay::component_t> AnimatorBrightBlend;




public:
	StripDrawer(const OklchPalette& palette, const uint32_t fireplacePhaseOffsetMicros,
		const uint16_t hiddenFirst, const uint16_t hiddenLast, const IntegerRay::color_t& whiteColor)
		: IntegerRay::IRayDrawer()
		, Palette(palette)
		, FireplacePhaseOffsetMicros(fireplacePhaseOffsetMicros % CouchLight::AnimationToFireplace::FlickerPeriodMicros)
		, HiddenFirst(hiddenFirst)
		, HiddenLast(hiddenLast)
		, WhiteColor(whiteColor)
		, AnimatorBaseLevel(BaseLevel)
		, AnimatorFilterEnd(FilterEnd)
		, AnimatorWhiteBlend(WhiteBlend)
		, AnimatorFireplaceBlend(FireplaceBlend)
		, AnimatorBrightBlend(BrightBlend)
	{}


	~StripDrawer() = default;

	void SetLightState(const LightStateEnum lightState)
	{
		if (LightState != lightState)
		{
			const bool wasOff = (LightState == LightStateEnum::Off);

			// The base layer is left untouched under the fireplace, so it can be faded from.
			if (lightState != LightStateEnum::Fireplace)
			{
				AnimatorBaseLevel.Stop();
				AnimatorWhiteBlend.Stop();
			}

			// An unlit base can change palette without a visible blend.
			if (BaseLevel == 0)
			{
				AnimatorBrightBlend.Stop();
				BrightBlend = (lightState == LightStateEnum::ColoredBright) ? IntegerRay::ColorModel::Internal::COMPONENT_MAX : 0;
			}

			switch (lightState)
			{
			case LightStateEnum::ColoredDim:
				AnimatorBaseLevel.AnimateTo(CouchLight::AnimationToColoredDim::Duration, IntegerRay::ColorModel::Internal::COMPONENT_MAX);
				AnimatorWhiteBlend.AnimateTo(CouchLight::AnimationToColoredDim::Duration, 0);
				AnimatorBrightBlend.AnimateTo(CouchLight::AnimationToColoredDim::Duration, 0);
				break;
			case LightStateEnum::ColoredBright:
				AnimatorBaseLevel.AnimateTo(CouchLight::AnimationToColoredBright::Duration, IntegerRay::ColorModel::Internal::COMPONENT_MAX);
				AnimatorWhiteBlend.AnimateTo(CouchLight::AnimationToColoredBright::Duration, 0);
				AnimatorBrightBlend.AnimateTo(CouchLight::AnimationToColoredBright::Duration, IntegerRay::ColorModel::Internal::COMPONENT_MAX);
				break;
			case LightStateEnum::WhiteLighting:
				AnimatorWhiteBlend.AnimateTo(CouchLight::AnimationToWhiteLighting::Duration, IntegerRay::ColorModel::Internal::COMPONENT_MAX);
				break;
			case LightStateEnum::Fireplace:
				AnimatorFireplaceBlend.AnimateTo(CouchLight::AnimationToFireplace::Duration, IntegerRay::ColorModel::Internal::COMPONENT_MAX);
				break;
			case LightStateEnum::Off:
			default:
				AnimatorFilterEnd.Stop();
				AnimatorBaseLevel.AnimateTo(CouchLight::AnimationToOff::Duration, 0);
				AnimatorWhiteBlend.AnimateTo(CouchLight::AnimationToOff::Duration, 0);
				AnimatorFilterEnd.AnimateTo(CouchLight::AnimationToOff::Duration, 0);
				break;
			}

			if (LightState == LightStateEnum::Fireplace)
			{
				// A fully hidden base jumps to its target, so the flames fade straight into the new mode.
				if (FireplaceBlend == IntegerRay::ColorModel::Internal::COMPONENT_MAX)
				{
					SnapBaseTo(lightState);
				}
				AnimatorFireplaceBlend.AnimateTo(GetTransitionDuration(lightState), 0);
			}

			if (wasOff && lightState != LightStateEnum::Off)
			{
				AnimatorFilterEnd.Stop();
				AnimatorFilterEnd.AnimateTo(CouchLight::AnimationToOn::Duration, IntegerRay::ColorModel::Internal::COMPONENT_MAX);
			}

			LightState = lightState;
		}
	}

	virtual bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t timestamp, const uint16_t /*frameCounter*/) override
	{
		AnimatorFilterEnd.Step(timestamp);
		AnimatorWhiteBlend.Step(timestamp);
		AnimatorBaseLevel.Step(timestamp);
		AnimatorFireplaceBlend.Step(timestamp);
		AnimatorBrightBlend.Step(timestamp);

		const IntegerSignal::FixedPoint::ScalarFraction::ufraction32_t progress = IntegerSignal::FixedPoint::ScalarFraction::UFraction32::GetScalar<uint32_t>(
			(timestamp % CouchLight::AnimationHueRotate::Duration),
			CouchLight::AnimationHueRotate::Duration);
		const IntegerSignal::Trigonometry::angle_t hueOffset = IntegerSignal::FixedPoint::ScalarFraction::UFraction32::Fraction(progress, IntegerSignal::Trigonometry::ANGLE_RANGE);

		const bool baseVisible = WhiteBlend < IntegerRay::ColorModel::Internal::COMPONENT_MAX
			&& FireplaceBlend < IntegerRay::ColorModel::Internal::COMPONENT_MAX;
		const IntegerRay::component_t baseGain = GetFadeGain(BaseLevel);
		const IntegerRay::component_t whiteGain = GetFadeGain(WhiteBlend);

		// Gradients and fades span only the visible LEDs.
		const uint16_t count = buffer.GetCount() - HiddenFirst - HiddenLast;
		for (uint16_t i = 0; i < HiddenFirst; ++i)
		{
			buffer.Set(IntegerRay::ColorModel::Internal::FromRGB(0, 0, 0), i);
		}
		for (uint16_t i = 0; i < HiddenLast; ++i)
		{
			buffer.Set(IntegerRay::ColorModel::Internal::FromRGB(0, 0, 0), buffer.GetCount() - 1 - i);
		}

		for (uint16_t index = 0; index < count; ++index)
		{
			const IntegerSignal::FixedPoint::ScalarFraction::ufraction16_t indexProgress = IntegerSignal::FixedPoint::ScalarFraction::UFraction16::GetScalar<uint32_t>(
				index, count - 1);

			const IntegerSignal::Trigonometry::angle_t hue = hueOffset + IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(indexProgress, CouchLight::AnimationHueRotate::HueShiftRange);
			const IntegerRay::component_t filter = GetFilterAt(index, count);
			IntegerRay::color_t color = WhiteColor;

			if (baseVisible)
			{
				const IntegerRay::component_t level = IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(filter, baseGain);
				color = Palette.Get(hue, BrightBlend);
				color.red = IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(level, color.red);
				color.green = IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(level, color.green);
				color.blue = IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(level, color.blue);

				if (whiteGain > 0)
				{
					color = IntegerSignal::RgbFraction16::ColorInterpolateLinear(color, WhiteColor, whiteGain);
				}
			}

			if (FireplaceBlend > 0)
			{
				IntegerRay::color_t flame = GetFireplaceColor(timestamp, index);
				flame.red = IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(filter, flame.red);
				flame.green = IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(filter, flame.green);
				flame.blue = IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(filter, flame.blue);
				color = IntegerSignal::RgbFraction16::ColorInterpolate(color, flame, FireplaceBlend);
			}

			buffer.Set(color, HiddenFirst + index);
		}

		return true; // All pixels animated in a single pass.
	}

private:
	// Cubed so fades stay close to perceptually even, especially at low brightness.
	static IntegerRay::component_t GetFadeGain(const IntegerRay::component_t level)
	{
		return IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(level,
			IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Fraction(level, level));
	}

	static uint32_t GetTransitionDuration(const LightStateEnum lightState)
	{
		switch (lightState)
		{
		case LightStateEnum::ColoredDim:
			return CouchLight::AnimationToColoredDim::Duration;
		case LightStateEnum::ColoredBright:
			return CouchLight::AnimationToColoredBright::Duration;
		case LightStateEnum::WhiteLighting:
			return CouchLight::AnimationToWhiteLighting::Duration;
		case LightStateEnum::Off:
		default:
			return CouchLight::AnimationToOff::Duration;
		}
	}

	void SnapBaseTo(const LightStateEnum lightState)
	{
		switch (lightState)
		{
		case LightStateEnum::ColoredDim:
			BaseLevel = IntegerRay::ColorModel::Internal::COMPONENT_MAX;
			WhiteBlend = 0;
			BrightBlend = 0;
			AnimatorBrightBlend.Stop();
			break;
		case LightStateEnum::ColoredBright:
			BaseLevel = IntegerRay::ColorModel::Internal::COMPONENT_MAX;
			WhiteBlend = 0;
			BrightBlend = IntegerRay::ColorModel::Internal::COMPONENT_MAX;
			AnimatorBrightBlend.Stop();
			break;
		case LightStateEnum::WhiteLighting:
			WhiteBlend = IntegerRay::ColorModel::Internal::COMPONENT_MAX;
			break;
		case LightStateEnum::Off:
		default:
			BaseLevel = 0;
			WhiteBlend = 0;
			break;
		}
		AnimatorBaseLevel.Stop();
		AnimatorWhiteBlend.Stop();
	}

	IntegerRay::color_t GetFireplaceColor(const uint32_t timestamp, const uint16_t index) const
	{
		using Scalar = IntegerSignal::FixedPoint::ScalarFraction::UFraction16;
		const uint32_t period = CouchLight::AnimationToFireplace::FlickerPeriodMicros;
		const uint32_t horizontalPhase = (uint32_t(index) * 733000UL) % period;
		const uint32_t phase = (timestamp % period + FireplacePhaseOffsetMicros + horizontalPhase) % period;
		const uint32_t halfPeriod = period / 2;
		const uint32_t triangle = phase < halfPeriod ? phase : CouchLight::AnimationToFireplace::FlickerPeriodMicros - phase;
		const auto flicker = Scalar::GetScalar<uint32_t>(triangle, halfPeriod);
		const auto hue = Scalar::Fraction(flicker, CouchLight::AnimationToFireplace::HueRange);
		const auto flameBrightness = Scalar::Interpolate(
			flicker,
			static_cast<IntegerRay::component_t>(IntegerRay::ColorModel::Internal::COMPONENT_MAX / 6),
			IntegerRay::ColorModel::Internal::COMPONENT_MAX);
		const auto brightness = Scalar::Fraction(
			Scalar::GetScalar<uint32_t>(flameBrightness, IntegerRay::ColorModel::Internal::COMPONENT_MAX),
			CouchLight::AnimationToFireplace::BrightnessValue);
		return IntegerSignal::RgbFraction16::ColorHsv(
			hue, CouchLight::AnimationToFireplace::SaturationValue, brightness);
	}

	IntegerRay::component_t GetFilterAt(const uint16_t index, const uint16_t count)
	{
		const IntegerSignal::FixedPoint::ScalarFraction::ufraction16_t indexProgress = IntegerSignal::FixedPoint::ScalarFraction::UFraction16::GetScalar<uint32_t>(
			index, count - 1);

		return IntegerSignal::FixedPoint::ScalarFraction::UFraction16::Interpolate(indexProgress, IntegerRay::ColorModel::Internal::COMPONENT_MAX, FilterEnd);
	}
};


#endif

