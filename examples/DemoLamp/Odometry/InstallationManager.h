#ifndef _DEMO_LAMP_ODOMETRY_INSTALLATION_MANAGER_h_
#define _DEMO_LAMP_ODOMETRY_INSTALLATION_MANAGER_h_

#include "Model.h"

namespace DemoLamp
{
	namespace Odometry
	{
		class InstallationManager : public Inertia::Components::Odometry::IOdometryInstallationManager<Metrics>
		{
		private:
			Metrics PendingMetrics{};
			Inertia::Components::Clock::MillisecondAccumulator LitTimeAccumulator{};
			Clock& TimeSource;
			uint32_t LastStateChangeMillis = 0;
			bool LastStateLit = false;
			Inertia::Components::Odometry::OdometryErrorEnum LastError =
				Inertia::Components::Odometry::OdometryErrorEnum::None;

		public:
			explicit InstallationManager(Clock& timeSource)
				: TimeSource(timeSource)
			{}

			~InstallationManager() override = default;

			void OnLitStateChange(const bool isLit)
			{
				ConsumeElapsedTime(isLit);
			}

			void OnButtonPress()
			{
				PendingMetrics.ButtonPressCount++;
			}

		public:
			void OnBootSuccess(Metrics&) override
			{
				LastStateChangeMillis = TimeSource.Millis();
				LastStateLit = false;
				LitTimeAccumulator.Reset();
			}

			void OnOdometryUpdate(Metrics& metrics) override
			{
				ConsumeElapsedTime(LastStateLit);
				metrics.ActiveSeconds += PendingMetrics.ActiveSeconds;
				metrics.ButtonPressCount += PendingMetrics.ButtonPressCount;

				PendingMetrics.ActiveSeconds = 0;
				PendingMetrics.ButtonPressCount = 0;
			}

			void OnDataReset(Metrics& metrics) override
			{
				ConsumeElapsedTime(LastStateLit);
				metrics.ActiveSeconds += PendingMetrics.ActiveSeconds;
				metrics.ButtonPressCount += PendingMetrics.ButtonPressCount;
				PendingMetrics = Metrics{};
			}

			Inertia::Components::DateTime::TextDateStruct GetOdometryStartDate() const override
			{
				return Device::Storage::OdometryStartDate;
			}

			Inertia::Components::Odometry::OdometryErrorEnum GetLastError() const
			{
				return LastError;
			}

			void OnError(const Inertia::Components::Odometry::OdometryErrorEnum error) override
			{
				LastError = error;
#if defined(DEMO_LAMP_SERIAL_DEBUG)
				Serial.print(F("Odo err: "));
				Serial.println(static_cast<uint8_t>(error));
#endif
			}

		private:
			void ConsumeElapsedTime(const bool newLitState)
			{
				const uint32_t nowMillis = TimeSource.Millis();
				const uint32_t elapsedMillis = nowMillis - LastStateChangeMillis;
				LastStateChangeMillis = nowMillis;
				if (LastStateLit)
				{
					LitTimeAccumulator.Accumulate(elapsedMillis);
					PendingMetrics.ActiveSeconds += LitTimeAccumulator.ConsumeSeconds();
				}
				LastStateLit = newLitState;
			}
		};
	}
}

#endif
