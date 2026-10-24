#ifndef _MODEL_h
#define _MODEL_h

#include <IntegerRay.h>

namespace HallLamp
{
	enum class LampStateEnum
	{
		Boot,
		Idle,
		RampUp,
		Active,
		RampDown
	};

	namespace Sensor
	{
		static constexpr uint32_t PresenceSignalSettleDurationMillis = 50;
		static constexpr uint32_t PollIntervalMillis = 4;
	}

	namespace Animation
	{
		static constexpr uint32_t BootDurationMillis = 6000;

		static constexpr uint32_t RampUpDurationMillis = 1500;
		static constexpr uint32_t RampDownDurationMillis = 30000;
		static constexpr uint32_t RotatingSegmentPeriodMillis = 6000;
		static constexpr uint8_t RotatingSegmentCycleCount = 5;

		static constexpr IntegerRay::color_t IdleColor = IntegerSignal::RgbFraction16::Color8(15, 0, 0);
		static constexpr IntegerRay::color_t ActiveColor = IntegerSignal::RgbFraction16::Color8(255, 125, 80);
		static constexpr IntegerRay::color_t RotatingSegmentColor = IntegerSignal::RgbFraction16::Color8(30, 3, 2);
	}

	namespace State
	{
		static constexpr uint32_t ActiveDelayMillis = 6000;
	}
}

#endif
