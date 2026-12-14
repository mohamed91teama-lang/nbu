# دليل تحويل وتشغيل برنامج Laser Guide على الأندرويد (APK)

تم تحويل المشروع بالكامل إلى مشروع أندرويد أصلي (**Kotlin + OpenCV + USB OTG UVC Camera**) مع:
1. **اختيار كاميرا OTG (USB UVC)** من الإعدادات أو فور توصيل الكاميرا بالهاتف عبر كابل OTG.
2. **منع إطفاء الشاشة نهائياً** أثناء عمل التطبيق (`FLAG_KEEP_SCREEN_ON` + `android:keepScreenOn="true"`).
3. **أيقونة ليزر مسنتر** جاهزة ومضبوطة لكل المقاسات في مجلدات `mipmap-*`.
4. **نفس نظام التفعيل والسيريال** (`SerialSystem.kt`) ونفس خوارزمية الكشف والهالة والزوم 2x واللغة العربية/الإنجليزية.

## طريقتين لاستخراج ملف الـ APK:
### الطريقة الأولى (Android Studio على الكمبيوتر):
1. افتح مجلد `LaserGuideAndroid` باستخدام **Android Studio**.
2. انتظر تحميل المكتبات (Gradle Sync).
3. من القائمة العلوية اختر: **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
4. ستجد ملف الـ APK جاهزاً في `app/build/outputs/apk/debug/app-debug.apk`.

### الطريقة الثانية (بدون برامج عبر GitHub Actions):
1. ارفع محتويات المجلد على مستودع GitHub.
2. من تبويب **Actions** شغّل **Build Android APK** وحمّل ملف `LaserGuide-debug-apk` مباشرة.
