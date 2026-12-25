# AniPresence: no reflection-heavy libraries; keep native method names intact.
-keepclasseswithmembernames class * {
    native <methods>;
}
