#ifndef _HOMELIGHT_ODOMETRY_MODEL_h_
#define _HOMELIGHT_ODOMETRY_MODEL_h_

#include "../Model/Model.h"
#include "../DateTime/Model.h"
#include <Components/Storage/VersionedRecord/Model.h>


namespace HomeLight
{
	namespace Odometry
	{
		using counter_t = uint64_t;

		using duration_seconds_t = uint64_t;

		enum class OdometryErrorEnum : uint8_t
		{
			None,
			InvalidOdometryStartDate,
			SaveRequestFailed,
			SaveFailed,
			EnumCount
		};

		struct OdometryBaseStruct
		{
			DateTime::TextDateStruct OdometryStartDate;
			counter_t BootCounter;
			duration_seconds_t UpTimeSeconds;
		};

		struct BaseOdometryLampStruct
		{
			duration_seconds_t OnSeconds;
			duration_seconds_t OffSeconds;
		};

		using OdometryHeader = Inertia::Components::Storage::VersionedRecord::HeaderStruct;

		template<typename InstallationOdometryType>
		struct OdometryStorageStruct
		{
			OdometryHeader Header;

			// Base odometry data, common to all installations.
			OdometryBaseStruct Base;

			// Installation-specific odometry data, defined by the installation type.
			InstallationOdometryType Installation;
		};

		template<typename InstallationOdometryType>
		struct OdometryStorageLayout
		{
			using StorageType = OdometryStorageStruct<InstallationOdometryType>;

			static constexpr size_t HeaderSize = sizeof(OdometryHeader);
			static constexpr size_t DataSize = sizeof(StorageType) - HeaderSize;
			static constexpr size_t InstallationOffset = offsetof(StorageType, Installation);
			static constexpr size_t InstallationPadding =
				InstallationOffset - (HeaderSize + sizeof(OdometryBaseStruct));

			static_assert(offsetof(StorageType, Header) == 0
				&& offsetof(StorageType, Base) == sizeof(OdometryHeader),
				"Unexpected padding between the odometry header and data.");
			static_assert(DataSize <= UINT16_MAX,
				"Odometry data structure size exceeds maximum allowed size of 65535 bytes.");
		};


		template<typename InstallationOdometryType>
		struct IOdometryInstallationManager
		{
			virtual ~IOdometryInstallationManager() = default;

			/// <summary>
			/// Called when the odometry manager successfully loads the odometry record from storage.
			/// </summary>
			/// <param name="installationOdometry">A reference to the installation-specific odometry data for the successful boot.</param>
			virtual void OnBootSuccess(InstallationOdometryType& installationOdometry) = 0;

			/// <summary>
			/// Called when the odometry manager is about to update the odometry record.
			/// </summary>
			/// <param name="installationOdometry">A reference to the installation-specific odometry data for the successful boot.</param>
			virtual void OnOdometryUpdate(InstallationOdometryType& installationOdometry) = 0;

			/// <summary>
			/// Called when the odometry manager is about to reset the odometry record to default values.
			/// </summary>
			/// <param name="installationOdometry">A reference to the installation-specific odometry data for the successful boot.</param>
			virtual void OnDataReset(InstallationOdometryType& installationOdometry) = 0;

			/// <summary>
			/// Gets the odometry start date. Only used when the odometry record is first created and saved to storage.
			/// </summary>
			/// <returns>A DateTime::TextDateStruct value representing the odometry start date.</returns>
			virtual DateTime::TextDateStruct GetOdometryStartDate() const = 0;

			/// <summary>
			/// Called when an unrecoverable error occurs during odometry management.
			/// <param name="error">The category of error that stopped odometry management.</param>
			/// </summary>
			virtual void OnError(OdometryErrorEnum error) = 0;
		};

	}
}
#endif