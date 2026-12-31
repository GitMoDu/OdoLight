#ifndef _FIREPLACE_FLAME_h
#define _FIREPLACE_FLAME_h

#include <stdint.h>
#include "FireplaceTuning.h"

// One flame seen by two vertically separated strips. Both layers sample the same noise field,
// with the top one lagging behind, so tongues appear to rise from the bed into it.
// Stateless apart from the current frame, so it needs no heat buffer.
class FireplaceFlame
{
public:
	struct Rgb
	{
		uint8_t Red;
		uint8_t Green;
		uint8_t Blue;
	};

private:
	static constexpr uint8_t NodeShift = 2; // Heat is evaluated every 4 LEDs and interpolated.
	static constexpr uint8_t SparkChannels = 5;
	static constexpr uint8_t BottomSparkChannels = 2;
	static constexpr uint16_t SparkLedWidth = 2;
	static constexpr uint32_t RiseDelayMillis = 180;

	struct Spark
	{
		int16_t Position;
		uint8_t Intensity;
	};

	const bool TopLayer;
	uint16_t HalfWidth = 0; // Per mille of the strip length.
	uint8_t Glow = 0;
	uint32_t Time = 0;
	uint16_t Count = 2;
	int16_t Sway = 0;
	uint16_t CachedNode = UINT16_MAX;
	uint8_t LeftHeat = 0;
	uint8_t RightHeat = 0;
	Spark Sparks[SparkChannels]{};

public:
	explicit FireplaceFlame(const bool topLayer)
		: TopLayer(topLayer)
	{
	}

	void Prepare(const uint32_t timeMillis, const uint16_t count)
	{
		const auto& settings = CouchLight::FireplaceTuning::Live;
		const uint32_t layerMillis = TopLayer ? timeMillis - RiseDelayMillis : timeMillis;
		Time = uint32_t(uint64_t(layerMillis) * settings.Speed / 100);
		HalfWidth = uint16_t(TopLayer ? settings.TopWidth : settings.BottomWidth) * 5;
		Glow = Percent(TopLayer ? settings.TopGlow : settings.BottomGlow);
		Count = count;
		Sway = (int16_t(Noise(0, Time, 900, 1)) - 128) / 12;
		CachedNode = UINT16_MAX;

		for (uint8_t channel = 0; channel < SparkChannels; ++channel)
		{
			PrepareSpark(channel);
		}
	}

	uint8_t GetHeat(const uint16_t index)
	{
		const uint16_t node = index >> NodeShift;
		if (node != CachedNode)
		{
			LeftHeat = (CachedNode != UINT16_MAX && node == CachedNode + 1) ? RightHeat : NodeHeat(node);
			RightHeat = NodeHeat(node + 1);
			CachedNode = node;
		}

		const uint8_t fraction = index & ((1 << NodeShift) - 1);
		return uint8_t((uint16_t(LeftHeat) * ((1 << NodeShift) - fraction) + uint16_t(RightHeat) * fraction) >> NodeShift);
	}

	uint8_t GetSpark(const uint16_t index) const
	{
		uint8_t intensity = 0;
		for (uint8_t channel = 0; channel < SparkChannels; ++channel)
		{
			const int16_t offset = int16_t(index) - Sparks[channel].Position;
			if (offset >= 0 && offset < int16_t(SparkLedWidth) && Sparks[channel].Intensity > intensity)
			{
				intensity = Sparks[channel].Intensity;
			}
		}
		return intensity;
	}

	// Black, deep red, orange, with yellow kept for the hottest cores.
	static Rgb GetColor(const uint8_t heat)
	{
		static constexpr uint8_t Stops = 6;
		static constexpr uint8_t Heat[Stops] = { 0, 48, 112, 176, 224, 255 };
		static constexpr Rgb Colors[Stops] = {
			{ 0, 0, 0 }, { 36, 0, 0 }, { 130, 8, 0 }, { 230, 40, 0 }, { 255, 80, 0 }, { 255, 125, 8 } };

		uint8_t i = 1;
		while (i < Stops - 1 && heat > Heat[i])
		{
			++i;
		}

		const uint16_t span = Heat[i] - Heat[i - 1];
		const uint16_t position = heat - Heat[i - 1];
		return {
			Mix(Colors[i - 1].Red, Colors[i].Red, position, span),
			Mix(Colors[i - 1].Green, Colors[i].Green, position, span),
			Mix(Colors[i - 1].Blue, Colors[i].Blue, position, span) };
	}

private:
	static uint8_t Mix(const uint8_t from, const uint8_t to, const uint16_t position, const uint16_t span)
	{
		return uint8_t(from + (int32_t(to) - from) * position / span);
	}

