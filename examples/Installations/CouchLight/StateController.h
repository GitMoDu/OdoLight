#ifndef _STATECONTROLLER_h
#define _STATECONTROLLER_h

#include <OdoLightOpticalRayDrawer.h>
#include "Device.h"
#include "StripDrawer.h"
#include "ButtonParser.h"
#include "Model.h"
#include "Odometry.h"
#include "BootErrorOutput.h"
#include "OdometryLocatorDrawer.h"

template<uint8_t ButtonPin, typename TopEngineType, typename BottomEngineType>
class StateControllerTask : public TS::Task
{
private:
	static constexpr uint32_t ShortSleepMillis = CouchLight::ButtonUi::ShortPressThresholdMicros / 1000;
	using OpticalDrawerType = OdoLight::OpticalRayDrawer<
		Device::Optical::BlobLeds,
		CouchLight::Odometry::Report::MaxPayloadBytes,
		Device::Optical::GapLeds,
		Device::Optical::LaneCount,
		Device::StripBottom::LedCount,
		Inertia::Components::SmokeSignals::Optical::LaneModeEnum::Monochrome,
		CouchLight::Odometry::Clock>;
	using OpticalErrorEnum = typename OpticalDrawerType::ErrorEnum;
	enum class OdometryReportStateEnum : uint8_t
	{
		Idle,
		StartSendOdometry,
		LocatingOdometry,
		SendingOdometry
	};

	ButtonParser<CouchLight::ButtonUi::LongPressThresholdMicros, CouchLight::ButtonUi::ShortPressThresholdMicros> Parser{};
	CouchLight::LampStateEnum CurrentState = CouchLight::LampStateEnum::Boot;
	OdometryReportStateEnum OdometryReportState = OdometryReportStateEnum::Idle;
	CouchLight::LightStateEnum CurrentLightState = CouchLight::LightStateEnum::Off;
	StripDrawer& TopDrawer;
	StripDrawer& BottomDrawer;
	CouchLight::Odometry::InstallationManager& OdometryTracker;
	CouchLight::Odometry::Manager& OdometryManager;
	CouchLight::Odometry::Clock& Clock;
	TopEngineType& TopEngine;
	BottomEngineType& BottomEngine;
	Device::StripBottom::DriverType& BottomStripDriver;
	CouchLight::BootErrorOutput& ErrorOutput;
	CouchLight::OdometryLocatorDrawer<OpticalDrawerType> LocatorDrawer{};
	OpticalDrawerType OpticalDrawer;
	uint16_t SetupError = CouchLight::BootError::None;
	uint16_t ReportSize = 0;
	uint8_t CompletedTransmissions = 0;
	uint32_t OdometryStateEnteredAtMillis = 0;
	uint32_t BlackFrameCount = 0;
	uint32_t ButtonHoldStartedAtMicros = 0;
	uint32_t LastButtonPressAtMillis = 0;
	bool WaitingForBlackFrame = false;
	bool ButtonHoldActive = false;
	bool ReportRequestedForCurrentHold = false;
	bool IsActive = false;

public:
	StateControllerTask(TS::Scheduler& scheduler,
		StripDrawer& topDrawer,
		StripDrawer& bottomDrawer,
		CouchLight::Odometry::InstallationManager& odometryTracker,
		CouchLight::Odometry::Manager& odometryManager,
		CouchLight::Odometry::Clock& clock,
		TopEngineType& topEngine,
		BottomEngineType& bottomEngine,
		Device::StripBottom::DriverType& bottomStripDriver,
		CouchLight::BootErrorOutput& errorOutput)
		: TS::Task(ShortSleepMillis, TASK_FOREVER, &scheduler, false)
		, TopDrawer(topDrawer)
		, BottomDrawer(bottomDrawer)
		, OdometryTracker(odometryTracker)
		, OdometryManager(odometryManager)
		, Clock(clock)
		, TopEngine(topEngine)
		, BottomEngine(bottomEngine)
		, BottomStripDriver(bottomStripDriver)
		, ErrorOutput(errorOutput)
		, OpticalDrawer(clock,
			IntegerRay::ColorModel::Internal::FromRGB(Device::Optical::HighBrightness,
				Device::Optical::HighBrightness, Device::Optical::HighBrightness),
			IntegerRay::ColorModel::Internal::FromRGB(Device::Optical::LowBrightness,
				Device::Optical::LowBrightness, Device::Optical::LowBrightness))
	{
		static_assert(OpticalDrawerType::RequiredLedCount <= Device::StripBottom::LedCount,
			"The optical layout must fit the bottom strip.");
		static_assert(CouchLight::BootErrorOutput::BufferCapacity() >= CouchLight::Odometry::Report::MaxPayloadBytes,
			"The shared report buffer must fit the odometry payload.");
	}

