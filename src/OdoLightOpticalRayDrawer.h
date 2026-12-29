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
		uint16_t MaxLedCount = 0,
		::Inertia::Components::SmokeSignals::Optical::LaneModeEnum LaneMode
		= ::Inertia::Components::SmokeSignals::Optical::LaneModeEnum::Monochrome>
	class OpticalRayDrawer final : public IntegerRay::IRayDrawer
	{
	public:
		using RendererType = ::Inertia::Components::SmokeSignals::Optical::ParallelLaneRenderer<
			BlobLeds, MaxPayloadBytes, GapLeds, Lanes, LaneMode, MaxLedCount>;
		using SenderType = typename RendererType::SenderType;
		using ErrorEnum = typename RendererType::ErrorEnum;

		static constexpr uint8_t LaneCount = RendererType::LaneCount;
		static constexpr uint32_t RequiredLedCount = RendererType::RequiredLedCount;

		using MicrosSourceCallback = uint32_t (*)(void*);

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

		RendererType Renderer{};
		IntegerRay::color_t OnColor;
		IntegerRay::color_t LowColor;
		MicrosSourceCallback MicrosSource = nullptr;
		void* MicrosContext = nullptr;

		uint32_t NowMicros() const
		{
			return MicrosSource != nullptr ? MicrosSource(MicrosContext) : micros();
		}

	public:
		explicit OpticalRayDrawer(
			const IntegerRay::color_t onColor = { 20, 20, 20 },
			const IntegerRay::color_t lowColor = { 5, 5, 5 },
			const MicrosSourceCallback microsSource = nullptr,
			void* const microsContext = nullptr)
			: OnColor(onColor)
			, LowColor(lowColor)
			, MicrosSource(microsSource)
			, MicrosContext(microsContext)
		{}

		void SetMicrosSource(const MicrosSourceCallback microsSource, void* const microsContext = nullptr)
		{
			MicrosSource = microsSource;
			MicrosContext = microsContext;
		}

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
			return Renderer.Render(sink, NowMicros());
		}
	};
}

#endif
