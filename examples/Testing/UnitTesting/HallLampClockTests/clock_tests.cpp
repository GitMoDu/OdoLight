#include <assert.h>
#include "../../../HallLamp/Odometry/CheckedClock.h"

using ClockResult = Inertia::Components::Clock::ClockResult;

struct FakeElapsedClock
{
	ClockResult Result = ClockResult::Success;
	uint32_t Value = 0;
	unsigned MillisReads = 0;
	unsigned MicrosReads = 0;

	ClockResult ReadMillis(uint32_t& value)
	{
		++MillisReads;
		if (Result == ClockResult::Success) value = Value;
		return Result;
	}

	ClockResult ReadMicros(uint32_t& value)
	{
		++MicrosReads;
		if (Result == ClockResult::Success) value = Value;
		return Result;
	}
};

struct FaultHandler
{
	static void OnError(ClockResult result) { throw result; }
};

int main()
{
	FakeElapsedClock elapsed{};
	HallLamp::Odometry::CheckedClock<FakeElapsedClock, FaultHandler> clock(elapsed);
	elapsed.Value = 123456;
	assert(clock.Millis() == 123456 && elapsed.MillisReads == 1 && elapsed.MicrosReads == 0);
	elapsed.Value = UINT32_MAX;
	assert(clock.Micros() == UINT32_MAX && elapsed.MicrosReads == 1);

	for (unsigned result = static_cast<unsigned>(ClockResult::NotRunning);
		result <= static_cast<unsigned>(ClockResult::Overflow); ++result)
	{
		elapsed.Result = static_cast<ClockResult>(result);
		bool caught = false;
		try { (void)clock.Millis(); }
		catch (ClockResult actual) { caught = actual == elapsed.Result; }
		assert(caught);
		caught = false;
		try { (void)clock.Micros(); }
		catch (ClockResult actual) { caught = actual == elapsed.Result; }
		assert(caught);
	}
}
