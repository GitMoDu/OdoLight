#ifndef _COUCH_LIGHT_ODOMETRY_LOCATOR_DRAWER_h_
#define _COUCH_LIGHT_ODOMETRY_LOCATOR_DRAWER_h_

#include <IntegerRay.h>
#include "Device.h"

namespace CouchLight
{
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
				const bool lane = index < OpticalDrawerType::RequiredLedCount
					&& index % (Device::Optical::BlobLeds + Device::Optical::GapLeds) < Device::Optical::BlobLeds;
				buffer.Set(lane ? white : IntegerRay::ColorModel::Internal::BLACK, index);
			}
			return true;
		}
	};
}

#endif
