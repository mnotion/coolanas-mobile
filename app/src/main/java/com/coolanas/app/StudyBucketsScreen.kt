package com.coolanas.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.functions.functions
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

@Serializable
private data class CoolanasBucketItem(
    val id: String,
    @SerialName("owner_id") val ownerId: String = "",
    @SerialName("parent_id") val parentId: String? = null,
    val name: String,
    @SerialName("item_type") val itemType: String,
    @SerialName("folder_color") val folderColor: String? = null,
    val tag: String? = null,
    @SerialName("sort_order") val sortOrder: Int? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    val sizeBytes: Long? = null
)

private suspend fun invokeCoolanasFilesAction(action: String): JsonObject {
    val response = SupabaseClientProvider.client.functions.invoke(
        function = "coolanas-files-b2",
        body = buildJsonObject { put("action", JsonPrimitive(action)) },
        headers = Headers.build {
            append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        }
    )
    val payload = Json.parseToJsonElement(response.bodyAsText()).jsonObject
    val error = payload["error"]?.jsonPrimitive?.contentOrNull
    if (!error.isNullOrBlank()) throw IllegalStateException(error)
    return payload
}

@Composable
fun StudyBucketsScreen(userId: String) {
    var refreshVersion by remember(userId) { mutableIntStateOf(0) }
    var loading by remember(userId) { mutableStateOf(true) }
    var error by remember(userId) { mutableStateOf<String?>(null) }
    var buckets by remember(userId) { mutableStateOf<List<CoolanasBucketItem>>(emptyList()) }
    var ownedFiles by remember(userId) { mutableStateOf<List<CoolanasBucketItem>>(emptyList()) }
    var selectedBucket by remember(userId) { mutableStateOf<CoolanasBucketItem?>(null) }
    var folderStack by remember(userId) { mutableStateOf<List<CoolanasBucketItem>>(emptyList()) }
    var fileNotice by remember(userId) { mutableStateOf<String?>(null) }

    LaunchedEffect(userId, refreshVersion) {
        loading = true
        error = null
        fileNotice = null
        try {
            withContext(Dispatchers.IO) {
                invokeCoolanasFilesAction("ensure_structure")
            }
            val bucketPayload = withContext(Dispatchers.IO) {
                invokeCoolanasFilesAction("exhibitions_list")
            }
            val filePayload = withContext(Dispatchers.IO) {
                invokeCoolanasFilesAction("list")
            }

            val files = filePayload["items"]?.jsonArray
                ?.mapNotNull { runCatching { Json.decodeFromJsonElement<CoolanasBucketItem>(it) }.getOrNull() }
                .orEmpty()
                .filter { it.ownerId == userId }

            val ownedIds = files.asSequence().map { it.id }.toSet()
            val personalBuckets = bucketPayload["exhibitions"]?.jsonArray
                ?.mapNotNull { runCatching { Json.decodeFromJsonElement<CoolanasBucketItem>(it) }.getOrNull() }
                .orEmpty()
                .filter { it.ownerId == userId && it.id in ownedIds && it.itemType == "folder" }

            ownedFiles = files
            buckets = personalBuckets
            if (selectedBucket != null && personalBuckets.none { it.id == selectedBucket?.id }) {
                selectedBucket = null
                folderStack = emptyList()
            }
        } catch (exception: Exception) {
            error = exception.message?.takeIf { it.isNotBlank() }
                ?: "Your buckets could not be loaded. Check your connection and try again."
        } finally {
            loading = false
        }
    }

    val currentFolder = folderStack.lastOrNull() ?: selectedBucket
    val currentItems = currentFolder?.let { folder ->
        ownedFiles.filter { it.parentId == folder.id }
            .sortedWith(
                compareBy<CoolanasBucketItem> { if (it.itemType == "folder") 0 else 1 }
                    .thenBy { it.sortOrder ?: 0 }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
    }.orEmpty()

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Buckets",
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 26.sp,
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = selectedBucket?.name ?: "Your personal files",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.66f),
                    fontSize = 13.sp
                )
            }
            if (selectedBucket == null) {
                TextButton(onClick = { refreshVersion++ }, enabled = !loading) {
                    Text("Refresh")
                }
            } else {
                TextButton(
                    onClick = {
                        fileNotice = null
                        if (folderStack.isNotEmpty()) folderStack = folderStack.dropLast(1)
                        else selectedBucket = null
                    }
                ) {
                    Text("Back")
                }
            }
        }

        when {
            loading -> BucketMessageCard(
                title = "Loading your buckets",
                message = "Reading folders and files from your signed-in Coolanas account."
            )
            error != null -> BucketMessageCard(
                title = "Buckets unavailable",
                message = error.orEmpty(),
                actionLabel = "Try again",
                onAction = { refreshVersion++ }
            )
            selectedBucket == null -> {
                Text(
                    text = "${buckets.size} bucket${if (buckets.size == 1) "" else "s"}",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.62f),
                    fontSize = 12.sp
                )
                if (buckets.isEmpty()) {
                    BucketMessageCard(
                        title = "No buckets yet",
                        message = "Buckets created in your Coolanas account will appear here. Buckets shared by other users are not shown."
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        items(buckets, key = { it.id }) { bucket ->
                            BucketEntryCard(
                                title = bucket.name,
                                subtitle = formatBucketSize(bucket.sizeBytes ?: 0L),
                                folder = true,
                                onClick = {
                                    selectedBucket = bucket
                                    folderStack = emptyList()
                                    fileNotice = null
                                }
                            )
                        }
                    }
                }
            }
            else -> {
                Text(
                    text = buildString {
                        append(selectedBucket?.name.orEmpty())
                        folderStack.forEach { append("  /  ").append(it.name) }
                    },
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.64f),
                    fontSize = 12.sp
                )
                if (currentItems.isEmpty()) {
                    BucketMessageCard(
                        title = "This folder is empty",
                        message = "Files and subfolders belonging to this bucket will appear here."
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        items(currentItems, key = { it.id }) { item ->
                            BucketEntryCard(
                                title = item.name,
                                subtitle = if (item.itemType == "folder") "Folder" else "File",
                                folder = item.itemType == "folder",
                                onClick = {
                                    if (item.itemType == "folder") {
                                        folderStack = folderStack + item
                                        fileNotice = null
                                    } else {
                                        fileNotice = "File preview and download will be added in a later mobile update."
                                    }
                                }
                            )
                        }
                    }
                }
                fileNotice?.let { notice ->
                    Text(
                        text = notice,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun BucketEntryCard(
    title: String,
    subtitle: String,
    folder: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(19.dp)
    Surface(
        modifier = Modifier.fillMaxWidth()
            .coolanasGlassClickable(shape = shape, onClick = onClick),
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.30f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = RoundedCornerShape(13.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (folder) "▤" else "•",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = if (folder) 21.sp else 27.sp
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 14.sp,
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                )
            }
            Text(
                text = "›",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 23.sp
            )
        }
    }
}

@Composable
private fun BucketMessageCard(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(21.dp)
    Surface(
        modifier = Modifier.fillMaxWidth().coolanasLiquidGlass(
            shape = shape,
            opacityMultiplier = 0.88f
        ),
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(21.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

private fun formatBucketSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    if (bytes < 1024L * 1024L) return String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0)
    if (bytes < 1024L * 1024L * 1024L) return String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
    return String.format(Locale.getDefault(), "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}
