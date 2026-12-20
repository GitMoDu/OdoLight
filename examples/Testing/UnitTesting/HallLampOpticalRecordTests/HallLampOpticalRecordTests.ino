#include <Arduino.h>
#include <string.h>
#include <InertiaModel.h>

bool TestHallLampCfsEncoding()
{
	using CfsEncoder = Inertia::Components::CompactFieldStream::Encoder;
	using CfsConcept = Inertia::Components::CompactFieldStream::CfsConcept;
	using CfsNumeric = Inertia::Components::CompactFieldStream::CfsNumeric;

	uint8_t buffer[128];
	CfsEncoder encoder(buffer, sizeof(buffer));

	if (encoder.WriteVersion(1) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;

	if (encoder.BeginStructure(CfsConcept::Installation) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
	if (encoder.WriteUnsigned(CfsNumeric::Flags, 0xDE000001UL) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
	if (encoder.WriteText("Hall Lamp") != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
	if (encoder.EndStructure() != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;

	if (encoder.BeginStructure(CfsConcept::Odometer) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
	if (encoder.BeginStructure(CfsConcept::Boot) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
	if (encoder.WriteUnsigned(CfsNumeric::Counter, 42) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
	if (encoder.EndStructure() != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
	if (encoder.WriteUnsigned(CfsNumeric::DurationSeconds, 86400) != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;
	if (encoder.EndStructure() != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;

	if (encoder.Finish() != Inertia::Components::CompactFieldStream::CfsResultEnum::Success) return false;

	return encoder.GetEncodedSize() > 0;
}

void setup()
{
	Serial.begin(115200);
	Serial.println(TestHallLampCfsEncoding() ? F("RESULT: PASS") : F("RESULT: FAIL"));
	Serial.flush();
}

void loop() {}
