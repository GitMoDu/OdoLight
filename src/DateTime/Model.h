#ifndef _HOMELIGHT_DATE_TIME_MODEL_h_
#define _HOMELIGHT_DATE_TIME_MODEL_h_

#include <IntegerSignal.h>

namespace HomeLight
{
	namespace DateTime
	{
		/// <summary>
		/// TextDate value with year, month, and day.
		/// Simple data structure for storing date information., provides no validation or operations.
		/// </summary>
		struct TextDateStruct
		{
			uint16_t Year;
			uint8_t Month;
			uint8_t Day;

			static constexpr TextDateStruct Get(const uint16_t year, const uint8_t month, const uint8_t day)
			{
				return TextDateStruct{ year, month, day };
			}
		};
	}
}
#endif