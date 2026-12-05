# Keep model data classes used for JSON serialization/deserialization and DataStore
-keepclassmembers class com.example.dosagecalculator.** {
    public <fields>;
    public <methods>;
}
-keep class com.example.dosagecalculator.SavedCycleDto { *; }
-keep class com.example.dosagecalculator.SavedPeptideDto { *; }
-keep class com.example.dosagecalculator.SavedBlendDto { *; }
-keep class com.example.dosagecalculator.InjectionEntry { *; }
-keep class com.example.dosagecalculator.VialRecord { *; }
-keep class com.example.dosagecalculator.ReminderRecord { *; }
-keep class com.example.dosagecalculator.HghKit { *; }
-keep class com.example.dosagecalculator.DoseLogEntity { *; }
-keep class com.example.dosagecalculator.HghKitEntity { *; }
-keep class com.example.dosagecalculator.AppDatabase { *; }
