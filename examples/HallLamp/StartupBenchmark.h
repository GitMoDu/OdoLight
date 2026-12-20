#ifndef _HALL_LAMP_STARTUP_BENCHMARK_h_
#define _HALL_LAMP_STARTUP_BENCHMARK_h_

#if HALL_LAMP_STARTUP_BENCHMARK
#if !defined(__AVR_ATmega328P__)
#error HallLamp startup benchmark currently requires ATmega328P Timer1.
#endif

#include "LampStripAnimator.h"
#include "RotatingSegmentAnimator.h"
#include "LayeredRayDrawer.h"
#include "ClockCalibration.h"

namespace HallLamp
{
	namespace Benchmark
	{
		struct Timing
		{
			uint32_t Total = 0;
			uint32_t Maximum = 0;
			void Add(const uint32_t micros)
			{
				Total += micros;
				if (micros > Maximum) Maximum = micros;
			}
		};

		// Timer1 continues counting during the bit-bang driver's interrupt blackout.
		class Timer
		{
			uint8_t SavedA = TCCR1A;
			uint8_t SavedB = TCCR1B;
			uint16_t SavedCount = TCNT1;
		public:
			Timer()
			{
				TCCR1B = 0;
				TCCR1A = 0;
				TCNT1 = 0;
				TCCR1B = _BV(CS11) | _BV(CS10);
			}
			~Timer()
			{
				TCCR1B = 0;
				TCCR1A = SavedA;
				TCNT1 = SavedCount;
				TIFR1 = _BV(TOV1);
				TCCR1B = SavedB;
			}
			void Begin()
			{
				TCNT1 = 0;
				TIFR1 = _BV(TOV1);
			}
			bool End(uint32_t& duration)
			{
				const uint8_t previous = SREG;
				cli();
				const uint16_t ticks = TCNT1;
				const bool overflow = (TIFR1 & _BV(TOV1)) != 0;
				SREG = previous;
				duration = uint32_t(uint64_t(ticks) * 64000000UL / F_CPU);
				return !overflow;
			}
		};

		static constexpr uint8_t Samples = 16;

		__attribute__((noinline)) inline bool Measure(Device::Strip::HardwareTransportType& transport,
			Timing& drawing, Timing& conversion, Timing& pushing, Timing& frame)
		{
			if (TIMSK1 != 0 || (TCCR1A & (_BV(COM1A1) | _BV(COM1A0) | _BV(COM1B1) | _BV(COM1B0))) != 0)
			{
				Serial.println(F("Benchmark failed: Timer1 is in use."));
				return false;
			}
			IntegerRay::Engine::TemplateRayBuffer<Device::Strip::BufferLedCount> buffer;
			LampStripAnimator<Device::Strip::LedSkipCount> base;
			RotatingSegmentAnimator<Device::Strip::LedSkipCount> overlay;
			LayeredRayDrawer drawer(base, overlay);
			base.AnimateTo(1, Animation::IdleColor);
			overlay.AnimateBlendTo(1, IntegerRay::COMPONENT_MAX);
			drawer.OnDraw(buffer, 0, 0);
			drawer.OnDraw(buffer, 2000, 0);
			Timer timer;
			using Format = Device::Strip::DriverType::color_t;
			uint8_t* const native = reinterpret_cast<uint8_t*>(buffer.Buffer);
			transport.SetRepeating(true);
			for (uint8_t sample = 0; sample < Samples; ++sample)
			{
				uint32_t drawMicros, convertMicros, pushMicros;
				const uint32_t timestamp = 2000UL + uint32_t(sample)
					* (Animation::RotatingSegmentPeriodMillis * 1000UL / Samples);
				timer.Begin();
				buffer.Clear();
				const bool drawn = drawer.OnDraw(buffer, timestamp, sample);
				if (!timer.End(drawMicros) || !drawn)
				{
					Serial.println(F("Benchmark failed: draw incomplete or Timer1 overflow."));
					return false;
				}
				timer.Begin();
				// Match the engine's in-place native conversion, with no color grader.
				for (uint16_t index = 0; index < Device::Strip::BufferLedCount; ++index)
				{
					const auto color = buffer.Buffer[index];
					const auto packed = Format::Pack(color);
					for (uint8_t channel = 0; channel < Format::CHANNEL_COUNT; ++channel)
						native[size_t(index) * Format::CHANNEL_COUNT + channel] =
							static_cast<uint8_t>(packed >> ((Format::CHANNEL_COUNT - 1 - channel) * 8));
				}
				if (!timer.End(convertMicros))
				{
					Serial.println(F("Benchmark failed: conversion Timer1 overflow."));
					return false;
				}
				timer.Begin();
				const bool pushed = transport.Push(native, size_t(Device::Strip::BufferLedCount) * Format::CHANNEL_COUNT);
				if (!timer.End(pushMicros) || !pushed)
				{
					Serial.println(F("Benchmark failed: push rejected or Timer1 overflow."));
					return false;
				}
				drawing.Add(drawMicros);
				conversion.Add(convertMicros);
				pushing.Add(pushMicros);
				frame.Add(drawMicros + convertMicros + pushMicros);
			}
			memset(native, 0, size_t(Device::Strip::BufferLedCount) * Format::CHANNEL_COUNT);
			if (!transport.Push(native, size_t(Device::Strip::BufferLedCount) * Format::CHANNEL_COUNT))
			{
				Serial.println(F("Benchmark failed: final black push rejected."));
				return false;
			}
			return true;
		}

