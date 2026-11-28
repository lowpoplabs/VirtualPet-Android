/*
 * Sensing: what the phone heard, handed to the shared pet code.
 *
 * Kotlin does the listening (ListenService.kt) and passes over each network,
 * device and mobile phone tower. The shared pet_hearing (VirtualPet/app/src/pet_hearing.c, the
 * same file the watch uses) decides what food each is, keeps it from being
 * eaten twice in a day, and reduces the surroundings to scrambled prints and
 * kinds of place. What is left here is the passing over, and the meal log.
 *
 * Addresses go no further than pet_hearing, which uses them only for a
 * salted hash and the prints. They are never logged, stored or passed on,
 * and neither are names: a name goes to the screen while it is eaten and is
 * then wiped by the shared app. What tells one tower from another is kept
 * as an address is: it goes into the same salted list, in memory only.
 *
 * Every function here is called from the pet's one thread.
 */
#include <jni.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "pet_app.h"
#include "pet_food.h"
#include "pet_hearing.h"
#include "pet_motion.h"
#include "pet_places.h"
#include "pet_sense.h"

#define JNI(ret, name) JNIEXPORT ret JNICALL Java_com_lowpoplabs_baandwidthfarms_pet_PetNative_##name

static pet_hearing_t s_hearing;     /* about 26 KB, mostly the seen list: salted hashes, in memory only */
static bool s_ready;

/* A steady clock for the seen list: seconds since the phone started, never 0. */
static uint32_t steady_s(void)
{
    struct timespec t;
    clock_gettime(CLOCK_BOOTTIME, &t);
    return (uint32_t)t.tv_sec + 1;
}

static uint32_t random_number(void)
{
    return arc4random();
}

/* ---- The meal log: only while the "Dev log" setting is on ------------------------
 *
 * For tuning, and off unless the owner turns it on in the pet's Settings. It
 * is the watch's foodlog.csv, column for column, so the watch project's
 * pet_replay and simulator can read it: one row a meal with the time, the
 * kind of food, its value and the signal strength. The name and detail
 * columns are always empty here: the phone writes no names and no addresses.
 * A "scan" row after each Wi-Fi scan counts the networks heard and eaten on
 * each band, which the watch has no need of (it hears one band), and the
 * towers heard and eaten since the scan before. A tower's row gives its
 * generation, its band and whether it is the one in use, and nothing that
 * says which tower it is.
 */
#define LOG_NAME "foodlog.csv"
#define BATTERY_ROW_EVERY_S 600

static char s_log_path[600];
static FILE *s_log;
static uint32_t s_battery_row_s;
static int s_band_heard[3], s_band_new[3];   /* 2.4, 5 and 6 GHz, this scan */

static void log_time(void)
{
    char stamp[24] = "";
    time_t now = time(NULL);
    struct tm t;
    localtime_r(&now, &t);
    strftime(stamp, sizeof(stamp), "%Y-%m-%d %H:%M:%S", &t);
    fprintf(s_log, "%s,%lu,", stamp, (unsigned long)steady_s());
}

static void log_open(void)
{
    if (s_log || !s_log_path[0]) {
        return;
    }
    FILE *probe = fopen(s_log_path, "r");
    bool is_new = !probe || fgetc(probe) == EOF;
    if (probe) {
        fclose(probe);
    }
    s_log = fopen(s_log_path, "a");
    if (!s_log) {
        return;
    }
    if (is_new) {
        fputs("time,uptime_s,kind,food,value,rssi,name,detail\n", s_log);
    }
    log_time();
    fputs("start,phone,,,,\n", s_log);
    fflush(s_log);
    s_battery_row_s = 0;
}

static void log_close(void)
{
    if (s_log) {
        fclose(s_log);
        s_log = NULL;
    }
}

static void log_food(const food_event_t *ev)
{
    if (!s_log) {
        return;
    }
    log_time();
    bool tower = food_is_tower(ev->type);
    fprintf(s_log, "%s,%s,%.1f,%d,,%s\n", tower ? "tower" : (food_is_ble(ev->type) ? "ble" : "wifi"),
            food_label(ev->type), (double)ev->value, ev->rssi, tower ? ev->detail : "");
    fflush(s_log);
}

/* Now and then, the battery, as the watch logs it. */
static void log_battery(void)
{
    uint32_t now = steady_s();
    if (!s_log || (s_battery_row_s && now - s_battery_row_s < BATTERY_ROW_EVERY_S)) {
        return;
    }
    s_battery_row_s = now;
    log_time();
    fprintf(s_log, "battery,%s,%d,,,\n", sense_power_usb() ? "usb" : "battery", sense_power_percent());
    fflush(s_log);
}

