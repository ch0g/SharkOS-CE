package com.sharkhome.launcher.ui.components

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.sharkhome.launcher.container
import com.sharkhome.launcher.system.ProblemReport
import com.sharkhome.launcher.ui.C

/** Settings › Updates: describes a problem and hands it to GitHub, on a phone through a QR code or in the car's browser. */
@Composable
fun ReportCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val saveScope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    DCard(modifier.fillMaxWidth(), spacing = 14.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                T("Report a problem", 20, FontWeight.Medium)
                T("Fills in a GitHub issue for you to check and post. You need a GitHub account.", 15, color = C.InkMuted, maxLines = 2)
            }
            DButton(if (open) "Close" else "Report a problem", { open = !open }, height = 60.dp, textSize = 16)
        }
        if (open) {
            val facts = remember { ProblemReport.facts(ctx) }
            Hairline()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 120.dp).clip(Shape10).background(C.SurfaceRaised).border(1.dp, C.Line, Shape10).padding(16.dp)) {
                        if (text.isEmpty()) T("What went wrong? You can also type this on your phone.", 17, color = C.InkMuted, maxLines = 2)
                        BasicTextField(text, { text = it.take(600) }, Modifier.fillMaxWidth(), textStyle = TextStyle(color = C.Ink, fontSize = 17.sp), cursorBrush = SolidColor(C.Ink))
                    }
                    T("Added to the report", 15, FontWeight.Medium)
                    T(facts, 14, color = C.InkSecondary, maxLines = 14, lineHeight = 20)
                    T("Issues are public. Leave out your address, number plate and passwords.", 15, color = C.InkMuted, maxLines = 2)
                    DButton("Open on this screen", { if (!ctx.container.nav.openWeb(ProblemReport.link(text, facts, 6_000))) Toast.makeText(ctx, "No browser found. Scan the code with your phone.", Toast.LENGTH_LONG).show() }, height = 60.dp, textSize = 16)
                    if (ctx.container.adasWatcher.logPresent()) {
                        DButton("Share ADAS log", { ctx.container.adasWatcher.share(ctx) }, height = 60.dp, textSize = 16)
                        DButton("Save ADAS log to Downloads", {
                            saveScope.launch {
                                val path = withContext(Dispatchers.IO) { ctx.container.adasWatcher.saveToDownloads(ctx) }
                                Toast.makeText(ctx, path ?: "Couldn't save the ADAS log to Downloads", Toast.LENGTH_LONG).show()
                            }
                        }, height = 60.dp, textSize = 16)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    QrCode(remember(text) { ProblemReport.link(text, facts) }, 380.dp)
                    T("Scan with your phone's camera", 15, color = C.InkMuted)
                }
            }
        }
    }
}

/** Always black on white, whatever the theme: phones don't read them reliably otherwise. */
@Composable
private fun QrCode(link: String, size: Dp) {
    val m = remember(link) { QRCodeWriter().encode(link, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 3)) }
    Canvas(Modifier.size(size).clip(Shape10).background(Color.White).semantics { contentDescription = "QR code that opens the report on your phone" }) {
        val s = this.size.width / m.width
        for (y in 0 until m.height) {
            var x = 0
            while (x < m.width) {
                if (!m[x, y]) { x++; continue }
                val from = x; while (x < m.width && m[x, y]) x++
                drawRect(Color.Black, Offset(from * s, y * s), Size((x - from) * s + 0.5f, s + 0.5f))
            }
        }
    }
}
