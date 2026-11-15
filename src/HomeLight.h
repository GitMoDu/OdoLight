#ifndef _HOME_LIGHT_INCLUDE_h_
#define _HOME_LIGHT_INCLUDE_h_

// Include the Inertia library for storage and versioned record handling.
#include <InertiaModel.h>

// Shared model and definitions for the HomeLight project.
#include "Model/Model.h"

// DateTime model.
#include "DateTime/Model.h"

// Timekeeping.
#include "DateTime/MillisecondAccumulator.h"

// Odometry model and storage.
#include "Odometry/Model.h"
#if defined(ARDUINO_ARCH_AVR) \
	&& (defined(__AVR_ATmega328P__) || defined(__AVR_ATmega328p__) \
		|| defined(__AVR_atmega328p__) || defined(__AVR_ATtiny85__))
#include "Odometry/Storage/EepromStore.h"
#endif
#include "Odometry/StorageCodec.h"
#include "Odometry/OdometryManager.h"

#endif