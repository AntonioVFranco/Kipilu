package dev.engnotes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun Notebook.title() = name ?: stringResource(R.string.book_default, id)

internal class Picker {
    var open by mutableStateOf(false)
    var editing by mutableStateOf<Notebook?>(null)
    var options by mutableStateOf<Long?>(null)

    fun close() {
        open = false
        editing = null
        options = null
    }

    fun back() {
        when {
            editing != null -> editing = null
            options != null -> options = null
            else -> close()
        }
    }
}

@Composable
internal fun BookButton(app: NotesApp, picker: Picker, modifier: Modifier) {
    val focus = LocalFocusManager.current
    val label = app.current.title()
    Surface(
        modifier.heightIn(min = 48.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large
    ) {
        fun toggle() {
            focus.clearFocus()
            if (picker.open) picker.close() else picker.open = true
        }
        Box(Modifier.testTag("notebooks").fillMaxWidth().heightIn(min = 48.dp)
            .semantics {
                if (picker.open) collapse { toggle(); true }
                else expand { toggle(); true }
            }
            .onPreviewKeyEvent {
                if (picker.open && it.key == Key.Escape && it.type == KeyEventType.KeyUp) {
                    picker.close()
                    true
                } else false
            }
            .clickable(role = Role.Button, onClick = ::toggle), contentAlignment = Alignment.Center) {
            // Reserve identical space at both ends so the glyph never shifts the title.
            Text(label, Modifier.fillMaxWidth().padding(horizontal = 30.dp),
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall)
            Icon(painterResource(R.drawable.collapse), null,
                Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).size(16.dp)
                    .graphicsLayer { rotationZ = if (picker.open) 180f else 0f })
        }
    }
}

@Composable
internal fun BookBar(app: NotesApp, picker: Picker) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BookButton(app, picker, Modifier.weight(1f))
        val other = app.undoBook?.takeIf { it.id != app.active }
        if (other != null) {
            val title = other.title()
            val label = stringResource(R.string.restore_book, title)
            TextButton({ if (app.undoBook == other) app.undo() },
                Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = label }) {
                Icon(painterResource(R.drawable.undo), null, Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// Inline dropdown: a service window has no Activity token for a dialog or popup.
// It occupies the editor's space and keeps the same focusable window and bounds.
@Composable
internal fun BookBody(app: NotesApp, picker: Picker, fallback: (() -> Unit)? = null) {
    if (!picker.open) {
        Editor(app, fallback)
        return
    }
    if (fallback == null) BackHandler { picker.back() }
    val visit = app.visit
    Surface(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top).onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyUp && (it.key == Key.Escape || it.key == Key.Back)) {
            picker.back()
            true
        } else false
    }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        val editing = picker.editing
        if (editing == null) {
            Column {
                val state = rememberLazyListState(
                    initialFirstVisibleItemIndex = app.books.indexOf(app.current)
                )
                LazyColumn(Modifier.weight(1f, fill = false).testTag("book-list"), state = state) {
                    items(app.books, key = { it.id }) { book ->
                        val title = book.title()
                        val selected = app.active == book.id
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).heightIn(min = 48.dp).testTag("book-${book.id}")
                                .selectable(selected, role = Role.RadioButton) {
                                    if (picker.open && app.visit == visit) app.selectBook(book.id)
                                    picker.close()
                                }.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (selected) Icon(painterResource(R.drawable.check), null,
                                    tint = MaterialTheme.colorScheme.primary)
                            }
                            if (picker.options == book.id) {
                                TextButton({
                                    picker.options = null
                                    picker.editing = book
                                }, Modifier.heightIn(min = 48.dp).widthIn(max = 156.dp)) {
                                    Text(stringResource(R.string.rename))
                                }
                            } else {
                                IconButton({ picker.options = book.id },
                                    Modifier.size(48.dp).testTag("options-${book.id}")) {
                                    Icon(painterResource(R.drawable.more),
                                        stringResource(R.string.book_actions, title))
                                }
                            }
                        }
                    }
                }
                HorizontalDivider()
                TextButton({
                    picker.editing = Notebook(app.nextId)
                    picker.options = null
                }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("add")) {
                    Icon(painterResource(R.drawable.add), null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.add_note))
                }
            }
        } else {
            val adding = editing.id == app.nextId
            val request = remember { FocusRequester() }
            var name by remember(editing) { mutableStateOf(editing.name.orEmpty()) }
            val enabled = adding || name.isNotBlank()
            fun save() {
                if (!enabled || picker.editing != editing || app.visit != visit) return
                if (adding) app.createBook(name) else app.renameBook(editing.id, name)
                picker.close()
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
                OutlinedTextField(name, { name = it },
                    Modifier.fillMaxWidth().focusRequester(request).testTag("book-name"),
                    label = { Text(stringResource(if (adding) R.string.book_name else R.string.rename),
                        maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    placeholder = { Text(editing.title()) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }))
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ picker.back() }, Modifier.weight(1f).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(6.dp)) {
                        Text(stringResource(R.string.cancel))
                    }
                    Button(::save, Modifier.weight(1f).heightIn(min = 48.dp).testTag("save-book"),
                        enabled = enabled, contentPadding = PaddingValues(6.dp)) {
                        Text(stringResource(if (adding) R.string.add_note else R.string.save_name))
                    }
                }
            }
            LaunchedEffect(request) { request.requestFocus() }
        }
    }
}
