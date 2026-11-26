/*
 * LVGL settings for Android. Anything not set here takes LVGL's default.
 * Fonts and colour depth match the watch (VirtualPet/sim/lv_conf.h and the
 * firmware) so the pet looks the same here as there.
 */
#ifndef LV_CONF_H
#define LV_CONF_H

#define LV_COLOR_DEPTH 16

#define LV_USE_STDLIB_MALLOC  LV_STDLIB_CLIB
#define LV_USE_STDLIB_STRING  LV_STDLIB_CLIB
#define LV_USE_STDLIB_SPRINTF LV_STDLIB_CLIB

#define LV_DEF_REFR_PERIOD 16

/* Warnings only, and LVGL's own: nothing the pet hears is ever logged. */
#define LV_USE_LOG 1
#define LV_LOG_LEVEL LV_LOG_LEVEL_WARN
#define LV_LOG_PRINTF 0

#define LV_FONT_MONTSERRAT_14 1
#define LV_FONT_MONTSERRAT_20 1
#define LV_FONT_MONTSERRAT_28 1     /* titles when "Text size" is large */
#define LV_FONT_DEFAULT &lv_font_montserrat_20

#endif /* LV_CONF_H */
