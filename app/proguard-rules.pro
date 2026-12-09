# EventBus
-keepattributes *Annotation*
-keepclassmembers class ** {
    @org.greenrobot.eventbus.Subscribe <methods>;
}
-keep enum org.greenrobot.eventbus.ThreadMode { *; }

# Rosenweg-Abschnitt der Einstellungen ruft stand(Context) per Reflexion auf
-keep class org.fossify.clock.rosenweg.RosenwegKontoActivity { public static java.lang.String stand(android.content.Context); }
