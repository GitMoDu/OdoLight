#ifndef _HOMELIGHT_DATE_TIME_MILLISECOND_ACCUMULATOR_h_
#define _HOMELIGHT_DATE_TIME_MILLISECOND_ACCUMULATOR_h_

#include <IntegerSignal.h>

namespace HomeLight
{
	namespace DateTime
	{
		/// <summary>
		/// Consumes elapsed milliseconds, accumulates leftover milliseconds internally 
		/// and computes full elapsed seconds.
		/// Must be updated at least once per millisecond time limit (~49.7 days) to avoid rollover of the internal millisecond counter.
		/// </summary>
		class MillisecondAccumulator
		{
		private:
			uint16_t RemainderMillis = 0;

		public:
			/// <summary>
			/// Consumes the specified number of elapsed milliseconds and returns the number of full seconds.
			/// </summary>
			/// <param name="elapsedMillis">The number of milliseconds to consume.</param>
			/// <returns>The number of full seconds represented by the consumed milliseconds + any carried remainder.</returns>
			uint32_t Consume(const uint32_t elapsedMillis)
			{
				uint32_t elapsedSeconds = elapsedMillis / 1000;
				const uint16_t accumulatedRemainder = static_cast<uint16_t>(
					RemainderMillis + elapsedMillis % 1000);
				if (accumulatedRemainder >= 1000)
				{
					elapsedSeconds++;
					RemainderMillis = accumulatedRemainder - 1000;
				}
				else
				{
					RemainderMillis = accumulatedRemainder;
				}
				return elapsedSeconds;
			}

			uint16_t GetRemainderMillis() const
			{
				return RemainderMillis;
			}

			void Reset()
			{
				RemainderMillis = 0;
			}
		};

	}
}
#endif