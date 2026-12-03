package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.service.ShizukuManager
import com.example.ui.theme.*

@Composable
fun ShizukuPromptScreen(onCheckAgain: () -> Unit) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = CyberBg
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "مطلوب تشغيل Shizuku",
                color = CyberPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "هذا التطبيق يتطلب صلاحية Shizuku لمراقبة سجلات النظام (logcat) واكتشاف الكراشات لحظة وقوعها.",
                color = CyberTextSecondary,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CyberSurface)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(text = "1. افتح تطبيق Shizuku وشغّله.", color = CyberTextPrimary, fontSize = 15.sp, modifier = Modifier.padding(vertical = 4.dp))
                    Text(text = "2. امنح الإذن لهذا التطبيق.", color = CyberTextPrimary, fontSize = 15.sp, modifier = Modifier.padding(vertical = 4.dp))
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            // 334 (v1.0.9): wireless-debugging pairing mini-guide —
            // the step users actually get stuck on. Wording checked
            // against 2026 sources: the PAIRING itself normally
            // survives a reboot — what repeats after a reboot is
            // STARTING the service, not pairing from scratch.
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CyberSurface)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(text = "إقران Shizuku عبر التصحيح اللاسلكي", color = CyberPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 4.dp))
                    Text(text = "1. فعّل «خيارات المطوّر» (الإعدادات ← حول الهاتف ← اضغط «رقم البناء» 7 مرات).", color = CyberTextPrimary, fontSize = 14.sp, modifier = Modifier.padding(vertical = 4.dp))
                    Text(text = "2. خيارات المطوّر ← «تصحيح لاسلكي» ← «إقران جهاز برمز إقران».", color = CyberTextPrimary, fontSize = 14.sp, modifier = Modifier.padding(vertical = 4.dp))
                    Text(text = "3. أدخل رمز الإقران في تطبيق Shizuku لإتمام الإقران.", color = CyberTextPrimary, fontSize = 14.sp, modifier = Modifier.padding(vertical = 4.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = "بعد إعادة تشغيل الهاتف: الإقران يبقى محفوظاً عادةً — ما عليك إلا إعادة تشغيل الخدمة: افتح تطبيق Shizuku واضغط «تشغيل». لا حاجة لإعادة الإقران من الصفر إلا إن حُذف الإقران نفسه.", color = CyberPrimary, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp))
                }
            }
            Spacer(modifier = Modifier.height(32.dp))
            Button(
                onClick = {
                    ShizukuManager.requestPermission(ShizukuManager.PERMISSION_REQUEST_CODE)
                    val intent = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                    if (intent != null) {
                        context.startActivity(intent)
                    } else {
                        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))
                        context.startActivity(webIntent)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CyberPrimary)
            ) {
                Text(
                    text = "تشغيل Shizuku",
                    color = CyberSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(
                onClick = onCheckAgain,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = "تحقّق مجدداً",
                    color = CyberPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
