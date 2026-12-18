# UniversalPrint

Android USB OTG printing application.

Current source version: **0.11.0** (versionCode 14).

The HP LaserJet 1020 path includes PDF rasterization, native foo2zjs/JNI conversion to ZjStream, and USB Bulk OUT transfer. GitHub Actions build #31 successfully compiled and packaged the arm64 native library and debug APK.

Physical printing and firmware acceptance still require validation on a real HP LaserJet 1020.

See [Persian changelog](UniversalPrint/CHANGELOG_FA.md) and [native engine status](UniversalPrint/native/README_FA.md).


## نسخه 0.12.0

- رابط کاربری فارسی بازطراحی شده و بخش‌های اتصال، آماده‌سازی و چاپ از هم جدا شده‌اند.
- فایل Firmware مدل HP LaserJet 1020 با نام `sihp1020.dl` فقط یک‌بار از طریق برنامه وارد و در فضای خصوصی برنامه ذخیره می‌شود.
- پس از شناسایی مجدد پرینتر و دریافت مجوز USB، برنامه تلاش می‌کند Firmware ذخیره‌شده را خودکار ارسال کند.
- ارسال خودکار فقط پس از انتقال موفق USB به‌عنوان انجام‌شده علامت می‌خورد؛ پذیرش Firmware و چاپ فیزیکی همچنان باید روی پرینتر واقعی بررسی شود.
- به‌دلیل وضعیت حقوقی/مجوز فایل اختصاصی HP، Firmware داخل APK توزیع نمی‌شود و کاربر باید یک‌بار فایل معتبر را وارد کند.
