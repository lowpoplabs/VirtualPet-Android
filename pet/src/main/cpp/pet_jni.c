/* What Kotlin can ask of the shared pet code. See PetNative.kt. */
#include <jni.h>

#include "pet_food.h"

JNIEXPORT jstring JNICALL
Java_com_lowpoplabs_baandwidthfarms_pet_PetNative_sharedVersion(JNIEnv *env, jobject self)
{
    (void)self;
    return (*env)->NewStringUTF(env, SHARED_VERSION);
}

JNIEXPORT jint JNICALL
Java_com_lowpoplabs_baandwidthfarms_pet_PetNative_foodCount(JNIEnv *env, jobject self)
{
    (void)env;
    (void)self;
    return FOOD_TYPE_COUNT;
}

JNIEXPORT jstring JNICALL
Java_com_lowpoplabs_baandwidthfarms_pet_PetNative_foodLabel(JNIEnv *env, jobject self, jint type)
{
    (void)self;
    if (type < 0 || type >= FOOD_TYPE_COUNT) {
        return (*env)->NewStringUTF(env, "");
    }
    return (*env)->NewStringUTF(env, food_label((food_type_t)type));
}
