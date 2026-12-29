#ifndef _DEMO_LAMP_STATE_CONTROLLER_h_
#define _DEMO_LAMP_STATE_CONTROLLER_h_

#include <TSchedulerDeclarations.hpp>
#include <OdoLightOpticalRayDrawer.h>
#include "Device.h"
#include "Model.h"
#include "ButtonInput.h"
#include "LampDrawer.h"
#include "Odometry.h"
#include "OdometryLocatorDrawer.h"
#include "BootErrorOutput.h"

namespace DemoLamp
{
	/**
	 * Top-level state machine coordinating boot checks, optical odometry transmission,
	 * button mode cycling, and fail-stop boot error reporting.
	 *
	 * Lifecycle:
	 *   Boot -> LocatingOdometry -> SendingOdometry (x BootTransmissionCount) -> Running
	 *   Any boot failure -> BootError (transmits CFS ErrorReport on LED_BUILTIN)
	 */
	template<uint8_t ButtonPin, typename EngineType>
	class StateControllerTask final : private TS::Task, public Odometry::IClockFaultHandler
	{
	private:
		using OpticalDrawerType = OdoLight::OpticalRayDrawer<
			Device::Optical::BlobLeds,
			Odometry::Report::MaxPayloadBytes,
			Device::Optical::GapLeds,
			Device::Optical::LaneCount,
			Device::Strip::LedCount,
			::Inertia::Components::SmokeSignals::Optical::LaneModeEnum::Monochrome,
			Odometry::Clock>;
		using OpticalErrorEnum = typename OpticalDrawerType::ErrorEnum;
		using ButtonParserType = ButtonInput<
			Button::DebounceDurationMillis,
			Button::LongPressDurationMillis>;

		LampDrawer& Drawer;
		Odometry::InstallationManager& OdometryTracker;
		Odometry::Manager& OdometryManager;
		Odometry::Clock& Clock;
		EngineType& Engine;
		Device::Strip::DriverType& StripDriver;
		BootErrorOutput& ErrorOutput;

		OdometryLocatorDrawer<OpticalDrawerType> LocatorDrawer{};
		OpticalDrawerType OpticalDrawer;
		ButtonParserType ButtonParser{};

		LampStateEnum CurrentState = LampStateEnum::Boot;
		uint16_t SetupError = BootError::None;
		uint16_t ReportSize = 0;
		OpticalErrorEnum ReportError = OpticalErrorEnum::None;
		uint32_t StateEnteredAtMillis = 0;
		uint32_t BlackFrameCount = 0;
		uint8_t CompletedTransmissions = 0;
		bool WaitingForBlackFrame = false;

#if defined(DEMO_LAMP_SIMULATE_BUTTON)
		uint32_t LastSimulatedPressAtMillis = 0;
#endif

	public:
		StateControllerTask(
			TS::Scheduler& scheduler,
			LampDrawer& drawer,
			Odometry::InstallationManager& odometryTracker,
			Odometry::Manager& odometryManager,
			Odometry::Clock& clock,
			EngineType& engine,
			Device::Strip::DriverType& stripDriver,
			BootErrorOutput& errorOutput)
			: TS::Task(Button::PollIntervalMillis, TASK_FOREVER, &scheduler, false)
			, Drawer(drawer)
			, OdometryTracker(odometryTracker)
			, OdometryManager(odometryManager)
			, Clock(clock)
			, Engine(engine)
			, StripDriver(stripDriver)
			, ErrorOutput(errorOutput)
			, OpticalDrawer(
				clock,
				IntegerRay::ColorModel::Internal::FromRGB(
					Device::Optical::HighBrightness,
					Device::Optical::HighBrightness,
					Device::Optical::HighBrightness),
				IntegerRay::ColorModel::Internal::FromRGB(
					Device::Optical::LowBrightness,
					Device::Optical::LowBrightness,
					Device::Optical::LowBrightness))
		{
			static_assert(Device::Optical::BootTransmissionCount > 0,
				"At least one optical odometry transmission is required.");
			static_assert(OpticalDrawerType::RequiredLedCount <= Device::Strip::LedCount,
				"The optical layout must fit the LED strip.");
			static_assert(BootErrorOutput::BufferCapacity() >= Odometry::Report::MaxPayloadBytes,
				"The shared report buffer must fit the odometry payload.");
		}

		void Start(const uint16_t setupError = BootError::None)
		{
			SetupError = setupError;
			pinMode(ButtonPin, INPUT_PULLUP);

			const uint32_t nowMillis = Clock.Millis();
			ButtonParser.Reset(nowMillis, ReadButtonPressed());
			StateEnteredAtMillis = nowMillis;
			CurrentState = LampStateEnum::Boot;
			CompletedTransmissions = 0;
			WaitingForBlackFrame = false;
			ReportSize = 0;
			ReportError = OpticalErrorEnum::None;
			OdometryTracker.OnLitStateChange(false);
			TS::Task::enable();
		}

		OpticalErrorEnum GetOpticalError() const
		{
			return ReportError != OpticalErrorEnum::None ? ReportError : OpticalDrawer.GetLastError();
		}

		void OnClockFault(Inertia::Components::Clock::ClockResult) override
		{
			EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::ClockFault);
		}

		void EnterBootError(const Inertia::Components::CompactFieldStream::Documents::BootErrorEnum error)
		{
			CurrentState = LampStateEnum::BootError;
			Engine.Stop();
			OpticalDrawer.Cancel();
			TS::Task::disable();
			ErrorOutput.Run(error);
		}

		bool Callback() override
		{
			const uint32_t nowMillis = Clock.Millis();
			UpdateState(nowMillis);
			return true;
		}

	private:
		static bool ReadButtonPressed()
		{
			return digitalRead(ButtonPin) == LOW;
		}

