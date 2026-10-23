#ifndef _HALLLAMP_IANIMATOR_H
#define _HALLLAMP_IANIMATOR_H

#include <stdint.h>

namespace HallLamp
{
	class IAnimator
	{
	public:
		virtual ~IAnimator() = default;
		virtual void AnimateTo(const uint32_t durationMillis, const uint8_t whiteIntensity, const uint8_t rgbIntensity) = 0;
	};
}

#endif
