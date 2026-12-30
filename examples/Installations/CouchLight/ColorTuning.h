#ifndef _COLOR_TUNING_h
#define _COLOR_TUNING_h

#include <IntegerRay.h>

namespace CouchLight
{
	namespace ColorTuning
	{
		struct Settings
		{
			// Whitepoint along the Planckian locus. Lower is warmer, with less green and blue.
			uint16_t Kelvin;

			// Blend towards a square curve. Higher is deeper and darker.
			IntegerSignal::FixedPoint::ScalarFraction::ufraction16_t CurveStrength;
		};

		static constexpr uint16_t DimKelvin = IntegerRay::ColorModel::Whitepoint::Planckian::NEUTRAL_TEMPERATURE_KELVIN - 1500;
		static constexpr uint16_t GlobalKelvin = IntegerRay::ColorModel::Whitepoint::Planckian::NEUTRAL_TEMPERATURE_KELVIN -500;


		// Every mode, both strips.
		static constexpr Settings Global{ GlobalKelvin, 0 };

		// Colored dim only, stacked under Global.
		static constexpr Settings Dim{ DimKelvin, 0 };

		using Grader = IntegerRay::ColorModel::Grading::ColorGraderAdapter<
			IntegerRay::ColorModel::Grading::PlanckianWhitepoint<
			IntegerRay::ColorModel::Grading::GammaPower2<
			IntegerRay::ColorModel::Grading::Identity, 0>>>;

		static constexpr bool IsNeutral(const Settings settings)
		{
			return settings.Kelvin == IntegerRay::ColorModel::Whitepoint::Planckian::NEUTRAL_TEMPERATURE_KELVIN
				&& settings.CurveStrength == 0;
		}

		static inline void Configure(Grader& grader, const Settings settings)
		{
			grader.SetTemperatureKelvin(settings.Kelvin);
			grader.SetStrength(settings.CurveStrength);
		}
	}
}

#endif
