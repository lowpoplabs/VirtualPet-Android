/*
 * The Android host for the shared pet app: what firmware/main is on the
 * watch and sim/main.c is on the desktop. It gives LVGL a screen to draw on
 * and a finger to read, and gives the app its platform services (pet_hal_t):
 * the time, the battery, somewhere to save, and sound.
 *
 * LVGL is not safe to call from two threads. Kotlin keeps one thread for the
 * pet (see Pet.kt) and makes every call here from it, with two exceptions
 * that are written to be safe from the screen's own thread: host_touch and
 * host_set_surface.
 */
#include <jni.h>
#include <math.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>

#include "lvgl.h"
#include "pet_app.h"
#include "pet_link.h"
#include "pet_sense.h"
#include "pet_sound.h"
#include "pet_ui.h"
#include "pet_view.h"   /* the shared code's own header: see "A mirror" below */

/*
 * The shared app draws the pet's square and nothing else (pet_only). Every
 * screen around it is the phone's own, in Kotlin, reading the pet through
 * pet_ui.h. The square is drawn at the size the phone asks for at start-up,
 * so the pet is as smooth as the phone's own text.
 */
#define SIZE_MIN 200
#define SIZE_MAX 1440

#define JNI(ret, name) JNIEXPORT ret JNICALL Java_com_lowpoplabs_baandwidthfarms_pet_PetNative_##name

/* ---- Screen ------------------------------------------------------------ */

/* What LVGL has drawn: the whole square, always. LVGL refuses memory that is not lined up to 64. */
static uint16_t *s_frame;
static int s_size;                              /* the side of the square, in pixels */
static ANativeWindow *s_window;                 /* where it is shown; NULL while the app is out of sight */
static pthread_mutex_t s_window_lock = PTHREAD_MUTEX_INITIALIZER;

/* Copies the picture to the phone's screen, pixel for pixel. */
static void present(void)
{
    pthread_mutex_lock(&s_window_lock);
    ANativeWindow_Buffer out;
    if (s_frame && s_window && ANativeWindow_lock(s_window, &out, NULL) == 0) {
        int cols = out.width < s_size ? out.width : s_size;
        int rows = out.height < s_size ? out.height : s_size;
        for (int y = 0; y < rows; y++) {
            memcpy((uint16_t *)out.bits + (size_t)y * out.stride, &s_frame[y * s_size],
                   (size_t)cols * sizeof(uint16_t));
        }
        ANativeWindow_unlockAndPost(s_window);
    }
    pthread_mutex_unlock(&s_window_lock);
}

static void flush_cb(lv_display_t *disp, const lv_area_t *area, uint8_t *px)
{
    LV_UNUSED(area);
    LV_UNUSED(px);
    /* LVGL draws straight into s_frame; when it has finished a frame, show it. */
    if (lv_display_flush_is_last(disp)) {
        present();
    }
    lv_display_flush_ready(disp);
}

/* ---- Touch ------------------------------------------------------------- */

static volatile int s_touch_x, s_touch_y;
static volatile bool s_touch_down;

static void touch_cb(lv_indev_t *indev, lv_indev_data_t *data)
{
    LV_UNUSED(indev);
    data->point.x = s_touch_x;
    data->point.y = s_touch_y;
    data->state = s_touch_down ? LV_INDEV_STATE_PRESSED : LV_INDEV_STATE_RELEASED;
}

/* ---- Platform services -------------------------------------------------- */

static uint32_t tick_cb(void)
{
    struct timespec t;
    clock_gettime(CLOCK_BOOTTIME, &t);     /* keeps counting while the phone sleeps */
    return (uint32_t)(t.tv_sec * 1000 + t.tv_nsec / 1000000);
}

/* Local time, so that a multiple of 86400 is local midnight. */
static uint32_t host_now(void)
{
    time_t t = time(NULL);
    struct tm local;
    localtime_r(&t, &local);
    return (uint32_t)(t + local.tm_gmtoff);
}

static uint32_t host_random(void)
{
    return arc4random();
}

static volatile int s_battery = -1;
static volatile bool s_charging = true;

static int host_battery(void) { return s_battery; }
static bool host_usb(void) { return s_charging; }
int sense_power_percent(void) { return s_battery; }
bool sense_power_usb(void) { return s_charging; }

/*
 * The pet's "Dev log" setting. On the watch it adds names to a log that is
 * always written. Here there is no log at all unless it is on, and names are
 * never written: see the meal log in pet_sense.c.
 */
static void host_set_dev_log(bool on)
{
    sense_log_enable(on);
}

/* Files in the app's own private folder, which no other app can read. */
static char s_dir[512];

static size_t file_load(const char *name, void *buf, size_t cap)
{
    char path[600];
    snprintf(path, sizeof(path), "%s/%s", s_dir, name);
    FILE *f = fopen(path, "rb");
    if (!f) {
        return 0;
    }
    size_t n = fread(buf, 1, cap, f);
    fclose(f);
    return n;
}

/* Written beside the old file and then swapped in, so a crash mid-write cannot lose the pet. */
static bool file_save(const char *name, const void *data, size_t len)
{
    char path[600], fresh[610];
    snprintf(path, sizeof(path), "%s/%s", s_dir, name);
    snprintf(fresh, sizeof(fresh), "%s.new", path);
    FILE *f = fopen(fresh, "wb");
    if (!f) {
        return false;
    }
    bool ok = fwrite(data, 1, len, f) == len;
    ok = fclose(f) == 0 && ok;
    return ok && rename(fresh, path) == 0;
}

static size_t host_load(void *buf, size_t cap) { return file_load("pet.bin", buf, cap); }
static bool host_save(const void *data, size_t len) { return file_save("pet.bin", data, len); }
static size_t host_load_settings(void *buf, size_t cap) { return file_load("settings.bin", buf, cap); }
static bool host_save_settings(const void *data, size_t len) { return file_save("settings.bin", data, len); }

/* Sounds wait here until Kotlin takes them (takeSound) and plays them. */
#define SOUND_QUEUE 4
static const pet_sound_t *s_sounds[SOUND_QUEUE];
static unsigned s_sound_in, s_sound_out;

static void host_play(const pet_sound_t *sound)
{
    if (s_sound_in - s_sound_out < SOUND_QUEUE) {
        s_sounds[s_sound_in++ % SOUND_QUEUE] = sound;
    }
}

static char s_version[48];

/*
 * What the app would have shown on a screen of its own. It is called from
 * inside the app, so nothing is done here but note it down; Kotlin asks
 * (takeNotices) after each call into the app.
 *
 * The line under the pet may hold the name of what was just eaten. It is
 * held here only while it is on screen, wiped when its few seconds are up,
 * and not held at all while the app is out of sight.
 */
#define NOTICE_CHANGED 1
#define NOTICE_LINE    2
static int s_notices;
static char s_line[128];
static bool s_line_find;        /* a find, in the find colour; otherwise news */
static bool s_visible;

static void host_notice(pet_notice_t what, const char *text)
{
    switch (what) {
    case PET_NOTICE_FIND:
    case PET_NOTICE_NEWS:
        memset(s_line, 0, sizeof(s_line));
        if (s_visible && text) {
            snprintf(s_line, sizeof(s_line), "%s", text);
        }
        s_line_find = what == PET_NOTICE_FIND;
        s_notices |= NOTICE_LINE;
        break;
    case PET_NOTICE_LINE_GONE:
        memset(s_line, 0, sizeof(s_line));
        s_notices |= NOTICE_LINE;
        break;
    case PET_NOTICE_CHANGED:
        s_notices |= NOTICE_CHANGED;
        break;
    }
}

