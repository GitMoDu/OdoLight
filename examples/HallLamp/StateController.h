#ifndef _STATE_CONTROLLER_h
#define _STATE_CONTROLLER_h

#include <TSchedulerDeclarations.hpp>
#include "Model.h"
#include "Odometry.h"
#include "BootErrorOutput.h"
#include <OdoLightOpticalRayDrawer.h>
#include "Odometry/Report.h"

// Boot waits for odometry and forks to normal reporting or a stopped error state.
// StartupFade enters Idle when its startup animation ends; Idle enters RampUp on stable presence.
// RampUp enters Active when its animation ends.
// Active enters RampDown after the active delay; RampDown enters Idle when its animation ends.
// Presence during RampDown restarts RampUp, and presence during Active resets the delay.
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
	HallLamp::BootErrorOutput& ErrorOutput;
	uint16_t SetupError = HallLamp::BootError::None;
	using OpticalDrawerType = OdoLight::OpticalRayDrawer<
		Device::Optical::BlobLeds,
		HallLamp::Odometry::Report::MaxPayloadBytes,
		Device::Optical::GapLeds,
		Device::Optical::LaneCount,
		Device::Strip::BufferLedCount>;
	using OpticalErrorEnum = OpticalDrawerType::ErrorEnum;

	class LocatorDrawerType final : public IntegerRay::IRayDrawer
	{
	public:
		bool OnDraw(IntegerRay::IRayBuffer& buffer, const uint32_t, const uint16_t) override
		{
			const auto white = IntegerRay::ColorModel::Internal::FromRGB(
				Device::Optical::HighBrightness, Device::Optical::HighBrightness, Device::Optical::HighBrightness);
			for (uint16_t index = 0; index < buffer.GetCount(); ++index)
			{
				const bool lane = index < OpticalDrawerType::RequiredLedCount
					&& index % (Device::Optical::BlobLeds + Device::Optical::GapLeds) < Device::Optical::BlobLeds;
				buffer.Set(lane ? white : IntegerRay::ColorModel::Internal::BLACK, index);
			}
			return true;
		}
	};
	LocatorDrawerType LocatorDrawer{};

	static uint32_t ReadOpticalMicros(void* const context)
	{
		return static_cast<HallLamp::Odometry::Clock*>(context)->Micros();
	}

	OpticalDrawerType OpticalDrawer{
		IntegerRay::ColorModel::Internal::FromRGB(Device::Optical::HighBrightness, Device::Optical::HighBrightness, Device::Optical::HighBrightness),
		IntegerRay::ColorModel::Internal::FromRGB(Device::Optical::LowBrightness, Device::Optical::LowBrightness, Device::Optical::LowBrightness)};
	uint16_t ReportSize = 0;
	OpticalErrorEnum ReportError = OpticalErrorEnum::None;
	uint32_t BlackFrameCount = 0;
	uint8_t CompletedTransmissions = 0;
	bool WaitingForBlackFrame = false;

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
		Device::Strip::DriverType& stripDriver, HallLamp::BootErrorOutput& errorOutput)
		: TS::Task(HallLamp::Sensor::PollIntervalMillis, TASK_FOREVER, &scheduler, false)
		, Animator(animator)
		, OverlayAnimator(overlayAnimator)
		, OdometryTracker(odometryTracker)
		, OdometryManager(odometryManager)
		, Clock(clock)
		, Engine(engine)
		, NormalDrawer(normalDrawer)
		, StripDriver(stripDriver)
		, ErrorOutput(errorOutput)
	{
		OpticalDrawer.SetMicrosSource(&ReadOpticalMicros, &Clock);
		static_assert(Device::Optical::BootTransmissionCount > 0, "At least one odometry report is required.");
		static_assert(OpticalDrawerType::RequiredLedCount <= Device::Strip::BufferLedCount,
			"The optical layout must fit the strip drawing buffer.");
		static_assert(HallLamp::BootErrorOutput::BufferCapacity() >= HallLamp::Odometry::Report::MaxPayloadBytes,
			"The report buffer must fit the odometry payload.");
	}

	void Start(const uint16_t setupError = HallLamp::BootError::None)
	{
		SetupError = setupError;
		pinMode(SensorPin, INPUT);
		RawPresenceSignalLevel = ReadPresence(Clock.Millis());
		const uint32_t timestamp = Clock.Millis();
		RawPresenceChangedAtMillis = timestamp;
		StablePresenceSignalLevel = false;
		StateEnteredAtMillis = timestamp;
		CurrentState = HallLamp::LampStateEnum::Boot;
		CompletedTransmissions = 0;
		WaitingForBlackFrame = false;
		ReportSize = 0;
		ReportError = OpticalErrorEnum::None;
		OdometryTracker.OnStateChange(false);
		TS::Task::enable();
	}

	OpticalErrorEnum GetOpticalError() const
	{
		return ReportError != OpticalErrorEnum::None ? ReportError : OpticalDrawer.GetLastError();
	}

	void EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum error)
	{
		CurrentState = HallLamp::LampStateEnum::BootError;
		Engine.Stop();
		OpticalDrawer.Cancel();
		TS::Task::disable();
		ErrorOutput.Run(error);
	}

	virtual bool Callback() final
	{
		const uint32_t timestamp = Clock.Millis();
		UpdatePresenceSignal(timestamp);
		UpdateState(timestamp);
		return true;
	}

