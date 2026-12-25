#ifndef _ODOLIGHT_OPTICAL_RAY_DRAWER_h_
#define _ODOLIGHT_OPTICAL_RAY_DRAWER_h_

#include <InertiaModel.h>
#include <IntegerRay.h>

namespace OdoLight
{
	/**
	 * Payload-agnostic IntegerRay drawer that renders Inertia SmokeSignals parallel optical lanes
	 * onto an addressable LED strip.
	 */
	template<uint16_t BlobLeds, uint16_t MaxPayloadBytes, uint16_t GapLeds, uint8_t Lanes>
	class OpticalRayDrawer final : public IntegerRay::IRayDrawer
	{
	public:
		using SenderType = ::Inertia::Components::SmokeSignals::Optical::ProtocolDetail::ParallelTransmitter<Lanes, MaxPayloadBytes>;
		using ErrorEnum = ::Inertia::Components::SmokeSignals::Optical::ProtocolDetail::ErrorEnum;

		static constexpr uint8_t LaneCount = Lanes;
		static constexpr uint32_t RequiredLedCount = uint32_t(BlobLeds) * Lanes + uint32_t(GapLeds) * (Lanes - 1);

	private:
		SenderType Sender{};
		IntegerRay::color_t OnColor;
		IntegerRay::color_t LowColor;

	public:
		explicit OpticalRayDrawer(
			const IntegerRay::color_t onColor = { 20, 20, 20 },
			const IntegerRay::color_t lowColor = { 5, 5, 5 })
			: OnColor(onColor), LowColor(lowColor) {}

		ErrorEnum Start(const uint8_t* payload, const uint16_t size)
		{
			return Sender.Start(payload, size);
		}

		void Cancel() { Sender.Cancel(); }
		bool IsActive() const { return Sender.IsActive(); }
		ErrorEnum GetLastError() const { return Sender.GetLastError(); }

		bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t timestamp, const uint16_t) override
		{
			const uint16_t count = buffer.GetCount();
			if (Sender.IsActive())
			{
				if (count < RequiredLedCount) { Sender.Fail(ErrorEnum::InvalidPayload); }
				else { Sender.Step(timestamp); }
			}

			const uint32_t stride = uint32_t(BlobLeds) + GapLeds;
			for (uint16_t index = 0; index < count; ++index)
			{
				IntegerRay::color_t color = IntegerRay::ColorModel::Internal::BLACK;
				if (Sender.IsActive() && index < RequiredLedCount && index % stride < BlobLeds)
				{
					const uint8_t lane = static_cast<uint8_t>(index / stride);
					color = Sender.IsHigh(lane) ? OnColor : LowColor;
				}
				buffer.Set(color, index);
			}
			return true;
		}
	};
}

#endif
