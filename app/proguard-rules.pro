# Android instantiates these entry points by the names in the merged manifest.
-keep,allowoptimization class io.github.lumenridge.shiftcue.platform.ShiftApplication { public <init>(); }
-keep,allowoptimization class io.github.lumenridge.shiftcue.** extends android.app.Activity { public <init>(); }
-keep,allowoptimization class io.github.lumenridge.shiftcue.** extends android.app.Service { public <init>(); }
-keep,allowoptimization class io.github.lumenridge.shiftcue.** extends android.content.BroadcastReceiver { public <init>(); }
-keep,allowoptimization class androidx.core.content.FileProvider { public <init>(); }

# SavedStateViewModelFactory looks up this exact constructor.
-keepclassmembers class io.github.lumenridge.shiftcue.ui.ShiftViewModel {
    public <init>(android.app.Application,androidx.lifecycle.SavedStateHandle);
}

# JSON codecs use explicit keys. Preserve the external model surface and the enum
# names embedded in preferences, backups, notifications and alarm PendingIntents.
-keep,allowoptimization class io.github.lumenridge.shiftcue.data.ConfigCodec { *; }
-keep,allowoptimization class io.github.lumenridge.shiftcue.domain.ShiftCueConfig { *; }
-keep,allowoptimization class io.github.lumenridge.shiftcue.domain.PlaceProfile { *; }
-keep,allowoptimization class io.github.lumenridge.shiftcue.domain.RuleProfile { *; }
-keep,allowoptimization class io.github.lumenridge.shiftcue.domain.calendar.CalendarRules { *; }
-keep,allowoptimization class io.github.lumenridge.shiftcue.domain.calendar.CalendarPack* { *; }
-keep,allowoptimization class io.github.lumenridge.shiftcue.domain.calendar.CalendarYear { *; }
-keep,allowoptimization class io.github.lumenridge.shiftcue.domain.calendar.RegionalCalendar { *; }
-keep,allowoptimization class io.github.lumenridge.shiftcue.domain.update.Release* { *; }
-keep enum io.github.lumenridge.shiftcue.domain.calendar.** { *; }
-keep enum io.github.lumenridge.shiftcue.runtime.Alarm { *; }
-keep enum io.github.lumenridge.shiftcue.platform.ReminderKind { *; }

# Retain generated serializers and their companion lookup in addition to the
# kotlinx.serialization consumer rules. DataStore supplies protobuf field rules.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep,allowoptimization @kotlinx.serialization.Serializable class io.github.lumenridge.shiftcue.** { *; }
-keep,allowoptimization class io.github.lumenridge.shiftcue.**$$serializer { *; }
-keepclassmembers class io.github.lumenridge.shiftcue.**$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}
