# مشخّص الكراش — Crash Diagnoser
> تطبيق أندرويد يراقب أعطال (كراشات) التطبيقات على هاتفك، ويسجّل كل عطل، ويشرح لك بالعربية ما الذي حدث وماذا تفعل — دون أن تكون مطوّراً.
## ما هو التطبيق؟
«مشخّص الكراش» تطبيق أندرويد لمستخدمي الهاتف العاديين: حين يتعطل أي تطبيق على جهازك، يلتقط «مشخّص الكراش» العطل من سجلات النظام، يحفظه في سجل محلي، ويعرض لك تشخيصاً مبسطاً بالعربية (السبب المحتمل + خطوات عملية)، مع إمكانية نسخ السجل الخام أو مشاركته مع مطوّر التطبيق.
## ماذا يفعل؟
- **مراقبة الأعطال:** يراقب التطبيقات المثبتة على الهاتف عبر Shizuku (بصلاحية ADB أو Root) ويلتقط الأعطال فور وقوعها، مع إشعار عند كل كراش.
- **سجل محلي للكراشات:** كل عطل محفوظ على الهاتف (نوع الاستثناء، الرسالة، الإشارة) ويمكن عرضه وحذفه أو مسح السجل كاملاً.
- **تشخيص مبسّط بالعربية:** محرك تشخيص محلي يفسّر أشهر الأعطال — مثل `NullPointerException` و`OutOfMemoryError` وأعطال المكتبات الأصلية (SIGSEGV/SIGABRT) والملفات المفقودة بعد تحديث ناقص — ويقترح ما تفعله خطوة بخطوة، مع درجة ثقة (مؤكد/محتمل).
- **فحص آخر 5 دقائق:** زر لفحص الأعطال التي وقعت خلال آخر 5 دقائق.
- **مشاركة السجل:** عرض السجل الخام ونسخه أو مشاركته مع مطوّر التطبيق.
- **التحديثات:** فحص التحديثات من داخل التطبيق.
## المتطلبات
- تطبيق **Shizuku** مثبّت على الهاتف ومشغّل عبر التصحيح اللاسلكي (Wireless Debugging) أو ADB، ثم منح «مشخّص الكراش» الإذن حين يُطلب. (شاشة إعداد Shizuku داخل التطبيق ترشدك خطوة بخطوة.)

## Run Locally

**Prerequisites:**  [Android Studio](https://developer.android.com/studio)


1. Open Android Studio
2. Select **Open** and choose the directory containing this project
3. Allow Android Studio to fix any incompatibilities as it imports the project.
4. Create a file named `.env` in the project directory and set `GEMINI_API_KEY` in that file to your Gemini API key (see `.env.example` for an example)
5. Remove this line from the app's `build.gradle.kts` file: `signingConfig = signingConfigs.getByName("debugConfig")`
6. Run the app on an emulator or physical device
7. If you have already published your app in AI Studio, please [request upload key reset](https://support.google.com/googleplay/android-developer/answer/9842756#zippy=%2Crequest-an-upload-key-reset) in Google Play Console.
