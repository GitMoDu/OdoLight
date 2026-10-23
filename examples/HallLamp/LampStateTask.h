// LampStateTask.h

#ifndef _LAMPSTATETASK_h
#define _LAMPSTATETASK_h

#include <TSchedulerDeclarations.hpp>
#include "IAnimator.h"
#include "Model.h"

template<const uint8_t SensorPin>
class LampStateTask : private TS::Task
{
private:
	HallLamp::IAnimator& Animator;

	uint32_t PresenceSignalChangedAtMillis = 0;
	bool LastPresenceSignalLevel = true;
	bool IsWaitingForStablePresenceSignal = true;

public:
	LampStateTask(TS::Scheduler& scheduler, HallLamp::IAnimator& animator)
		: TS::Task(TASK_IMMEDIATE, TASK_FOREVER, &scheduler, true)
		, Animator(animator)
	{
		pinMode(SensorPin, INPUT);
	}

	virtual bool Callback() final
	{
		const bool presenceSignalLevel = digitalRead(SensorPin);
		const uint32_t timestamp = millis();

		if (presenceSignalLevel != LastPresenceSignalLevel)
		{
			LastPresenceSignalLevel = presenceSignalLevel;
			PresenceSignalChangedAtMillis = timestamp;
			IsWaitingForStablePresenceSignal = true;
		}

		if (IsWaitingForStablePresenceSignal && timestamp - PresenceSignalChangedAtMillis >= HallLamp::Sensor::PresenceSignalSettleDurationMillis)
		{
			IsWaitingForStablePresenceSignal = false;
			if (presenceSignalLevel)
			{
				Animator.AnimateTo(HallLamp::Animation::RampUpDurationMillis, 155, 85);
			}
			else
			{
				Animator.AnimateTo(HallLamp::Animation::RampDownDurationMillis, 0, 40);
			}
		}

		if (IsWaitingForStablePresenceSignal)
		{
			TS::Task::enableDelayed(HallLamp::Sensor::PollIntervalMillis);
			return true;
		}
		else
		{
			TS::Task::disable();
			return false;
		}
	}

	void onSensorInterrupt()
	{
		TS::Task::enable();
	}
};
#endif