#ifndef _COUCH_LIGHT_ODOMETRY_INSTALLATION_MANAGER_h_
#define _COUCH_LIGHT_ODOMETRY_INSTALLATION_MANAGER_h_

#include "Model.h"

namespace CouchLight
{
	namespace Odometry
	{
		class InstallationManager : public Inertia::Components::Odometry::IOdometryInstallationManager<Metrics>
		{
		private:
			Metrics PendingMetrics{};
			Inertia::Components::Clock::MillisecondAccumulator OffTimeAccumulator{};
			Inertia::Components::Clock::MillisecondAccumulator ColoredDimTimeAccumulator{};
			Inertia::Components::Clock::MillisecondAccumulator ColoredBrightTimeAccumulator{};
			Inertia::Components::Clock::MillisecondAccumulator WhiteLightingTimeAccumulator{};
			Inertia::Components::Clock::MillisecondAccumulator FireplaceTimeAccumulator{};
			Clock& TimeSource;
			uint32_t LastStateChangeMillis = 0;
			CouchLight::LightStateEnum LastState = CouchLight::LightStateEnum::Off;
			Inertia::Components::Odometry::OdometryErrorEnum LastError =
				Inertia::Components::Odometry::OdometryErrorEnum::None;

		public:
			explicit InstallationManager(Clock& timeSource) : TimeSource(timeSource) {}

			void OnStateChange(const CouchLight::LightStateEnum state)
			{
				ConsumeElapsedTime(state);
			}

			void OnButtonPress()
			{
				++PendingMetrics.ButtonPressCount;
			}

			void OnBootSuccess(Metrics&) override
			{
				ResetTiming(CouchLight::LightStateEnum::Off);
			}

			void OnOdometryUpdate(Metrics& metrics) override
			{
				ConsumeElapsedTime(LastState);
				AddPendingMetrics(metrics);
			}

			void OnDataReset(Metrics& metrics) override
			{
				metrics = Metrics{};
				PendingMetrics = Metrics{};
				ResetTiming(CouchLight::LightStateEnum::Off);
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
			}

		private:
			void ResetTiming(const CouchLight::LightStateEnum state)
			{
				LastStateChangeMillis = TimeSource.Millis();
				LastState = state;
				OffTimeAccumulator.Reset();
				ColoredDimTimeAccumulator.Reset();
				ColoredBrightTimeAccumulator.Reset();
				WhiteLightingTimeAccumulator.Reset();
				FireplaceTimeAccumulator.Reset();
			}

			void ConsumeElapsedTime(const CouchLight::LightStateEnum newState)
			{
				const uint32_t nowMillis = TimeSource.Millis();
				const uint32_t elapsedMillis = nowMillis - LastStateChangeMillis;
				LastStateChangeMillis = nowMillis;

				switch (LastState)
				{
				case CouchLight::LightStateEnum::Off:
					OffTimeAccumulator.Accumulate(elapsedMillis);
					PendingMetrics.OffSeconds += OffTimeAccumulator.ConsumeSeconds();
					break;
				case CouchLight::LightStateEnum::ColoredDim:
					ColoredDimTimeAccumulator.Accumulate(elapsedMillis);
					PendingMetrics.ColoredDimSeconds += ColoredDimTimeAccumulator.ConsumeSeconds();
					break;
				case CouchLight::LightStateEnum::ColoredBright:
					ColoredBrightTimeAccumulator.Accumulate(elapsedMillis);
					PendingMetrics.ColoredBrightSeconds += ColoredBrightTimeAccumulator.ConsumeSeconds();
					break;
				case CouchLight::LightStateEnum::WhiteLighting:
					WhiteLightingTimeAccumulator.Accumulate(elapsedMillis);
					PendingMetrics.WhiteLightingSeconds += WhiteLightingTimeAccumulator.ConsumeSeconds();
					break;
			case CouchLight::LightStateEnum::Fireplace:
					FireplaceTimeAccumulator.Accumulate(elapsedMillis);
					PendingMetrics.FireplaceSeconds += FireplaceTimeAccumulator.ConsumeSeconds();
					break;
				default:
					break;
				}

				LastState = newState;
			}

			void AddPendingMetrics(Metrics& metrics)
			{
				metrics.ButtonPressCount += PendingMetrics.ButtonPressCount;
				metrics.OffSeconds += PendingMetrics.OffSeconds;
				metrics.ColoredDimSeconds += PendingMetrics.ColoredDimSeconds;
				metrics.ColoredBrightSeconds += PendingMetrics.ColoredBrightSeconds;
				metrics.WhiteLightingSeconds += PendingMetrics.WhiteLightingSeconds;
				metrics.FireplaceSeconds += PendingMetrics.FireplaceSeconds;
				PendingMetrics = Metrics{};
			}
		};
	}
}

#endif
