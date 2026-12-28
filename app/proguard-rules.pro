# KDE Connect COSMIC — R8 / ProGuard kuralları
-keep class com.cosmic.kdeconnect.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions,*Annotation*

# kotlinx.serialization (NetworkPacket, TrustedPeer, SftpSharedFolder)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.cosmic.kdeconnect.**$$serializer { *; }
-keepclassmembers class com.cosmic.kdeconnect.** {
    *** Companion;
}
-keepclasseswithmembers class com.cosmic.kdeconnect.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# BouncyCastle (EC P-256 X.509 sertifika üretimi & ASN.1)
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# Apache MINA SSHD 0.14.0 & MINA Core (Dahili SFTP Sunucusu)
-keep class org.apache.sshd.** { *; }
-keep class org.apache.mina.** { *; }
-dontwarn org.apache.sshd.**
-dontwarn org.apache.mina.**
-dontwarn org.slf4j.**
-dontwarn javax.naming.**
-dontwarn java.lang.management.**
-dontwarn org.ietf.jgss.**
-dontwarn com.jcraft.**
-dontwarn org.bouncycastle.openssl.**

# ZXing QR çözücü
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**
