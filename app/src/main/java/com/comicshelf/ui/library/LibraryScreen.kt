package com.comicshelf.ui.library

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.comicshelf.data.local.ComicBookEntity
import com.comicshelf.data.local.ComicFormat
import com.comicshelf.data.local.ReaderDao
import com.comicshelf.data.local.ReadingDirection
import com.comicshelf.data.parser.CoverCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.collections.emptyList

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    dao: ReaderDao,
    onOpenComic: (ComicBookEntity) -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allComics by dao.observeAllComics().collectAsState(initial = emptyList())
    val continueReading by dao.observeContinueReading().collectAsState(initial = emptyList())

    fun importUri(uri: Uri, name: String) {
        val format = when (name.substringAfterLast('.', "").lowercase()) {
            "cbz", "zip" -> ComicFormat.CBZ
            "cbr", "rar" -> ComicFormat.CBR
            "pdf" -> ComicFormat.PDF
            else -> return
        }
        scope.launch(Dispatchers.IO) {
            dao.insertComic(
                ComicBookEntity(
                    uri = uri.toString(),
                    title = name.substringBeforeLast('.'),
                    format = format
                )
            )
            CoverCache.extractIfMissing(context, uri.toString(), format)
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        treeUri ?: return@rememberLauncherForActivityResult
        context.contentResolver.takePersistableUriPermission(
            treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
        scope.launch(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@launch
            root.listFiles().forEach { doc ->
                val name = doc.name ?: return@forEach
                if (doc.isFile) importUri(doc.uri, name)
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { fileUri ->
        fileUri ?: return@rememberLauncherForActivityResult
        context.contentResolver.takePersistableUriPermission(
            fileUri, Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
        val doc = DocumentFile.fromSingleUri(context, fileUri)
        doc?.name?.let { importUri(fileUri, it) }
    }

    Scaffold(
        containerColor = Color(0xFF0B0F19),
        contentColor = Color.White,
        topBar = {
            TopAppBar(
                title = { Text("Comic Shelf") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0B0F19),
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                actions = {
                    IconButton(onClick = { folderPicker.launch(null) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "Add Folder")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    filePicker.launch(
                        arrayOf(
                            "application/pdf",
                            "application/zip",
                            "application/x-rar-compressed",
                            "*/*"
                        )
                    )
                },
                containerColor = Color(0xFFF59E0B),
                contentColor = Color(0xFF0B0F19)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Open File")
            }
        }
    ) { padding ->
        // Background starts right below the TopAppBar and fills the rest of the screen
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                //.background(Color(0xFF0B0F19))
        ) {
            Image(
              //  painter = painterResource(com.comicshelf.R.drawable.background_img),
                painter = painterResource(com.comicshelf.R.drawable.bg_img),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                  //  .graphicsLayer { alpha = 0.24f }
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xB30B0F19),
                                Color(0x880B0F19),
                                Color(0xD90B0F19)
                            )
                        )
                    )
            )

            if (allComics.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No comics yet", style = MaterialTheme.typography.titleLarge, color = Color.White)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Select a folder or open a CBZ, CBR, or PDF file.",
                            color = Color(0xFFCBD5E1)
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = { folderPicker.launch(null) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFF59E0B),
                                contentColor = Color(0xFF0B0F19)
                            )
                        ) {
                            Text("Select Comics Folder")
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (continueReading.isNotEmpty()) {
                        Text(
                            "Continue Reading",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(continueReading, key = { it.uri }) { comic ->
                                ComicCard(comic, Modifier.width(140.dp)) { onOpenComic(comic) }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    Text(
                        "All Comics (${allComics.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 140.dp),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(allComics, key = { it.uri }) { comic ->
                            ComicCard(comic, Modifier.fillMaxWidth()) { onOpenComic(comic) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComicCard(
    comic: ComicBookEntity,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val initialState = remember(comic.uri) {
        if (CoverCache.isLocked(comic.uri)) {
            CoverCache.CoverResult.PasswordProtected
        } else {
            CoverCache.CoverResult.Unavailable
        }
    }

    val coverState by produceState(
        initialValue = initialState,
        key1 = comic.uri,
        key2 = comic.format
    ) {
        if (CoverCache.isLocked(comic.uri)) {
            value = CoverCache.CoverResult.PasswordProtected
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            CoverCache.extractResult(context, comic.uri, comic.format)
        }
    }

    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF131B2E).copy(alpha = 0.88f),
            contentColor = Color.White
        )
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(MaterialTheme.shapes.small)
                    .background(Color(0xFF0B0F19))
            ) {
                when (val state = coverState) {
                    is CoverCache.CoverResult.Ready -> {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(state.file)
                                .crossfade(true)
                                .build(),
                            contentDescription = comic.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    CoverCache.CoverResult.PasswordProtected -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Password protected",
                                tint = Color(0xFFF59E0B)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Locked PDF",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFE2E8F0)
                            )
                        }
                    }

                    CoverCache.CoverResult.Unavailable -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = comic.format.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFF94A3B8)
                            )
                        }
                    }
                }

                AssistChip(
                    onClick = onClick,
                    label = { Text(comic.format.name) },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = comic.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            val progressText = if (comic.totalPages > 0) {
                "Page ${comic.currentPage + 1} / ${comic.totalPages}"
            } else {
                "Not started"
            }
            Text(
                text = progressText,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFCBD5E1)
            )
        }
    }
}

@Preview(showBackground = true, showSystemUi = true, name = "Library - Populated")
@Composable
private fun LibraryScreenPreview() {
    val sampleComics = listOf(
        ComicBookEntity(
            uri = "content://comic/1",
            title = "The Last Horizon Vol. 3",
            format = ComicFormat.CBZ,
            currentPage = 77,
            totalPages = 122,
            direction = ReadingDirection.RTL
        ),
        ComicBookEntity(
            uri = "content://comic/2",
            title = "Neon Aegis #1",
            format = ComicFormat.PDF,
            currentPage = 0,
            totalPages = 32,
            direction = ReadingDirection.LTR
        ),
        ComicBookEntity(
            uri = "content://comic/3",
            title = "Iron & Rust",
            format = ComicFormat.CBR,
            currentPage = 11,
            totalPages = 145,
            direction = ReadingDirection.VERTICAL
        )
    )

    MaterialTheme {
        LibraryScreen (
            dao = listOf(
                ComicBookEntity(
                    uri = "content://comic/1",
                    title = "The Last Horizon Vol. 3",
                    format = ComicFormat.CBZ,
                    currentPage = 77,
                    totalPages = 122,
                    direction = ReadingDirection.RTL
                )) as ReaderDao,
            onOpenComic = {},
            onOpenSettings = {}
        )
    }
}

@Preview(showBackground = true, showSystemUi = true, name = "Library - Empty")
@Composable
private fun LibraryScreenEmptyPreview() {
    MaterialTheme {
        LibraryScreen (
            dao = listOf(
                ComicBookEntity(
                    uri = "content://comic/1",
                    title = "The Last Horizon Vol. 3",
                    format = ComicFormat.CBZ,
                    currentPage = 77,
                    totalPages = 122,
                    direction = ReadingDirection.RTL
                )) as ReaderDao,
            onOpenComic = {},
            onOpenSettings = {}
        )
    }
}