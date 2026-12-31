#ifndef _FIREPLACE_TUNING_TASK_h
#define _FIREPLACE_TUNING_TASK_h

#if defined(COUCHLIGHT_TUNING)

#include <Arduino.h>
#include <TSchedulerDeclarations.hpp>
#include "FireplaceTuning.h"

// Serial Monitor tuning: send "name value" to change a setting, or "?" to list them.
class FireplaceTuningTask : public TS::Task
{
private:
	static constexpr uint32_t PollPeriodMillis = 50;

	struct Knob
	{
		const char* Name;
		uint8_t CouchLight::FireplaceTuning::Settings::* Field;
	};

	Stream& Port;
	char Line[24]{};
	uint8_t Length = 0;

public:
	FireplaceTuningTask(TS::Scheduler& scheduler, Stream& port)
		: TS::Task(PollPeriodMillis, TASK_FOREVER, &scheduler, false)
		, Port(port)
	{
	}

	void Start()
	{
		enable();
	}

	bool Callback() final
	{
		while (Port.available() > 0)
		{
			const char c = static_cast<char>(Port.read());
			if (c == '\r' || c == '\n')
			{
				if (Length > 0)
				{
					Line[Length] = '\0';
					Run();
					Length = 0;
				}
			}
			else if (Length < sizeof(Line) - 1)
			{
				Line[Length++] = c;
			}
		}

		return true;
	}

private:
	void Run()
	{
		using Settings = CouchLight::FireplaceTuning::Settings;
		static const Knob Knobs[] = {
			{ "Speed", &Settings::Speed },
			{ "Contrast", &Settings::Contrast },
			{ "BottomGlow", &Settings::BottomGlow },
			{ "TopGlow", &Settings::TopGlow },
			{ "BottomWidth", &Settings::BottomWidth },
			{ "TopWidth", &Settings::TopWidth },
			{ "Sparks", &Settings::Sparks },
			{ "Brightness", &Settings::Brightness },
			{ "SparkBrightness", &Settings::SparkBrightness } };

		char* value = strchr(Line, ' ');
		if (value != nullptr)
		{
			*value++ = '\0';
		}

		for (const Knob& knob : Knobs)
		{
			if (value != nullptr && strcasecmp(Line, knob.Name) == 0)
			{
				const long number = atol(value);
				CouchLight::FireplaceTuning::Live.*knob.Field = static_cast<uint8_t>(constrain(number, 0, 255));
			}
		}

		for (const Knob& knob : Knobs)
		{
			Port.print(knob.Name);
			Port.print(' ');
			Port.println(CouchLight::FireplaceTuning::Live.*knob.Field);
		}
	}
};

#endif
#endif
