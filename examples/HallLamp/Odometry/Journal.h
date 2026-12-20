#ifndef _HALL_LAMP_ODOMETRY_JOURNAL_h_
#define _HALL_LAMP_ODOMETRY_JOURNAL_h_

#include <InertiaModel.h>
#include "Model.h"

namespace HallLamp
{
	namespace Odometry
	{
		template<size_t RecordSize>
		using OdometryJournalConfiguration = Inertia::Components::Storage::EepromJournal::LayoutConfiguration<
			RecordSize, ReservedEnvelopeCapacityBytes,
			EepromCapacityBytes, EepromBaseAddress, Device::Storage::EepromJournal>;

		using JournalConfiguration = OdometryJournalConfiguration<RecordSizeBytes>;

		using JournalEntry = typename JournalConfiguration::EnvelopeType;

		static constexpr size_t EnvelopeFutureMarginBytes = JournalConfiguration::EnvelopeFutureMarginBytes;
		static constexpr size_t EnvelopeCapacityBytes = JournalConfiguration::EnvelopeCapacityBytes;
		static constexpr size_t EnvelopeSizeFieldBytes = JournalConfiguration::EnvelopeSizeFieldBytes;
		static constexpr uint32_t EnvelopeStorageBytes = JournalConfiguration::EnvelopeStorageBytes;
		static constexpr uint32_t JournalEntryBytes = JournalConfiguration::JournalEntryBytes;
		static constexpr uint32_t JournalSlotOverheadBytes = JournalConfiguration::JournalSlotOverheadBytes;
		static constexpr uint32_t JournalSlotSizeBytes = JournalConfiguration::JournalSlotSizeBytes;
		static constexpr uint16_t JournalSlotCount = JournalConfiguration::JournalSlotCount;
		static constexpr uint32_t JournalTotalUsageBytes = JournalConfiguration::JournalTotalUsageBytes;
		static constexpr uint32_t EepromUnusedBytes = JournalConfiguration::EepromUnusedBytes;
		static constexpr uint16_t RotatingSlotCount = JournalConfiguration::WearLevelingSlotCount;
		static constexpr bool JournalRotatesSlots = JournalConfiguration::WearLevelingEnabled;

		static constexpr uint32_t EepromWriteEnduranceCyclesPerCell =
			Inertia::Components::Storage::EepromJournal::DefaultEepromEnduranceCyclesPerCell;
		static constexpr uint8_t JournalCommitMarkerWritesPerSave =
			Inertia::Components::Storage::EepromJournal::DefaultJournalCommitMarkerWritesPerSave;

		static constexpr uint64_t EstimatedPeriodicSaveCount =
			Inertia::Components::Storage::EepromJournal::EstimateLifetimeSaveCount(
				RotatingSlotCount, EepromWriteEnduranceCyclesPerCell, JournalCommitMarkerWritesPerSave);
		static constexpr uint64_t EstimatedPeriodicLifetimeDays =
			Inertia::Components::Storage::EepromJournal::EstimateLifetimeDays(
				EstimatedPeriodicSaveCount, WritePeriodMillis);
		static constexpr uint32_t EstimatedPeriodicLifetimeYears =
			static_cast<uint32_t>(EstimatedPeriodicLifetimeDays / 365ULL);

		using JournalType = Device::Storage::EepromJournal<JournalEntry, JournalSlotCount>;
		using Store = Inertia::Drivers::Storage::Eeprom::VersionedRecordJournalStore<
			Codec, JournalConfiguration::EnvelopeCapacityBytes, EepromBaseAddress,
			JournalSlotCount, JournalKey>;
		using SaveTask = Inertia::Drivers::Storage::Eeprom::AsyncVersionedRecordJournalSaveTask<Store>;
		using Manager = Inertia::Components::Odometry::OdometryManagerTask<
			Codec, Store, SaveTask, UpdatePeriodMillis, WritePeriodMillis, Clock>;

		class Storage : public Store
		{
		private:
			HallLamp::Odometry::JournalType OdometryJournal{};

		public:
			Storage() : Store(OdometryJournal) {}
		};
	}
}

#endif
