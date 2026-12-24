package com.mapcreator.ui

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapcreator.core.*
import com.mapcreator.render2d.toBitmap
import java.util.Locale

/** Paleta: grises de herramienta profesional, ámbar para lo activo, y un color por generación. */
object Ui {
    val bg = Color(0xFF14171C); val panel = Color(0xFF1D2128); val raised = Color(0xFF282E37); val line = Color(0xFF363D49); val text = Color(0xFFE8ECF2); val muted = Color(0xFF9BA5B4)
    val accent = Color(0xFFFFA63A); val onAccent = Color(0xFF1C1203); val ps1 = Color(0xFFC9BFA6); val ps2 = Color(0xFF6C9BFF); val danger = Color(0xFFFF7A6E)
    val shape = RoundedCornerShape(6.dp)
}

@Composable fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = darkColorScheme(primary = Ui.accent, onPrimary = Ui.onAccent, secondary = Ui.ps2, background = Ui.bg, onBackground = Ui.text, surface = Ui.panel, onSurface = Ui.text, surfaceVariant = Ui.raised, onSurfaceVariant = Ui.muted, outline = Ui.line, error = Ui.danger), content = content)

fun fmt(v: Float, dec: Int): String { val s = String.format(Locale.US, "%.${dec}f", v); return if (dec > 0) s.trimEnd('0').trimEnd('.').ifEmpty { "0" }.let { if (it == "-0") "0" else it } else s }