	void Start(const uint16_t setupError)
	{
		SetupError = setupError;
		IsActive = true;
		Parser.Clear();
		pinMode(ButtonPin, INPUT_PULLDOWN);
		pinMode(LED_BUILTIN, OUTPUT);
		CurrentState = CouchLight::LampStateEnum::Boot;
		OdometryReportState = OdometryReportStateEnum::Idle;
		CurrentLightState = CouchLight::LightStateEnum::Off;
		CompletedTransmissions = 0;
		WaitingForBlackFrame = false;
		ButtonHoldActive = false;
		ReportRequestedForCurrentHold = false;
		ReportSize = 0;
		TopDrawer.SetLightState(CurrentLightState);
		BottomDrawer.SetLightState(CurrentLightState);
		if (setupError == CouchLight::BootError::None)
		{
			OdometryTracker.OnStateChange(CurrentLightState);
		}
		TS::Task::enable();
	}

	void Stop()
	{
		IsActive = false;
		TS::Task::disable();
	}

	OpticalErrorEnum GetOpticalError() const
	{
		return OpticalDrawer.GetLastError();
	}

	void ClockFailed()
	{
		SetupError = CouchLight::BootError::ClockFailed;
		EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::PeripheralInitFailed);
	}

	virtual bool Callback() final
	{
		if (!IsActive)
		{
			TS::Task::disable();
			return false;
		}

		const uint32_t nowMillis = Clock.Millis();
		switch (CurrentState)
		{
		case CouchLight::LampStateEnum::Boot:
			UpdateBoot();
			break;
		case CouchLight::LampStateEnum::Running:
			HandleButton();
			UpdateIdleRevert(nowMillis);
			if (CurrentState == CouchLight::LampStateEnum::Running)
			{
				UpdateOdometryReporting(nowMillis);
			}
			break;
		case CouchLight::LampStateEnum::BootError:
		default:
			break;
		}
		return true;
	}