static pet_hal_t s_hal = {
    .battery_percent = host_battery,
    .usb_powered = host_usb,
    .now_s = host_now,
    .random = host_random,
    .load = host_load,
    .save = host_save,
    .play = host_play,
    /* The phone lights, dims and darkens its own screen: the app leaves all that alone. */
    .screen_managed = true,
    .load_settings = host_load_settings,
    .save_settings = host_save_settings,
    .set_dev_log = host_set_dev_log,
    .dev_log_on = "on",
    .dev_log_about = "Dev log: \"on\" writes each meal to a log on this phone, for tuning: the "
                     "time, the kind of food, its value and the signal strength. No names and "
                     "no addresses. Save or delete it from Phone settings.",
    .version = s_version,
    .pet_only = true,
    .notice = host_notice,
    /*
     * Left out on purpose: the phone's clock is right, there is no card, and
     * the phone has its own brightness, so those settings rows do not show.
     */
};

/* ---- Made-up food, until the phone listens -------------------------------- */

static const struct {
    food_type_t type;
    const char *name;
    int weight;     /* how common */
} DEMO_FOODS[] = {
    {FOOD_WIFI_SECURED, "Example Net", 30},   {FOOD_BLE_UNKNOWN, "", 30},
    {FOOD_BLE_PHONE, "", 20},                 {FOOD_WIFI_HIDDEN, "", 15},
    {FOOD_WIFI_WPA3, "Elm Road", 8},          {FOOD_WIFI_OPEN, "Cafe Guest", 8},
    {FOOD_WIFI_PRINTER, "Printer-0000", 5},   {FOOD_BLE_TRACKER, "", 5},
    {FOOD_BLE_TV, "[TV] Den", 5},             {FOOD_BLE_WATCH, "Sport Watch", 4},
    {FOOD_BLE_EARBUDS, "Example Buds", 4},    {FOOD_WIFI_HOTSPOT, "Pat's Phone", 3},
    {FOOD_BLE_SPEAKER, "Party Speaker", 3},   {FOOD_WIFI_CAR, "Car WiFi 0000", 1},
    {FOOD_BLE_CAR, "My Car", 1},
};
#define DEMO_COUNT ((int)(sizeof(DEMO_FOODS) / sizeof(DEMO_FOODS[0])))

static void demo_feed(lv_timer_t *t)
{
    int total = 0;
    for (int i = 0; i < DEMO_COUNT; i++) {
        total += DEMO_FOODS[i].weight;
    }
    int pick = (int)lv_rand(0, (uint32_t)total - 1);
    for (int i = 0; i < DEMO_COUNT; i++) {
        pick -= DEMO_FOODS[i].weight;
        if (pick < 0) {
            pet_app_feed(DEMO_FOODS[i].type, food_value(DEMO_FOODS[i].type, lv_rand(0, 9999)),
                         DEMO_FOODS[i].name);
            break;
        }
    }
    lv_timer_set_period(t, lv_rand(20000, 90000));
}

/* The same five pretend networks every time: one habitat, as if the phone never left home. */
static void demo_scan(lv_timer_t *t)
{
    LV_UNUSED(t);
    pet_scan_t scan = {.prints = 5, .wifi_heard = 7, .ble_heard = 4};
    for (int i = 0; i < 5; i++) {
        scan.print[i] = (uint16_t)(100 + i);
    }
    pet_app_scan(&scan);
}

/*
 * LVGL's warnings, and the shared app's two ("pet save failed" and the
 * like), go to the phone's log. Neither ever mentions anything the pet heard.
 */
static void log_cb(lv_log_level_t level, const char *text)
{
    __android_log_write(level >= LV_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, "pet", text);
}

/* ---- What Kotlin calls ---------------------------------------------------- */

static bool s_started;
static bool s_mirror;       /* no pet lives here: the square shows another device's (see "A mirror" below) */

/* LVGL, and the square it draws into, at the size asked for. Once. */
static void screen_begin(int size)
{
    lv_init();
    lv_log_register_print_cb(log_cb);
    lv_tick_set_cb(tick_cb);

    s_size = size < SIZE_MIN ? SIZE_MIN : (size > SIZE_MAX ? SIZE_MAX : size);
    size_t bytes = (size_t)s_size * s_size * sizeof(uint16_t);
    bytes = (bytes + 63) & ~(size_t)63;
    uint16_t *frame = aligned_alloc(64, bytes);
    memset(frame, 0, bytes);
    s_frame = frame;

    lv_display_t *disp = lv_display_create(s_size, s_size);
    lv_display_set_buffers(disp, s_frame, NULL, (uint32_t)bytes, LV_DISPLAY_RENDER_MODE_DIRECT);
    lv_display_set_flush_cb(disp, flush_cb);

    lv_indev_t *finger = lv_indev_create();
    lv_indev_set_type(finger, LV_INDEV_TYPE_POINTER);
    lv_indev_set_read_cb(finger, touch_cb);
}

JNI(jstring, sharedVersion)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    return (*env)->NewStringUTF(env, SHARED_VERSION);
}

/*
 * Starts LVGL and the pet. dir is where it may keep its small files; size is
 * the side of the pet's square in the phone's pixels, fixed from here on.
 * test marks a test build: its pet and farm never trade with a release's.
 * towers says the device has a mobile phone radio, and so can hear towers.
 */
JNI(void, start)(JNIEnv *env, jobject self, jstring dir, jstring version, jint size, jboolean demo,
                 jboolean test, jboolean towers)
{
    LV_UNUSED(self);
    if (s_started || s_mirror) {
        return;
    }
    s_started = true;

    const char *text = (*env)->GetStringUTFChars(env, dir, NULL);
    snprintf(s_dir, sizeof(s_dir), "%s", text);
    (*env)->ReleaseStringUTFChars(env, dir, text);
    text = (*env)->GetStringUTFChars(env, version, NULL);
    snprintf(s_version, sizeof(s_version), "%s", text);
    (*env)->ReleaseStringUTFChars(env, version, text);

    screen_begin(size);
    s_hal.pet_size = s_size;
    s_hal.test_build = test;
    s_hal.hears_towers = towers;

    sense_log_dir(s_dir);
    pet_app_start(&s_hal);

    /* The number that scrambles habitat prints: random, made once, kept beside the save. */
    uint32_t salt = 0;
    if (file_load("placesalt.bin", &salt, sizeof(salt)) != sizeof(salt) || salt == 0) {
        salt = arc4random() | 1;
        file_save("placesalt.bin", &salt, sizeof(salt));
    }
    sense_init(salt);

    if (demo) {
        lv_timer_create(demo_feed, 5000, NULL);
        lv_timer_create(demo_scan, 30000, NULL);
    }
}

/* Lets LVGL and the pet do whatever is due. Returns how many milliseconds until it wants to be called again. */
JNI(jint, tick)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    if (!s_started && !s_mirror) {
        return 1000;
    }
    uint32_t wait = lv_timer_handler();
    return wait > 1000 ? 1000 : (jint)wait;
}

/* The phone's battery, as the pet's own: a low one makes it drowsy. */
JNI(void, setPower)(JNIEnv *env, jobject self, jint percent, jboolean charging)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    s_battery = percent;
    s_charging = charging;
}