	static uint8_t Clamp(const int32_t value)
	{
		return value < 0 ? 0 : (value > UINT8_MAX ? UINT8_MAX : uint8_t(value));
	}

	static uint8_t Percent(const uint8_t percent)
	{
		return Clamp(int32_t(percent) * UINT8_MAX / 100);
	}

	static uint32_t Hash(const uint32_t x, const uint32_t y)
	{
		uint32_t h = x * 374761393UL + y * 668265263UL;
		h = (h ^ (h >> 13)) * 1274126177UL;
		return h ^ (h >> 16);
	}

	static uint16_t Smooth(const uint16_t t) // 0..256
	{
		return uint16_t((uint32_t(t) * t * (768 - 2 * t)) >> 16);
	}

	// Smooth value noise over position (in LEDs) and time.
	static uint8_t Noise(const int16_t position, const uint32_t time, const uint16_t cellLeds, const uint16_t cellMillis, const uint32_t seed)
	{
		const uint16_t shifted = uint16_t(position + 1024);
		const uint32_t x = shifted / cellLeds;
		const uint32_t y = time / cellMillis;
		const uint16_t fx = Smooth(uint16_t((uint32_t(shifted % cellLeds) << 8) / cellLeds));
		const uint16_t fy = Smooth(uint16_t(((time % cellMillis) << 8) / cellMillis));

		const uint32_t row = y + (seed << 24);
		const uint32_t a = (Hash(x, row) & 0xFF) * (256 - fx) + (Hash(x + 1, row) & 0xFF) * fx;
		const uint32_t b = (Hash(x, row + 1) & 0xFF) * (256 - fx) + (Hash(x + 1, row + 1) & 0xFF) * fx;
		return uint8_t((a * (256 - fy) + b * fy) >> 16);
	}

	static uint8_t Noise(const int16_t position, const uint32_t time, const uint16_t cellMillis, const uint32_t seed)
	{
		return Noise(position, time, 1024, cellMillis, seed);
	}

	uint8_t NodeHeat(const uint16_t node) const
	{
		const int16_t position = int16_t(node << NodeShift);
		const int16_t swayed = position + Sway;

		// Distance from the centre and ragged flame edges, both per mille of the strip.
		int32_t distance = (int32_t(2) * position - (Count - 1)) * 500 / (Count - 1);
		distance = distance < 0 ? -distance : distance;
		const int32_t jitter = (int32_t(Noise(swayed, Time, 14, 260, 2)) - 128) * (TopLayer ? 80 : 60) / 128;
		const int32_t softness = TopLayer ? 80 : 110;
		const uint8_t envelope = Clamp((int32_t(HalfWidth) + jitter - distance) * UINT8_MAX / softness);
		if (envelope == 0)
		{
			return Glow;
		}

		const int32_t mixed = (int32_t(Noise(swayed, Time, 26, 380, 3)) * 5
			+ int32_t(Noise(swayed, Time, 11, 170, 4)) * 3) / 8;
		const uint8_t turbulence = Clamp((mixed - 128) * CouchLight::FireplaceTuning::Live.Contrast / 100 + 128);

		// The bed always glows, the upper layer only catches the taller tongues.
		const uint16_t flame = TopLayer
			? Clamp((int32_t(turbulence) - 60) * UINT8_MAX / 170)
			: 60 + uint16_t(turbulence) * 195 / UINT8_MAX;

		const uint16_t heat = uint16_t(envelope) * flame / UINT8_MAX;
		return uint8_t(Glow + heat * (UINT8_MAX - Glow) / UINT8_MAX);
	}

	// Channels are shared by both layers, so the lagging top one shows the lower sparks rising.
	void PrepareSpark(const uint8_t channel)
	{
		Sparks[channel] = { 0, 0 };
		if (!TopLayer && channel >= BottomSparkChannels)
		{
			return;
		}

		const uint16_t lifetime = 430 + uint16_t(channel) * 97;
		const uint32_t slot = Time / lifetime;
		const uint32_t age = Time % lifetime;
		const uint32_t random = Hash(slot, channel + 16);
		if ((random & 0xFF) >= Percent(CouchLight::FireplaceTuning::Live.Sparks))
		{
			return;
		}

		// Born within the middle 55% of the strip, drifting a few LEDs either way.
		const int32_t offset = int32_t((random >> 8) % 551) - 275;
		const int32_t drift = int32_t((random >> 24) % 25) - 12;
		Sparks[channel].Position = int16_t((500 + offset) * (Count - 1) / 1000
			+ drift * int32_t(age) / lifetime);

		const uint32_t twinkle = 128 + (Hash(Time / 40, channel) & 0x7F);
		Sparks[channel].Intensity = uint8_t((lifetime - age) * twinkle / lifetime);
	}
};

#endif
