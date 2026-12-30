#ifndef _COUCH_LIGHT_ODOMETRY_JOURNAL_h_
#define _COUCH_LIGHT_ODOMETRY_JOURNAL_h_

#include <InertiaModel.h>
#include "Flash.h"
#include "Model.h"

namespace CouchLight
{
	namespace Odometry
	{
		static constexpr uint16_t JournalPageCount = Device::Storage::JournalPageCount;
		static constexpr uint32_t TargetFlashSizeBytes = Flash::PhysicalFlashSizeBytes;
		static constexpr uint32_t JournalSeed = Device::Storage::OdometryJournalKey;

		using JournalEntry = Inertia::Components::Storage::VersionedRecord::Envelope<
			ReservedEnvelopeCapacityBytes>;
		using Journal = Inertia::Components::Storage::FlashJournal::Journal<
			Flash, TargetFlashSizeBytes, JournalPageCount, JournalEntry>;
		using Store = Inertia::Components::Storage::FlashJournal::VersionedRecordJournal<
			Journal, Codec,
			Inertia::Components::Storage::VersionedRecord::CodecRegistry<Codec>,
			ReservedEnvelopeCapacityBytes>;
		using SaveTask = Inertia::Components::Storage::FlashJournal::AsyncVersionedRecordJournalTask<Store>;
		using Manager = Inertia::Components::Odometry::OdometryManagerTask<
			Codec, Store, SaveTask, UpdatePeriodMillis, WritePeriodMillis, Clock>;

		class Storage : public Store
		{
		private:
			using RawJournalType = CouchLight::Odometry::Journal;
			RawJournalType RawJournalStorage{ JournalSeed };

		public:
			Storage() : Store(RawJournalStorage) {}
		};
	}
}

#endif
