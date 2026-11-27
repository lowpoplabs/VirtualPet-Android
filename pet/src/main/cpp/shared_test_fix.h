/*
 * For building the watch project's tests here, and nothing else.
 *
 * Shared code 0.4.17's sim/pet_days_test.c calls pet_pasture_clear(), which
 * pet_core.c defines but no header declares. The desktop compiler lets that
 * pass; Android's does not. This declares it, exactly as pet_exchange.c does
 * for itself, and is put in front of that one test by CMakeLists.txt.
 *
 * Take this file and its line in CMakeLists.txt away once the watch project
 * declares the function where its test can see it.
 */
#pragma once

#include "pet_core.h"

void pet_pasture_clear(pet_t *pet, uint32_t seed, bool away);   /* pet_core.c */
