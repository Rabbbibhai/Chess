package com.saucyfy.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saucyfy.app.PickViewModel
import com.saucyfy.app.data.Detail
import com.saucyfy.app.data.LibraryItem
import com.saucyfy.app.data.MediaType
import com.saucyfy.app.data.Status
import com.saucyfy.app.data.isSingle
import com.saucyfy.app.data.plural
import com.saucyfy.app.data.statusEnum
import com.saucyfy.app.data.toDetail

/** "Surprise me": choose movie / anime / manga and a rank window, get one random pick. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RandomSheet(
    pvm: PickViewModel,
    library: List<LibraryItem>,
    onOpen: (Detail) -> Unit,
    onQuickSave: (Detail, Status) -> Unit,
    onDismiss: () -> Unit
) {
    val st by pvm.state.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val presets: List<Pair<Int, Int>> = if (st.type == MediaType.MOVIE) {
        listOf(1 to 100, 100 to 250, 250 to 500, 500 to 1000)
    } else {
        listOf(1 to 100, 100 to 300, 300 to 1000, 1000 to 3000)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column {
                Text("\uD83C\uDFB2 Surprise me", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Pick what to watch or read from the top of the rating charts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(MediaType.MOVIE, MediaType.ANIME, MediaType.MANGA).forEach { t ->
                    FilterChip(selected = st.type == t, onClick = { pvm.setType(t) }, label = { Text(t.plural) })
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Rank range (1 = best rated)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { (a, b) ->
                        FilterChip(
                            selected = st.lo == a && st.hi == b,
                            onClick = { pvm.setRange(a, b) },
                            label = { Text("$a\u2013$b") }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RankField("From", st.lo, Modifier.weight(1f)) { pvm.setRange(it, st.hi) }
                    RankField("To", st.hi, Modifier.weight(1f)) { pvm.setRange(st.lo, it) }
                }
            }

            Button(
                onClick = { pvm.roll() },
                enabled = !st.busy,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(54.dp)
            ) {
                if (st.busy) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Text(if (st.pick == null) "Pick one for me" else "Pick another", fontWeight = FontWeight.SemiBold)
                }
            }
            st.status?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            st.message?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }

            st.pick?.let { p ->
                val r = p.item
                val d = r.toDetail()
                val current = library.firstOrNull { it.mediaType == r.type.key && it.externalId == r.externalId }?.statusEnum
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Box {
                                Poster(r.posterUrl, Modifier.width(104.dp).height(156.dp))
                                ScoreBadge(r.score, Modifier.align(Alignment.BottomStart).padding(5.dp))
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Pill("#${p.rank} by rating", MaterialTheme.colorScheme.primary)
                                Text(r.title, style = MaterialTheme.typography.titleLarge)
                                Text(
                                    listOf(r.type.label, r.year).filter { it.isNotBlank() }.joinToString(" \u2022 "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (r.overview.isNotBlank()) {
                                    Text(
                                        r.overview,
                                        maxLines = 5,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        if (r.type.isSingle) {
                            SingleActions(r.type, current, { onQuickSave(d, it) })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { pvm.roll() },
                                enabled = !st.busy,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("Pick again") }
                            Button(
                                onClick = { onOpen(d) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text(if (r.type.isSingle) "Details" else "Add / details") }
                        }
                    }
                }
            }

            Text(
                if (st.type == MediaType.MOVIE) {
                    "Movies: ranked by IMDb rating among the 1000 most popular films."
                } else {
                    "${st.type.plural}: ranked by the MyAnimeList rating chart."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RankField(label: String, value: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { s ->
            val digits = s.filter { it.isDigit() }.take(5)
            text = digits
            digits.toIntOrNull()?.let(onChange)
        },
        label = { Text(label) },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    )
}
