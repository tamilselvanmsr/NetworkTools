package io.github.tamilselvanmsr.networktools.ui

/** The volume keys on the phone's edge. While a page controls a TV, they are the TV's. */
object HardKeys {
    /** Gets which of the two it is and whether it goes down. Null leaves them to Android. */
    var onVolume: ((isUp: Boolean, isDown: Boolean) -> Unit)? = null
}
