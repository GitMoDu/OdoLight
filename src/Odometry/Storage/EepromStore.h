#ifndef _HOMELIGHT_ODOMETRY_EEPROM_STORE_h_
#define _HOMELIGHT_ODOMETRY_EEPROM_STORE_h_

#if defined(ARDUINO_ARCH_AVR) \
	&& (defined(__AVR_ATmega328P__) || defined(__AVR_ATmega328p__) \
		|| defined(__AVR_atmega328p__) || defined(__AVR_ATtiny85__))

#include <InertiaDrivers.h>
#include <InertiaModel.h>

namespace HomeLight
{
	namespace Odometry
	{
		namespace Storage
		{
			template<typename CurrentCodec, size_t Capacity, uint16_t BaseAddress,
				uint16_t SlotCount, uint32_t Key = sizeof(
					Inertia::Components::Storage::VersionedRecord::Envelope<Capacity>)>
			using EepromStore = Inertia::Components::Storage::EepromJournal::VersionedRecordJournal<
				Inertia::Drivers::Storage::Eeprom::Journal<
				Inertia::Components::Storage::VersionedRecord::Envelope<Capacity>,
				BaseAddress, SlotCount, Key>,
				CurrentCodec,
				Inertia::Components::Storage::VersionedRecord::Internal::CodecDispatcher<CurrentCodec>,
				Capacity>;

			template<typename StoreType>
			using EepromSaveTask = Inertia::Components::Storage::EepromJournal::AsyncVersionedRecordJournalTask<StoreType>;
		}
	}
}

#endif
#endif
