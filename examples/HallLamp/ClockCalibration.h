#ifndef _HALL_LAMP_CLOCK_CALIBRATION_h_
#define _HALL_LAMP_CLOCK_CALIBRATION_h_

#include <stddef.h>
#include <stdint.h>

namespace HallLamp
{
	namespace ClockCalibration
	{
		static constexpr uint8_t Trials = 5;
		static constexpr uint8_t SamplesPerTrial = 64;

		struct Summary
		{
			uint32_t Total = 0;
			uint32_t Minimum = UINT32_MAX;
			uint32_t Maximum = 0;

			void Add(const uint32_t value)
			{
				Total += value;
				if (value < Minimum) Minimum = value;
				if (value > Maximum) Maximum = value;
			}
		};

		template<typename Timer, typename Transport, typename Micros, typename Wait>
		bool MeasureTrial(Timer& timer, Transport& transport, const uint8_t* buffer, const size_t size,
			Micros rawMicros, Wait wait, const uint16_t spacing, uint32_t& result)
		{
			uint32_t real[2] = {0, 0};
			uint32_t raw[2] = {0, 0};
			for (uint8_t kind = 0; kind < 2; ++kind)
			{
				for (uint8_t sample = 0; sample < SamplesPerTrial; ++sample)
				{
					wait(spacing);
					timer.Begin();
					const uint32_t start = rawMicros();
					const bool ok = kind == 0 || transport.Push(buffer, size);
					const uint32_t end = rawMicros();
					uint32_t elapsed;
					if (!timer.End(elapsed) || !ok) return false;
					real[kind] += elapsed;
					raw[kind] += end - start;
				}
			}
			const int32_t missed = int32_t(real[1]) - int32_t(raw[1])
				- int32_t(real[0]) + int32_t(raw[0]);
			if (missed < 0) return false;
			result = (uint32_t(missed) + SamplesPerTrial / 2) / SamplesPerTrial;
			return true;
		}
	}
}

#endif