		ButtonEventEnum PollButton(const uint32_t nowMillis)
		{
#if defined(DEMO_LAMP_SIMULATE_BUTTON)
			if ((nowMillis - LastSimulatedPressAtMillis) >= Button::SimulatedCyclePeriodMillis)
			{
				LastSimulatedPressAtMillis = nowMillis;
				return ButtonEventEnum::ShortPress;
			}
			return ButtonEventEnum::None;
#else
			return ButtonParser.Update(nowMillis, ReadButtonPressed());
#endif
		}

		void UpdateState(const uint32_t nowMillis)
		{
			switch (CurrentState)
			{
			case LampStateEnum::Boot:
				if (SetupError == BootError::None
					&& !OdometryManager.IsActive()
					&& OdometryTracker.GetLastError() == Inertia::Components::Odometry::OdometryErrorEnum::None)
				{
					break;
				}
				if (SetupError != BootError::None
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
				Engine.SetTargetPeriod(Device::Optical::TargetPeriodMicros);
				BlackFrameCount = StripDriver.GetFrameCount();
				WaitingForBlackFrame = true;
				Engine.Start(&LocatorDrawer);
				CurrentState = LampStateEnum::LocatingOdometry;
				break;

			case LampStateEnum::LocatingOdometry:
				if (WaitingForBlackFrame)
				{
					if (StripDriver.GetFrameCount() == BlackFrameCount) break;
					StateEnteredAtMillis = nowMillis;
					WaitingForBlackFrame = false;
				}
				if ((nowMillis - StateEnteredAtMillis) < Device::Optical::LocatorDurationMillis) break;
				if (StartOpticalReport() != OpticalErrorEnum::None)
				{
					EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::CommsInitFailed);
					break;
				}
				Engine.SetDrawer(&OpticalDrawer);
				CurrentState = LampStateEnum::SendingOdometry;
				break;

			case LampStateEnum::SendingOdometry:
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
					BeginLighting(nowMillis);
				}
				else if (StartOpticalReport() != OpticalErrorEnum::None)
				{
					EnterBootError(Inertia::Components::CompactFieldStream::Documents::BootErrorEnum::CommsInitFailed);
				}
				else
				{
					WaitingForBlackFrame = false;
				}
				break;

			case LampStateEnum::Running:
				HandleButtonEvent(PollButton(nowMillis));
				break;

			case LampStateEnum::BootError:
			default:
				break;
			}
		}

		void HandleButtonEvent(const ButtonEventEnum event)
		{
			if (event == ButtonEventEnum::None) return;

			OdometryTracker.OnButtonPress();

			if (event == ButtonEventEnum::LongPress)
			{
				ApplyLightMode(LightModeEnum::Off);
				return;
			}

			switch (Drawer.GetMode())
			{
			case LightModeEnum::Off:
				ApplyLightMode(LightModeEnum::Ambient);
				break;
			case LightModeEnum::Ambient:
				ApplyLightMode(LightModeEnum::WarmWhite);
				break;
			case LightModeEnum::WarmWhite:
			default:
				ApplyLightMode(LightModeEnum::Off);
				break;
			}
		}

		void ApplyLightMode(
			const LightModeEnum targetMode,
			const uint32_t transitionDurationMicros = Animation::ModeTransitionDurationMicros)
		{
			Drawer.SetMode(targetMode, transitionDurationMicros);
			OdometryTracker.OnLitStateChange(Drawer.IsLit());
#if defined(DEMO_LAMP_SERIAL_DEBUG)
			Serial.print(F("Mode: "));
			Serial.println(static_cast<uint8_t>(targetMode));
#endif
		}

		Inertia::Components::CompactFieldStream::Documents::BootErrorEnum BootFailureCategory() const
		{
			using BootErrorDoc = Inertia::Components::CompactFieldStream::Documents::BootErrorEnum;
			if (SetupError == BootError::StripSetupFailed) return BootErrorDoc::ActuatorInitFailed;
			if (SetupError != BootError::None) return BootErrorDoc::PeripheralInitFailed;
			return BootErrorDoc::OdometryFailed;
		}

		bool PrepareOpticalReport()
		{
			size_t reportSize = 0;
			if (!Odometry::Report::Build(
				ErrorOutput.Buffer(),
				Odometry::Report::MaxPayloadBytes,
				reportSize,
				OdometryManager.GetCurrentRecord()))
			{
				ReportError = OpticalErrorEnum::InvalidPayload;
				return false;
			}
			ReportSize = static_cast<uint16_t>(reportSize);
#if defined(DEMO_LAMP_SERIAL_DEBUG)
			Serial.print(F("Report bytes: "));
			Serial.println(ReportSize);
#endif
			return true;
		}

		OpticalErrorEnum StartOpticalReport()
		{
			ReportError = OpticalDrawer.Start(ErrorOutput.Data(), ReportSize);
			return ReportError;
		}

		void BeginLighting(const uint32_t nowMillis)
		{
#if defined(DEMO_LAMP_SERIAL_DEBUG)
			Serial.print(F("Optical status: "));
			Serial.println(static_cast<uint8_t>(GetOpticalError()));
#endif
			Engine.SetTargetPeriod(Device::Display::TargetPeriodMicros);
			Engine.SetDrawer(&Drawer);
			ButtonParser.Reset(nowMillis, ReadButtonPressed());
#if defined(DEMO_LAMP_SIMULATE_BUTTON)
			LastSimulatedPressAtMillis = nowMillis;
#endif
			CurrentState = LampStateEnum::Running;
			StateEnteredAtMillis = nowMillis;

			// Fade straight into Ambient after optical boot output so lighting is visible right away.
			ApplyLightMode(LightModeEnum::Ambient, Animation::BootFadeDurationMicros);
		}
	};
}

#endif