@Composable fun Ico(id: Int, desc: String?, tint: Color = Ui.text, size: Dp = 22.dp) = Icon(painterResource(id), desc, Modifier.size(size), tint)
@Composable fun Label(t: String, color: Color = Ui.muted, size: Int = 12, modifier: Modifier = Modifier) = Text(t, modifier, color = color, fontSize = size.sp, lineHeight = (size + 5).sp)
@Composable fun Section(t: String) = Text(t, Modifier.padding(top = 14.dp, bottom = 4.dp), color = Ui.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
@Composable fun Gap(h: Int = 8) = Spacer(Modifier.height(h.dp))

/** Botón de herramienta. En modo compacto muestra solo el icono; al mantenerlo apretado dice su nombre. */
@OptIn(ExperimentalFoundationApi::class)
@Composable fun ToolBtn(icon: Int, label: String, on: Boolean = false, enabled: Boolean = true, showLabel: Boolean = true, onClick: () -> Unit) { val names = showLabel && !App.compact; val side = if (App.compact) 40.dp else 48.dp
    Column(Modifier.alpha(if (enabled) 1f else .35f).clip(Ui.shape).background(if (on) Ui.accent else Color.Transparent).combinedClickable(enabled = enabled, onClickLabel = label, onLongClickLabel = "Ver nombre", onLongClick = { App.say(label) }, onClick = onClick).heightIn(min = side).widthIn(min = side).padding(horizontal = if (names) 6.dp else 0.dp, vertical = if (names) 5.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val c = if (on) Ui.onAccent else Ui.text
        Ico(icon, if (names) null else label, c, if (names || App.compact) 20.dp else 24.dp); if (names) Text(label, color = c, fontSize = 11.sp, maxLines = 1) } }

@Composable fun Btn(label: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, danger: Boolean = false, icon: Int? = null, onClick: () -> Unit) =
    Row(modifier.alpha(if (enabled) 1f else .4f).clip(Ui.shape).background(if (primary) Ui.accent else Ui.raised).clickable(enabled = enabled, onClick = onClick).heightIn(min = if (App.compact) 38.dp else 46.dp).padding(horizontal = if (App.compact) 6.dp else 12.dp, vertical = if (App.compact) 5.dp else 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        val c = if (primary) Ui.onAccent else if (danger) Ui.danger else Ui.text
        if (icon != null) { Ico(icon, null, c, 20.dp); Spacer(Modifier.width(8.dp)) }; Text(label, color = c, fontSize = if (App.compact) 12.sp else 14.sp, lineHeight = if (App.compact) 15.sp else 18.sp, fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Normal) }

/** Botones en filas de cols columnas iguales. */
@Composable fun <T> ButtonGrid(items: List<T>, cols: Int, content: @Composable (T, Modifier) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { for (r in items.chunked(cols)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (i in r) content(i, Modifier.weight(1f)); repeat(cols - r.size) { Spacer(Modifier.weight(1f)) } } }

@Composable fun Chip(label: String, on: Boolean, color: Color? = null, onClick: () -> Unit) =
    Row(Modifier.clip(Ui.shape).background(if (on) Ui.accent else Ui.raised).clickable(onClick = onClick).heightIn(min = if (App.compact) 34.dp else 42.dp).padding(horizontal = if (App.compact) 9.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) { if (color != null) { Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(color)); Spacer(Modifier.width(7.dp)) }; Text(label, color = if (on) Ui.onAccent else Ui.text, fontSize = if (App.compact) 12.sp else 13.sp, maxLines = 1) }
@Composable fun <T> Chips(items: List<T>, sel: T?, label: (T) -> String, color: (T) -> Color? = { null }, onPick: (T) -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (i in items) Chip(label(i), i == sel, color(i)) { onPick(i) } }

@Composable fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable { onChange(!on) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f).padding(end = 8.dp), color = Ui.text, fontSize = 14.sp); Switch(on, onChange) }

/** Campo numérico con teclado y botones − / +. */
@Composable fun NumField(label: String, value: Float, modifier: Modifier = Modifier, step: Float = 1f, dec: Int = 2, onEnd: () -> Unit = {}, onChange: (Float) -> Unit) {
    var focused by remember { mutableStateOf(false) }; var text by remember { mutableStateOf("") }; val fm = LocalFocusManager.current
    Column(modifier) { Label(label)
        Row(Modifier.fillMaxWidth().height(44.dp).clip(Ui.shape).background(Ui.bg).border(1.dp, if (focused) Ui.accent else Ui.line, Ui.shape), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(32.dp).fillMaxHeight().clickable { onChange(value - step); onEnd() }, contentAlignment = Alignment.Center) { Ico(R.drawable.ic_minus, "Restar a $label", Ui.muted, 16.dp) }
            BasicTextField(if (focused) text else fmt(value, dec), { t -> text = t; t.replace(',', '.').toFloatOrNull()?.let { if (!it.isNaN() && !it.isInfinite()) onChange(it) } }, Modifier.weight(1f).onFocusChanged { f -> if (f.isFocused && !focused) text = fmt(value, dec); if (!f.isFocused && focused) onEnd(); focused = f.isFocused },
                textStyle = TextStyle(color = Ui.text, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { fm.clearFocus() }), cursorBrush = SolidColor(Ui.accent))
            Box(Modifier.width(32.dp).fillMaxHeight().clickable { onChange(value + step); onEnd() }, contentAlignment = Alignment.Center) { Ico(R.drawable.ic_plus, "Sumar a $label", Ui.muted, 16.dp) } } }
}
@Composable fun VecField(label: String, v: Vec3, step: Float, onEnd: () -> Unit, dec: Int = 2, onChange: (Vec3) -> Unit) { Label(label, Ui.text, 13, Modifier.padding(top = 8.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (a in 0..2) NumField("XYZ"[a].toString(), v[a], Modifier.weight(1f), step, dec, onEnd) { onChange(v.with(a, it)) } } }

@Composable fun TextBox(label: String, value: String, modifier: Modifier = Modifier, onEnd: () -> Unit = {}, onChange: (String) -> Unit) { var focused by remember { mutableStateOf(false) }; val fm = LocalFocusManager.current
    OutlinedTextField(value, { onChange(it.take(80)) }, modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused && focused) onEnd(); focused = it.isFocused }, label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { fm.clearFocus() })) }

@Composable fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, dec: Int = 0, onEnd: () -> Unit = {}, onChange: (Float) -> Unit) = Column { Row(Modifier.fillMaxWidth()) { Label(label, modifier = Modifier.weight(1f)); Label(fmt(value, dec), Ui.text) }; Slider(value.coerceIn(range.start, range.endInclusive), onChange, Modifier.fillMaxWidth().height(36.dp), valueRange = range, onValueChangeFinished = onEnd) }

