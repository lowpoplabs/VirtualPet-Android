package com.lowpoplabs.baandwidthfarms.pet

/* The shared pet code, written in C for the watch and built here unchanged. */
object PetNative {
    init {
        System.loadLibrary("pet")
    }

    /** The version of the watch project's shared code this app was built with, such as "0.4.8". */
    external fun sharedVersion(): String

    /** How many kinds of food the pet knows. */
    external fun foodCount(): Int

    /** The pet's own word for a kind of food, such as "speaker". */
    external fun foodLabel(type: Int): String
}
