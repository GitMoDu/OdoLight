#ifndef _DEMO_LAMP_MODEL_h_
#define _DEMO_LAMP_MODEL_h_

#include <IntegerRay.h>

namespace DemoLamp
{
	enum class LampStateEnum : uint8_t
	{
		Boot,
		LocatingOdometry,
		SendingOdometry,
		BootError,
		Running
	};

	enum class LightModeEnum : uint8_t
	{
		Off,
		Ambient,
		WarmWhite
	};

	namespace BootError
	{
		static constexpr uint16_t None = 0;
		static constexpr uint16_t StripSetupFailed = 1;
		static constexpr uint16_t EngineSetupFailed = 2;
	}

	namespace Button
	{
		static constexpr uint32_t PollIntervalMillis = 5;
		static constexpr uint32_t DebounceDurationMillis = 30;
		static constexpr uint32_t LongPressDurationMillis = 800;

		// Used only when DEMO_LAMP_SIMULATE_BUTTON is defined.
		static constexpr uint32_t SimulatedCyclePeriodMillis = 10000;
	}

	namespace Animation
	{
		static constexpr uint32_t BootFadeDurationMicros = 2000000UL;
		static constexpr uint32_t ModeTransitionDurationMicros = 1200000UL;
		static constexpr uint32_t FadeOffDurationMicros = 1500000UL;
		static constexpr uint32_t WipeOnDurationMicros = 1800000UL;

		// Ambient mode: slowly rotating HSV color gradient along the strip.
		static constexpr uint32_t HueRotatePeriodMicros = 24000000UL;
		static constexpr IntegerSignal::Trigonometry::angle_t HueGradientSpan =
			IntegerSignal::Trigonometry::GetAngle(140);
		static constexpr IntegerRay::component_t AmbientSaturation =
			(uint32_t(IntegerRay::COMPONENT_MAX) * 9UL) / 10UL;
		static constexpr IntegerRay::component_t AmbientBrightness =
			IntegerRay::COMPONENT_MAX / 5;

		// WarmWhite mode: comfortable warm functional lighting (bench-safe current draw).
		static constexpr IntegerRay::color_t WarmWhiteColor =
			IntegerSignal::RgbFraction16::Color8(180, 115, 50);
	}
}

#endif
