package com.example.engine

object DiagnosisEngine {
    fun diagnose(exceptionType: String, message: String, signal: String): DiagnosisResult {
        val exc = exceptionType.lowercase()
        val sig = signal.uppercase()

        if (sig == "HAS_DIED") {
            return DiagnosisResult(
                17,
                "النظام أوقف التطبيق — غالباً نفاد الذاكرة أو إغلاق قسري، وليس بالضرورة خطأ في التطبيق",
                "أعد فتح التطبيق. إن تكرر مع كل التطبيقات، أعد تشغيل الهاتف.",
                "محتمل"
            )
        }

        // ANR (v1.0.7): the app stopped responding — its main thread
        // is stuck on heavy work or an endless wait. The "ANR in"
        // logcat line is definitive evidence, so confidence is مؤكد.
        if (sig == "ANR") {
            return DiagnosisResult(
                19,
                "التطبيق توقّف عن الاستجابة — الخيط الرئيسي مشغول بعمل ثقيل أو بانتظار لا ينتهي",
                "1. انتظر بضع ثوانٍ فقد يستجيب التطبيق وحده.\n2. إن بقي متجمداً، أغلقه من شاشة التطبيقات الأخيرة وأعد فتحه.\n3. إن تكرر مع تطبيق واحد، حدّثه أو امسح ذاكرته المؤقتة من الإعدادات.",
                "مؤكد"
            )
        }

        if (sig == "NATIVE" || exc.contains("sigsegv") || exc.contains("sigabrt") || exc.contains("sigbus")) {
            return DiagnosisResult(
                16,
                "عطل في مكتبة أصلية داخل التطبيق (غالباً عدم توافق مع الهاتف أو خلل في المكتبة)",
                "1. حدّث التطبيق.\n2. إن كان التطبيق قديماً، جرّب نسخة أحدث أو بديلاً له.\n3. أرسل السجل الخام للمطوّر.",
                "محتمل"
            )
        }

        // 384 (v1.0.10): the lowercased message, shared by the
        // message-pattern branches (keys 25–26). Key 20 defines its
        // own local copy inside its block; this one is function-wide.
        val msgLower = message.lowercase()

        return when {
            exc.contains("nullpointerexception") -> DiagnosisResult(
                1,
                "خلل داخل التطبيق: حاول استخدام شيء غير موجود",
                "1. أعد تشغيل التطبيق.\n2. إن تكرر، حدّث التطبيق لآخر نسخة.\n3. إن استمر، أبلغ مطوّر التطبيق (انسخ السجل وأرسله له).",
                "مؤكد"
            )
            exc.contains("outofmemoryerror") -> DiagnosisResult(
                2,
                "نفدت ذاكرة الهاتف أثناء عمل التطبيق",
                "1. أغلق التطبيقات الأخرى وحاول مجدداً.\n2. إن تكرر مع تطبيق واحد فقط، المشكلة في التطبيق نفسه لا في هاتفك.",
                "مؤكد"
            )
            exc.contains("unsatisfiedlinkerror") -> DiagnosisResult(
                3,
                "المكتبة الأصلية للتطبيق لا تناسب معالج هذا الهاتف",
                "التطبيق غير متوافق مع هذا الهاتف. جرّب نسخة أخرى من التطبيق (مثلاً نسخة 32-bit إن كان هاتفك 32-bit)، أو تواصل مع مطوّره.",
                "مؤكد"
            )
            exc.contains("classnotfoundexception") || exc.contains("noclassdeffounderror") -> DiagnosisResult(
                4,
                "ملف أساسي مفقود في التطبيق بعد تحديث أو تثبيت ناقص",
                "أعد تثبيت التطبيق من جديد (احذفه ثم ثبّته).",
                "مؤكد"
            )
            exc.contains("securityexception") -> DiagnosisResult(
                5,
                "التطبيق طلب شيئاً بلا إذن",
                "افتح إعدادات التطبيق ← الأذونات، وامنح الإذن المطلوب، ثم أعد المحاولة.",
                "مؤكد"
            )
            exc.contains("activitynotfoundexception") -> DiagnosisResult(
                6,
                "التطبيق حاول فتح شيء غير موجود (تطبيق آخر أو رابط)",
                "ثبّت التطبيق المطلوب أو حدّث التطبيق الذي فتحته.",
                "مؤكد"
            )
            exc.contains("illegalstateexception") -> DiagnosisResult(
                7,
                "التطبيق استدعى شيئاً في وقت غير مناسب — خلل داخلي",
                "أعد تشغيل التطبيق. إن تكرر، أبلغ المطوّر.",
                "محتمل"
            )
            exc.contains("sqliteexception") || exc.contains("sqlitediskinioexception") -> DiagnosisResult(
                8,
                "قاعدة بيانات التطبيق تالفة، أو ذاكرة الهاتف ممتلئة",
                "1. فرّغ مساحة في الهاتف.\n2. إن استمر، امسح بيانات التطبيق من الإعدادات (ستفقد بياناته المحلية).",
                "محتمل"
            )
            exc.contains("illegalargumentexception") -> DiagnosisResult(
                9,
                "التطبيق أرسل قيمة خاطئة — خلل داخلي",
                "أعد تشغيل التطبيق. إن تكرر، حدّثه أو أبلغ المطوّر.",
                "محتمل"
            )
            exc.contains("transactiontoolargeexception") -> DiagnosisResult(
                10,
                "التطبيق أرسل بيانات أكبر من المسموح بين شاشاته",
                "أعد تشغيل التطبيق. إن تكرر، المشكلة في التطبيق — أبلغ المطوّر.",
                "مؤكد"
            )
            exc.contains("stackoverflowerror") -> DiagnosisResult(
                11,
                "التطبيق دخل في استدعاء لا نهائي — خلل داخلي",
                "أعد تشغيل التطبيق. إن تكرر، أبلغ المطوّر.",
                "مؤكد"
            )
            exc.contains("missingforegroundservicetypeexception") -> DiagnosisResult(
                12,
                "التطبيق يستخدم خدمة أمامية بلا نوع معلن (مطلوب في أندرويد 14)",
                "حدّث التطبيق لنسخة تدعم أندرويد 14. إن كان تطبيقك أنت، أعلن نوع الخدمة في المانيفست.",
                "مؤكد"
            )
            exc.contains("indexoutofboundsexception") || exc.contains("arrayindexoutofboundsexception") -> DiagnosisResult(
                14,
                "التطبيق طلب عنصراً خارج قائمة — خلل داخلي",
                "أعد تشغيل التطبيق. إن تكرر، أبلغ المطوّر.",
                "مؤكد"
            )
            exc.contains("networkonmainthreadexception") -> DiagnosisResult(
                15,
                "التطبيق حاول الاتصال بالإنترنت من الخيط الرئيسي — خلل داخلي",
                "أعد تشغيل التطبيق. إن تكرر، أبلغ المطوّر.",
                "مؤكد"
            )
            // 312 (v1.0.8): network + display exceptions (extension of
            // D18). Keys 20–24 are the first free keys — 1–19 were all
            // in use (13/18 are the generic fallbacks). (356, v1.0.9:
            // the old comment said 20–25, but only 20–24 were added.) The `message`
            // parameter is used here for the first time (D14, partial):
            // key 20 distinguishes "cannot resolve the host" (no
            // internet / DNS) from a refused connection (server down)
            // by the message text.
            exc.contains("unknownhostexception") || exc.contains("connectexception") -> {
                // 354 (v1.0.9): no message at all — say so neutrally.
                // The old else-branch wording ("refused / did not
                // respond") asserted a cause the empty message does
                // not prove; the key stays 20.
                if (message.isBlank()) {
                    DiagnosisResult(
                        20,
                        "تعذّر الاتصال بالخادم — السبب غير واضح من السجل",
                        "1. تأكد أن الإنترنت يعمل (جرّب فتح صفحة في المتصفح).\n2. إن كان الإنترنت يعمل، أعد المحاولة لاحقاً.",
                        "محتمل"
                    )
                } else if (msgLower.contains("resolve") || msgLower.contains("unknown host") ||
                    msgLower.contains("no address")
                ) {
                    DiagnosisResult(
                        20,
                        "تعذّر الوصول إلى الإنترنت — لم يُعثَر على عنوان الخادم",
                        "1. تأكد أن الإنترنت يعمل (جرّب فتح صفحة في المتصفح).\n2. إن كان الإنترنت يعمل وتطبيق واحد فقط يفشل، فالخادم نفسه متوقف — أعد المحاولة لاحقاً.",
                        "محتمل"
                    )
                } else {
                    DiagnosisResult(
                        20,
                        "تعذّر الاتصال بالخادم — رفض الاتصال أو لم يستجب",
                        "1. تأكد أن الإنترنت يعمل.\n2. إن كان الإنترنت يعمل، فالخادم متوقف أو محجوب — أعد المحاولة لاحقاً.",
                        "محتمل"
                    )
                }
            }
            exc.contains("sockettimeoutexception") -> DiagnosisResult(
                21,
                "انتهت مهلة الاتصال — الشبكة بطيئة أو الخادم لا يرد",
                "1. تأكد من قوة الإشارة (جرّب شبكة أخرى إن أمكن).\n2. أعد المحاولة لاحقاً؛ إن تكرر مع تطبيق واحد فقط، فالمشكلة في خادمه.",
                "محتمل"
            )
            exc.contains("resources\$notfoundexception") || exc.contains("inflateexception") -> DiagnosisResult(
                22,
                "تعذّر عرض الشاشة — ملف واجهة مفقود أو تالف داخل التطبيق",
                "1. حدّث التطبيق لآخر نسخة.\n2. إن استمر، امسح ذاكرة التطبيق المؤقتة من الإعدادات.\n3. إن بقي، أبلغ مطوّر التطبيق (انسخ السجل وأرسله له).",
                "مؤكد"
            )
            exc.contains("concurrentmodificationexception") -> DiagnosisResult(
                23,
                "التطبيق عدّل قائمة أثناء قراءتها — خلل داخلي في التزامن",
                "أعد تشغيل التطبيق. إن تكرر، أبلغ المطوّر.",
                "مؤكد"
            )
            exc.contains("calledfromwrongthreadexception") -> DiagnosisResult(
                24,
                "التطبيق حاول تحديث الشاشة من خيط غير خيط الواجهة — خلل داخلي",
                "أعد تشغيل التطبيق. إن تكرر، أبلغ المطوّر.",
                "مؤكد"
            )
            // 384 + 390 (v1.0.10): memory pressure (25), infinite
            // loops / retry storms (26) and StrictMode violations
            // (32) — all message- or type-pattern branches, placed
            // with the 385 keys before the generic RuntimeException
            // branch (key 13). Honest scope, stated openly:
            // - Key 25 fires on the MESSAGE, not the type:
            //   OutOfMemoryError the TYPE is already key 2, so 25
            //   catches the same evidence carried by another type
            //   (e.g. a RuntimeException wrapping "Failed to
            //   allocate…") or a GC-thrashing / low-memory warning
            //   in the message. The parser does not synthesize such
            //   messages — 25 fires only when the log carries them.
            // - Key 26 likewise fires on loop/storm wording in the
            //   message. The RELIABLE storm detector is the 390
            //   occurrence counter (CrashGroupStats.isStorm), not
            //   this key — a single diagnose() call cannot see
            //   density. StackOverflowError (infinite recursion)
            //   is already key 11.
            // - Key 32 fires on StrictMode types ONLY (N3,
            //   v1.0.11): `exc.contains("strictmode")` alone.
            //   Every `android.os.strictmode.*Violation`
            //   contains `strictmode` in its package, so no true
            //   positive is lost; the old second clause
            //   (`|| exc.contains("violation")`) also fired on
            //   unrelated types such as
            //   `javax.validation.ConstraintViolationException`.
            //   The parser does not open blocks for StrictMode
            //   log lines (no crash block there), so 32 fires when
            //   a violation surfaces as the crash's exception type.
            // Keys 25–26 are the numbers RESEARCH-1.0.9 §7
            // reserved for 384; 32 is the next free key after the
            // 385 keys (27–31).
            msgLower.contains("gc_for_alloc") || msgLower.contains("waitforconcurrentgc") ||
                msgLower.contains("waitforgctocomplete") || msgLower.contains("low memory") ||
                msgLower.contains("failed to allocate") || msgLower.contains("grow heap") ||
                msgLower.contains("ontrimmemory") || msgLower.contains("out of memory") -> DiagnosisResult(
                25,
                "ضغط على الذاكرة — النظام يفرّغ الذاكرة باستمرار أو كاد ينفد منها أثناء عمل التطبيق",
                "1. أغلق التطبيقات الأخرى وحرّر مساحة في الهاتف.\n2. إن تكرر مع تطبيق واحد فقط، فالمشكلة في التطبيق نفسه — حدّثه أو أبلغ مطوّره.",
                "محتمل"
            )
            msgLower.contains("infinite loop") || msgLower.contains("endless loop") ||
                msgLower.contains("too many retries") || msgLower.contains("retry storm") ||
                msgLower.contains("loop detected") -> DiagnosisResult(
                26,
                "التطبيق دخل في حلقة أو عاصفة إعادة محاولة — يكرر العملية نفسها بلا توقف",
                "1. أعد تشغيل التطبيق.\n2. إن تكرر فوراً بعد الفتح، امسح ذاكرته المؤقتة من الإعدادات.\n3. إن استمر، أبلغ المطوّر.",
                "محتمل"
            )
            exc.contains("strictmode") -> DiagnosisResult(
                32,
                "مخالفة StrictMode — التطبيق فعل عملاً ثقيلاً (قرص أو شبكة) في خيط الواجهة",
                "1. أعد تشغيل التطبيق.\n2. إن تكرر، فالمشكلة في التطبيق — أبلغ مطوّره.",
                "مؤكد"
            )
            // 385 (v1.0.10): the remaining D18 keys — ClassCast,
            // NumberFormat, FileNotFound/IOException, DeadObject,
            // BadToken. All five sit BEFORE the generic
            // RuntimeException branch (key 13), like keys 20–24
            // before them.
            exc.contains("classcastexception") -> DiagnosisResult(
                27,
                "التطبيق خلط بين نوعين — حاول استخدام شيء كنوع آخر",
                "أعد تشغيل التطبيق. إن تكرر، حدّثه أو أبلغ المطوّر.",
                "مؤكد"
            )
            exc.contains("numberformatexception") -> DiagnosisResult(
                28,
                "التطبيق حاول قراءة رقم بصيغة خاطئة — خلل داخلي",
                "أعد تشغيل التطبيق. إن تكرر، حدّثه أو أبلغ المطوّر.",
                "مؤكد"
            )
            exc.contains("filenotfoundexception") || exc.contains("ioexception") -> DiagnosisResult(
                29,
                "تعذّر الوصول إلى ملف أو قراءة بيانات — الملف مفقود أو التخزين غير متاح",
                "1. تأكد أن مساحة الهاتف غير ممتلئة.\n2. إن كان الملف من تطبيق آخر، ثبّته أو حدّثه.\n3. إن تكرر، أبلغ مطوّر التطبيق.",
                "محتمل"
            )
            exc.contains("deadobjectexception") -> DiagnosisResult(
                30,
                "انقطع الاتصال بخدمة نظام كان التطبيق يستخدمها — غالباً بعد إيقاف الخدمة أو نفاد الذاكرة",
                "أعد تشغيل التطبيق. إن تكرر مع كل التطبيقات، أعد تشغيل الهاتف.",
                "محتمل"
            )
            exc.contains("badtokenexception") -> DiagnosisResult(
                31,
                "التطبيق حاول فتح نافذة بعد إغلاق شاشته — خلل داخلي في التوقيت",
                "أعد تشغيل التطبيق. إن تكرر، أبلغ المطوّر.",
                "مؤكد"
            )
            exc.contains("runtimeexception") -> DiagnosisResult(
                13,
                "خطأ عام داخل التطبيق أثناء تشغيل شاشة أو خدمة",
                "أعد تشغيل التطبيق. انسخ السجل الكامل وأرسله للمطوّر إن تكرر.",
                "محتمل"
            )
            else -> DiagnosisResult(
                18,
                "لم نتعرف على السبب من هذا السجل",
                "انسخ السجل الخام كاملاً وأرسله لمطوّر التطبيق — فيه تفاصيل السبب.",
                "—"
            )
        }
    }
}
