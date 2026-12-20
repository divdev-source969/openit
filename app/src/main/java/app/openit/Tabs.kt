package app.openit

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** One drag gesture: the finger's movement is sent to [channel] and applied to the pager inside a single scroll. */
private class DragSession {
    var channel: Channel<Float>? = null
    var job: Job? = null
}

/**
 * Bottom tab bar. Dragging the bar scrolls the pages in step with your finger, and the glass pill
 * follows the pages. On release the pages settle on the nearest tab. Tapping a tab glides to it.
 */
@Composable
fun GlassTabBar(
    pager: PagerState,
    tabs: List<Pair<String, String>>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val session = remember { DragSession() }
    val count = tabs.size

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(70.dp)
            .glass(RoundedCornerShape(35.dp), Color.White, 0.10f)
            .padding(6.dp)
    ) {
        val slot = maxWidth / count
        val slotPx = with(LocalDensity.current) { slot.toPx() }

        // The pill reads the pager position during layout, so it moves with the pages without recomposing.
        Box(
            Modifier
                .offset {
                    IntOffset(((pager.currentPage + pager.currentPageOffsetFraction) * slotPx).roundToInt(), 0)
                }
                .width(slot)
                .fillMaxHeight()
                .glass(RoundedCornerShape(29.dp), Color.White, 0.22f)
        )

        Row(
            Modifier
                .fillMaxSize()
                .pointerInput(slotPx, count) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            // One scroll session for the whole drag; it ends when the channel closes.
                            val ch = Channel<Float>(Channel.UNLIMITED)
                            session.channel = ch
                            session.job = scope.launch {
                                pager.scroll(MutatePriority.UserInput) {
                                    for (delta in ch) scrollBy(delta)
                                }
                            }
                        },
                        onDragEnd = { endDrag(session, scope, pager, count) },
                        onDragCancel = { endDrag(session, scope, pager, count) },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            // One slot of finger movement is one page, so the pill tracks the finger.
                            session.channel?.trySend(amount / slotPx * pager.layoutInfo.pageSize)
                        },
                    )
                },
        ) {
            tabs.forEachIndexed { i, (glyph, label) ->
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(29.dp))
                        .clickable { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(glyph, fontSize = 20.sp)
                    Text(label, fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f))
                }
            }
        }
    }
}

/** Ends the drag: closes the scroll session, then settles on the nearest tab. */
private fun endDrag(session: DragSession, scope: kotlinx.coroutines.CoroutineScope, pager: PagerState, count: Int) {
    session.channel?.close()
    session.channel = null
    val job = session.job
    session.job = null
    scope.launch {
        job?.join()
        val target = (pager.currentPage + pager.currentPageOffsetFraction).roundToInt().coerceIn(0, count - 1)
        pager.animateScrollToPage(target)
    }
}
