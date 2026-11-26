/* Sensing: see pet_sense.c. */
#pragma once

#include <stdint.h>

/* Call once, after pet_app_start(). place_salt scrambles the habitat prints: random, made once per phone and kept. */
void sense_init(uint32_t place_salt);
