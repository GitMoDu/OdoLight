#ifndef _HOMELIGHT_ODOMETRY_EEPROM_STORE_COMPILE_CHECK_h_
#define _HOMELIGHT_ODOMETRY_EEPROM_STORE_COMPILE_CHECK_h_

#include <Odometry/Storage/EepromStore.h>
#include <TSchedulerDeclarations.hpp>

namespace OdometryTests
{
	template<typename Codec, size_t Capacity, uint16_t BaseAddress = 0>
	struct EepromStoreCompileCheck
	{
		using Store = HomeLight::Odometry::Storage::EepromStore<Codec, Capacity, BaseAddress, 4>;
		using AsyncTask = HomeLight::Odometry::Storage::EepromSaveTask<Store>;

		static bool ExerciseApi(TS::Scheduler& scheduler, Store& store, typename Store::RecordType& record)
		{
			AsyncTask task(scheduler, store);
			if (!task.RequestSave(record)) { return false; }
			return task.IsSaveActive() && !store.Load().HasRecord();
		}
	};
}

#endif
