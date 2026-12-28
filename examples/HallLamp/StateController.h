#ifndef _STATE_CONTROLLER_h
#define _STATE_CONTROLLER_h

#include <TSchedulerDeclarations.hpp>
#include "Model.h"
#include "Odometry.h"
#if !HALL_LAMP_STARTUP_BENCHMARK
#include <OdoLightOpticalRayDrawer.h>
#include "Odometry/Report.h"
#endif

// After odometry initialization, optical output precedes Boot unless the startup benchmark is enabled.
// Boot enters Idle when its startup animation ends; Idle enters RampUp on stable presence.
// RampUp enters Active when its animation ends.
// Active enters RampDown after the active delay; RampDown enters Idle when its animation ends.
// Presence during RampDown restarts RampUp, and presence during Active resets the delay.
// Diagnostics are reported by the odometry layer.
template<uint8_t SensorPin, typename AnimatorType, typename OverlayAnimatorType, typename EngineType>
class StateControllerTask : private TS::Task
{
private:
	AnimatorType& Animator;
	OverlayAnimatorType& OverlayAnimator;
	HallLamp::Odometry::InstallationManager& OdometryTracker;
	HallLamp::Odometry::Manager& OdometryManager;
	HallLamp::Odometry::Clock& Clock;
	EngineType& Engine;
	IntegerRay::IRayDrawer& NormalDrawer;
	Device::Strip::DriverType& StripDriver;
#if !HALL_LAMP_STARTUP_BENCHMARK
	using OpticalDrawerType = OdoLight::OpticalRayDrawer<
		Device::Optical::BlobLeds,
		HallLamp::Odometry::Report::MaxPayloadBytes,
		Device::Optical::GapLeds,
		Device::Optical::LaneCount,
		Device::Strip::BufferLedCount>;
	using OpticalErrorEnum = OpticalDrawerType::ErrorEnum;

	OpticalDrawerType OpticalDrawer{
		IntegerRay::ColorModel::Internal::FromRGB(Device::Optical::HighBrightness, Device::Optical::HighBrightness, Device::Optical::HighBrightness),
		IntegerRay::ColorModel::Internal::FromRGB(Device::Optical::LowBrightness, Device::Optical::LowBrightness, Device::Optical::LowBrightness)};
	HallLamp::Odometry::Record Snapshot{};
	Inertia::Components::Odometry::OdometryErrorEnum SnapshotError = Inertia::Components::Odometry::OdometryErrorEnum::None;
	OpticalErrorEnum ReportError = OpticalErrorEnum::None;
	uint32_t BlackFrameCount = 0;
	uint8_t CompletedTransmissions = 0;
#endif

private:
	IntegerRay::Animation::Curves::Root2 RampDownEaseOut{};
	HallLamp::LampStateEnum CurrentState = HallLamp::LampStateEnum::Boot;
	uint32_t StateEnteredAtMillis = 0;
	uint32_t RawPresenceChangedAtMillis = 0;
	uint32_t LastPresenceAtMillis = 0;
	bool RawPresenceSignalLevel = false;
	bool StablePresenceSignalLevel = false;

public:
	StateControllerTask(TS::Scheduler& scheduler, AnimatorType& animator, OverlayAnimatorType& overlayAnimator,
		HallLamp::Odometry::InstallationManager& odometryTracker, HallLamp::Odometry::Manager& odometryManager,
		HallLamp::Odometry::Clock& clock, EngineType& engine, IntegerRay::IRayDrawer& normalDrawer,
		Device::Strip::DriverType& stripDriver)
		: TS::Task(HallLamp::Sensor::PollIntervalMillis, TASK_FOREVER, &scheduler, false)
		, Animator(animator)
		, OverlayAnimator(overlayAnimator)
		, OdometryTracker(odometryTracker)
		, OdometryManager(odometryManager)
		, Clock(clock)
		, Engine(engine)
		, NormalDrawer(normalDrawer)
		, StripDriver(stripDriver)
	{
#if !HALL_LAMP_STARTUP_BENCHMARK
		static_assert(Device::Optical::BootTransmissionCount > 0, "At least one odometry report is required.");
#endif
	}

