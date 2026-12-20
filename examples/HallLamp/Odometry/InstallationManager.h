#ifndef _HALL_LAMP_ODOMETRY_INSTALLATION_MANAGER_h_
#define _HALL_LAMP_ODOMETRY_INSTALLATION_MANAGER_h_

#include "Model.h"

namespace HallLamp
{
	namespace Odometry
	{
		class InstallationManager : public Inertia::Components::Odometry::IOdometryInstallationManager<Metrics>
		{
		private:
			Metrics PendingMetrics{};
			Inertia::Components::DateTime::MillisecondAccumulator StateTimeAccumulator{};
			Clock& TimeSource;
			uint32_t LastStateChangeMillis = 0;
			bool LastStateActive = false;
			Inertia::Components::Odometry::OdometryErrorEnum LastError = Inertia::Components::Odometry::OdometryErrorEnum::None;

		public:
			explicit InstallationManager(Clock& timeSource) : TimeSource(timeSource) {}
			~InstallationManager() override = default;

			void OnStateChange(const bool isActive)
			{
				ConsumeElapsedTime(isActive);
			}

			void OnPresenceDetected()
			{
				PendingMetrics.PresenceDetectionCount++;
			}

		public:
			void OnBootSuccess(Metrics&) override
			{
				LastStateChangeMillis = TimeSource.Millis();
				LastStateActive = false;
				StateTimeAccumulator.Reset();
			}

			void OnOdometryUpdate(Metrics& metrics) override
			{
				ConsumeElapsedTime(LastStateActive);
				metrics.ActiveSeconds += PendingMetrics.ActiveSeconds;
				metrics.PresenceDetectionCount += PendingMetrics.PresenceDetectionCount;

				PendingMetrics.ActiveSeconds = 0;
				PendingMetrics.PresenceDetectionCount = 0;
			}

			void OnDataReset(Metrics& metrics) override
			{
				ConsumeElapsedTime(LastStateActive);
				metrics.ActiveSeconds += PendingMetrics.ActiveSeconds;
				metrics.PresenceDetectionCount += PendingMetrics.PresenceDetectionCount;
				PendingMetrics = Metrics{};
			}

			Inertia::Components::DateTime::TextDateStruct GetOdometryStartDate() const override
			{
				return Device::Storage::OdometryStartDate;
			}

			Inertia::Components::Odometry::OdometryErrorEnum GetLastError() const { return LastError; }

			void OnError(const Inertia::Components::Odometry::OdometryErrorEnum error) override
			{
				LastError = error;
#if defined(HALL_LAMP_ODOMETRY_DEBUG)
				Serial.print(F("Odometry error: "));
				Serial.println(static_cast<uint8_t>(error));
#endif
			}

		private:
			void ConsumeElapsedTime(const bool newState)
			{
				const auto nowMillis = TimeSource.Millis();
				const auto elapsedMillis = nowMillis - LastStateChangeMillis;
				LastStateChangeMillis = nowMillis;
				if (LastStateActive)
				{
					StateTimeAccumulator.Accumulate(elapsedMillis);
					PendingMetrics.ActiveSeconds += StateTimeAccumulator.ConsumeSeconds();
				}
				LastStateActive = newState;
			}
		};
	}
}

#endif
