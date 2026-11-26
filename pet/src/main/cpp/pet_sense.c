/*
 * Sensing: what the phone heard, turned into food and surroundings.
 *
 * This is the Android counterpart of the part of the watch's
 * firmware/main/sensing.c that has nothing to do with the ESP32's radios.
 * Kotlin does the listening (ListenService.kt) and hands over each network
 * and device; here the shared classifiers decide what food it is, the shared
 * seen list keeps it from being eaten twice in a day, and the surroundings
 * are reduced to scrambled prints and kinds of place for habitats and badges.
 *
 * The numbers (how long before something can be eaten again, how strong a
 * signal must be) are not copied: the build reads them out of the watch's
 * sensing.c into watch_numbers.h, so the two cannot disagree.
 *
 * Addresses are used only to make a salted hash for the seen list and the
 * scrambled 16-bit prints. They are never logged, stored or passed on, and
 * neither are names: a name goes to the screen while it is eaten and is
 * then wiped by the shared app.
 *
 * Every function here is called from the pet's one thread.
 */
#include <jni.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "pet_app.h"
#include "pet_food.h"
#include "pet_places.h"
#include "pet_sense.h"
#include "watch_numbers.h"

#define JNI(ret, name) JNIEXPORT ret JNICALL Java_com_lowpoplabs_baandwidthfarms_pet_PetNative_##name

static seen_list_t s_seen;      /* salted hashes, in memory only */
static uint32_t s_place_salt;
static bool s_ready;
static pet_scan_t s_scan;       /* the Wi-Fi scan being taken in */
static int s_wifi_heard;

/* Bluetooth devices heard since the last Wi-Fi scan, counted once each by a salted hash. */
#define BLE_TALLY_MAX 256
static uint32_t s_ble_tally[BLE_TALLY_MAX];
static int s_ble_heard;
static uint32_t s_tally_salt;

void sense_init(uint32_t place_salt)
{
    seen_init(&s_seen, arc4random());
    s_tally_salt = arc4random();
    s_place_salt = place_salt;
    s_ready = true;
}

/* A steady clock for the seen list: seconds since the phone started, never 0. */
static uint32_t steady_s(void)
{
    struct timespec t;
    clock_gettime(CLOCK_BOOTTIME, &t);
    return (uint32_t)t.tv_sec + 1;
}

/* Names come off the air: keep printable ASCII, replace the rest. */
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
    size_t n = 0;
    for (; src[n] && n < dst_size - 1; n++) {
        dst[n] = (src[n] >= 0x20 && src[n] < 0x7F) ? src[n] : '?';
    }
    dst[n] = '\0';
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
    memset(&s_scan, 0, sizeof(s_scan));
    s_wifi_heard = 0;
}

/* One network heard, for places. Called with every network, eaten or not. */
static void note_surroundings(const uint8_t *bssid, int rssi, const char *name, food_type_t type)
{
    /* Phones and cars move about; only things bolted down mark a place. */
    bool fixed = type == FOOD_WIFI_SECURED || type == FOOD_WIFI_WPA3 || type == FOOD_WIFI_OPEN ||
                 type == FOOD_WIFI_PRINTER || type == FOOD_WIFI_HIDDEN;
    if (fixed && rssi >= PLACE_PRINT_MIN_RSSI && s_scan.prints < SCAN_PRINTS_MAX) {
        uint16_t print = place_print(s_place_salt, bssid, 6);
        bool have = false;
        for (int i = 0; i < s_scan.prints; i++) {
            have = have || s_scan.print[i] == print;
        }
        if (!have) {
            s_scan.print[s_scan.prints++] = print;
        }
    }
    place_kind_t kind;
    uint16_t chain;
    if (rssi >= PLACE_NAME_MIN_RSSI && s_scan.matches < SCAN_MATCHES_MAX &&
        place_match_name(name, &kind, &chain)) {
        bool have = false;
        for (int i = 0; i < s_scan.matches; i++) {
            have = have || (s_scan.match[i].kind == kind && s_scan.match[i].chain == chain);
        }
        if (!have) {
            s_scan.match[s_scan.matches].kind = (uint8_t)kind;
            s_scan.match[s_scan.matches].faint = rssi < PLACE_NAME_NEAR_RSSI;
            s_scan.match[s_scan.matches++].chain = chain;
        }
    }
}