private:
	void UpdateBoot()
	{
		if (SetupError != CouchLight::BootError::None
			|| OdometryTracker.GetLastError() != Inertia::Components::Odometry::OdometryErrorEnum::None)
		{
			EnterBootError(BootFailureCategory());
			return;
		}
		if (OdometryManager.IsActive())
		{
			BeginLighting();
		}
	}

	void UpdateIdleRevert(const uint32_t nowMillis)
	{
		if (CurrentLightState == CouchLight::LightStateEnum::Off)
		{
			return;
		}

		const uint32_t idleMillis = nowMillis - LastButtonPressAtMillis;
		if (idleMillis >= CouchLight::IdleRevert::OffTimeoutMillis)
		{
			ApplyLightState(CouchLight::LightStateEnum::Off);
		}
		else if (idleMillis >= CouchLight::IdleRevert::DimTimeoutMillis)
		{
			ApplyLightState(CouchLight::LightStateEnum::ColoredDim);
		}
		else if (CurrentLightState == CouchLight::LightStateEnum::WhiteLighting
			&& idleMillis >= CouchLight::IdleRevert::WhiteTimeoutMillis)
		{
			ApplyLightState(CouchLight::LightStateEnum::ColoredBright);
		}
	}

	void UpdateOdometryReporting(const uint32_t nowMillis)
	{
		switch (OdometryReportState)
		{
		case OdometryReportStateEnum::StartSendOdometry:
			BeginOdometryReporting();
			break;
		case OdometryReportStateEnum::LocatingOdometry:
			UpdateLocating(nowMillis);
			break;
		case OdometryReportStateEnum::SendingOdometry:
			UpdateSending();
			break;
		case OdometryReportStateEnum::Idle:
		default:
			break;
		}
	}

	void UpdateLocating(const uint32_t nowMillis)
	{
		if (WaitingForBlackFrame)
		{
			if (BottomStripDriver.GetFrameCount() == BlackFrameCount) return;
			OdometryStateEnteredAtMillis = nowMillis;
			WaitingForBlackFrame = false;
		}
		if (nowMillis - OdometryStateEnteredAtMillis < Device::Optical::LocatorDurationMillis) return;
		const OpticalErrorEnum startError = StartOpticalReport();
		if (startError != OpticalErrorEnum::None)
		{
			EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::CommsInitFailed);
			return;
		}
		BottomEngine.SetDrawer(&OpticalDrawer);
		OdometryReportState = OdometryReportStateEnum::SendingOdometry;
		WaitingForBlackFrame = false;
	}

	void UpdateSending()
	{
		if (OpticalDrawer.IsActive()) return;
		if (OpticalDrawer.GetLastError() != OpticalErrorEnum::None)
		{
			EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::CommsInitFailed);
			return;
		}
		if (!WaitingForBlackFrame)
		{
			BlackFrameCount = BottomStripDriver.GetFrameCount();
			WaitingForBlackFrame = true;
			return;
		}
		if (BottomStripDriver.GetFrameCount() == BlackFrameCount) return;
		if (++CompletedTransmissions == Device::Optical::ReportTransmissionCount)
		{
			FinishOdometryReporting();
		}
		else if (StartOpticalReport() != OpticalErrorEnum::None)
		{
			EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::CommsInitFailed);
		}
		else
		{
			WaitingForBlackFrame = false;
		}
	}

	void HandleButton()
	{
		const uint32_t nowMicros = Clock.Micros();
		const bool pressed = digitalRead(ButtonPin) == HIGH;
		if (pressed)
		{
			LastButtonPressAtMillis = Clock.Millis();
		}
		if (pressed && !ButtonHoldActive)
		{
			ButtonHoldStartedAtMicros = nowMicros;
			ButtonHoldActive = true;
			ReportRequestedForCurrentHold = false;
		}

		Parser.Parse(nowMicros, pressed);
		if (Parser.HasLongEvent || Parser.HasShortEvent)
		{
			if (OdometryReportState != OdometryReportStateEnum::Idle)
			{
				OpticalDrawer.Cancel();
				FinishOdometryReporting();
			}
			OdometryTracker.OnButtonPress();
			if (Parser.HasLongEvent)
			{
				ApplyLightState(CouchLight::LightStateEnum::Off);
			}
			else
			{
				AdvanceLightState();
			}
		}

		if (pressed && ButtonHoldActive && !ReportRequestedForCurrentHold
			&& nowMicros - ButtonHoldStartedAtMicros >= CouchLight::ButtonUi::OdometryReportHoldThresholdMicros)
		{
			ReportRequestedForCurrentHold = true;
			OdometryReportState = OdometryReportStateEnum::StartSendOdometry;
			return;
		}

		if (!pressed)
		{
			ButtonHoldActive = false;
			ReportRequestedForCurrentHold = false;
		}
	}

	void BeginOdometryReporting()
	{
		ApplyLightState(CouchLight::LightStateEnum::Off);
		if (!PrepareOpticalReport())
		{
			EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::CommsInitFailed);
			return;
		}
		CompletedTransmissions = 0;
		BottomEngine.SetTargetPeriod(Device::Optical::TargetPeriodMicros);
		BlackFrameCount = BottomStripDriver.GetFrameCount();
		WaitingForBlackFrame = true;
		BottomEngine.SetDrawer(&LocatorDrawer);
		OdometryReportState = OdometryReportStateEnum::LocatingOdometry;
	}

	void EnterBootError(const Inertia::Components::CompactFieldStream::Documents::BootErrorEnum error)
	{
#if defined(COUCHLIGHT_DEBUG)
		// Boot, setup, odometry and optical error codes.
		Serial.print(F("Error: "));
		Serial.print(static_cast<uint8_t>(error));
		Serial.print(' ');
		Serial.print(SetupError);
		Serial.print(' ');
		Serial.print(static_cast<uint8_t>(OdometryTracker.GetLastError()));
		Serial.print(' ');
		Serial.print(static_cast<uint8_t>(OpticalDrawer.GetLastError()));
		Serial.print(' ');
		Serial.println(static_cast<uint8_t>(Clock.GetLastResult()));
#endif
		CurrentState = CouchLight::LampStateEnum::BootError;
		OdometryReportState = OdometryReportStateEnum::Idle;
		TopEngine.Stop();
		BottomEngine.Stop();
		OpticalDrawer.Cancel();
		TS::Task::disable();
		ErrorOutput.Run(error);
	}

	Inertia::Components::CompactFieldStream::Documents::BootErrorEnum BootFailureCategory() const
	{
		using BootError = Inertia::Components::CompactFieldStream::Documents::BootErrorEnum;
		if (SetupError == CouchLight::BootError::StripSetupFailed) return BootError::ActuatorInitFailed;
		if (SetupError == CouchLight::BootError::StorageInitFailed) return BootError::StorageInitFailed;
		if (SetupError == CouchLight::BootError::OdometryFailed) return BootError::OdometryFailed;
		if (SetupError != CouchLight::BootError::None) return BootError::PeripheralInitFailed;
		return BootError::OdometryFailed;
	}

	bool PrepareOpticalReport()
	{
		size_t reportSize = 0;
		if (!CouchLight::Odometry::Report::Build(ErrorOutput.Buffer(),
			CouchLight::Odometry::Report::MaxPayloadBytes, reportSize,
			OdometryManager.GetCurrentRecord()))
		{
			return false;
		}
		ReportSize = static_cast<uint16_t>(reportSize);
		return true;
	}

	OpticalErrorEnum StartOpticalReport()
	{
		return OpticalDrawer.Start(ErrorOutput.Data(), ReportSize);
	}

	void BeginLighting()
	{
		BottomEngine.SetTargetPeriod(Device::Display::TargetPeriodMicros);
		BottomEngine.SetDrawer(&BottomDrawer);
		CurrentState = CouchLight::LampStateEnum::Running;
		ButtonHoldActive = digitalRead(ButtonPin) == HIGH;
		ReportRequestedForCurrentHold = ButtonHoldActive;
	}

	void FinishOdometryReporting()
	{
		BottomEngine.SetTargetPeriod(Device::Display::TargetPeriodMicros);
		BottomEngine.SetDrawer(&BottomDrawer);
		OdometryReportState = OdometryReportStateEnum::Idle;
		WaitingForBlackFrame = false;
	}

	void ApplyLightState(const CouchLight::LightStateEnum state)
	{
		if (CurrentLightState != state)
		{
			CurrentLightState = state;
			OdometryTracker.OnStateChange(state);
		}
		TopDrawer.SetLightState(state);
		BottomDrawer.SetLightState(state);
	}

	void AdvanceLightState()
	{
		switch (CurrentLightState)
		{
		case CouchLight::LightStateEnum::Off:
		case CouchLight::LightStateEnum::WhiteLighting:
			ApplyLightState(CouchLight::LightStateEnum::ColoredDim);
			break;
		case CouchLight::LightStateEnum::ColoredDim:
			ApplyLightState(CouchLight::LightStateEnum::ColoredBright);
			break;
		case CouchLight::LightStateEnum::ColoredBright:
			ApplyLightState(CouchLight::LightStateEnum::Fireplace);
			break;
		case CouchLight::LightStateEnum::Fireplace:
			ApplyLightState(CouchLight::LightStateEnum::WhiteLighting);
			break;
		default:
			break;
		}
	}
};

#endif