void sense_log_dir(const char *dir)
{
    snprintf(s_log_path, sizeof(s_log_path), "%s/%s", dir, LOG_NAME);
}

void sense_log_enable(bool on)
{
    if (on) {
        log_open();
    } else {
        log_close();
    }
}

/* Deletes the log. If the setting is on, a fresh one is begun. */
JNI(void, mealLogDelete)(JNIEnv *env, jobject self)
{
    (void)env;
    (void)self;
    bool was_on = s_log != NULL;
    log_close();
    if (s_log_path[0]) {
        remove(s_log_path);
    }
    if (was_on) {
        log_open();
    }
}

JNI(jboolean, mealLogOn)(JNIEnv *env, jobject self)
{
    (void)env;
    (void)self;
    return s_log != NULL;
}

/* ---- Motion: carried or still -----------------------------------------------------------
 *
 * The watch reads an accelerometer ten times a second. A phone cannot do
 * that asleep without draining itself, but it has a sensor made for the
 * question: "significant motion", which wakes the phone once when it starts
 * being walked or driven about, and costs next to nothing while it waits.
 * Kotlin (ListenService.kt) reports each time it fires. Nothing about the
 * motion is kept but "moved since the last scan", and for rides the
 * scrambled prints of the last few scans, in memory only, as on the watch.
 *
 * The sensor alone is not enough. On a drive with the phone in a pocket it
 * fired once, on standing up, and never again in 23 minutes, while the pet
 * ate up to 47 new networks a minute. So the networks are asked too: a
 * phone lying still hears about nine in ten of its fixed networks again
 * from scan to scan, and one being driven hears almost none of them. When
 * fewer than half of at least TURN_MIN are heard again, the phone counts
 * as moved from the next scan on, until a scan is mostly among the networks
 * of a moment ago. Only the counts the ride rule already makes are used.
 */
#define TURN_MIN        4   /* fixed networks a scan needs before it is believed */
#define TURN_QUIET_MAX  5   /* scans hearing none that the belief lasts through, as a ride does */

static bool s_has_motion;   /* the phone has the sensor */
static bool s_moved;        /* it fired since the last scan */
static bool s_turning;      /* the networks have been changing: moved, whatever the sensor says */
static uint8_t s_turn_quiet;/* scans in a row since then that heard no fixed network */
static uint8_t s_ride_scans;/* scans the ride's memory holds, up to RIDE_SCANS */
static pet_ride_t s_ride;

/* What one scan's networks say about whether the phone is on the move. */
static void turning_scan(int fixed, int same)
{
    /* Until the memory is full, everything looks newly come. */
    bool full = s_ride_scans >= RIDE_SCANS;
    if (!full) {
        s_ride_scans++;
    }
    if (fixed <= 0) {
        if (s_turn_quiet < TURN_QUIET_MAX) {
            s_turn_quiet++;
        } else {
            s_turning = false;
        }
        return;
    }
    s_turn_quiet = 0;
    if (same * 2 >= fixed) {
        s_turning = false;
    } else if (full && fixed >= TURN_MIN) {
        s_turning = true;
    }
}

JNI(void, motionSensor)(JNIEnv *env, jobject self, jboolean present)
{
    (void)env;
    (void)self;
    s_has_motion = present;
    s_moved = false;
    s_turning = false;
    s_turn_quiet = 0;
    s_ride_scans = 0;
    memset(&s_ride, 0, sizeof(s_ride));
}

JNI(void, moved)(JNIEnv *env, jobject self)
{
    (void)env;
    (void)self;
    s_moved = true;
}

/* ---- Hearing ------------------------------------------------------------------------ */

void sense_init(uint32_t place_salt)
{
    hearing_init(&s_hearing, place_salt, random_number);
    hearing_begin(&s_hearing);
    s_ready = true;
}

/* Names come off the air: the shared rule keeps printable ASCII and replaces the rest. */
static void copy_name(JNIEnv *env, jstring from, char *dst, size_t dst_size)
{
    dst[0] = '\0';
    if (!from) {
        return;
    }
    const char *src = (*env)->GetStringUTFChars(env, from, NULL);
    if (!src) {
        return;
    }
    hearing_clean_name(dst, dst_size, (const uint8_t *)src, strlen(src));
    (*env)->ReleaseStringUTFChars(env, from, src);
}

