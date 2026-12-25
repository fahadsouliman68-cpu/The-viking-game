# إعداد Firebase (مرة واحدة)
1. console.firebase.google.com ← Add project (الخطة المجانية Spark).
2. Authentication ← Sign-in method ← فعّل Email/Password، ثم Users ← Add user (بريد وكلمة مرور للنادي). انسخ User UID.
3. Realtime Database ← Create database (ابدأ بوضع locked). انسخ رابطها (https://...).
4. تبويب Rules: الصق محتوى `database.rules.json` وضع UID مكان `PUT_OWNER_UID_HERE` ثم Publish.
5. Project settings ← General: انسخ Web API Key (إن لم يظهر، أعد فتح الصفحة بعد تفعيل Authentication).
6. تطبيق النادي ← الإعدادات ← ربط تطبيق الزبائن: الرابط والمفتاح والبريد وكلمة المرور.