/* sec is a wifi_sec_t: 0 open, 1 secured, 2 WPA3. */
JNI(void, wifiNetwork)(JNIEnv *env, jobject self, jbyteArray bssid, jstring ssid, jint sec, jint rssi)
{
    (void)self;
    if (!listening() || !bssid || (*env)->GetArrayLength(env, bssid) != 6) {
        return;
    }
    uint8_t addr[6];
    (*env)->GetByteArrayRegion(env, bssid, 0, 6, (jbyte *)addr);
    char name[33];
    copy_name(env, ssid, name, sizeof(name));

    s_wifi_heard++;
    wifi_sighting_t s = {.ssid = name, .sec = (wifi_sec_t)sec};
    food_type_t type = food_classify_wifi(&s);
    note_surroundings(addr, rssi, name, type);
    if (!seen_recently(&s_seen, addr, sizeof(addr), steady_s(), REGROW_S)) {
        pet_app_feed(type, food_value(type, arc4random()), name);
    }
    memset(addr, 0, sizeof(addr));
    memset(name, 0, sizeof(name));
}

JNI(void, wifiEnd)(JNIEnv *env, jobject self)
{
    (void)env;
    (void)self;
    if (listening()) {
        s_scan.wifi_heard = (uint16_t)s_wifi_heard;
        s_scan.ble_heard = (uint16_t)s_ble_heard;
        s_scan.motion = 0;      /* no motion sensor is read yet */
        pet_app_scan(&s_scan);
    }
    memset(&s_scan, 0, sizeof(s_scan));
    memset(s_ble_tally, 0, sizeof(s_ble_tally));
    s_ble_heard = 0;
}

/* ---- Bluetooth: one device at a time, as the phone reports it ------------------- */

static void tally_ble(const uint8_t *addr)
{
    uint32_t h = s_tally_salt;
    for (int i = 0; i < 6; i++) {
        h = (h ^ addr[i]) * 16777619u;
    }
    h |= 1;
    for (int i = 0; i < s_ble_heard && i < BLE_TALLY_MAX; i++) {
        if (s_ble_tally[i] == h) {
            return;
        }
    }
    if (s_ble_heard < BLE_TALLY_MAX) {
        s_ble_tally[s_ble_heard] = h;
    }
    s_ble_heard++;
}

/*
 * company, appearance and svc_uuid are -1 when the device did not send one.
 * payload is the first few bytes of the maker's data, after the company
 * number; uuids are its 16-bit services; svc_byte is the first byte of one
 * service's data, which says what kind of beacon it is and not which one.
 */
JNI(void, bleDevice)(JNIEnv *env, jobject self, jbyteArray address, jstring name_in, jint company,
                     jbyteArray payload_in, jint appearance, jintArray uuids_in, jint svc_uuid,
                     jint svc_byte)
{
    (void)self;
    if (!listening() || !address || (*env)->GetArrayLength(env, address) != 6) {
        return;
    }
    uint8_t addr[6];
    (*env)->GetByteArrayRegion(env, address, 0, 6, (jbyte *)addr);
    tally_ble(addr);
    bool eaten = seen_recently(&s_seen, addr, sizeof(addr), steady_s(), REGROW_S);
    memset(addr, 0, sizeof(addr));
    if (eaten) {
        return;
    }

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

    const ble_sighting_t s = {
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
    };
    food_type_t type = food_classify_ble(&s);
    pet_app_feed(type, food_value(type, arc4random()), name);
    memset(name, 0, sizeof(name));
}
