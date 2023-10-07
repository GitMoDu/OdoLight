// AnimatorTask.h

#ifndef _ANIMATORTASK_h
#define _ANIMATORTASK_h

#define _TASK_OO_CALLBACKS
#include <TaskSchedulerDeclarations.h>

#include <SK6812.h> // https://github.com/Electry/Arduino_SK6812

#include "ColorConverter.h"
#include "Animation.h"
#include "Dither.h"


struct HallAnimationPoint
{
	uint16_t WhiteIntensity = 0;
	uint16_t RgbIntensity = 0;
	uint16_t HueProgress = 0;
};

template<const uint16_t HuePeriod>
class HallAnimation : public Animation::TemplateAnimator<HallAnimationPoint>
{
private:
	using BaseAnimation = Animation::TemplateAnimator<HallAnimationPoint>;

	using BaseAnimation::Start;
	using BaseAnimation::End;
	using BaseAnimation::Finished;

	using BaseAnimation::ScaleElapsed;
	using BaseAnimation::ScaleProgress;

protected:
	virtual void StepPoint(const uint32_t timestamp, const uint32_t animationElapsed, HallAnimationPoint& animationPoint) final
	{
		const uint16_t hueElapsed = timestamp % ((uint32_t)HuePeriod + 1);
		animationPoint.HueProgress = (((uint32_t)hueElapsed) * UINT16_MAX) / HuePeriod;

		if (Finished)
		{
			animationPoint.WhiteIntensity = End.WhiteIntensity;
		}
		else
		{
			animationPoint.WhiteIntensity = ScaleElapsed(animationElapsed, Start.WhiteIntensity, End.WhiteIntensity);
		}
		if (Finished)
		{
			animationPoint.RgbIntensity = End.RgbIntensity;
		}
		else
		{
			animationPoint.RgbIntensity = ScaleElapsed(animationElapsed, Start.RgbIntensity, End.RgbIntensity);
		}
	}

	virtual const bool AnimateToPoint(HallAnimationPoint& startPoint, HallAnimationPoint& endPoint) final
	{
		if (Finished
			&& End.WhiteIntensity == endPoint.WhiteIntensity
			&& End.RgbIntensity == endPoint.RgbIntensity)
		{
			// Skip new animation, already there.
			return false;
		}
		else
		{
			Start.WhiteIntensity = startPoint.WhiteIntensity;
			Start.RgbIntensity = startPoint.RgbIntensity;

			End.WhiteIntensity = endPoint.WhiteIntensity;
			End.RgbIntensity = endPoint.RgbIntensity;

			return true;
		}
	}
};

template<const uint8_t LedPin,
	const uint8_t LedCount,
	const uint8_t LedSkipCount,
	const uint16_t HuePeriod = 6000>
class AnimatorTask : private Task
{
private:
	SK6812 LedDriver;

private:
	HallAnimation<HuePeriod> CurrentAnimation{};
	HallAnimationPoint LastPoint{};

	static const uint8_t DitherModulus = 8;

	DitherPalette<RGBW, DitherModulus> Dither{};

public:
	AnimatorTask(Scheduler& scheduler)
		: Task(5, TASK_FOREVER, &scheduler, true)
		, LedDriver(LedCount)
	{
		pinMode(LedPin, OUTPUT);
		LedDriver.set_output(LedPin);
		SetAllOff();
	}

public:


	virtual bool Callback() final
	{
		digitalWrite(LED_BUILTIN, !digitalRead(LED_BUILTIN));
		const uint32_t timestamp = millis();

		// Get values and store them in the latest point.
		CurrentAnimation.Step(timestamp, LastPoint);

		UpdateDitherPalette(LastPoint);

		RGBW value{};
		// Clear skip LEDs.
		for (uint8_t i = 0; i < LedSkipCount; i++)
		{
			value.r = 0;
			value.g = 0;
			value.b = 0;
			value.w = 0;
			LedDriver.set_rgbw(i, value);
		}

		// Set the Dither patterned values for each active LED.
		for (uint8_t i = LedSkipCount; i < LedCount; i++)
		{
			Dither.GetPixelColor(i - LedSkipCount, value);
			LedDriver.set_rgbw(i, value);
		}

		// Push the latest framebuffer to the LED strip.
		LedDriver.sync();

		return true;
	}

public:
	void AnimateTo(const uint32_t animationDuration, const uint8_t whiteIntensity, const uint8_t rgbIntensity)
	{
		HallAnimationPoint newPoint{};
		newPoint.WhiteIntensity = (uint16_t)whiteIntensity * UINT8_MAX;
		newPoint.RgbIntensity = (uint16_t)rgbIntensity * UINT8_MAX;

		CurrentAnimation.AnimateTo(animationDuration, LastPoint, newPoint);
	}

	void SetAllOff()
	{
		RGBW value{};
		value.r = 0;
		value.g = 0;
		value.b = 0;
		value.w = 0;

		for (uint8_t i = 0; i < LedCount; i++)
		{
			LedDriver.set_rgbw(i, value);
		}
		LedDriver.sync();
	}

private:
	void GetRgbw(RGBW& value, const uint8_t hue, const uint8_t whiteIntensity, const uint8_t rgbIntensity)
	{
		const uint8_t saturation = UINT8_MAX - (whiteIntensity / 5);
		const uint8_t limitedHue = (((uint16_t)hue) * 191) / UINT8_MAX;

		ColorConverter::CHSV hsv{};
		hsv.setHSV(limitedHue, saturation, rgbIntensity);

		ColorConverter::CRGB rgb{};
		ColorConverter::HsvToRgb(hsv, rgb);
		value.r = rgb.r;
		value.g = rgb.g;
		value.b = rgb.b;

		value.w = whiteIntensity;
	}

	void UpdateDitherPalette(HallAnimationPoint& animationPoint)
	{
		uint8_t whiteLow = 0;
		uint8_t whiteHigh = 0;
		uint8_t rgbLow = 0;
		uint8_t rgbHigh = 0;
		uint8_t hueLow = 0;
		uint8_t hueHigh = 0;

		const uint8_t whiteScale = Dither::GetDitherScales(animationPoint.WhiteIntensity, whiteLow, whiteHigh);
		const uint8_t rgbScale = Dither::GetDitherScales(animationPoint.RgbIntensity, rgbLow, rgbHigh);
		const uint8_t hueScale = Dither::GetDitherScales(animationPoint.HueProgress, hueLow, hueHigh);

		for (uint8_t i = 0; i < DitherModulus; i++)
		{
			const uint8_t ditherProgress = ((uint16_t)i * UINT8_MAX) / DitherModulus;

			uint8_t white = 0;
			uint8_t rgb = 0;
			uint8_t hue = 0;

			if (whiteScale >= ditherProgress)
			{
				white = whiteHigh;
			}
			else
			{
				white = whiteLow;
			}

			if (rgbScale >= ditherProgress)
			{
				rgb = rgbHigh;
			}
			else
			{
				rgb = rgbLow;
			}

			if (hueScale >= ditherProgress)
			{
				hue = hueHigh;
			}
			else
			{
				hue = hueLow;
			}

			GetRgbw(Dither.Palette[i], hue, white, rgb);
		}
	}
};
#endif