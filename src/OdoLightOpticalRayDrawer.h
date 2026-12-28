#ifndef _ODOLIGHT_OPTICAL_RAY_DRAWER_h_
#define _ODOLIGHT_OPTICAL_RAY_DRAWER_h_

#include <InertiaModel.h>
#include <IntegerRay.h>

namespace OdoLight
{
	/**
	 * Thin integration adapter bridging Inertia's ParallelLaneRenderer to
	 * IntegerRay's IRayDrawer interface via IOpticalPixelSink.
	 */
	template<uint16_t BlobLeds, uint16_t MaxPayloadBytes, uint16_t GapLeds, uint8_t Lanes,
		uint16_t MaxLedCount = 0>
	class OpticalRayDrawer final : public IntegerRay::IRayDrawer
	{
	public:
		using RendererType = ::Inertia::Components::SmokeSignals::Optical::ParallelLaneRenderer<
			BlobLeds, MaxPayloadBytes, GapLeds, Lanes,
			::Inertia::Components::SmokeSignals::Optical::LaneModeEnum::Monochrome, MaxLedCount>;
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
				const IntegerRay::color_t color = active
					? (colorMask != 0 ? OnColor : LowColor)
					: IntegerRay::ColorModel::Internal::BLACK;
				Buffer.Set(color, index);
			}
		};

		RendererType Renderer{};
		IntegerRay::color_t OnColor;
		IntegerRay::color_t LowColor;

	public:
		explicit OpticalRayDrawer(
			const IntegerRay::color_t onColor = { 20, 20, 20 },
			const IntegerRay::color_t lowColor = { 5, 5, 5 })
			: OnColor(onColor), LowColor(lowColor) {}

		ErrorEnum Start(const uint8_t* payload, const uint16_t size)
		{
			return Renderer.Start(payload, size);
		}

		void Cancel() { Renderer.Cancel(); }
		bool IsActive() const { return Renderer.IsActive(); }
		ErrorEnum GetLastError() const { return Renderer.GetLastError(); }

		bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t timestamp, const uint16_t) override
		{
			BufferSink sink(buffer, OnColor, LowColor);
			Renderer.Render(sink, timestamp);
			return true;
		}
	};
}

#endif
