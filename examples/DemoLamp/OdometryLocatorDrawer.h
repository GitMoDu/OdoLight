#ifndef _DEMO_LAMP_ODOMETRY_LOCATOR_DRAWER_h_
#define _DEMO_LAMP_ODOMETRY_LOCATOR_DRAWER_h_

#include <IntegerRay.h>
#include "Device.h"

namespace DemoLamp
{
	/**
	 * Lights the optical lane blobs in steady white before the optical report starts,
	 * giving the OdoLight Android app a stable target to lock onto.
	 */
	template<typename OpticalDrawerType>
	class OdometryLocatorDrawer final : public IntegerRay::IRayDrawer
	{
	public:
		bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t, const uint16_t) override
		{
			const auto white = IntegerRay::ColorModel::Internal::FromRGB(
				Device::Optical::HighBrightness,
				Device::Optical::HighBrightness,
				Device::Optical::HighBrightness);
			for (uint16_t index = 0; index < buffer.GetCount(); ++index)
			{
				const bool inLane = index < OpticalDrawerType::RequiredLedCount
					&& index % (Device::Optical::BlobLeds + Device::Optical::GapLeds) < Device::Optical::BlobLeds;
				buffer.Set(inLane ? white : IntegerRay::ColorModel::Internal::BLACK, index);
			}
			return true;
		}
	};
}

#endif