/*
 * The app came into sight or went out of it. Out of sight is the watch's
 * dark screen: nothing is drawn, meals are counted up, and "N eaten while
 * away" greets the owner on return. Going out of sight also saves.
 */
JNI(void, shown)(JNIEnv *env, jobject self, jboolean visible)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    if (s_mirror) {
        pet_view_set_paused(!visible);      /* nothing is animated unseen */
        return;
    }
    if (!s_started) {
        return;
    }
    s_visible = visible;
    if (!visible) {
        pet_app_save_now();
        if (s_line[0]) {
            memset(s_line, 0, sizeof(s_line));
            s_notices |= NOTICE_LINE;
        }
    }
    /* The side button turns a lit screen off and a dark one on: press it when the two disagree. */
    if (pet_app_screen_dark() == (bool)visible) {
        pet_app_button();
    }
}

/* ---- A mirror: another device's pet, drawn here ---------------------------- */

/*
 * A watch beside a phone holds no pet of its own: the phone listens, feeds
 * the pet and keeps it, and tells the watch how the pet looks. So here the
 * shared app is never started (nothing lives, nothing is saved); only its
 * drawing of the pet runs, and is told what to draw.
 *
 * pet_view.h is the shared code's own header, not one of those it offers to
 * platforms. The watch project has been asked to offer this properly; until
 * it does, a moved pin that changes these calls stops the build here.
 */

#define LOOK_NUMBERS 9      /* away, stage, form, underfed, mood, action, stomach in percent, stages, forms */
#define MIRROR_FRAME_MS 40
#define LOOK_WORDS   4     /* name, "juvenile Grazer", the mood in a word, what the bell is about */

static void put(JNIEnv *env, jobjectArray list, int i, const char *text);

/*
 * How the pet that lives here looks at this moment, for a mirror elsewhere.
 * No names of anything heard are in it, and no places.
 */
JNI(jobjectArray, look)(JNIEnv *env, jobject self, jintArray numbers)
{
    LV_UNUSED(self);
    if (!s_started || !numbers || (*env)->GetArrayLength(env, numbers) < LOOK_NUMBERS) {
        return NULL;
    }
    jobjectArray words = (*env)->NewObjectArray(env, LOOK_WORDS, (*env)->FindClass(env, "java/lang/String"), NULL);
    if (!words) {
        return NULL;
    }
    const pet_t *pet = pet_app_pet();
    const char *mood_text = pet_app_mood_text();
    /* The face the shared app draws: a low battery makes it sleepy whatever else is going on. */
    pet_mood_t mood = strcmp(mood_text, "drowsy") == 0 ? PET_MOOD_SLEEPY : pet_mood(pet);
    float full = pet->tune.stomach_max > 0 ? pet->stomach * 100 / pet->tune.stomach_max : 0;
    jint n[LOOK_NUMBERS] = {
        pet->away, pet->stage, pet->form, pet->is_static, mood,
        ACT_IDLE,       /* what it is doing is not offered to platforms yet: the mirror stands and breathes */
        (jint)(full < 0 ? 0 : (full > 100 ? 100 : full)), STAGE_COUNT, FORM_COUNT,
    };
    (*env)->SetIntArrayRegion(env, numbers, 0, LOOK_NUMBERS, n);

    char buf[200];
    put(env, words, 0, pet->name);
    pet_app_line(PET_LINE_STAGE, buf, sizeof(buf));
    put(env, words, 1, buf);
    put(env, words, 2, mood_text);
    pet_app_line(PET_LINE_BELL, buf, sizeof(buf));
    put(env, words, 3, buf);
    return words;
}

/* Starts LVGL and the pet's drawing, with no pet: the square is empty until mirrorShow(). */
JNI(void, mirrorStart)(JNIEnv *env, jobject self, jint size)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    if (s_started || s_mirror) {
        return;
    }
    s_mirror = true;
    screen_begin(size);
    /* A watch's battery is small: the pet is drawn 25 times a second there, not 60. */
    lv_timer_set_period(lv_display_get_refr_timer(lv_display_get_default()), MIRROR_FRAME_MS);

    lv_obj_t *scr = lv_screen_active();
    lv_obj_set_style_bg_color(scr, lv_color_black(), 0);
    lv_obj_set_style_bg_opa(scr, LV_OPA_COVER, 0);
    lv_obj_remove_flag(scr, LV_OBJ_FLAG_SCROLLABLE);
    pet_view_set_size(s_size);
    pet_view_set_look(STAGE_EGG, FORM_NONE, false);
    pet_view_create(scr);
    pet_view_set_empty(true);
}

/*
 * Draws the pet as the other device says it looks. The numbers came over a
 * link: each is checked. False, and the square is left empty, when the other
 * device counts the stages or forms differently (its app is older or newer
 * than this one), since its numbers would then draw the wrong pet here.
 */
JNI(jboolean, mirrorShow)(JNIEnv *env, jobject self, jintArray numbers)
{
    LV_UNUSED(self);
    if (!s_mirror || !numbers || (*env)->GetArrayLength(env, numbers) < LOOK_NUMBERS) {
        return JNI_FALSE;
    }
    jint n[LOOK_NUMBERS];
    (*env)->GetIntArrayRegion(env, numbers, 0, LOOK_NUMBERS, n);
    bool known = n[7] == STAGE_COUNT && n[8] == FORM_COUNT && n[1] >= 0 && n[1] < STAGE_COUNT && n[2] >= 0
                 && n[2] < FORM_COUNT && n[4] >= PET_MOOD_HAPPY && n[4] <= PET_MOOD_QUEASY && n[5] >= 0
                 && n[5] < ACT_COUNT;
    if (!known || n[0]) {
        pet_view_set_empty(true);
        return known ? JNI_TRUE : JNI_FALSE;
    }
    pet_view_set_look((pet_stage_t)n[1], (pet_form_t)n[2], n[3] != 0);
    pet_view_set_empty(false);
    pet_view_set_mood((pet_mood_t)n[4]);
    pet_view_set_action((pet_action_t)n[5]);
    return JNI_TRUE;
}

/*
 * The mirror's square as it is drawn at this moment, for a still picture (a
 * watch's tile): size() rows of size() pixels, two bytes each, RGB 565.
 * NULL when there is no mirror.
 */
JNI(jbyteArray, mirrorPicture)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    if (!s_mirror || !s_frame) {
        return NULL;
    }
    lv_refr_now(NULL);      /* whatever mirrorShow() changed is drawn now, not at the next tick */
    jsize bytes = (jsize)((size_t)s_size * s_size * sizeof(uint16_t));
    jbyteArray out = (*env)->NewByteArray(env, bytes);
    if (out) {
        (*env)->SetByteArrayRegion(env, out, 0, bytes, (const jbyte *)s_frame);
    }
    return out;
}

JNI(void, saveNow)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    if (s_started) {
        pet_app_save_now();
    }
}

/* One line about the pet, for the text under the picture. No names of anything heard are in it. */
JNI(jstring, describe)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    char about[200] = "";
    if (s_started) {
        pet_app_describe(about, sizeof(about));
    }
    return (*env)->NewStringUTF(env, about);
}

#define AUDIO_RATE 22050

