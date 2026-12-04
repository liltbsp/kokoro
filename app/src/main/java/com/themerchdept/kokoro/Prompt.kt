package com.themerchdept.kokoro

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** Types into whatever KOKORO text prompt is open. */
private object PromptSink : KB.Sink {
    override fun type(s: String) { AppState.textPrompt?.let { if (it.text.length < 40) it.text += s } }
    override fun del() { AppState.textPrompt?.let { it.text = it.text.dropLast(1) } }
    override fun clear() { AppState.textPrompt?.text = "" }
    override fun enter() = AppState.promptDone()
    override val enterLabel: String get() = "DONE"
}

/** Showcase side: one slim themed bar — the label and what you've typed. Nothing else. */
@Composable
fun BoxScope.PromptBar() {
    val p = AppState.textPrompt ?: return
    val pal = LocalPal.current
    val tr = rememberInfiniteTransition(label = "caret")
    val caret by tr.animateFloat(1f, 0f, infiniteRepeatable(tween(530), RepeatMode.Reverse), label = "caretA")
    Box(Modifier.fillMaxSize().background(pal.field.copy(alpha = 0.55f)).tap("promptbg") { })
    Column(Modifier.align(Alignment.Center).widthIn(max = 640.u).fillMaxWidth(0.8f)) {
        Chip(p.title, pal.acc, 10f, head = true)
        Spacer(Modifier.height(8.u))
        Panel(Modifier.fillMaxWidth().height(64.u), fill = pal.surf, shape = Pill, stroke = 2.6f, shadow = 6f) {
            Row(Modifier.fillMaxSize().padding(horizontal = 24.u), verticalAlignment = Alignment.CenterVertically) {
                Tx(p.text.uppercase().ifEmpty { " " }, 26f, head = true, maxLines = 1)
                Box(Modifier.width(3.u).height(30.u).background(pal.acc.copy(alpha = caret)))
                Spacer(Modifier.weight(1f))
                Box(Modifier.tap("promptok") { AppState.promptDone() }) { Chip("DONE", pal.acc, 10f) }
            }
        }
    }
}

/** Menu-screen side: KOKOBOARD docked at the bottom, with a one-line echo above it. */
@Composable
fun BoxScope.PromptBoard() {
    val p = AppState.textPrompt ?: return
    val pal = LocalPal.current
    Dim()
    Column(Modifier.fillMaxSize().padding(top = 12.u), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Bottom) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.u, vertical = 6.u), verticalAlignment = Alignment.CenterVertically) {
            Chip(p.title, pal.surf, 9f)
            Spacer(Modifier.width(8.u))
            Tx(p.text.uppercase() + "_", 14f, pal.surf, head = true, maxLines = 1, modifier = Modifier.weight(1f))
            Box(Modifier.tap("promptx") { AppState.promptCancel() }) { Chip("CANCEL", pal.ink, 9f) }
        }
        KB.Embedded(PromptSink, focused = true, modifier = Modifier.fillMaxWidth().height(330.u))
    }
}