	void Start()
	{
		pinMode(SensorPin, INPUT);
		RawPresenceSignalLevel = digitalRead(SensorPin);
		const uint32_t timestamp = Clock.Millis();
		RawPresenceChangedAtMillis = timestamp;
		StablePresenceSignalLevel = false;
		StateEnteredAtMillis = timestamp;
		CurrentState = HallLamp::LampStateEnum::WaitingForOdometry;
#if !HALL_LAMP_STARTUP_BENCHMARK
		CompletedTransmissions = 0;
		ReportError = OpticalErrorEnum::None;
#endif
		OdometryTracker.OnStateChange(false);
		TS::Task::enable();
	}

#if !HALL_LAMP_STARTUP_BENCHMARK
	OpticalErrorEnum GetOpticalError() const
	{
		return ReportError != OpticalErrorEnum::None ? ReportError : OpticalDrawer.GetLastError();
	}
#endif

	virtual bool Callback() final
	{
		const uint32_t timestamp = Clock.Millis();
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
			const bool presenceDetected = !StablePresenceSignalLevel && RawPresenceSignalLevel;
			StablePresenceSignalLevel = RawPresenceSignalLevel;
			if (presenceDetected)
			{
				OdometryTracker.OnPresenceDetected();
			}
		}
	}

	void UpdateState(const uint32_t timestamp)
	{
		switch (CurrentState)
		{
		case HallLamp::LampStateEnum::WaitingForOdometry:
			if (!OdometryManager.IsActive()
				&& OdometryTracker.GetLastError() == Inertia::Components::Odometry::OdometryErrorEnum::None) break;
#if HALL_LAMP_STARTUP_BENCHMARK
			if (OdometryTracker.GetLastError() != Inertia::Components::Odometry::OdometryErrorEnum::None)
			{
				Serial.print(F("Odometry boot error: "));
				Serial.println(static_cast<uint8_t>(OdometryTracker.GetLastError()));
			}
			BeginLighting(timestamp);
			Engine.Start(&NormalDrawer);
			break;
#else
			Snapshot = OdometryManager.GetCurrentRecord();
			SnapshotError = OdometryTracker.GetLastError();
			if (StartOpticalReport() == OpticalErrorEnum::None)
			{
				StripDriver.GetTransport().SetRepeating(false);
				Engine.SetTargetPeriod(Device::Optical::TargetPeriodMicros);
				Engine.Start(&OpticalDrawer);
				CurrentState = HallLamp::LampStateEnum::SendingOdometry;
			}
			else
			{
				BeginLighting(timestamp);
				Engine.Start(&NormalDrawer);
			}
			break;
		case HallLamp::LampStateEnum::SendingOdometry:
			if (!OpticalDrawer.IsActive())
			{
				BlackFrameCount = StripDriver.GetFrameCount();
				CurrentState = HallLamp::LampStateEnum::WaitingForBlackFrame;
			}
			break;
		case HallLamp::LampStateEnum::WaitingForBlackFrame:
			if (StripDriver.GetFrameCount() == BlackFrameCount) break;
			if (OpticalDrawer.GetLastError() != OpticalErrorEnum::None
				|| ++CompletedTransmissions == Device::Optical::BootTransmissionCount
				|| StartOpticalReport() != OpticalErrorEnum::None)
			{
				BeginLighting(timestamp);
			}
			else CurrentState = HallLamp::LampStateEnum::SendingOdometry;
			break;
#endif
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
		default:
			break;
		}
	}

#if !HALL_LAMP_STARTUP_BENCHMARK
#if defined(ARDUINO_ARCH_AVR)
	__attribute__((noinline))
#endif
	OpticalErrorEnum StartOpticalReport()
	{
		uint8_t payload[HallLamp::Odometry::Report::MaxPayloadBytes];
		size_t reportSize = 0;
		if (!HallLamp::Odometry::Report::Build(payload, sizeof(payload), reportSize, Snapshot, SnapshotError))
		{
			ReportError = OpticalErrorEnum::InvalidPayload;
			return ReportError;
		}
		return OpticalDrawer.Start(payload, static_cast<uint16_t>(reportSize));
	}
#endif

	void BeginLighting(const uint32_t timestamp)
	{
#if defined(HALL_LAMP_ODOMETRY_DEBUG) && !HALL_LAMP_STARTUP_BENCHMARK
		Serial.print(F("Optical boot result: "));
		Serial.println(static_cast<uint8_t>(GetOpticalError()));
#endif
		StripDriver.GetTransport().SetRepeating(true);
		Engine.SetTargetPeriod(Device::Display::TargetPeriodMicros);
		Engine.SetDrawer(&NormalDrawer);
		CurrentState = HallLamp::LampStateEnum::Boot;
		StateEnteredAtMillis = timestamp;
		Animator.AnimateTo(HallLamp::Animation::BootDurationMillis, HallLamp::Animation::IdleColor);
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

		OdometryTracker.OnStateChange(true);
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

		OdometryTracker.OnStateChange(false);
	}
};

#endif
