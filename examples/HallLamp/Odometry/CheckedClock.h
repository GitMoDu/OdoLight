#ifndef _HALL_LAMP_ODOMETRY_CHECKED_CLOCK_h_
#define _HALL_LAMP_ODOMETRY_CHECKED_CLOCK_h_

#include <Components/Clock/Model.h>

namespace HallLamp
{
	namespace Odometry
	{
		template<typename ElapsedClock, typename FaultHandler>
		class CheckedClock
		{
		private:
			ElapsedClock& Clock;

		public:
			explicit CheckedClock(ElapsedClock& clock) : Clock(clock) {}

			uint32_t Millis()
			{
				uint32_t value = 0;
				const auto result = Clock.ReadMillis(value);
				if (result != Inertia::Components::Clock::ClockResult::Success)
				{
					FaultHandler::OnError(result);
					while (true) {}
				}
				return value;
			}

			uint32_t Micros()
			{
				uint32_t value = 0;
				const auto result = Clock.ReadMicros(value);
				if (result != Inertia::Components::Clock::ClockResult::Success)
				{
					FaultHandler::OnError(result);
					while (true) {}
				}
				return value;
			}
		};
	}
}

#endif
