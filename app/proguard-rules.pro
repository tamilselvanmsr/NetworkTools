# The SSH library looks up its ciphers, key exchanges and login methods by class name, as they are listed in its settings.
-keep class com.jcraft.jsch.** { *; }

# The SMB library passes messages on through an event bus, which finds its receivers by annotation.
-keepattributes *Annotation*
-keep class net.engio.mbassy.** { *; }
-keepclassmembers class com.hierynomus.** {
    @net.engio.mbassy.listener.Handler <methods>;
}

# What these libraries can use on a computer and nobody misses on a phone.
-dontwarn com.sun.jna.**
-dontwarn javax.el.**
-dontwarn javax.naming.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.ietf.jgss.**
-dontwarn org.newsclub.net.unix.**
-dontwarn org.slf4j.**
