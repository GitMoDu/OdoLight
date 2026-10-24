#ifndef _LAYERED_RAY_DRAWER_h
#define _LAYERED_RAY_DRAWER_h

#include <IntegerRay.h>

class LayeredRayDrawer final : public IntegerRay::IRayDrawer
{
private:
	IntegerRay::IRayDrawer& BaseLayer;
	IntegerRay::IRayDrawer& OverlayLayer;

public:
	LayeredRayDrawer(IntegerRay::IRayDrawer& baseLayer, IntegerRay::IRayDrawer& overlayLayer)
		: BaseLayer(baseLayer)
		, OverlayLayer(overlayLayer)
	{}

	bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t timestamp, const uint16_t frameCounter) override
	{
		// Draw the base layer first until it is complete (returns true).
		if (!BaseLayer.OnDraw(buffer, timestamp, frameCounter))
			return false;

		// Then draw the overlay layer on top until it is complete (returns true).
		return OverlayLayer.OnDraw(buffer, timestamp, frameCounter);
	}
};

#endif
