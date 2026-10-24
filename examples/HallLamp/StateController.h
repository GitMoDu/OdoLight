#ifndef _STATE_CONTROLLER_h
#define _STATE_CONTROLLER_h

#include <TSchedulerDeclarations.hpp>
#include "Model.h"

// Boot enters Idle when its startup animation ends; Idle enters RampUp on stable presence.
// RampUp enters Active when its animation ends.
// Active enters RampDown after the active delay; RampDown enters Idle when its animation ends.
// Presence during RampDown restarts RampUp, and presence during Active resets the delay.
template<const uint8_t SensorPin, typename AnimatorType, typename OverlayAnimatorType>
class StateControllerTask : private TS::Task
{
private:
	AnimatorType& Animator;
	OverlayAnimatorType& OverlayAnimator;
	IntegerRay::Animation::Curves::Root2 RampDownEaseOut{};
	HallLamp::LampStateEnum CurrentState = HallLamp::LampStateEnum::Boot;
	uint32_t StateEnteredAtMillis = 0;
	uint32_t RawPresenceChangedAtMillis = 0;
	uint32_t LastPresenceAtMillis = 0;
	bool RawPresenceSignalLevel = false;
	bool StablePresenceSignalLevel = false;

public:
	StateControllerTask(TS::Scheduler& scheduler, AnimatorType& animator, OverlayAnimatorType& overlayAnimator)
		: TS::Task(HallLamp::Sensor::PollIntervalMillis, TASK_FOREVER, &scheduler, false)
		, Animator(animator)
		, OverlayAnimator(overlayAnimator)
	{}

	void Start()
	{
		pinMode(SensorPin, INPUT);
		RawPresenceSignalLevel = digitalRead(SensorPin);
		const uint32_t timestamp = millis();
		RawPresenceChangedAtMillis = timestamp;
		StablePresenceSignalLevel = false;
		StateEnteredAtMillis = timestamp;
		CurrentState = HallLamp::LampStateEnum::Boot;
		Animator.AnimateBoot(HallLamp::Animation::BootDurationMillis, HallLamp::Animation::IdleColor);
		TS::Task::enable();
	}

	virtual bool Callback() final
	{
		const uint32_t timestamp = millis();
		UpdatePresenceSignal(timestamp);
		UpdateState(timestamp);
		return true;
	}

private:
	void UpdatePresenceSignal(const uint32_t timestamp)
	{
		const bool presenceSignalLevel = digitalRead(SensorPin);
		if (presenceSignalLevel != RawPresenceSignalLevel)
		{
			RawPresenceSignalLevel = presenceSignalLevel;
			RawPresenceChangedAtMillis = timestamp;
		}

		if (StablePresenceSignalLevel != RawPresenceSignalLevel
			&& timestamp - RawPresenceChangedAtMillis >= HallLamp::Sensor::PresenceSignalSettleDurationMillis)
		{
			StablePresenceSignalLevel = RawPresenceSignalLevel;
		}
	}

	void UpdateState(const uint32_t timestamp)
	{
		switch (CurrentState)
		{
		case HallLamp::LampStateEnum::Boot:
			if (timestamp - StateEnteredAtMillis >= HallLamp::Animation::BootDurationMillis)
			{
				CurrentState = HallLamp::LampStateEnum::Idle;
				StateEnteredAtMillis = timestamp;
				OverlayAnimator.AnimateBlendTo(
					HallLamp::Animation::BootDurationMillis,
					IntegerRay::COMPONENT_MAX);
			}
			break;
		case HallLamp::LampStateEnum::Idle:
			if (StablePresenceSignalLevel)
			{
				BeginRampUp(timestamp);
			}
			break;
		case HallLamp::LampStateEnum::RampUp:
			if (timestamp - StateEnteredAtMillis >= HallLamp::Animation::RampUpDurationMillis)
			{
				CurrentState = HallLamp::LampStateEnum::Active;
				StateEnteredAtMillis = timestamp;
				LastPresenceAtMillis = timestamp;
			}
			break;
		case HallLamp::LampStateEnum::Active:
			if (StablePresenceSignalLevel)
			{
				LastPresenceAtMillis = timestamp;
			}
			else if (timestamp - LastPresenceAtMillis >= HallLamp::State::ActiveDelayMillis)
			{
				BeginRampDown(timestamp);
			}
			break;
		case HallLamp::LampStateEnum::RampDown:
			if (StablePresenceSignalLevel)
			{
				BeginRampUp(timestamp);
			}
			else if (timestamp - StateEnteredAtMillis >= HallLamp::Animation::RampDownDurationMillis)
			{
				CurrentState = HallLamp::LampStateEnum::Idle;
				StateEnteredAtMillis = timestamp;
			}
			break;
		}
	}

	void BeginRampUp(const uint32_t timestamp)
	{
		CurrentState = HallLamp::LampStateEnum::RampUp;
		StateEnteredAtMillis = timestamp;
		Animator.AnimateTo(
			HallLamp::Animation::RampUpDurationMillis,
			HallLamp::Animation::ActiveColor);
		OverlayAnimator.AnimateBlendTo(
			HallLamp::Animation::RampUpDurationMillis,
			0);
	}

	void BeginRampDown(const uint32_t timestamp)
	{
		CurrentState = HallLamp::LampStateEnum::RampDown;
		StateEnteredAtMillis = timestamp;
		Animator.AnimateTo(
			HallLamp::Animation::RampDownDurationMillis,
			HallLamp::Animation::IdleColor,
			&RampDownEaseOut);
		OverlayAnimator.AnimateBlendTo(
			HallLamp::Animation::RampDownDurationMillis,
			IntegerRay::COMPONENT_MAX,
			&RampDownEaseOut);
	}
};

#endif