@Composable fun ColorField(label: String, color: Int, alpha: Boolean = false, onPick: (Int) -> Unit) { var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { open = true }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f), color = Ui.text, fontSize = 14.sp); Box(Modifier.size(52.dp, 32.dp).clip(Ui.shape).background(Color(color or (255 shl 24))).border(1.dp, Ui.line, Ui.shape)) }
    if (open) ColorDialog(label, color, alpha, { open = false }) { open = false; onPick(it) } }

private val SWATCHES = listOf(0xFFFFFF, 0xC0C0C0, 0x808080, 0x404040, 0x101010, 0x8C2C22, 0xE05038, 0xF0A030, 0xF0DC50, 0x587838, 0x68B048, 0x2C6E68, 0x3878B8, 0x283C78, 0x7050A0, 0x8C6440, 0xC8A878, 0x5C4030)
@Composable fun ColorDialog(title: String, initial: Int, alpha: Boolean, onClose: () -> Unit, onPick: (Int) -> Unit) { var c by remember { mutableStateOf(initial) }
    AlertDialog(onClose, { TextButton({ onPick(c) }) { Text("Usar color") } }, dismissButton = { TextButton(onClose) { Text("Cancelar") } }, title = { Text(title) }, text = { Column(Modifier.verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().height(44.dp).clip(Ui.shape).background(Color(c or (255 shl 24)))); Gap()
        ButtonGrid(SWATCHES, 6) { s, m -> Box(m.height(34.dp).clip(Ui.shape).background(Color(s or (255 shl 24))).border(1.dp, Ui.line, Ui.shape).clickable { c = (c and (255 shl 24)) or s }) }; Gap()
        SliderRow("Rojo", c.cr.toFloat(), 0f..255f) { c = argb(c.ca, it.toInt(), c.cg, c.cb) }; SliderRow("Verde", c.cg.toFloat(), 0f..255f) { c = argb(c.ca, c.cr, it.toInt(), c.cb) }; SliderRow("Azul", c.cb.toFloat(), 0f..255f) { c = argb(c.ca, c.cr, c.cg, it.toInt()) }
        if (alpha) SliderRow("Opacidad", c.ca.toFloat(), 0f..255f) { c = argb(it.toInt(), c.cr, c.cg, c.cb) } } }) }

@Composable fun ConfirmDialog(title: String, body: String, yes: String, onClose: () -> Unit, onYes: () -> Unit) = AlertDialog(onClose, { TextButton({ onClose(); onYes() }) { Text(yes, color = Ui.danger) } }, dismissButton = { TextButton(onClose) { Text("Cancelar") } }, title = { Text(title) }, text = { Text(body) })
@Composable fun NameDialog(title: String, initial: String, yes: String, onClose: () -> Unit, onYes: (String) -> Unit) { var t by remember { mutableStateOf(initial) }; AlertDialog(onClose, { TextButton({ onClose(); onYes(t.trim()) }, enabled = t.isNotBlank()) { Text(yes) } }, dismissButton = { TextButton(onClose) { Text("Cancelar") } }, title = { Text(title) }, text = { TextBox("Nombre", t) { t = it } }) }

/** Imagen del núcleo como miniatura sin suavizado. */
@Composable fun Pic(i: com.mapcreator.core.Image, modifier: Modifier, desc: String? = null) { val b = remember(i) { thumb(i) }; Image(b.asImageBitmap(), desc, modifier.background(Ui.bg), contentScale = ContentScale.Fit, filterQuality = FilterQuality.None) }
private fun thumb(i: com.mapcreator.core.Image): Bitmap { val b = i.toBitmap(); return if (maxOf(i.w, i.h) <= 256) b else Bitmap.createScaledBitmap(b, maxOf(1, i.w * 256 / maxOf(i.w, i.h)), maxOf(1, i.h * 256 / maxOf(i.w, i.h)), true) }
@Composable fun GenTag(g: Gen) = Text(g.name, Modifier.clip(RoundedCornerShape(3.dp)).background(if (g == Gen.PS1) Ui.ps1 else Ui.ps2).padding(horizontal = 5.dp, vertical = 1.dp), color = Color(0xFF10131A), fontSize = 10.sp, fontWeight = FontWeight.Bold)
@Composable fun OneLine(t: String, modifier: Modifier = Modifier, color: Color = Ui.text, size: Int = 14) = Text(t, modifier, color = color, fontSize = size.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
