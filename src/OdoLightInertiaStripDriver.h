#ifndef _ODOLIGHT_INERTIA_STRIP_DRIVER_h_
#define _ODOLIGHT_INERTIA_STRIP_DRIVER_h_

#include <InertiaModel.h>
#include <IntegerRay.h>

namespace OdoLight
{
	/**
	 * Thin integration adapter bridging Inertia's staged ExternalBufferDriver to
	 * IntegerRay's IExternalBufferStripDriver interface.
	 */
	template<typename Driver, typename RayFormat, typename InertiaFormat, uint16_t LedCount>
	class InertiaStripDriver : public IntegerRay::IExternalBufferStripDriver
	{
	private:
		static_assert(RayFormat::CHANNEL_COUNT == InertiaFormat::ChannelCount,
			"IntegerRay and Inertia strip formats must have the same channel count.");

		using InertiaDriverType = ::Inertia::Components::Light::Strip::ExternalBufferDriver<
			Driver, InertiaFormat, LedCount>;

		InertiaDriverType InnerDriver;

	public:
		using color_t = RayFormat;

		explicit InertiaStripDriver(Driver& driver)
			: InnerDriver(driver)
		{}

		Driver& GetTransport()
		{
			return InnerDriver.GetTransport();
		}

		const Driver& GetTransport() const
		{
			return InnerDriver.GetTransport();
		}

		uint32_t GetFrameCount() const
		{
			return InnerDriver.GetFrameCount();
		}

		bool Setup()
		{
			return InnerDriver.Start();
		}

		void Stop()
		{
			InnerDriver.Stop();
		}

		uint16_t GetCount() override
		{
			return InnerDriver.GetCount();
		}

		bool IsReady() override
		{
			return InnerDriver.IsReady();
		}

		bool SetBuffer(const uint8_t* buffer, const size_t size) override
		{
			return InnerDriver.SetBuffer(buffer, size);
		}

		bool Push() override
		{
			return InnerDriver.Push();
		}
	};
}

#endif