/* The next waiting sound as samples (16-bit, one channel, 22050 a second), or null when there is none. */
JNI(jshortArray, takeSound)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    if (s_sound_in == s_sound_out) {
        return NULL;
    }
    const pet_sound_t *sound = s_sounds[s_sound_out++ % SOUND_QUEUE];
    static int16_t buf[AUDIO_RATE * 3];
    const int cap = (int)(sizeof(buf) / sizeof(buf[0]));
    int n = 0;
    for (int i = 0; i < sound->count; i++) {
        int len = AUDIO_RATE * sound->notes[i].ms / 1000;
        for (int k = 0; k < len && n < cap; k++) {
            /* A short fade at each end of a note, so it does not click. */
            int edge = k < len - k ? k : len - k;
            double env_gain = edge < 80 ? edge / 80.0 : 1.0;
            double amp = sound->notes[i].hz ? 160.0 * sound->volume * env_gain : 0;
            buf[n++] = (int16_t)(amp * sin(6.283185307 * sound->notes[i].hz * k / AUDIO_RATE));
        }
    }
    jshortArray out = (*env)->NewShortArray(env, n);
    if (out) {
        (*env)->SetShortArrayRegion(env, out, 0, n, buf);
    }
    return out;
}

/* A finger on the pet's square, in its own pixels. Called from the screen's thread. */
JNI(void, touch)(JNIEnv *env, jobject self, jint x, jint y, jboolean down)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    s_touch_x = x;
    s_touch_y = y;
    s_touch_down = down;
}

/* The place on the phone's screen to show the picture, or null when it has gone. Called from the screen's thread. */
JNI(void, setSurface)(JNIEnv *env, jobject self, jobject surface)
{
    LV_UNUSED(self);
    pthread_mutex_lock(&s_window_lock);
    if (s_window) {
        ANativeWindow_release(s_window);
        s_window = NULL;
    }
    if (surface) {
        s_window = ANativeWindow_fromSurface(env, surface);
        if (s_window && s_size) {
            ANativeWindow_setBuffersGeometry(s_window, s_size, s_size, WINDOW_FORMAT_RGB_565);
        }
    }
    pthread_mutex_unlock(&s_window_lock);
    present();      /* the picture as it stands, at once: LVGL only redraws what changes */
}

/* The side of the pet's square in pixels; 0 before the pet has started. */
JNI(jint, size)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    return s_size;
}

/* ---- What the phone's own screens read ------------------------------------- */

/* What has happened since this was last asked: NOTICE_CHANGED and NOTICE_LINE bits. */
JNI(jint, takeNotices)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    int bits = s_notices;
    s_notices = 0;
    return bits;
}

/*
 * The line under the pet as it stands, or null when there is none. Its first
 * letter says what it is: 'f' a find, 'n' news. It may hold a name: show it
 * and keep it nowhere.
 */
JNI(jstring, line)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    if (!s_line[0]) {
        return NULL;
    }
    char out[sizeof(s_line) + 1];
    snprintf(out, sizeof(out), "%c%s", s_line_find ? 'f' : 'n', s_line);
    return (*env)->NewStringUTF(env, out);
}

static void put(JNIEnv *env, jobjectArray list, int i, const char *text)
{
    jstring s = (*env)->NewStringUTF(env, text);
    (*env)->SetObjectArrayElement(env, list, i, s);
    (*env)->DeleteLocalRef(env, s);
}

/*
 * The Pet tab, read in one go. Words: 0 the pet's name ("" if it has none),
 * 1 its stage, 2 how far through the stage, 3 its mood, 4 what the bell is
 * about ("" for no bell), 5 where it is, 6 today's journal entry, 7 today's
 * counts ("" before the first meal). Numbers: 0 stomach, 1 a full stomach,
 * then 1 where the watch draws a line as something to notice: 2 the mood,
 * 3 the bell, 4 where it is; and 5 is 1 when the pasture is empty, when the
 * words about the pet mean nothing; 6 is 1 for an egg that has not hatched,
 * which gives way to a pet that arrives.
 */
#define HOME_WORDS 8
#define HOME_NUMBERS 7

JNI(jobjectArray, home)(JNIEnv *env, jobject self, jfloatArray numbers)
{
    LV_UNUSED(self);
    if (!s_started) {
        return NULL;
    }
    jobjectArray words = (*env)->NewObjectArray(env, HOME_WORDS, (*env)->FindClass(env, "java/lang/String"), NULL);
    if (!words) {
        return NULL;
    }
    const pet_t *pet = pet_app_pet();
    char buf[200];
    jfloat n[HOME_NUMBERS] = {pet->stomach, pet->tune.stomach_max};

    put(env, words, 0, pet->name);
    pet_app_line(PET_LINE_STAGE, buf, sizeof(buf));
    put(env, words, 1, buf);
    pet_app_line(PET_LINE_GROWTH_DAYS, buf, sizeof(buf));
    put(env, words, 2, buf);
    n[2] = pet_app_line(PET_LINE_MOOD, buf, sizeof(buf));
    put(env, words, 3, buf);
    n[3] = pet_app_line(PET_LINE_BELL, buf, sizeof(buf));
    put(env, words, 4, buf);
    n[4] = pet_app_line(PET_LINE_HERE, buf, sizeof(buf));
    put(env, words, 5, buf);
    n[5] = pet->away;
    n[6] = !pet->away && pet->stage == STAGE_EGG;

    const pet_day_t *today = pet_app_day(pet->day);
    buf[0] = '\0';
    if (today) {
        pet_journal_entry(pet, today, true, buf, sizeof(buf));
    }
    put(env, words, 6, buf);
    buf[0] = '\0';
    if (today && today->foods > 0) {
        /* The journal page's own line (journal_day() in the shared pet_pages.c). */
        snprintf(buf, sizeof(buf), "eaten %d    meals %d    kinds %d", today->foods, today->meals, today->types);
    }
    put(env, words, 7, buf);

    if (numbers && (*env)->GetArrayLength(env, numbers) >= HOME_NUMBERS) {
        (*env)->SetFloatArrayRegion(env, numbers, 0, HOME_NUMBERS, n);
    }
    return words;
}

/* A list of words for Kotlin, filled in order. */
typedef struct {
    JNIEnv *env;
    jobjectArray list;
    int n;
} words_t;

static bool words_begin(words_t *w, JNIEnv *env, int count)
{
    w->env = env;
    w->n = 0;
    w->list = s_started ? (*env)->NewObjectArray(env, count, (*env)->FindClass(env, "java/lang/String"), NULL) : NULL;
    return w->list != NULL;
}

static void word(words_t *w, const char *text)
{
    put(w->env, w->list, w->n++, text);
}

static void word_line(words_t *w, pet_line_t which)
{
    char buf[128];
    pet_app_line(which, buf, sizeof(buf));
    word(w, buf);
}

static void word_int(words_t *w, long value)
{
    char buf[24];
    snprintf(buf, sizeof(buf), "%ld", value);
    word(w, buf);
}

/*
 * The More tab. Words: 0 the pet's name, 1 its stage, 2 its generation,
 * 3 "1" when the life speed is fixed by a settings file, 4 the paragraph
 * about the dev log, 5 "1" while the dev log is on; then three for each setting the shared code lists on
 * this phone, in its order: the setting's number (to hand back to
 * settingStep), its name, and what it is set to. Unused places are "".
 */
#define MORE_FIXED 6

