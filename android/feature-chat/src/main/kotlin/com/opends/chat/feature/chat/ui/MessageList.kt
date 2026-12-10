@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.opends.chat.feature.chat.ui

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opends.chat.core.ChatMessage
import com.opends.chat.core.Role
import com.opends.chat.core.SearchResult
import com.opends.chat.feature.chat.ChatUiState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val STICKY_THRESHOLD_DP = 40
private const val LoadEarlierKey = "load-earlier"
private val FirstMessageTop = 20.3.dp
private val ColumnBottom = 25.7.dp
private val ItemGap = 22.dp
private val RevealTopPadding = 12.dp

private data class VersionAnchor(val targetId: Long, val switcherTop: Float)

private data class WindowAnchor(val messageId: Long, val offset: Int)

@Composable
fun MessageList(
    state: ChatUiState,
    editRequestId: Long?,
    selectionMessageId: Long?,
    onEditMessage: (Long, String) -> Unit,
    onCopyText: (String) -> Unit,
    onRegenerate: () -> Unit,
    onContinue: () -> Unit,
    onReadAloud: (Long, String) -> Unit,
    onSelectVersion: (Long, Long) -> Unit,
    onShare: (ChatMessage) -> Unit,
    onOpenSources: (List<SearchResult>) -> Unit,
    onOpenCitation: (SearchResult) -> Unit,
    onLongPressMessage: (ChatMessage, Int, Int) -> Unit,
    scrollToMessageId: Long? = null,
    onScrollToMessageHandled: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val controller = rememberChatScrollController(listState)
    val density = LocalDensity.current
    val switcherTops = remember { HashMap<Long, Float>() }
    var switcherTick by remember { mutableIntStateOf(0) }
    var versionAnchor by remember { mutableStateOf<VersionAnchor?>(null) }

    val total = state.messages.size
    var extraLoaded by remember(state.sessionId) { mutableIntStateOf(0) }
    var foldBaseline by remember(state.sessionId) { mutableIntStateOf(total) }
    var lastUserId by remember(state.sessionId) { mutableStateOf(Long.MIN_VALUE) }
    var userScrolled by remember(state.sessionId) { mutableStateOf(false) }
    var loadedDuringDrag by remember(state.sessionId) { mutableStateOf(false) }

    val shown = windowShownCount(extraLoaded, total)
    val start = windowStart(shown, total)
    val hasEarlier = start > 0
    val sentinelOffset = if (hasEarlier) 1 else 0
    val slice: List<ChatMessage> = if (start == 0) {
        state.messages
    } else {
        ArrayList<ChatMessage>(shown).apply {
            for (index in start until total) add(state.messages[index])
        }
    }

    val totalRef = rememberUpdatedState(total)
    val extraRef = rememberUpdatedState(extraLoaded)
    val baselineRef = rememberUpdatedState(foldBaseline)

    LaunchedEffect(total, state.sessionId) {
        if (total <= 0) return@LaunchedEffect
        val newestUser = state.messages.lastOrNull { it.role == Role.USER }?.id ?: Long.MIN_VALUE
        if (lastUserId == Long.MIN_VALUE) {
            lastUserId = newestUser
            foldBaseline = total
            return@LaunchedEffect
        }
        val sentNew = newestUser != Long.MIN_VALUE && newestUser > lastUserId
        lastUserId = newestUser
        val fold = shouldFoldWindow(
            extraLoaded = extraRef.value,
            appendedSinceFold = total - baselineRef.value,
            sentNewMessage = sentNew,
            followingBottom = controller.following,
        )
        if (fold) {
            extraLoaded = 0
            foldBaseline = total
            userScrolled = false
            loadedDuringDrag = false
        } else if (extraRef.value == 0) {
            foldBaseline = total
        }
    }

    var pendingAnchor by remember { mutableStateOf<WindowAnchor?>(null) }
    val sliceRef = rememberUpdatedState(slice)
    val hasEarlierRef = rememberUpdatedState(hasEarlier)
    val pendingRef = rememberUpdatedState(pendingAnchor)
    val loadEarlier: () -> Unit = {
        if (hasEarlierRef.value && pendingRef.value == null) {
            val id = sliceRef.value.firstOrNull()?.id
            if (id != null) {
                pendingAnchor = WindowAnchor(id, 0)
                extraLoaded = (extraLoaded + MessageWindowSize)
                    .coerceAtMost((totalRef.value - MessageWindowSize).coerceAtLeast(0))
                foldBaseline = totalRef.value
            }
        }
    }

    var anchoredSession by remember { mutableStateOf<String?>(null) }
    var knownCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.sessionId, total, state.loaded) {
        val session = state.sessionId ?: return@LaunchedEffect
        if (!state.loaded || total == 0) return@LaunchedEffect
        if (anchoredSession != session) {
            anchoredSession = session
            knownCount = total
            withFrameNanos { }
            controller.jumpToBottom(animate = false)
            return@LaunchedEffect
        }
        val grew = total > knownCount
        knownCount = total
        if (grew && controller.following) {
            withFrameNanos { }
            controller.jumpToBottom(animate = scrollMotionEnabled())
        }
    }

    val dragging by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragging) {
        if (dragging) {
            userScrolled = true
            loadedDuringDrag = false
        }
    }
    LaunchedEffect(listState, state.sessionId) {
        snapshotFlow {
            val info = listState.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull()
            if (first == null || first.index != 0 || first.offset < 0) return@snapshotFlow false
            hasEarlierRef.value && userScrolled && !loadedDuringDrag
        }
            .distinctUntilChanged()
            .collect { ready ->
                if (ready) {
                    loadEarlier()
                    loadedDuringDrag = true
                }
            }
    }
    LaunchedEffect(listState, state.sessionId) {
        snapshotFlow {
            val first = listState.layoutInfo.visibleItemsInfo.firstOrNull()
            (first?.index ?: 0) > 0
        }
            .distinctUntilChanged()
            .collect { away -> if (away) loadedDuringDrag = false }
    }

    LaunchedEffect(pendingAnchor, start) {
        val anchor = pendingAnchor ?: return@LaunchedEffect
        val index = slice.indexOfFirst { it.id == anchor.messageId }
        if (index < 0) {
            pendingAnchor = null
            return@LaunchedEffect
        }
        withFrameNanos { }
        withFrameNanos { }
        listState.scrollToItem(index + sentinelOffset, anchor.offset)
        pendingAnchor = null
    }

    ChatScrollFollowEffect(controller = controller, streaming = state.streaming)

    val viewportHeight by remember { derivedStateOf { listState.layoutInfo.viewportSize.height } }
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(viewportHeight, imeVisible) {
        controller.anchorToBottom()
    }

    fun onVersionSelected(messageId: Long, siblingId: Long, anchorTop: Float) {
        if (state.streaming) return
        controller.disengage()
        switcherTops.remove(siblingId)
        versionAnchor = VersionAnchor(siblingId, anchorTop)
        onSelectVersion(messageId, siblingId)
    }

    fun onSwitcherPosition(messageId: Long, top: Float) {
        switcherTops[messageId] = top
        if (versionAnchor?.targetId == messageId) {
            switcherTick += 1
        }
    }

    LaunchedEffect(versionAnchor) {
        if (versionAnchor != null) {
            kotlinx.coroutines.delay(800)
            if (versionAnchor != null) versionAnchor = null
        }
    }

    LaunchedEffect(versionAnchor, state.messages.size, switcherTick) {
        val anchor = versionAnchor ?: return@LaunchedEffect
        if (slice.none { it.id == anchor.targetId }) return@LaunchedEffect
        val newTop = switcherTops[anchor.targetId] ?: return@LaunchedEffect
        val delta = newTop - anchor.switcherTop
        if (abs(delta) > 0.5f) {
            listState.scrollBy(delta)
        }
        versionAnchor = null
    }

    var pendingJumpId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(scrollToMessageId, total) {
        val target = scrollToMessageId ?: return@LaunchedEffect
        val index = state.messages.indexOfFirst { it.id == target }
        if (index < 0) return@LaunchedEffect
        pendingJumpId = target
        extraLoaded = maxOf(extraLoaded, maxOf(0, total - index - MessageWindowSize))
        foldBaseline = total
    }

    LaunchedEffect(pendingJumpId, start, slice, sentinelOffset) {
        val target = pendingJumpId ?: return@LaunchedEffect
        val index = slice.indexOfFirst { it.id == target }
        if (index < 0) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        controller.jumpToItem(index + sentinelOffset, with(density) { RevealTopPadding.roundToPx() })
        pendingJumpId = null
        onScrollToMessageHandled()
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = ChatContentStart,
                end = ChatContentEnd,
                top = FirstMessageTop,
                bottom = ColumnBottom,
            ),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(ItemGap),
        ) {
            if (sentinelOffset == 1) {
                item(key = LoadEarlierKey, contentType = "load-earlier") {
                    LoadEarlierRow(remaining = start, onClick = loadEarlier)
                }
            }
            itemsIndexed(
                items = slice,
                key = { _, message -> message.id },
                contentType = { _, message -> message.role },
            ) { index, message ->
                val isLast = start + index == total - 1
                val streamingThis = state.streamingMessageId == message.id
                if (message.role == Role.USER) {
                    UserMessageItem(
                        message = message,
                        editRequested = editRequestId == message.id,
                        busy = state.streaming,
                        versions = state.versions[message.id],
                        versionDisabled = state.streaming,
                        onSelectVersion = { sibling, top -> onVersionSelected(message.id, sibling, top) },
                        onSwitcherPosition = { top -> onSwitcherPosition(message.id, top) },
                        onLongPress = { x, y -> onLongPressMessage(message, x, y) },
                        onCommitEdit = { text -> onEditMessage(message.id, text) },
                    )
                } else {
                    AssistantMessageItem(
                        message = message,
                        isLast = isLast,
                        streaming = streamingThis,
                        busy = state.streaming && !streamingThis,
                        versions = state.versions[message.id],
                        reading = state.reading,
                        onLongPress = { x, y -> onLongPressMessage(message, x, y) },
                        onCopy = onCopyText,
                        onReadAloud = onReadAloud,
                        onRegenerate = onRegenerate,
                        onContinue = onContinue,
                        onShare = { onShare(message) },
                        onOpenSources = onOpenSources,
                        onOpenCitation = onOpenCitation,
                        onSelectVersion = { sibling, top -> onVersionSelected(message.id, sibling, top) },
                        onSwitcherPosition = { top -> onSwitcherPosition(message.id, top) },
                        thinkingAutoFold = state.thinkingAutoFold,
                        selectable = selectionMessageId == message.id,
                    )
                }
            }
        }
        ScrollToBottomButton(
            visible = controller.showJumpToBottom,
            onClick = {
                scope.launch { controller.jumpToBottom(animate = scrollMotionEnabled()) }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = 7.dp),
        )
    }
}

private fun contentLength(message: ChatMessage): Int =
    message.fragments.sumOf { fragment ->
        when (fragment) {
            is com.opends.chat.core.Fragment.Response -> fragment.content.length
            is com.opends.chat.core.Fragment.Think -> fragment.content.length
            is com.opends.chat.core.Fragment.Search -> fragment.results.size
            is com.opends.chat.core.Fragment.ReadLink -> 1
            is com.opends.chat.core.Fragment.TemplateResponse -> fragment.content.length
            is com.opends.chat.core.Fragment.Tip -> 1
            is com.opends.chat.core.Fragment.ContentRisk -> 1
            is com.opends.chat.core.Fragment.Request -> fragment.content.length
            is com.opends.chat.core.Fragment.PartialFileRead -> 1
            is com.opends.chat.core.Fragment.File -> 1
            is com.opends.chat.core.Fragment.ToolOpen -> 1
            is com.opends.chat.core.Fragment.ToolFind -> 1
        }
    }

@Composable
private fun LoadEarlierRow(remaining: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = com.opends.chat.design.theme.OdTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "上滑加载更早的消息（还有 $remaining 条）",
            fontSize = 12.sp,
            color = colors.labelTertiary,
        )
    }
}
