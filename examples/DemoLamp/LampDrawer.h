#ifndef _DEMO_LAMP_DRAWER_h_
#define _DEMO_LAMP_DRAWER_h_

#include <IntegerRay.h>
#include "Model.h"

namespace DemoLamp
{
	/**
	 * IntegerRay drawer showcasing smooth fixed-point FieldAnimator transitions between
	 * Off, Ambient (slowly rotating HSV gradient with spatial wipe-in), and WarmWhite.
	 */
	class LampDrawer final : public IntegerRay::IRayDrawer
	{
	private:
		using Component = IntegerRay::component_t;
		using UFraction16 = IntegerSignal::FixedPoint::ScalarFraction::UFraction16;
		using UFraction32 = IntegerSignal::FixedPoint::ScalarFraction::UFraction32;

		LightModeEnum Mode = LightModeEnum::Off;
		Component Brightness = 0;
		Component WhiteBlend = 0;
		Component SpatialFill = 0;

		IntegerRay::Animation::Curves::Root2 EaseOutCurve{};
		IntegerRay::Animation::FieldAnimator<Component> BrightnessAnimator;
		IntegerRay::Animation::FieldAnimator<Component> WhiteBlendAnimator;
		IntegerRay::Animation::FieldAnimator<Component> SpatialFillAnimator;

	public:
		LampDrawer()
			: IntegerRay::IRayDrawer()
			, BrightnessAnimator(Brightness)
			, WhiteBlendAnimator(WhiteBlend)
			, SpatialFillAnimator(SpatialFill)
		{}

		LightModeEnum GetMode() const
		{
			return Mode;
		}

		bool IsLit() const
		{
			return Mode != LightModeEnum::Off;
		}

		void SetMode(const LightModeEnum targetMode, const uint32_t transitionDurationMicros = Animation::ModeTransitionDurationMicros)
		{
			if (Mode == targetMode) return;

			const bool turningOnFromOff = (Mode == LightModeEnum::Off);
			Mode = targetMode;

			BrightnessAnimator.Stop();
			WhiteBlendAnimator.Stop();
			SpatialFillAnimator.Stop();

			switch (targetMode)
			{
			case LightModeEnum::Ambient:
				BrightnessAnimator.SetCurve(&EaseOutCurve);
				BrightnessAnimator.AnimateTo(transitionDurationMicros, Animation::AmbientBrightness);
				WhiteBlendAnimator.SetCurve(nullptr);
				WhiteBlendAnimator.AnimateTo(transitionDurationMicros, 0);
				if (turningOnFromOff)
				{
					SpatialFillAnimator.SetCurve(&EaseOutCurve);
					SpatialFillAnimator.AnimateTo(Animation::WipeOnDurationMicros, IntegerRay::COMPONENT_MAX);
				}
				break;

			case LightModeEnum::WarmWhite:
				BrightnessAnimator.SetCurve(&EaseOutCurve);
				BrightnessAnimator.AnimateTo(transitionDurationMicros, Animation::AmbientBrightness);
				WhiteBlendAnimator.SetCurve(&EaseOutCurve);
				WhiteBlendAnimator.AnimateTo(transitionDurationMicros, IntegerRay::COMPONENT_MAX);
				if (turningOnFromOff)
				{
					SpatialFillAnimator.SetCurve(&EaseOutCurve);
					SpatialFillAnimator.AnimateTo(Animation::WipeOnDurationMicros, IntegerRay::COMPONENT_MAX);
				}
				break;

			case LightModeEnum::Off:
			default:
				BrightnessAnimator.SetCurve(&EaseOutCurve);
				BrightnessAnimator.AnimateTo(Animation::FadeOffDurationMicros, 0);
				WhiteBlendAnimator.SetCurve(&EaseOutCurve);
				WhiteBlendAnimator.AnimateTo(Animation::FadeOffDurationMicros, 0);
				SpatialFillAnimator.SetCurve(&EaseOutCurve);
				SpatialFillAnimator.AnimateTo(Animation::FadeOffDurationMicros, 0);
				break;
			}
		}

		bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t timestampMicros, const uint16_t) override
		{
			BrightnessAnimator.Step(timestampMicros);
			WhiteBlendAnimator.Step(timestampMicros);
			SpatialFillAnimator.Step(timestampMicros);

			const uint16_t count = buffer.GetCount();
			if (count == 0) return true;

			if (Brightness == 0 && WhiteBlend == 0)
			{
				for (uint16_t index = 0; index < count; ++index)
				{
					buffer.Set(IntegerRay::COLOR_BLACK, index);
				}
				return true;
			}

			const auto cycleProgress = UFraction32::GetScalar<uint32_t>(
				timestampMicros % Animation::HueRotatePeriodMicros,
				Animation::HueRotatePeriodMicros);
			const IntegerSignal::Trigonometry::angle_t hueOffset =
				UFraction32::Fraction(cycleProgress, IntegerSignal::Trigonometry::ANGLE_RANGE);

			const uint32_t maxIndex = count > 1 ? uint32_t(count - 1) : 1UL;

			for (uint16_t index = 0; index < count; ++index)
			{
				const auto position = UFraction16::GetScalar<uint32_t>(index, maxIndex);
				const IntegerSignal::Trigonometry::angle_t hue =
					hueOffset + UFraction16::Fraction(position, Animation::HueGradientSpan);

				IntegerRay::color_t color = IntegerSignal::RgbFraction16::ColorHsv(
					hue,
					Animation::AmbientSaturation,
					Brightness);

				if (WhiteBlend > 0)
				{
					color = IntegerSignal::RgbFraction16::ColorInterpolate(
						color,
						Animation::WarmWhiteColor,
						WhiteBlend);
				}

				if (SpatialFill < IntegerRay::COMPONENT_MAX)
				{
					const Component mask = UFraction16::Interpolate(position, IntegerRay::COMPONENT_MAX, SpatialFill);
					color.red = UFraction16::Fraction(mask, color.red);
					color.green = UFraction16::Fraction(mask, color.green);
					color.blue = UFraction16::Fraction(mask, color.blue);
				}

				buffer.Set(color, index);
			}

			return true;
		}
	};
}

#endif