JNI(jobjectArray, more)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    words_t w;
    if (!words_begin(&w, env, MORE_FIXED + 3 * SET_COUNT)) {
        return NULL;
    }
    const pet_t *pet = pet_app_pet();
    word(&w, pet->name);
    word_line(&w, PET_LINE_STAGE);
    word_int(&w, pet->generation);
    word(&w, pet_app_settings()->speed_fixed ? "1" : "0");
    word(&w, s_hal.dev_log_about);
    word(&w, pet_app_settings()->dev_log ? "1" : "0");
    for (int i = 0; i < SET_COUNT; i++) {
        if (!pet_app_setting_shown((pet_setting_id_t)i)) {
            continue;
        }
        char buf[48];
        word_int(&w, i);
        word(&w, pet_app_setting_label((pet_setting_id_t)i));
        pet_app_setting_text((pet_setting_id_t)i, buf, sizeof(buf));
        word(&w, buf);
    }
    while (w.n < MORE_FIXED + 3 * SET_COUNT) {
        word(&w, "");
    }
    return w.list;
}

/*
 * The pet's card. Words: 0 name, 1 what the bell is about ("" for none),
 * 2 stage, 3 generation, 4 age, 5 traits, 6 meals, 7 eats mostly, 8 badges,
 * 9 the favourite line, 10 the retiring line, 11 "1" while a favourite can
 * still be chosen, 12 "1" when underfed, 13 "1" when it can retire, 14 the
 * favourite as a number; then a word for each number a favourite can be, 0
 * ("none") up: the food group's name, or "" where that number cannot be
 * chosen for this pet (towers, on a device that hears none).
 */
#define CARD_FIXED 15

JNI(jobjectArray, card)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    words_t w;
    if (!words_begin(&w, env, CARD_FIXED + PET_FAVOURITE_TOWERS + 1)) {
        return NULL;
    }
    const pet_t *pet = pet_app_pet();
    word(&w, pet->name);
    word_line(&w, PET_LINE_BELL);
    word_line(&w, PET_LINE_STAGE);
    word_int(&w, pet->generation);
    word_line(&w, PET_LINE_AGE);
    word_line(&w, PET_LINE_TRAITS);
    word_int(&w, (long)pet->meals);
    word_line(&w, PET_LINE_EATS_MOSTLY);
    word_line(&w, PET_LINE_BADGES);
    word_line(&w, PET_LINE_FAVOURITE);
    word_line(&w, PET_LINE_RETIRING);
    word(&w, pet->stage < STAGE_ADULT ? "1" : "0");
    word(&w, pet->is_static ? "1" : "0");
    word(&w, pet_can_retire(pet) ? "1" : "0");
    word_int(&w, pet->favourite);
    /* A favourite is a food group plus one; 0 is none. */
    word(&w, "none");
    for (int f = 1; f <= PET_FAVOURITE_TOWERS; f++) {
        word(&w, pet_favourite_ok(pet, f) ? pet_group_name((pet_group_t)(f - 1)) : "");
    }
    return w.list;
}

/* ---- What the phone's own screens do ----------------------------------------- */

/* The - or + of a settings row, as on the watch: it is applied, kept and makes its sound. */
JNI(void, settingStep)(JNIEnv *env, jobject self, jint id, jint dir)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    if (s_started && id >= 0 && id < SET_COUNT) {
        pet_app_setting_step((pet_setting_id_t)id, dir);
    }
}

/* Names the pet; "" takes the name away. The shared code cuts it to what it keeps. */
JNI(void, rename)(JNIEnv *env, jobject self, jstring name)
{
    LV_UNUSED(self);
    if (!s_started) {
        return;
    }
    const char *text = (*env)->GetStringUTFChars(env, name, NULL);
    pet_app_rename(text);
    (*env)->ReleaseStringUTFChars(env, name, text);
}

JNI(jboolean, setFavourite)(JNIEnv *env, jobject self, jint favourite)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    return s_started && pet_app_set_favourite(favourite);
}

/* Sends the pet to the farm. The owner has been asked, by the phone. */
JNI(jboolean, retire)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    return s_started && pet_app_retire();
}

/* A new egg in place of the pet. The owner has been asked, by the phone. */
JNI(void, startOver)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    if (s_started) {
        pet_app_start_over();
    }
}

/* ---- Moving between devices --------------------------------------------------- */

/* True when no pet lives here: the pet's square shows an empty field, and the pet's own words mean nothing. */
JNI(jboolean, pastureEmpty)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    return s_started && pet_app_pasture_empty();
}

/*
 * A parcel for another device: the farm and badges, and the pet too if
 * withPet. Nothing changes here by making one. Null if a pet was asked for
 * and none lives here.
 */
JNI(jbyteArray, exportParcel)(JNIEnv *env, jobject self, jboolean withPet)
{
    LV_UNUSED(self);
    if (!s_started) {
        return NULL;
    }
    static uint8_t buf[PET_PARCEL_MAX];
    size_t len = pet_app_export(withPet, buf, sizeof(buf));
    jbyteArray out = len ? (*env)->NewByteArray(env, (jsize)len) : NULL;
    if (out) {
        (*env)->SetByteArrayRegion(env, out, 0, (jsize)len, (const jbyte *)buf);
    }
    memset(buf, 0, sizeof(buf));
    return out;
}

/* The pet that was put in a parcel is safe elsewhere: it leaves, and this pasture is empty. */
JNI(void, petLeft)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    if (s_started) {
        pet_app_pet_left();
    }
}

/*
 * Takes a parcel in. Returns which of importAnswers() the shared code gave
 * (0 is done; anything else changed nothing), plus 256 when a pet moved in.
 */
JNI(jint, importParcel)(JNIEnv *env, jobject self, jbyteArray data)
{
    LV_UNUSED(self);
    if (!s_started || !data) {
        return PET_IMPORT_DAMAGED;
    }
    jsize len = (*env)->GetArrayLength(env, data);
    if (len <= 0 || len > PET_PARCEL_MAX) {
        return PET_IMPORT_DAMAGED;
    }
    static uint8_t buf[PET_PARCEL_MAX];
    (*env)->GetByteArrayRegion(env, data, 0, len, (jbyte *)buf);
    bool arrived = false;
    pet_import_t r = pet_app_import(buf, (size_t)len, &arrived);
    memset(buf, 0, sizeof(buf));
    return (jint)r | (arrived ? 256 : 0);
}

/*
 * The shared code's numbers for importParcel's answers, in a fixed order:
 * done, damaged, newer, wrong realm, occupied, the same pet. So Kotlin need
 * not know them.
 */
JNI(jintArray, importAnswers)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    const jint n[6] = {PET_IMPORT_OK,          PET_IMPORT_DAMAGED,  PET_IMPORT_NEWER,
                       PET_IMPORT_WRONG_REALM, PET_IMPORT_OCCUPIED, PET_IMPORT_SAME_PET};
    jintArray out = (*env)->NewIntArray(env, 6);
    if (out) {
        (*env)->SetIntArrayRegion(env, out, 0, 6, n);
    }
    return out;
}

/* An egg of the first generation in an empty pasture. The owner has been asked, by the phone. */
JNI(jboolean, newEgg)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    return s_started && pet_app_new_egg();
}

/*
 * The exchange with another device over a link (pet_link.h): the farms are
 * joined both ways, and a pet moves if one side gives it. Kotlin carries the
 * bytes over Bluetooth (PetExchange.kt) and knows nothing of what they say;
 * the shared code here knows nothing of Bluetooth. One exchange at a time.
 */
