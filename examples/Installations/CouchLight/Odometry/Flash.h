#ifndef _COUCH_LIGHT_ODOMETRY_FLASH_h_
#define _COUCH_LIGHT_ODOMETRY_FLASH_h_

#include <Drivers/Storage/Flash/Stm32/Maple/InternalFlash.h>

namespace CouchLight
{
	namespace Odometry
	{
		// The board's C8 clone reports 64 KiB but has 128 KiB, so Inertia's driver rejects the journal region.
		// Same driver, bounded by the real size instead of the size register.
		class Flash : public Inertia::Drivers::Storage::Flash::Stm32::Maple::InternalFlash
		{
		public:
			static bool IsStorageRegionAvailable(const uint32_t startAddress, const uint32_t endAddress)
			{
				return startAddress >= reinterpret_cast<uint32_t>(&_lm_rom_img_cfgp) + sizeof(uint32_t)
					&& endAddress > startAddress
					&& endAddress <= GetFlashBaseAddress() + PhysicalFlashSizeBytes
					&& startAddress % PageSizeBytes == 0
					&& endAddress % PageSizeBytes == 0;
			}

			static bool ProgramHalfWord(const uint32_t address, const uint16_t value)
			{
				const uint32_t pageAddress = address - (address % PageSizeBytes);
				if ((address & 1) != 0 || !IsStorageRegionAvailable(pageAddress, pageAddress + PageSizeBytes))
					return false;

				FLASH_Unlock();
				const FLASH_Status status = FLASH_ProgramHalfWord(address, value);
				FLASH_Lock();
				return status == FLASH_COMPLETE;
			}

			static bool ErasePage(const uint32_t address)
			{
				if (!IsStorageRegionAvailable(address, address + PageSizeBytes))
					return false;

				FLASH_Unlock();
				const FLASH_Status status = FLASH_ErasePage(address);
				FLASH_Lock();
				return status == FLASH_COMPLETE;
			}
		};
	}
}

#endif
