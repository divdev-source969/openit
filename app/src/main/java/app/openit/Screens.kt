package app.openit

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val MUTED_TEXT = Color.White.copy(alpha = 0.7f)
val ERROR_TEXT = Color(0xFFFF8A80)
val OK_TEXT = Color(0xFFA5F3B4)

/** Scrollable page; the bottom padding keeps the last card clear of the floating tab bar. */
@Composable
fun PageColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

@Composable
fun GlassCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(24.dp), Color.White, 0.10f)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
fun GlassButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier
            .fillMaxWidth()
            .height(50.dp)
            .glass(RoundedCornerShape(25.dp), Color.White, if (enabled) 0.22f else 0.08f)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = Color.White.copy(alpha = if (enabled) 1f else 0.45f),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun GlassChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(40.dp)
            .glass(RoundedCornerShape(20.dp), Color.White, if (selected) 0.30f else 0.08f)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 10.dp),
            color = Color.White.copy(alpha = if (selected) 1f else 0.7f),
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
}

private fun dateText(ms: Long): String =
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ROOT).format(Date(ms))

/** Opens a file in another app on the phone. */
fun openWith(ctx: Context, uri: Uri) {
    val type = ctx.contentResolver.getType(uri) ?: "*/*"
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, type)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        ctx.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, ctx.getString(R.string.no_viewer), Toast.LENGTH_LONG).show()
    }
}

// ---------- Files ----------

@Composable
fun FilesScreen(vm: OpenitVM) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.open(uri)
    }
    PageColumn {
        Text(stringResource(R.string.files_title), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        GlassCard {
            Text(stringResource(R.string.files_intro), color = MUTED_TEXT, fontSize = 14.sp)
            GlassButton(stringResource(R.string.pick_button), onClick = { picker.launch(arrayOf("*/*")) })
        }
    }
}

// ---------- Recent ----------

@Composable
fun RecentScreen(vm: OpenitVM) {
    PageColumn {
        Text(stringResource(R.string.recent_title), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (vm.recent.isEmpty()) {
            GlassCard {
                Text(stringResource(R.string.recent_empty), color = MUTED_TEXT, fontSize = 14.sp)
            }
        } else {
            GlassButton(stringResource(R.string.clear_recent), onClick = { vm.clearRecent() })
        }
        vm.recent.forEach { r ->
            GlassCard {
                Text(r.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(dateText(r.date), color = MUTED_TEXT, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        stringResource(R.string.open),
                        onClick = { vm.openRecent(r) },
                        modifier = Modifier.weight(1f),
                    )
                    GlassButton(
                        stringResource(R.string.remove),
                        onClick = { vm.removeRecent(r) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

// ---------- Settings ----------

@Composable
fun SettingsScreen(vm: OpenitVM) {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    PageColumn {
        Text(stringResource(R.string.settings_title), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        GlassCard {
            SectionTitle(stringResource(R.string.app_language))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Lang.OPTIONS.forEach { (code, name) ->
                    GlassChip(
                        text = name,
                        selected = Lang.code(ctx) == code,
                        onClick = {
                            vm.setAppLanguage(code)
                            activity?.recreate()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
