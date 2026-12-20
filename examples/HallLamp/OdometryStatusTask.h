#ifndef _HALL_LAMP_ODOMETRY_STATUS_TASK_h_
#define _HALL_LAMP_ODOMETRY_STATUS_TASK_h_

#include <TSchedulerDeclarations.hpp>
#include "Odometry/Model.h"

namespace HallLamp
{
	namespace Odometry
	{
		template<typename OdometryManagerType, uint32_t UpdatePeriodMillis>
		class StatusTask : private TS::Task
		{
		private:
			OdometryManagerType& Manager;

		public:
			StatusTask(TS::Scheduler& scheduler, OdometryManagerType& manager)
				: TS::Task(UpdatePeriodMillis, TASK_FOREVER, &scheduler, false)
				, Manager(manager)
			{}

			void Start()
			{
				TS::Task::enableDelayed(0);
			}

			bool Callback() final
			{
				const Record& record = Manager.GetCurrentRecord();
				Serial.println(F("Odometry state"));
				Serial.print(F("Odometry start date: "));
				Serial.print(record.Base.OdometryStartDate.Year);
				Serial.print('-');
				Serial.print(static_cast<unsigned int>(record.Base.OdometryStartDate.Month));
				Serial.print('-');
				Serial.println(static_cast<unsigned int>(record.Base.OdometryStartDate.Day));
				Serial.print(F("Boot count: "));
				Serial.println(static_cast<uint32_t>(record.Base.BootCounter));
				Serial.print(F("Uptime seconds: "));
				Serial.println(static_cast<uint32_t>(record.Base.UpTimeSeconds));
				Serial.print(F("Active seconds: "));
				Serial.println(static_cast<uint32_t>(record.Installation.ActiveSeconds));
				Serial.print(F("Inactive seconds: "));
				Serial.println(static_cast<uint32_t>(record.Base.UpTimeSeconds - record.Installation.ActiveSeconds));
				Serial.print(F("Presence detections: "));
				Serial.println(static_cast<uint32_t>(record.Installation.PresenceDetectionCount));
				Serial.println();

				return true;
			}
		};
	}
}
#endif
