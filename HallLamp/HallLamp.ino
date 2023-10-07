
#define _TASK_OO_CALLBACKS
#define _TASK_SLEEP_ON_IDLE_RUN
#include <TaskScheduler.h>

#include "AnimatorTask.h"
#include "LampStateTask.h"


static const uint8_t TOTAL_LED_COUNT = 143;
static const uint8_t SKIP_LED_COUNT = 1;
static const uint8_t USED_LED_COUNT = TOTAL_LED_COUNT - SKIP_LED_COUNT;

static const uint8_t INPUT_PIN = 2;
static const uint8_t LED_OUPUT_PIN = 4;


const uint32_t RAMP_UP_DURATION = 2000;
const uint32_t RAMP_DOWN_DURATION = 7000;
const uint16_t HUE_PERIOD_MILLIS = 5000;

// Process scheduler.
Scheduler SchedulerBase;
// 

using LampAnimatorTask = AnimatorTask<LED_OUPUT_PIN, TOTAL_LED_COUNT, SKIP_LED_COUNT, HUE_PERIOD_MILLIS>;

LampAnimatorTask Animator(SchedulerBase);
LampStateTask<LampAnimatorTask, INPUT_PIN, RAMP_UP_DURATION, RAMP_DOWN_DURATION> LampManager(SchedulerBase, Animator);


void setup()
{
	pinMode(INPUT_PIN, INPUT);
	pinMode(LED_BUILTIN, OUTPUT);
	digitalWrite(LED_BUILTIN, LOW);


	attachInterrupt(digitalPinToInterrupt(INPUT_PIN), onSensorInterrupt, CHANGE);
}

void loop()
{
	SchedulerBase.execute();
}

void onSensorInterrupt()
{
	LampManager.onSensorInterrupt();
}