package app.nodeloc.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.nodeloc.data.DiscourseApi
import app.nodeloc.data.SessionRepo
import app.nodeloc.data.v1.ApiPoll
import app.nodeloc.ui.theme.LocalNodelocColors
import kotlinx.coroutines.launch

internal fun ApiPoll.showTotals(): Boolean = resultsVisible && when (resultsVisibility?.ifBlank { null } ?: results) {
    "on_vote", "after_vote" -> voted || closed || options.any { it.chosen }
    "on_close", "after_close" -> closed
    "staff_only" -> false
    else -> true
}

@Composable
fun PollCard(poll: ApiPoll, onUpdate: (ApiPoll) -> Unit) {
    val nc = LocalNodelocColors.current
    val scope = rememberCoroutineScope()
    val me by SessionRepo.currentUser.collectAsState()
    val multiple = poll.multiple ?: (poll.type == "multiple")
    val max = if (multiple) poll.maxChoices ?: poll.max ?: poll.options.size else 1
    val old = poll.options.filter { it.chosen }.map { it.id }.toSet()
    var selected by remember(poll) { mutableStateOf(old) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val canVote = me != null && !poll.closed && (!poll.voted || (poll.canChangeVote ?: poll.allowChangeVote ?: true))
    Surface(shape = RoundedCornerShape(16.dp), color = nc.surfaceVariant, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text((if (multiple) "多选" else "单选") + (if (poll.closed) " · 已结束" else "") +
                (if (poll.public || poll.publicVoters == true) " · 投票公开" else ""), color = nc.onSurfaceVariant)
            poll.options.forEach { option ->
                val chosen = option.id in selected
                Surface(onClick = {
                    selected = when {
                        !multiple -> setOf(option.id)
                        chosen -> selected - option.id
                        selected.size < max -> selected + option.id
                        else -> selected
                    }
                }, enabled = canVote && !sending, shape = RoundedCornerShape(10.dp),
                    color = if (chosen) nc.secondaryContainer else nc.surface) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text((if (chosen) "✓  " else "") + option.text, Modifier.weight(1f), color = nc.onSurface)
                            if (poll.showTotals() && option.votes != null) Text("${option.votes} 票", color = nc.onSurfaceVariant)
                        }
                        if (poll.showTotals() && option.votes != null && (poll.voters ?: 0) > 0) {
                            val fraction by animateFloatAsState((option.votes.toFloat() / poll.voters!!).coerceIn(0f, 1f), label = "votes")
                            LinearProgressIndicator(progress = { fraction }, color = nc.primary, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                        }
                    }
                }
            }
            if (canVote) {
                Button(enabled = !sending && selected != old && selected.size in maxOf(1, poll.min ?: 1)..max, onClick = {
                    sending = true
                    error = null
                    scope.launch {
                        runCatching { DiscourseApi.votePoll(poll.id, selected) }
                            .onSuccess(onUpdate).onFailure { error = it.message ?: "投票失败" }
                        sending = false
                    }
                }) { Text(if (sending) "提交中…" else if (poll.voted) "修改投票" else "提交投票") }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
