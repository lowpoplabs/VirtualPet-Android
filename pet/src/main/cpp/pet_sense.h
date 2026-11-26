/* Sensing: see pet_sense.c. */
#pragma once

#include <stdbool.h>
#include <stdint.h>

/* Call once, after pet_app_start(). place_salt scrambles the habitat prints: random, made once per phone and kept. */
void sense_init(uint32_t place_salt);

/* The meal log (the watch's "Dev log"). Give the folder before pet_app_start(), which says whether it is on. */
void sense_log_dir(const char *dir);
void sense_log_enable(bool on);

/* The phone's battery, from the host, for the log's battery rows. */
int sense_power_percent(void);
bool sense_power_usb(void);