private:
	static bool ReadPresence(const uint32_t timestamp)
	{
#if HALL_LAMP_SIMULATE_PRESENCE
		// 40 s absent, long enough for the full ramp down, then 10 s present.
		return timestamp % 50000UL >= 40000UL;
#else
		(void)timestamp;
		return digitalRead(SensorPin);
#endif
	}

	void UpdatePresenceSignal(const uint32_t timestamp)
	{
		const bool presenceSignalLevel = ReadPresence(timestamp);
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
		case HallLamp::LampStateEnum::Boot:
			if (SetupError == HallLamp::BootError::None && !OdometryManager.IsActive()
				&& OdometryTracker.GetLastError() == Inertia::Components::Odometry::OdometryErrorEnum::None) break;
			if (SetupError != HallLamp::BootError::None
				|| OdometryTracker.GetLastError() != Inertia::Components::Odometry::OdometryErrorEnum::None)
			{
				EnterBootError(BootFailureCategory());
				break;
			}
			if (!PrepareOpticalReport())
			{
				EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::CommsInitFailed);
				break;
			}
			StripDriver.GetTransport().SetRepeating(false);
			Engine.SetTargetPeriod(Device::Optical::TargetPeriodMicros);
			BlackFrameCount = StripDriver.GetFrameCount();
			WaitingForBlackFrame = true;
			Engine.Start(&LocatorDrawer);
			CurrentState = HallLamp::LampStateEnum::LocatingOdometry;
			break;
		case HallLamp::LampStateEnum::LocatingOdometry:
			if (WaitingForBlackFrame)
			{
				if (StripDriver.GetFrameCount() == BlackFrameCount) break;
				StateEnteredAtMillis = timestamp;
				WaitingForBlackFrame = false;
			}
			if (timestamp - StateEnteredAtMillis < Device::Optical::LocatorDurationMillis) break;
			if (StartOpticalReport() != OpticalErrorEnum::None)
			{
				EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::CommsInitFailed);
				break;
			}
			Engine.SetDrawer(&OpticalDrawer);
			CurrentState = HallLamp::LampStateEnum::SendingOdometry;
			break;
		case HallLamp::LampStateEnum::SendingOdometry:
			if (OpticalDrawer.IsActive()) break;
			if (OpticalDrawer.GetLastError() != OpticalErrorEnum::None)
			{
				EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::CommsInitFailed);
				break;
			}
			if (!WaitingForBlackFrame)
			{
				BlackFrameCount = StripDriver.GetFrameCount();
				WaitingForBlackFrame = true;
				break;
			}
			if (StripDriver.GetFrameCount() == BlackFrameCount) break;
			if (++CompletedTransmissions == Device::Optical::BootTransmissionCount)
			{
				BeginLighting(timestamp);
			}
			else if (StartOpticalReport() != OpticalErrorEnum::None)
			{
				EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::CommsInitFailed);
			}
			else WaitingForBlackFrame = false;
			break;
		case HallLamp::LampStateEnum::BootError:
			break;
		case HallLamp::LampStateEnum::StartupFade:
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

	Inertia::Components::CompactFieldStream::Documents::BootErrorEnum BootFailureCategory() const
	{
		using BootError = Inertia::Components::CompactFieldStream::Documents::BootErrorEnum;
		if (SetupError == HallLamp::BootError::StripSetupFailed) return BootError::ActuatorInitFailed;
		if (SetupError != HallLamp::BootError::None) return BootError::PeripheralInitFailed;
		return BootError::OdometryFailed;
	}

	bool PrepareOpticalReport()
{
		size_t reportSize = 0;
		if (!HallLamp::Odometry::Report::Build(ErrorOutput.Buffer(), HallLamp::Odometry::Report::MaxPayloadBytes, reportSize,
			OdometryManager.GetCurrentRecord()))
		{
			ReportError = OpticalErrorEnum::InvalidPayload;
			return false;
		}
		ReportSize = static_cast<uint16_t>(reportSize);
		return true;
	}

	OpticalErrorEnum StartOpticalReport()
	{
		ReportError = OpticalDrawer.Start(ErrorOutput.Data(), ReportSize);
		return ReportError;
	}

	void BeginLighting(const uint32_t timestamp)
	{
#if defined(HALL_LAMP_ODOMETRY_DEBUG)
		Serial.print(F("Opt: "));
		Serial.println(static_cast<uint8_t>(GetOpticalError()));
#endif
		StripDriver.GetTransport().SetRepeating(true);
		Engine.SetTargetPeriod(Device::Display::TargetPeriodMicros);
		Engine.SetDrawer(&NormalDrawer);
		CurrentState = HallLamp::LampStateEnum::StartupFade;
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