static bool listening(void)
{
    /* Paused, the pet's time stands still and it eats nothing: do not use up the seen list either. */
    return s_ready && !pet_app_paused();
}

/* ---- Wi-Fi: one scan is begun, given its networks strongest first, and ended ---- */

JNI(void, wifiBegin)(JNIEnv *env, jobject self)
{
    (void)env;
    (void)self;
    /* Nothing: the cycle began when the last scan ended, so devices heard since then are in it. */
}

/* sec is a wifi_sec_t: 0 open, 1 secured, 2 WPA3. mhz is the channel's frequency. */
JNI(void, wifiNetwork)(JNIEnv *env, jobject self, jbyteArray bssid, jstring ssid, jint sec, jint rssi,
                       jint mhz)
{
    (void)self;
    if (!listening() || !bssid || (*env)->GetArrayLength(env, bssid) != 6) {
        return;
    }
    uint8_t addr[6];
    (*env)->GetByteArrayRegion(env, bssid, 0, 6, (jbyte *)addr);
    char name[33];
    copy_name(env, ssid, name, sizeof(name));

    const heard_network_t n = {.addr = addr, .rssi = rssi, .what = {.ssid = name, .sec = (wifi_sec_t)sec}};
    food_event_t ev;
    int band = mhz < 3000 ? 0 : (mhz < 5925 ? 1 : 2);
    s_band_heard[band]++;
    if (hearing_network(&s_hearing, &n, steady_s(), &ev) == HEARD_EATEN) {
        pet_app_feed(ev.type, ev.value, ev.name);
        s_band_new[band]++;
        log_food(&ev);
    }
    memset(addr, 0, sizeof(addr));
    memset(name, 0, sizeof(name));
    memset(&ev, 0, sizeof(ev));
}

JNI(void, wifiEnd)(JNIEnv *env, jobject self)
{
    (void)env;
    (void)self;
    if (listening()) {
        const pet_scan_t *heard;
        const hearing_cycle_t *c = hearing_end(&s_hearing, &heard);
        pet_scan_t scan = *heard;
        /*
         * As the watch does it: carried if the phone moved at all since the
         * last scan, and riding if, while carried, the networks are going by.
         * Moved is the sensor having fired, or the networks having changed.
         * 0 = no sensor, 1 = lay still, 2 = was carried, 3 = rode.
         */
        int same = 0;
        uint8_t sensor = s_has_motion ? ((s_moved || s_turning) ? 2 : 1) : 0;
        if (c->tower_changed) {
            /* Another tower is in use: a ride under way goes on through a stretch with no networks. */
            pet_ride_tower(&s_ride);
        }
        /*
         * The phone does not know its speed or how far it went (no GPS is
         * read yet), so the shared code tells a ride from the networks, as
         * before, and no distance is counted.
         */
        scan.motion = pet_travel_scan(&s_ride, sensor, PET_SPEED_UNKNOWN, c->ride_print, c->ride_prints, &same);
        scan.moved_m = 0;
        if (s_has_motion) {
            turning_scan(c->ride_prints, same);
        }
        s_moved = false;
        pet_app_scan(&scan);
        if (s_log) {
            static const char *const MOTION[4] = {"none", "still", "carried", "riding"};
            log_time();
            fprintf(s_log, "scan,wifi,%d,,,n24=%d n5=%d n6=%d new24=%d new5=%d new6=%d ble=%d prints=%d names=%d "
                           "motion=%s fixed=%d same=%d towers=%d tnew=%d tchange=%d\n",
                    c->wifi_seen, s_band_heard[0], s_band_heard[1], s_band_heard[2], s_band_new[0],
                    s_band_new[1], s_band_new[2], c->ble_seen, c->prints, c->matches,
                    MOTION[scan.motion], c->ride_prints, same, c->tower_seen, c->tower_new, c->tower_changed ? 1 : 0);
            fflush(s_log);
            log_battery();
        }
        /* Devices arrive all the time, not in scans: the next cycle starts at once. */
        hearing_begin(&s_hearing);
    }
    memset(s_band_heard, 0, sizeof(s_band_heard));
    memset(s_band_new, 0, sizeof(s_band_new));
}

/* ---- Bluetooth: one device at a time, as the phone reports it ------------------- */