static pet_link_t *s_link;
static char s_link_name[PET_NAME_MAX];

/* The three Bluetooth identifiers of the exchange, as the shared code names them: service, to the waiter, from the waiter. */
JNI(jobjectArray, linkUuids)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    jobjectArray out = (*env)->NewObjectArray(env, 3, (*env)->FindClass(env, "java/lang/String"), NULL);
    if (out) {
        put(env, out, 0, PET_LINK_SERVICE_UUID);
        put(env, out, 1, PET_LINK_TO_WAITER_UUID);
        put(env, out, 2, PET_LINK_FROM_WAITER_UUID);
    }
    return out;
}

/*
 * Begins an exchange on a link that has just come up. give: the owner chose
 * to send this phone's pet. caller: this phone made the call. False if one
 * cannot begin now (the pet is at this moment on its way to the farm).
 */
JNI(jboolean, linkStart)(JNIEnv *env, jobject self, jboolean give, jboolean caller)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    if (!s_started) {
        return false;
    }
    free(s_link);
    s_link = calloc(1, sizeof(*s_link));
    if (!s_link) {
        return false;
    }
    snprintf(s_link_name, sizeof(s_link_name), "%s", pet_app_pet()->name);
    if (!pet_app_link_start(s_link, give, caller)) {
        free(s_link);
        s_link = NULL;
        return false;
    }
    return true;
}

/* Bytes that arrived from the other device, in order. */
JNI(void, linkIn)(JNIEnv *env, jobject self, jbyteArray data)
{
    LV_UNUSED(self);
    if (!s_link || !data) {
        return;
    }
    jsize len = (*env)->GetArrayLength(env, data);
    jbyte *bytes = (*env)->GetByteArrayElements(env, data, NULL);
    if (bytes) {
        pet_app_link_in(s_link, (const uint8_t *)bytes, (size_t)len);
        (*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
    }
}

/* The next bytes to send, at most cap of them; null when there are none for now. */
JNI(jbyteArray, linkOut)(JNIEnv *env, jobject self, jint cap)
{
    LV_UNUSED(self);
    uint8_t piece[512];
    if (!s_link || cap <= 0) {
        return NULL;
    }
    size_t n = pet_link_out(s_link, piece, (size_t)cap < sizeof(piece) ? (size_t)cap : sizeof(piece));
    jbyteArray out = n ? (*env)->NewByteArray(env, (jsize)n) : NULL;
    if (out) {
        (*env)->SetByteArrayRegion(env, out, 0, (jsize)n, (const jbyte *)piece);
    }
    memset(piece, 0, sizeof(piece));
    return out;
}

/* True while the exchange is still under way. Once false, send what linkOut still holds and hang up. */
JNI(jboolean, linkRunning)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    return s_link && pet_link_state(s_link) == PET_LINK_RUNNING;
}

/* The link has dropped. */
JNI(void, linkLost)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    if (s_link) {
        pet_link_lost(s_link);
    }
}

/*
 * Ends the exchange and says how it went, in the watch's words
 * (pet_app_exchange_told() in the shared pet_app.c). The first letter is
 * 's' if this phone's pet was sent, 'r' if one arrived, '-' otherwise.
 */
JNI(jstring, linkEnd)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    char text[128] = "-Nothing has changed.";
    if (s_link) {
        const char *who = s_link_name[0] ? s_link_name : "The pet";
        const char *arrived = pet_app_pet()->name;
        const char *say = "";
        char mark = '-';
        switch (pet_link_state(s_link)) {
        case PET_LINK_DONE:
            if (s_link->pet_sent) {
                mark = 's';
                snprintf(text, sizeof(text), "s%s has moved. This pasture is empty.", who);
            } else if (s_link->pet_received) {
                mark = 'r';
                snprintf(text, sizeof(text), "r%s has arrived.", arrived[0] ? arrived : "A pet");
            } else if (s_link->copy_dropped) {
                say = "It had already arrived over there. The pet is there, once.";
            } else {
                say = s_link->joined ? "The farms are level." : "Nothing needed doing.";
            }
            break;
        case PET_LINK_RUNNING:
        case PET_LINK_LOST:        say = "The link dropped before the end. Nothing is lost: try again."; break;
        case PET_LINK_NEWER:       say = "The other device is newer. Update this one first."; break;
        case PET_LINK_OLDER:       say = "The other device is older. Update that one first."; break;
        case PET_LINK_WRONG_REALM: say = "One of the two is a test build. They do not trade."; break;
        case PET_LINK_NO_PET:      say = "No pet lives here to send."; break;
        case PET_LINK_BOTH_GIVE:   say = "Both offered a pet. One at a time."; break;
        case PET_LINK_OCCUPIED:    say = "A hatched pet lives where this one was going. Move or retire it first."; break;
        case PET_LINK_REFUSED:     say = "The other device would not take it. Nothing has changed."; break;
        default:                   say = "That was not a Baandwidth Farms exchange."; break;
        }
        if (say[0]) {
            snprintf(text, sizeof(text), "%c%s", mark, say);
        }
        memset(s_link, 0, sizeof(*s_link));
        free(s_link);
        s_link = NULL;
    }
    return (*env)->NewStringUTF(env, text);
}

/* ---- The Finds tab: food-dex, badges, places and the farm --------------------- */

/*
 * The food-dex (build_dex() in the shared pet_pages.c). Words: 0 how many
 * have been tasted, 1 "1" when that is all of them; then four for each
 * food, in the shared code's order: "w" for a Wi-Fi food, "b" for a
 * Bluetooth one or "t" for a tower, its name ("? ? ?" until it has been eaten, as on the
 * watch), how many times ("" until then), and its food group's colour.
 * Towers are left out where the device hears none and the pet has eaten
 * none anywhere else, as the shared code counts the food-dex.
 */
JNI(jobjectArray, dex)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    words_t w;
    if (!words_begin(&w, env, 2 + 4 * FOOD_TYPE_COUNT)) {
        return NULL;
    }
    const pet_t *pet = pet_app_pet();
    int size = pet_dex_size(pet);
    word_line(&w, PET_LINE_TILE_DEX);
    word(&w, pet_dex_tasted(pet) == size ? "1" : "0");
    for (int i = 0; i < size && i < FOOD_TYPE_COUNT; i++) {
        bool known = pet->tasted[i] > 0;
        char buf[24] = "";
        word(&w, i < FOOD_FIRST_BLE ? "w" : (i < FOOD_FIRST_TOWER ? "b" : "t"));
        word(&w, known ? food_label((food_type_t)i) : "? ? ?");
        if (known) {
            snprintf(buf, sizeof(buf), "x %lu", (unsigned long)pet->tasted[i]);
        }
        word(&w, buf);
        word_int(&w, (long)pet_group_color(pet_food_group((food_type_t)i)));
    }
    return w.list;
}

/*
 * The badges (build_badges() in the shared pet_pages.c). Words: 0 how many
 * are earned; then three for each row: a mark, a name, and how it is earned
 * or how far it has got. The mark is "0" or "1" for a badge not earned or
 * earned (earned ones first, as on the watch), and "p0" to "p3" for a place
 * badge: none, bronze, silver, gold. The last place row is "Off the grid".
 * Then the two travel badges, on foot and on the road, marked "t0" to "t3"
 * (the "Travel" part of build_badges()), and the one for towers eaten,
 * marked "c0" to "c3".
 */
