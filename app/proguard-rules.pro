# Glance runs widgets through WorkManager 2.7.1, whose keep rule loses InputMerger constructors under R8 full mode.
-keepclassmembers class * extends androidx.work.InputMerger { public <init>(); }
