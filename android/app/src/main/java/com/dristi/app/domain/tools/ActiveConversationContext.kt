package com.dristi.app.domain.tools

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * Carries the active conversation ID through coroutine execution so tools can scope
 * reads (e.g. `chat_internals`) and attribute created items to the originating chat
 * without global mutable state.
 */
class ActiveConversationElement(
    val conversationId: String?,
) : AbstractCoroutineContextElement(ActiveConversationElement) {
    companion object Key : CoroutineContext.Key<ActiveConversationElement>
}

suspend fun currentConversationId(): String? =
    coroutineContext[ActiveConversationElement]?.conversationId?.takeIf { it.isNotBlank() }
