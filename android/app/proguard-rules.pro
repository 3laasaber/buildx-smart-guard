# Room entities / Firebase data are accessed reflectively by Firebase only through Maps (no POJOs),
# so only standard library rules are needed.
-keepattributes Signature,*Annotation*
-keep class com.buildxhue.smartguard.data.db.** { *; }
-dontwarn org.slf4j.**