/*
 * company, appearance and svc_uuid are -1 when the device did not send one.
 * payload is the first few bytes of the maker's data, after the company
 * number; uuids are its 16-bit services; svc_byte is the first byte of one
 * service's data, which says what kind of beacon it is and not which one.
 * The same device may be passed many times; it is a meal once a day.
 */
JNI(void, bleDevice)(JNIEnv *env, jobject self, jbyteArray address, jstring name_in, jint company,
                     jbyteArray payload_in, jint appearance, jintArray uuids_in, jint svc_uuid,
                     jint svc_byte, jint rssi)
{
    (void)self;
    if (!listening() || !address || (*env)->GetArrayLength(env, address) != 6) {
        return;
    }
    uint8_t addr[6];
    (*env)->GetByteArrayRegion(env, address, 0, 6, (jbyte *)addr);
    char name[33];
    copy_name(env, name_in, name, sizeof(name));
    uint8_t payload[4];
    int payload_len = payload_in ? (*env)->GetArrayLength(env, payload_in) : 0;
    if (payload_len > (int)sizeof(payload)) {
        payload_len = sizeof(payload);
    }
    if (payload_len > 0) {
        (*env)->GetByteArrayRegion(env, payload_in, 0, payload_len, (jbyte *)payload);
    }
    uint16_t uuids[8];
    jint wide[8];
    int num_uuids = uuids_in ? (*env)->GetArrayLength(env, uuids_in) : 0;
    if (num_uuids > 8) {
        num_uuids = 8;
    }
    if (num_uuids > 0) {
        (*env)->GetIntArrayRegion(env, uuids_in, 0, num_uuids, wide);
    }
    for (int i = 0; i < num_uuids; i++) {
        uuids[i] = (uint16_t)wide[i];
    }

    const heard_device_t d = {
        .addr = addr,
        .rssi = rssi,
        .what = {
            .name = name,
            .has_company = company >= 0,
            .company_id = (uint16_t)(company >= 0 ? company : 0),
            .mfg_payload = payload,
            .mfg_payload_len = (size_t)(company >= 0 ? payload_len : 0),
            .has_appearance = appearance >= 0,
            .appearance = (uint16_t)(appearance >= 0 ? appearance : 0),
            .uuids16 = uuids,
            .num_uuids16 = (size_t)num_uuids,
            .has_svc_byte = svc_uuid >= 0,
            .svc_uuid = (uint16_t)(svc_uuid >= 0 ? svc_uuid : 0),
            .svc_byte = (uint8_t)svc_byte,
        },
    };
    food_event_t ev;
    if (hearing_device(&s_hearing, &d, steady_s(), &ev)) {
        pet_app_feed(ev.type, ev.value, ev.name);
        log_food(&ev);
        log_battery();
    }
    memset(addr, 0, sizeof(addr));
    memset(name, 0, sizeof(name));
    memset(&ev, 0, sizeof(ev));
}

/* ---- Towers: what the phone's own radio says it can hear, a scan at a time ------ */

/*
 * One mobile phone tower. Kotlin gives a scan's towers with the one in use
 * first, as the shared code asks. id is whatever tells this tower from
 * others, as bytes; kind is its generation (2 to 5); band is its band number,
 * 0 when the phone did not say. Towers join whichever cycle is open, and so
 * are fed before the pet_app_scan() that ends it.
 */
JNI(void, tower)(JNIEnv *env, jobject self, jbyteArray id_in, jint kind, jint rssi, jboolean in_use, jint band)
{
    (void)self;
    if (!listening() || !id_in) {
        return;
    }
    uint8_t id[40];
    int len = (*env)->GetArrayLength(env, id_in);
    if (len <= 0) {
        return;
    }
    if (len > (int)sizeof(id)) {
        len = sizeof(id);
    }
    (*env)->GetByteArrayRegion(env, id_in, 0, len, (jbyte *)id);

    const heard_tower_t t = {
        .id = id,
        .id_len = (size_t)len,
        .kind = (uint8_t)(kind >= 2 && kind <= 5 ? kind : 0),
        .rssi = rssi,
        .in_use = in_use,
        .band = (uint32_t)(band > 0 ? band : 0),
        .mhz = 0,
    };
    food_event_t ev;
    if (hearing_tower(&s_hearing, &t, steady_s(), &ev) == HEARD_EATEN) {
        pet_app_feed(ev.type, ev.value, ev.name);
        log_food(&ev);
    }
    memset(id, 0, sizeof(id));
    memset(&ev, 0, sizeof(ev));
}
