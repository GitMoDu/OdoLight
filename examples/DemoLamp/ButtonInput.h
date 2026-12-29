#ifndef _DEMO_LAMP_BUTTON_INPUT_h_
#define _DEMO_LAMP_BUTTON_INPUT_h_

#include <stdint.h>

namespace DemoLamp
{
	enum class ButtonEventEnum : uint8_t
	{
		None,
		ShortPress,
		LongPress
	};

	/**
	 * Debounced momentary button parser distinguishing short presses (on release)
	 * from long presses (triggered once while held past LongPressDurationMillis).
	 */
	template<uint32_t DebounceDurationMillis, uint32_t LongPressDurationMillis>
	class ButtonInput
	{
	private:
		bool RawPressed = false;
		bool StablePressed = false;
		bool LongPressEmitted = false;
		uint32_t RawChangedAtMillis = 0;
		uint32_t PressedAtMillis = 0;

	public:
		void Reset(const uint32_t nowMillis, const bool initialPressed = false)
		{
			RawPressed = initialPressed;
			StablePressed = initialPressed;
			LongPressEmitted = initialPressed;
			RawChangedAtMillis = nowMillis;
			PressedAtMillis = nowMillis;
		}

		ButtonEventEnum Update(const uint32_t nowMillis, const bool rawPressed)
		{
			if (rawPressed != RawPressed)
			{
				RawPressed = rawPressed;
				RawChangedAtMillis = nowMillis;
			}

			if (StablePressed != RawPressed
				&& (nowMillis - RawChangedAtMillis) >= DebounceDurationMillis)
			{
				StablePressed = RawPressed;
				if (StablePressed)
				{
					PressedAtMillis = nowMillis;
					LongPressEmitted = false;
				}
				else if (!LongPressEmitted)
				{
					return ButtonEventEnum::ShortPress;
				}
			}

			if (StablePressed
				&& !LongPressEmitted
				&& (nowMillis - PressedAtMillis) >= LongPressDurationMillis)
			{
				LongPressEmitted = true;
				return ButtonEventEnum::LongPress;
			}

			return ButtonEventEnum::None;
		}
	};
}

#endif