JNI(jobjectArray, badges)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    words_t w;
    if (!words_begin(&w, env, 1 + 3 * PET_BADGES_IN_ALL)) {
        return NULL;
    }
    const pet_t *pet = pet_app_pet();
    char buf[64];
    word_line(&w, PET_LINE_TILE_BADGES);
    for (int pass = 0; pass < 2; pass++) {
        for (int b = 0; b < BADGE_COUNT; b++) {
            bool has = pet_has_badge(pet, (pet_badge_t)b);
            if (has != (pass == 0)) {
                continue;
            }
            word(&w, has ? "1" : "0");
            word(&w, pet_badge_name((pet_badge_t)b));
            word(&w, pet_badge_how((pet_badge_t)b));
        }
    }
    for (int k = 0; k <= PLACE_KIND_COUNT; k++) {
        bool grid = k == PLACE_KIND_COUNT;
        int count = grid ? 0 : pet->places.kind[k].count;
        int tier = grid ? pet->places.offgrid_tier : place_tier(count);
        char mark[4];
        snprintf(mark, sizeof(mark), "p%d", tier < 0 ? 0 : (tier > PLACE_TIER_MAX ? PLACE_TIER_MAX : tier));
        if (!tier) {
            snprintf(buf, sizeof(buf), "%s", grid ? "an hour with no signal at all"
                                                  : place_kind_how((place_kind_t)k));
        } else if (grid) {
            snprintf(buf, sizeof(buf), "%s", place_tier_name(tier));
        } else {
            snprintf(buf, sizeof(buf), "%s, %d so far", place_tier_name(tier), count);
        }
        word(&w, mark);
        word(&w, grid ? "Off the grid" : place_kind_name((place_kind_t)k));
        word(&w, buf);
    }
    /* Distance: all the owner's pets together. Only a device that can tell how far it went adds to it. */
    for (int riding = 0; riding < 2; riding++) {
        int tier = riding ? pet->farm.ride_tier : pet->farm.walk_tier;
        long miles = (long)(pet_distance_total(pet, riding) / PET_MILE_M);
        char mark[4];
        snprintf(mark, sizeof(mark), "t%d", tier < 0 ? 0 : (tier > PLACE_TIER_MAX ? PLACE_TIER_MAX : tier));
        if (!tier && miles == 0) {
            snprintf(buf, sizeof(buf), "%d miles %s", pet_distance_goal_miles(riding, 1),
                     riding ? "riding" : "on foot");
        } else if (!tier) {
            snprintf(buf, sizeof(buf), "%ld of %d miles", miles, pet_distance_goal_miles(riding, 1));
        } else {
            snprintf(buf, sizeof(buf), "%s, %ld miles so far", place_tier_name(tier), miles);
        }
        word(&w, mark);
        word(&w, riding ? "On the road" : "On foot");
        word(&w, buf);
    }
    /* Towers eaten: all the owner's pets together. A count only, never which towers. */
    {
        int tier = pet->farm.tower_tier;
        unsigned long towers = (unsigned long)pet_towers_total(pet);
        char mark[4];
        snprintf(mark, sizeof(mark), "c%d", tier < 0 ? 0 : (tier > PLACE_TIER_MAX ? PLACE_TIER_MAX : tier));
        if (!tier && towers == 0) {
            snprintf(buf, sizeof(buf), "eat %d phone towers", pet_tower_goal(1));
        } else if (!tier) {
            snprintf(buf, sizeof(buf), "%lu of %d towers", towers, pet_tower_goal(1));
        } else {
            snprintf(buf, sizeof(buf), "%s, %lu so far", place_tier_name(tier), towers);
        }
        word(&w, mark);
        word(&w, "Towers");
        word(&w, buf);
    }
    return w.list;
}

/*
 * The places (build_places() in the shared pet_pages.c). Words: 0 where the
 * pet is now, 1 how to draw that ("a" at a habitat, "w" somewhere it does
 * not know, "d" otherwise); then five for each habitat, home first: its
 * number (to hand back to namePlace), its name as listed, its visits and
 * time, "1" if the pet is there now, and the name the owner gave it ("" for
 * none). Unused places at the end are "".
 */
JNI(jobjectArray, places)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    words_t w;
    if (!words_begin(&w, env, 2 + 5 * HABITAT_MAX)) {
        return NULL;
    }
    const pet_places_t *pl = &pet_app_pet()->places;
    char buf[96];
    int home = places_home(pl);
    bool unknown = pet_app_line(PET_LINE_HERE, buf, sizeof(buf));
    word(&w, buf);
    word(&w, pl->here >= 0 ? "a" : (unknown ? "w" : "d"));
    for (int pass = 0; pass < 2; pass++) {
        for (int i = 0; i < HABITAT_MAX; i++) {
            const habitat_t *h = &pl->habitat[i];
            if (!h->prints || (i == home) != (pass == 0)) {
                continue;
            }
            word_int(&w, i);
            pet_app_habitat_text(i, 0, buf, sizeof(buf));
            word(&w, buf);
            pet_app_habitat_text(i, 1, buf, sizeof(buf));
            word(&w, buf);
            word(&w, i == pl->here ? "1" : "0");
            word(&w, h->name);
        }
    }
    while (w.n < 2 + 5 * HABITAT_MAX) {
        word(&w, "");
    }
    return w.list;
}

/*
 * The farm (build_farm() in the shared pet_pages.c). Words: 0 the retiring
 * line (the watch's button when the pet can retire, otherwise why not yet),
 * 1 "1" when it can, 2 the pet's name, 3 how many earlier pets have moved
 * on, as a sentence ("" for none); then four words for each resident,
 * the newest first: its name, its form and generation, its life, and its
 * picture. The picture is the shared code's list of pieces (pet_farm_icon),
 * each "x,y,w,h,radius,colour" in a square of PET_ICON_SIZE, with ";"
 * between them, to be drawn in order.
 */
JNI(jobjectArray, farm)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    const pet_t *pet = s_started ? pet_app_pet() : NULL;
    words_t w;
    if (!pet || !words_begin(&w, env, 4 + 4 * pet->farm.count)) {
        return NULL;
    }
    char buf[96] = "";
    word_line(&w, PET_LINE_RETIRING);
    word(&w, pet_can_retire(pet) ? "1" : "0");
    word(&w, pet->name);
    if (pet->farm.moved_on) {
        snprintf(buf, sizeof(buf), pet->farm.moved_on == 1 ? "%d earlier pet has moved on."
                                                             : "%d earlier pets have moved on.",
                 pet->farm.moved_on);
    }
    word(&w, buf);
    for (int i = pet->farm.count - 1; i >= 0; i--) {
        for (int line = 0; line < 3; line++) {
            pet_app_resident_text(i, line, buf, sizeof(buf));
            word(&w, buf);
        }
        pet_icon_part_t part[PET_ICON_PARTS_MAX];
        int parts = pet_farm_icon((pet_form_t)pet->farm.resident[i].form, part, PET_ICON_PARTS_MAX);
        char icon[PET_ICON_PARTS_MAX * 32] = "";
        size_t used = 0;
        for (int k = 0; k < parts && k < PET_ICON_PARTS_MAX && used < sizeof(icon); k++) {
            used += (size_t)snprintf(icon + used, sizeof(icon) - used, "%s%d,%d,%d,%d,%d,%u", k ? ";" : "",
                                     part[k].x, part[k].y, part[k].w, part[k].h, part[k].radius,
                                     (unsigned)part[k].color);
        }
        word(&w, icon);
    }
    return w.list;
}

