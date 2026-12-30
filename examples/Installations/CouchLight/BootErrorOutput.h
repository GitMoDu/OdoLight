#ifndef _COUCH_LIGHT_BOOT_ERROR_OUTPUT_h_
#define _COUCH_LIGHT_BOOT_ERROR_OUTPUT_h_

#include <InertiaModel.h>
#include "Odometry/Report.h"

namespace CouchLight
{
	class BootErrorOutput
	{
	private:
		using ErrorReport = Inertia::Components::CompactFieldStream::Documents::ErrorReport;
		using BootError = Inertia::Components::CompactFieldStream::Documents::BootErrorEnum;
		using OpticalError = Inertia::Components::SmokeSignals::Optical::ProtocolDetail::ErrorEnum;
		static constexpr uint16_t IndicatorPayloadCapacity = 48;
		using IndicatorSender = Inertia::Components::SmokeSignals::Optical::ProtocolDetail::ParallelTransmitter<
			1, IndicatorPayloadCapacity>;

		IndicatorSender Sender{};
		uint8_t Payload[Odometry::Report::MaxPayloadBytes]{};
		uint16_t Size = 0;
		OpticalError LastOutputError = OpticalError::None;
		bool BuildFailed = false;

	public:
		void Run(const BootError error)
		{
#if defined(COUCHLIGHT_DEBUG_ERROR_BLINKS)
			pinMode(LED_BUILTIN, OUTPUT);
			while (true)
			{
				const uint8_t pulseCount = static_cast<uint8_t>(error);
				for (uint8_t pulse = 0; pulse < pulseCount; ++pulse)
				{
					digitalWrite(LED_BUILTIN, HIGH);
					delay(250);
					digitalWrite(LED_BUILTIN, LOW);
					delay(350);
				}
				delay(2000);
			}
#else
			if (!Begin(error))
			{
				pinMode(LED_BUILTIN, OUTPUT);
				digitalWrite(LED_BUILTIN, HIGH);
				while (true) {}
			}
			while (true) Update(micros());
#endif
		}

		bool Begin(const BootError error)
		{
			Sender.Cancel();
			Size = 0;
			pinMode(LED_BUILTIN, OUTPUT);
			size_t size = 0;
			const ErrorReport::ErrorInfoStruct info{ error };
			BuildFailed = !ErrorReport::Build(Payload, IndicatorPayloadCapacity, size, info,
				Device::Installation::Id, Device::Version::Firmware);
			if (BuildFailed)
			{
				digitalWrite(LED_BUILTIN, HIGH);
				return false;
			}
			Size = static_cast<uint16_t>(size);
			return true;
		}

		void Update(const uint32_t nowMicros)
		{
			if (BuildFailed || Size == 0) return;
			if (!Sender.IsActive())
			{
				const auto result = Sender.Start(Payload, Size);
				if (result != OpticalError::None)
				{
					LastOutputError = result;
					digitalWrite(LED_BUILTIN, HIGH);
					return;
				}
			}
			Sender.Step(nowMicros);
			if (Sender.GetLastError() != OpticalError::None)
			{
				LastOutputError = Sender.GetLastError();
			}
			digitalWrite(LED_BUILTIN, Sender.IsActive() && Sender.IsHigh(0) ? HIGH : LOW);
		}

		uint8_t* Buffer() { return Payload; }
		static constexpr uint16_t BufferCapacity() { return sizeof(Payload); }
		const uint8_t* Data() const { return Payload; }
		OpticalError GetOutputError() const { return LastOutputError; }
	};
}

#endif
