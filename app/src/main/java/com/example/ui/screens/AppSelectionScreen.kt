package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AppSelectionViewModel
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.UpdateChecker
import com.example.ui.components.UpdateBanner
import com.example.ui.theme.*

data class AppInfoItem(
    val appName: String,
    val packageName: String,
    val icon: Drawable?
)

@Composable
fun AppSelectionScreen(
    updateInfo: UpdateChecker.UpdateInfo?,
    onDismissUpdate: () -> Unit,
    onAppSelected: (String, String) -> Unit,
    // 342 (v1.0.9): the list, the search query and the manual field
    // live in this ViewModel — they survive a return to the tab and
    // a configuration change, and the list loads once on IO, not on
    // the main thread at every return (see AppSelectionViewModel).
    viewModel: AppSelectionViewModel = viewModel()
) {
    val searchQuery by viewModel.searchQuery.collectAsState()
    val manualPackage by viewModel.manualPackage.collectAsState()
    val appsList by viewModel.appsList.collectAsState()
    val allInstalledPackages by viewModel.allInstalledPackages.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    // 442 (v1.0.10): the load error, if the PackageManager read
    // failed — the screen shows it with a retry button instead of
    // a permanent spinner.
    val loadError by viewModel.loadError.collectAsState()
    // 306 (v1.0.8): the validation error for the manual field, or
    // null when the field is valid / untouched. Transient UI state —
    // it belongs to the text just typed, so it stays local.
    var manualPackageError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.loadApps()
    }

    val query = searchQuery.trim()
    val filteredApps = appsList.filter {
        it.appName.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
    }

    // 306 (v1.0.8): suggestions from the installed (non-system) apps
    // while the user types — tapping one fills the field. Hidden
    // once the typed text is itself an exact installed package.
    val manualSuggestions = if (manualPackage.isNotBlank() &&
        !allInstalledPackages.contains(manualPackage.trim())
    ) {
        com.example.ui.PackageNameValidator.suggestions(
            manualPackage, appsList.map { it.packageName }
        )
    } else {
        emptyList()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        if (updateInfo != null) {
            UpdateBanner(updateInfo = updateInfo, onDismiss = onDismissUpdate)
            Spacer(modifier = Modifier.height(12.dp))
        }

        Text(
            text = "اختر تطبيقاً للمراقبة والتشخيص",
            color = CyberPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { viewModel.setSearchQuery(it) },
            placeholder = { Text("بحث عن تطبيق...") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(12.dp))

        // 448 (v1.0.10): global monitoring — watch every app at
        // once. An empty package is the global target: the service
        // and the remote filter both treat it as "no filter"
        // (matchesTarget / LogcatLineFilter), and AppLogsScreen
        // shows the unfiltered list. Noisy by nature — one row per
        // app's crashes — but it is the only way to catch a crash
        // in an app the user has not picked yet.
        OutlinedButton(
            onClick = { onAppSelected("", "كل التطبيقات") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("مراقبة كل التطبيقات", color = CyberPrimary, fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(12.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = CyberSurface)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = manualPackage,
                    onValueChange = {
                        viewModel.setManualPackage(it)
                        // The error belongs to the previous text; clear
                        // it as soon as the user edits, so a corrected
                        // value is not still shown as wrong.
                        manualPackageError = null
                    },
                    placeholder = { Text("أدخل اسم الحزمة يدوياً...") },
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )
                Button(
                    onClick = {
                        // 306 (v1.0.8): a manual package is validated
                        // BEFORE it is accepted. Before this, any
                        // non-blank text was accepted, so one typo
                        // ("com.exmaple…") silently meant "no logs
                        // ever" with no explanation. Two refusals:
                        // malformed shape, or well-formed but not
                        // installed on this phone.
                        val pkg = manualPackage.trim()
                        if (pkg.isNotBlank()) {
                            when {
                                !com.example.ui.PackageNameValidator.isValidFormat(pkg) ->
                                    manualPackageError = "اسم حزمة غير صحيح — مثال: com.example.app"
                                !allInstalledPackages.contains(pkg) ->
                                    manualPackageError = "الحزمة غير مثبّتة على هذا الهاتف"
                                else -> onAppSelected(pkg, pkg)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPrimary)
                ) {
                    Text("فتح", color = CyberSurface, fontWeight = FontWeight.Bold)
                }
            }
            if (manualPackageError != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = manualPackageError!!,
                    color = CyberError,
                    fontSize = 13.sp
                )
            }
            // 306 (v1.0.8): tap a suggestion to fill the field.
            if (manualSuggestions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    manualSuggestions.forEach { suggestion ->
                        Text(
                            text = suggestion,
                            color = CyberPrimary,
                            fontSize = 13.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setManualPackage(suggestion)
                                    manualPackageError = null
                                }
                                .padding(vertical = 4.dp)
                        )
                    }
                }
            }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CyberPrimary)
            }
        } else if (loadError != null) {
            // 442 (v1.0.10): the load failed — say so, with a
            // retry that actually re-runs the load (the ViewModel
            // resets `loaded` on failure).
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = loadError!!,
                    color = CyberError,
                    fontSize = 15.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = { viewModel.loadApps() },
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPrimary),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("إعادة المحاولة", color = CyberSurface, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filteredApps, key = { it.packageName }) { app ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onAppSelected(app.packageName, app.appName) },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = CyberSurface)
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(12.dp)
                                .fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (app.icon != null) {
                                val bitmap = remember(app.icon) { drawableToBitmap(app.icon) }
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = app.appName,
                                    modifier = Modifier.size(48.dp)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .background(CyberSurfaceVariant, RoundedCornerShape(8.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(text = app.appName.take(1), color = CyberPrimary, fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.appName,
                                    color = CyberTextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = app.packageName,
                                    color = CyberTextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

fun drawableToBitmap(drawable: Drawable): ImageBitmap {
    val bitmap = Bitmap.createBitmap(
        drawable.intrinsicWidth.coerceAtLeast(1),
        drawable.intrinsicHeight.coerceAtLeast(1),
        Bitmap.Config.ARGB_8888
    )
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap.asImageBitmap()
}
