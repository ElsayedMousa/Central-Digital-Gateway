# R8: تصغير + تشويش الأسماء. لا نستخدم reflection أو مكتبات خارجية، فلا حاجة لقواعد إضافية.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-dontwarn kotlinx.coroutines.**
# إزالة سجلات التصحيح من نسخة الإصدار
-assumenosideeffects class android.util.Log { public static *** d(...); public static *** v(...); public static *** i(...); }
