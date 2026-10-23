#ifndef _MODEL_h
#define _MODEL_h

#include <stdint.h>

namespace HallLamp
{
	namespace Sensor
	{
		static constexpr uint32_t PresenceSignalSettleDurationMillis = 500;
		static constexpr uint32_t PollIntervalMillis = 4;
	}

	namespace Animation
	{
		static constexpr uint32_t RampUpDurationMillis = 2000;
		static constexpr uint32_t RampDownDurationMillis = 7000;
		static constexpr uint16_t HuePeriodMillis = 10000;
	}
}

#endif