/* The side of the square a farm picture's numbers are given in. */
JNI(jint, iconSize)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    return PET_ICON_SIZE;
}

/*
 * Starts the preview of every form: the pet's square shows each in turn, a
 * tap moving on. The shared code refuses it, and this returns false, unless
 * the dev log is on, since the forms are meant to be a surprise.
 */
JNI(jboolean, preview)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    return s_started && pet_app_preview();
}

/* Names a habitat; "" takes the name away. The shared code cuts it to what it keeps. */
JNI(jboolean, namePlace)(JNIEnv *env, jobject self, jint habitat, jstring name)
{
    LV_UNUSED(self);
    if (!s_started) {
        return false;
    }
    const char *text = (*env)->GetStringUTFChars(env, name, NULL);
    bool ok = pet_app_name_place(habitat, text);
    (*env)->ReleaseStringUTFChars(env, name, text);
    return ok;
}

/* ---- The Diet and Journal tabs ------------------------------------------------ */

#define DIET_DAYS 7
#define DIET_NUMBERS (DIET_DAYS * GROUP_COUNT + 5 + GROUP_COUNT + PET_RECENT_MAX)

/*
 * The Diet tab (build_diet() and build_recent() in the shared pet_pages.c).
 *
 * Numbers: the week's points, a day at a time with today last, each day one
 * number for each food group; then days done and needed, meals done and
 * needed, and flags (1 a food group has gone missing, 2 a full life has
 * been lived, 4 not yet adult); then each food group's colour; then, for
 * each recent find, 1 if it was a new food.
 *
 * Words: the letter of each of the seven days; each food group's name (""
 * for one to leave out of the key); what
 * has been missing; the stage; the two growth lines; what it is drifting
 * toward; then three for each recent find, newest first: its time, what it
 * was, and its value.
 */
JNI(jobjectArray, diet)(JNIEnv *env, jobject self, jintArray numbers)
{
    LV_UNUSED(self);
    words_t w;
    if (!words_begin(&w, env, DIET_DAYS + GROUP_COUNT + 5 + 3 * PET_RECENT_MAX)) {
        return NULL;
    }
    const pet_t *pet = pet_app_pet();
    jint n[DIET_NUMBERS] = {0};
    int at = 0;
    char buf[128];
    static const char *const LETTER[7] = {"S", "M", "T", "W", "T", "F", "S"};

    uint32_t today = pet->today.day;
    for (int i = 0; i < DIET_DAYS; i++) {
        uint32_t day = today - (DIET_DAYS - 1) + (uint32_t)i;
        const pet_day_t *d = pet_app_day(day);
        for (int g = 0; g < GROUP_COUNT; g++) {
            n[at++] = d ? d->group_pts[g] : 0;
        }
        word(&w, LETTER[(day + 4) % 7]);
    }
    for (int g = 0; g < GROUP_COUNT; g++) {
        /* No towers here, and none ever eaten: nothing to explain, so no name for the key. */
        bool none = g == GROUP_TOWERS && pet_dex_size(pet) == FOOD_RADIO_COUNT;
        word(&w, none ? "" : pet_group_name((pet_group_t)g));
    }

    int days_done, days_needed, meals_done, meals_needed;
    pet_growth_counts(pet, &days_done, &days_needed, &meals_done, &meals_needed);
    n[at++] = days_done;
    n[at++] = days_needed;
    n[at++] = meals_done;
    n[at++] = meals_needed;
    int flags = pet_app_line(PET_LINE_MISSING, buf, sizeof(buf)) ? 1 : 0;
    word(&w, flags ? buf : "");
    flags |= (pet->stage == STAGE_ADULT && pet->retire_ready) ? 2 : 0;
    flags |= pet->stage < STAGE_ADULT ? 4 : 0;
    n[at++] = flags;
    for (int g = 0; g < GROUP_COUNT; g++) {
        n[at++] = (jint)pet_group_color((pet_group_t)g);
    }
    word_line(&w, PET_LINE_STAGE);
    word_line(&w, PET_LINE_GROWTH_DAYS);
    word_line(&w, PET_LINE_GROWTH_MEALS);
    word_line(&w, PET_LINE_LEANING);

    const pet_recent_t *recent = NULL;
    int count = pet_app_recent(&recent);
    for (int i = 0; i < PET_RECENT_MAX; i++) {
        if (i >= count || !recent) {
            word(&w, "");
            word(&w, "");
            word(&w, "");
            at++;
            continue;
        }
        const pet_recent_t *r = &recent[i];
        n[at++] = r->new_food;
        snprintf(buf, sizeof(buf), "%02d:%02d", (int)(r->time % 86400 / 3600), (int)(r->time % 3600 / 60));
        word(&w, buf);
        pet_app_recent_text(i, buf, sizeof(buf));
        word(&w, buf);
        snprintf(buf, sizeof(buf), "+%.1f", (double)r->value);
        word(&w, buf);
    }

    if (numbers && (*env)->GetArrayLength(env, numbers) >= DIET_NUMBERS) {
        (*env)->SetIntArrayRegion(env, numbers, 0, DIET_NUMBERS, n);
    }
    return w.list;
}

/* How many numbers diet() fills, and how they divide, so Kotlin need not know the shared code's counts. */
JNI(jint, dietNumbers)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    return DIET_NUMBERS;
}

JNI(jint, foodGroups)(JNIEnv *env, jobject self)
{
    LV_UNUSED(env);
    LV_UNUSED(self);
    return GROUP_COUNT;
}

static void journal_words(words_t *w, const pet_t *pet, const pet_day_t *d)
{
    /* As journal_day() in the shared pet_pages.c. Day 0 of the count was a Thursday. */
    static const char *const NAME[7] = {
        "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday",
    };
    char buf[200];
    uint32_t ago = pet->today.day - d->day;
    word(w, ago == 0 ? "Today" : (ago == 1 ? "Yesterday" : NAME[(d->day + 4) % 7]));
    pet_journal_entry(pet, d, ago == 0, buf, sizeof(buf));
    word(w, buf);
    buf[0] = '\0';
    if (d->foods > 0) {
        snprintf(buf, sizeof(buf), "eaten %d    meals %d    kinds %d", d->foods, d->meals, d->types);
    }
    word(w, buf);
}

/*
 * The Journal tab (build_journal() in the shared pet_pages.c). Three words
 * for each day, today first and then the days before it that have a record:
 * which day, its entry in the pet's voice, and its counts ("" for a day
 * with nothing eaten). Unused places at the end are "".
 */
JNI(jobjectArray, journal)(JNIEnv *env, jobject self)
{
    LV_UNUSED(self);
    words_t w;
    if (!words_begin(&w, env, 3 * (1 + PET_HISTORY_DAYS))) {
        return NULL;
    }
    const pet_t *pet = pet_app_pet();
    journal_words(&w, pet, &pet->today);
    for (int i = 0; i < PET_HISTORY_DAYS; i++) {
        if (pet->history[i].day != 0) {
            journal_words(&w, pet, &pet->history[i]);
        }
    }
    while (w.n < 3 * (1 + PET_HISTORY_DAYS)) {
        word(&w, "");
    }
    return w.list;
}
