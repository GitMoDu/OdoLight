// AnimatorTask.h

#ifndef _ANIMATORTASK_h
#define _ANIMATORTASK_h

#define _TASK_OO_CALLBACKS
#include <TaskSchedulerDeclarations.h>

#include <SK6812.h> // https://github.com/Electry/Arduino_SK6812

#include "ColorConverter.h"

template<const uint8_t LedPin,
	const uint8_t LedCount,
	const uint8_t LedSkipCount,
	const uint16_t HuePeriod = 6000>
class AnimatorTask : private Task
{
private:
	struct AnimationPoint
	{
		uint8_t WhiteIntensity = 0;
		uint8_t RgbIntensity = 0;
	};

	class Animation
	{
	public:
		uint32_t StartTimestamp = 0;
		uint32_t DurationMillis = 0;

		AnimationPoint Start{};
		AnimationPoint End{};

		bool Finished = false;

	public:
		const uint8_t GetRgbIntensity(const uint32_t elapsed)
		{
			if (Finished)
			{
				return End.RgbIntensity;
			}
			else
			{
				return ScaleElapsed(elapsed, Start.RgbIntensity, End.RgbIntensity);
			}
		}

		const uint8_t GetWhiteIntensity(const uint32_t elapsed)
		{
			if (Finished)
			{
				return End.WhiteIntensity;
			}
			else
			{
				return ScaleElapsed(elapsed, Start.WhiteIntensity, End.WhiteIntensity);
			}
		}

	private:
		const uint8_t ScaleElapsed(const uint32_t elapsed, const uint8_t start, const uint8_t end)
		{
			return ScaleProgress((uint16_t)(((uint64_t)elapsed * UINT16_MAX) / DurationMillis), start, end);
		}

		const uint8_t ScaleProgress(const uint16_t progress, const uint8_t start, const uint8_t end)
		{
			return (((uint32_t)start * (UINT16_MAX - progress)) / UINT16_MAX)
				+ (((uint32_t)end * progress) / UINT16_MAX);
		}
	};

private:
	SK6812 LedDriver;

private:
	Animation CurrentAnimation{};
	AnimationPoint LastPoint{};

public:
	AnimatorTask(Scheduler& scheduler)
		: Task(50, TASK_FOREVER, &scheduler, true)
		, LedDriver(LedCount)
	{
		pinMode(LedPin, OUTPUT);
		LedDriver.set_output(LedPin);
		SetAllBlack();
	}

public:
	virtual bool Callback() final
	{
		const uint32_t timestamp = millis();
		
		RGBW value{};
		for (uint8_t i = 0; i < LedSkipCount; i++)
		{
			value.r = 0;
			value.g = 0;
			value.b = 0;
			value.w = 0;
			LedDriver.set_rgbw(i, value);
		}

		StepAnimation(timestamp, value);
		for (uint8_t i = LedSkipCount; i < LedCount; i++)
		{
			LedDriver.set_rgbw(i, value);
		}
		LedDriver.sync();

		return true;
	}

public:
	void AnimateTo(const uint32_t animationDuration, const uint8_t whiteIntensity, const uint8_t rgbIntensity)
	{
		if (CurrentAnimation.Finished
			&& CurrentAnimation.End.WhiteIntensity == whiteIntensity
			&& CurrentAnimation.End.RgbIntensity == rgbIntensity)
		{
			// Skip new animation, already there.
		}
		else
		{
			CurrentAnimation.StartTimestamp = millis();
			CurrentAnimation.Finished = false;
			CurrentAnimation.DurationMillis = animationDuration;

			CurrentAnimation.Start.WhiteIntensity = LastPoint.WhiteIntensity;
			CurrentAnimation.Start.RgbIntensity = LastPoint.RgbIntensity;

			CurrentAnimation.End.WhiteIntensity = whiteIntensity;
			CurrentAnimation.End.RgbIntensity = rgbIntensity;
		}
	}

	void SetAllBlack()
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
	void StepAnimation(const uint32_t timestamp, RGBW& value)
	{
		const uint16_t hueElapsed = timestamp % ((uint32_t)HuePeriod + 1);
		const uint16_t hueProgress = (((uint32_t)hueElapsed) * UINT16_MAX) / HuePeriod;
		const uint8_t hue = (((uint32_t)hueProgress) * 191) / UINT16_MAX;

		const uint32_t animationElapsed = timestamp - CurrentAnimation.StartTimestamp;

		if (!CurrentAnimation.Finished && animationElapsed >= CurrentAnimation.DurationMillis)
		{
			CurrentAnimation.Finished = true;
		}

		const uint8_t whiteIntensity = CurrentAnimation.GetWhiteIntensity(animationElapsed);
		const uint8_t rgbIntensity = CurrentAnimation.GetRgbIntensity(animationElapsed);

		const uint8_t saturation = UINT8_MAX;//TODO: UINT8_MAX-(whiteIntensity / 2)?

		ColorConverter::CHSV hsv{};
		hsv.setHSV(hue, saturation, rgbIntensity);

		ColorConverter::CRGB rgb{};
		ColorConverter::HsvToRgb(hsv, rgb);
		value.r = rgb.r;
		value.g = rgb.g;
		value.b = rgb.b;

		value.w = whiteIntensity;

		LastPoint.WhiteIntensity = whiteIntensity;
		LastPoint.RgbIntensity = rgbIntensity;
	}
};
#endif