		inline void PrintTiming(const __FlashStringHelper* label, const Timing& timing)
		{
			Serial.print(label);
			Serial.print(F(" avg/max us: "));
			Serial.print(timing.Total / Samples);
			Serial.print('/');
			Serial.println(timing.Maximum);
		}

		__attribute__((noinline)) inline bool Calibrate(Device::Strip::HardwareTransportType& transport)
		{
			if (TIMSK1 != 0 || (TCCR1A & (_BV(COM1A1) | _BV(COM1A0) | _BV(COM1B1) | _BV(COM1B0))) != 0)
			{
				Serial.println(F("Calibration failed: Timer1 is in use."));
				return false;
			}
			uint8_t black[size_t(Device::Strip::BufferLedCount) * Device::Strip::DriverType::color_t::CHANNEL_COUNT]{};
			Timer timer;
			Serial.println(F("Clock loss: 5 trials x 64 frames, us/frame:"));
			for (uint8_t mode = 0; mode < 2; ++mode)
			{
				transport.SetRepeating(mode == 0);
				ClockCalibration::Summary summary;
				Serial.println(mode == 0 ? F("Repeating:") : F("Optical padding:"));
				for (uint8_t trial = 0; trial < ClockCalibration::Trials; ++trial)
				{
					Serial.flush();
					uint32_t value;
					const uint16_t spacing = 47 + uint16_t(trial) * 211;
					if (!ClockCalibration::MeasureTrial(timer, transport, black, sizeof(black),
						[]() -> uint32_t { return micros(); },
						[](uint16_t us) { delayMicroseconds(us); }, spacing, value))
					{
						Serial.println(F("Calibration failed: push, Timer1 overflow or invalid timing."));
						return false;
					}
					summary.Add(value);
					Serial.println(value);
				}
				Serial.print(F("Mean/min/max: "));
				Serial.print((summary.Total + ClockCalibration::Trials / 2) / ClockCalibration::Trials);
				Serial.print('/');
				Serial.print(summary.Minimum);
				Serial.print('/');
				Serial.println(summary.Maximum);
			}
			transport.SetRepeating(true);
			Serial.println(F("Estimates only; correction unchanged."));
			Serial.flush();
			return true;
		}

		__attribute__((noinline)) inline bool Run(Device::Strip::HardwareTransportType& transport)
		{
			Serial.println(F("HallLamp startup benchmark: 16 idle+full-overlay frames; LEDs will flash."));
			Serial.print(F("Physical/buffer LEDs: "));
			Serial.print(Device::Strip::LedCount);
			Serial.print('/');
			Serial.println(Device::Strip::BufferLedCount);
			Serial.flush();
			Timing drawing, conversion, pushing, frame;
			if (!Measure(transport, drawing, conversion, pushing, frame)) return false;
			PrintTiming(F("Draw+clear"), drawing);
			PrintTiming(F("RGBW conversion"), conversion);
			PrintTiming(F("Physical push+latch"), pushing);
			PrintTiming(F("Combined work"), frame);
			Serial.print(F("Target period us / FPS: "));
			Serial.print(Device::Display::TargetPeriodMicros);
			Serial.print(F(" / "));
			Serial.println(1000000.0 / Device::Display::TargetPeriodMicros, 2);
			if (frame.Total == 0 || frame.Maximum == 0)
			{
				Serial.println(F("Benchmark failed: zero timing result."));
				return false;
			}
			Serial.print(F("Work-only ceiling FPS avg / slowest: "));
			Serial.print(1000000.0 * Samples / frame.Total, 2);
			Serial.print(F(" / "));
			Serial.println(1000000.0 / frame.Maximum, 2);
			Serial.println(frame.Maximum <= Device::Display::TargetPeriodMicros
				? F("Target work budget: fits sampled frames (scheduler overhead excluded).")
				: F("Target work budget: exceeded; requested FPS is not sustainable in this sample."));
			Serial.flush();
			return Calibrate(transport);
		}
	}
}
#endif
#endif
