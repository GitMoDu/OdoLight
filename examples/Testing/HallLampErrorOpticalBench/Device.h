#ifndef HALL_LAMP_ERROR_OPTICAL_BENCH_DEVICE_H
#define HALL_LAMP_ERROR_OPTICAL_BENCH_DEVICE_H

#include <InertiaModel.h>
#include <Drivers/Clock/AvrTimer1InterruptCounter.h>
#include <Drivers/Light/LedStrip/Sk6812/Model.h>
#include <Drivers/Light/LedStrip/Transport/Avr/RepeatingBitBangTransport.h>
#include <IntegerRay.h>
#include <OdoLightInertiaStripDriver.h>

namespace Device
{
	static constexpr uint32_t InstallationId = 3688327997UL;
	static constexpr uint16_t LedCount = 143;
	static constexpr uint16_t BufferLedCount = 31;
	static constexpr uint16_t PayloadCapacity = 128;
	using Transport = Inertia::Drivers::Light::LedStrip::Transport::Avr::RepeatingBitBangTransport<
		4, LedCount, 28, 3,
		Inertia::Drivers::Light::LedStrip::Sk6812::OutputFormat::Rgbw,
		Inertia::Drivers::Light::LedStrip::Sk6812::Timing::BitBang, 0>;
	using Driver = OdoLight::InertiaStripDriver<Transport,
		IntegerRay::ColorModel::Output::TemplateRgbw<IntegerRay::ColorModel::Output::Grbw,
			IntegerRay::ColorModel::Whitepoint::Temperature::NEUTRAL_WHITE_4500K>,
		Inertia::Drivers::Light::LedStrip::Sk6812::OutputFormat::Rgbw, BufferLedCount>;
}

#endif
