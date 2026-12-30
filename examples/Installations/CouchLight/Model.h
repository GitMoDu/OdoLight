#ifndef _MODEL_h
#define _MODEL_h

#include <IntegerRay.h>
#include <InertiaModel.h>

namespace CouchLight
{
	enum class LampStateEnum : uint8_t
	{
		Boot,
		BootError,
		Running
	};

	namespace BootError
	{
		static constexpr uint16_t None = 0;
		static constexpr uint16_t StripSetupFailed = 1;
		static constexpr uint16_t EngineSetupFailed = 2;
		static constexpr uint16_t StorageInitFailed = 3;
		static constexpr uint16_t OdometryFailed = 4;
		static constexpr uint16_t ClockFailed = 5;
	}

	enum class LightStateEnum : uint8_t
	{
		Off,
		ColoredDim,
		ColoredBright,
		WhiteLighting,
		Fireplace,
		EnumCount
	};

	struct OdometryMetrics
	{
		Inertia::Components::Odometry::counter_t ButtonPressCount;
		Inertia::Components::Odometry::duration_seconds_t OffSeconds;
		Inertia::Components::Odometry::duration_seconds_t ColoredDimSeconds;
		Inertia::Components::Odometry::duration_seconds_t ColoredBrightSeconds;
		Inertia::Components::Odometry::duration_seconds_t WhiteLightingSeconds;
		Inertia::Components::Odometry::duration_seconds_t FireplaceSeconds;
	};

	using OdometryCodec = Inertia::Components::Odometry::Codec::StorageCodec<OdometryMetrics, 1>;

	namespace IdleRevert
	{
		// All timeouts count from the last button press.
		static constexpr uint32_t WhiteTimeoutMillis = 2UL * 60 * 60 * 1000;
		static constexpr uint32_t DimTimeoutMillis = 8UL * 60 * 60 * 1000;
		static constexpr uint32_t OffTimeoutMillis = 24UL * 60 * 60 * 1000;
	}

	namespace ButtonUi
	{
		static constexpr uint32_t LongPressThresholdMicros = 1000000;
		static constexpr uint32_t ShortPressThresholdMicros = 10000;
		static constexpr uint32_t OdometryReportHoldThresholdMicros = 6000000;
	}

	namespace AnimationHueRotate
	{
		static constexpr uint32_t Duration = 1000000 * 27;
		static constexpr IntegerSignal::Trigonometry::angle_t HueShiftRange = IntegerSignal::Trigonometry::GetAngle(190);
	}

	namespace AnimationToColoredDim
	{
		static constexpr uint32_t Duration = 1000000 * 1;

		static constexpr IntegerRay::component_t SaturationValue = (uint32_t(IntegerRay::ColorModel::Internal::COMPONENT_MAX) * 94) / 100;
		// Oklch lightness, roughly the cube root of linear output.
		static constexpr IntegerRay::component_t BrightnessValue = (uint32_t(IntegerRay::ColorModel::Internal::COMPONENT_MAX) * 20) / 100;
	}

	namespace AnimationToColoredBright
	{
		static constexpr uint32_t Duration = 1000000 * 1;

		static constexpr IntegerRay::component_t SaturationValue = (uint32_t(IntegerRay::ColorModel::Internal::COMPONENT_MAX) * 9) / 10;
		// Oklch lightness, roughly the cube root of linear output.
		static constexpr IntegerRay::component_t BrightnessValue = (uint32_t(IntegerRay::ColorModel::Internal::COMPONENT_MAX) * 40) / 100;
	}

	namespace AnimationToFireplace
	{
		static constexpr uint32_t Duration = 1000000 * 2;
		static constexpr IntegerRay::component_t SaturationValue = IntegerRay::ColorModel::Internal::COMPONENT_MAX;
		static constexpr IntegerRay::component_t BrightnessValue = IntegerRay::ColorModel::Internal::COMPONENT_MAX / 5;
		static constexpr uint32_t FlickerPeriodMicros = 1200000;
		static constexpr uint32_t VerticalLayerPhaseOffsetMicros = FlickerPeriodMicros / 4;
		static constexpr IntegerSignal::Trigonometry::angle_t HueRange = IntegerSignal::Trigonometry::GetAngle(36);
	}

	namespace AnimationToWhiteLighting
	{
		static constexpr uint32_t Duration = 1000000 * 2;

		// Hue is warm, saturation biases light towards it.
		// Brightness is limited due to power supply and heat dissipation constraints of the LED strips.
		static const IntegerRay::color_t TopColorValue = IntegerSignal::RgbFraction16::ColorHsv(
			IntegerSignal::Trigonometry::GetAngle(16),
			IntegerSignal::FixedPoint::ScalarFraction::UFraction16::GetScalar<uint32_t>(90, 100),
			IntegerSignal::FixedPoint::ScalarFraction::UFraction16::GetScalar<uint32_t>(80, 100));

		static const IntegerRay::color_t BottomColorValue = IntegerSignal::RgbFraction16::ColorHsv(
			IntegerSignal::Trigonometry::GetAngle(18),
			IntegerSignal::FixedPoint::ScalarFraction::UFraction16::GetScalar<uint32_t>(90, 100),
			IntegerSignal::FixedPoint::ScalarFraction::UFraction16::GetScalar<uint32_t>(40, 100));
	};


	namespace AnimationToOn
	{
		static constexpr uint32_t Duration = 3500000;
		static constexpr uint32_t OnDuration = 500000;
		static constexpr uint32_t OffDuration = 150000;
	};

	namespace AnimationToOff
	{
		static constexpr uint32_t Duration = 1000000 * 3;
		static constexpr uint32_t OffDuration = 500000;
	};
}
#endif