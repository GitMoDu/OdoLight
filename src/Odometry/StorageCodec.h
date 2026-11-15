#ifndef _HOMELIGHT_ODOMETRY_STORAGE_CODEC_h_
#define _HOMELIGHT_ODOMETRY_STORAGE_CODEC_h_

#include "Model.h"
#include <Components/Storage/VersionedRecord/Codec.h>

namespace HomeLight
{
	namespace Odometry
	{
		namespace Codec
		{
			template<typename installationOdometryType,
				uint16_t formatVersion = 1
			>
			struct StorageCodec : Inertia::Components::Storage::VersionedRecord::Codec<
				OdometryStorageStruct<installationOdometryType>, OdometryHeader, formatVersion>
			{
				using InstallationOdometryType = installationOdometryType;

			};
		}
	}
}
#endif
