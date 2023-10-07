// LampStateTask.h

#ifndef _LAMPSTATETASK_h
#define _LAMPSTATETASK_h

#define _TASK_OO_CALLBACKS
#include <TaskSchedulerDeclarations.h>

template<class AnimatorTask,
	const uint8_t SensorPin,
	const uint32_t RampUpDuration,
	const uint32_t RampDownDuration>
class LampStateTask : private Task
{
private:
	enum class AnimationStateEnum
	{
		RampUp,
		KeepUp,
		RampDown,
		KeepDown
	};

	AnimationStateEnum AnimationState = AnimationStateEnum::RampUp;

	AnimatorTask& Animator;

public:
	LampStateTask(Scheduler& scheduler, AnimatorTask& animator)
		: Task(TASK_IMMEDIATE, TASK_FOREVER, &scheduler, true)
		, Animator(animator)
	{
		pinMode(SensorPin, INPUT);
	}

	virtual bool Callback() final
	{
		Task::disable();

		if (digitalRead(SensorPin))
		{
			Animator.AnimateTo(RampUpDuration, 145, 65);
		}
		else
		{
			Animator.AnimateTo(RampDownDuration, 0, 14);
		}

		return true;
	}

	void onSensorInterrupt()
	{
		Task::enable();
	}
};
#endif