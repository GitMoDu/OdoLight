#ifndef _ODOLIGHT_OPTICAL_RAY_DRAWER_h_
#define _ODOLIGHT_OPTICAL_RAY_DRAWER_h_

#include <InertiaModel.h>
#include <IntegerRay.h>

namespace OdoLight
{
	/**
	 * Thin integration adapter bridging Inertia's ParallelLaneRenderer to
	 * IntegerRay's IRayDrawer interface via IOpticalPixelSink.
	 *
	 * Uses its own real-time TimeSourceType (defaulting to Inertia's
	 * ArduinoMicrosSource) rather than RayEngine's frame-congruent animation
	 * timestamp, since optical cell pacing may hold RayEngine in Drawing
	 * between symbol transitions.
	 */
	template<uint16_t BlobLeds, uint16_t MaxPayloadBytes, uint16_t GapLeds, uint8_t Lanes,
		uint16_t MaxLedCount = 0,
		::Inertia::Components::SmokeSignals::Optical::LaneModeEnum LaneMode
		= ::Inertia::Components::SmokeSignals::Optical::LaneModeEnum::Monochrome,
		typename TimeSourceType = ::Inertia::Components::Clock::ArduinoMicrosSource>
	class OpticalRayDrawer final : public IntegerRay::IRayDrawer
	{
	public:
		using RendererType = ::Inertia::Components::SmokeSignals::Optical::ParallelLaneRenderer<
			BlobLeds, MaxPayloadBytes, GapLeds, Lanes, LaneMode, MaxLedCount>;
		using SenderType = typename RendererType::SenderType;
		using ErrorEnum = typename RendererType::ErrorEnum;

		static constexpr uint8_t LaneCount = RendererType::LaneCount;
		static constexpr uint32_t RequiredLedCount = RendererType::RequiredLedCount;

	private:
		struct BufferSink final : ::Inertia::Components::SmokeSignals::Optical::IOpticalPixelSink
		{
			IntegerRay::IRayBuffer& Buffer;
			const IntegerRay::color_t OnColor;
			const IntegerRay::color_t LowColor;

			BufferSink(IntegerRay::IRayBuffer& buffer,
				const IntegerRay::color_t onColor,
				const IntegerRay::color_t lowColor)
				: Buffer(buffer), OnColor(onColor), LowColor(lowColor)
			{}

			uint16_t GetPixelCount() const override
			{
				return Buffer.GetCount();
			}

			void SetPixel(const uint16_t index, const bool active, const uint8_t colorMask) override
			{
				IntegerRay::color_t color = IntegerRay::ColorModel::Internal::BLACK;
				if (active)
				{
					color.red = (colorMask & 4) ? OnColor.red : LowColor.red;
					color.green = (colorMask & 2) ? OnColor.green : LowColor.green;
					color.blue = (colorMask & 1) ? OnColor.blue : LowColor.blue;
				}
				Buffer.Set(color, index);
			}
		};

		static TimeSourceType& DefaultTimeSource()
		{
			static TimeSourceType instance{};
			return instance;
		}

		RendererType Renderer{};
		TimeSourceType& TimeSource;
		IntegerRay::color_t OnColor;
		IntegerRay::color_t LowColor;

	public:
		explicit OpticalRayDrawer(
			const IntegerRay::color_t onColor = { 20, 20, 20 },
			const IntegerRay::color_t lowColor = { 5, 5, 5 })
			: OpticalRayDrawer(DefaultTimeSource(), onColor, lowColor)
		{}

		explicit OpticalRayDrawer(
			TimeSourceType& timeSource,
			const IntegerRay::color_t onColor = { 20, 20, 20 },
			const IntegerRay::color_t lowColor = { 5, 5, 5 })
			: TimeSource(timeSource)
			, OnColor(onColor)
			, LowColor(lowColor)
		{}

		ErrorEnum Start(const uint8_t* payload, const uint16_t size)
		{
			return Renderer.Start(payload, size);
		}

		void Cancel() { Renderer.Cancel(); }
		bool IsActive() const { return Renderer.IsActive(); }
		ErrorEnum GetLastError() const { return Renderer.GetLastError(); }

		bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t, const uint16_t) override
		{
			BufferSink sink(buffer, OnColor, LowColor);
			return Renderer.Render(sink, TimeSource.Micros());
		}
	};
}

#endif
