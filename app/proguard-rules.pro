# The SSH library looks up its ciphers, key exchanges and login methods by class name, as they are listed in its settings.
-keep class com.jcraft.jsch.** { *; }

# The SSH server creates its network layer and its security parts by class name, and calls its listeners through proxies.
-keep class !org.apache.sshd.client.**,!org.apache.sshd.agent.**,org.apache.sshd.** { *; }

# The Ed25519 and X25519 of Bouncy Castle, which SshHost.kt names in a security provider of its own.
-keep class org.bouncycastle.jcajce.provider.asymmetric.edec.** { *; }

# Called from src/main/cpp/pty.c by name, and the other way round.
-keepclasseswithmembernames class * { native <methods>; }

# The SMB library passes messages on through an event bus, which finds its receivers by annotation.
-keepattributes *Annotation*
-keep class net.engio.mbassy.** { *; }
-keepclassmembers class com.hierynomus.** {
    @net.engio.mbassy.listener.Handler <methods>;
}

# What these libraries can use on a computer and nobody misses on a phone.
-dontwarn com.sun.jna.**
-dontwarn java.rmi.**
-dontwarn javax.el.**
-dontwarn javax.management.**
-dontwarn javax.naming.**
-dontwarn javax.security.auth.callback.**
-dontwarn javax.security.auth.login.**
-dontwarn net.i2p.crypto.eddsa.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.bouncycastle.openssl.**
-dontwarn org.bouncycastle.operator.**
-dontwarn org.bouncycastle.pkcs.**
-dontwarn org.ietf.jgss.**
-dontwarn org.newsclub.net.unix.**
-dontwarn org.slf4j.**
