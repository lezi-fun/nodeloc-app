package app.nodeloc.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.nodeloc.data.DiscourseApi
import app.nodeloc.data.SiteRepo
import app.nodeloc.data.model.CategoryDto
import app.nodeloc.ui.components.CategoryDot
import app.nodeloc.ui.components.CategoryPickerSheet
import app.nodeloc.ui.components.CookedText
import app.nodeloc.ui.components.EmojiPickerSheet
import app.nodeloc.ui.components.GifSearchSheet
import app.nodeloc.ui.components.MarkdownAction
import app.nodeloc.ui.components.MarkdownEditingActions
import app.nodeloc.ui.components.MarkdownPreview
import app.nodeloc.ui.components.MarkdownToolbar
import app.nodeloc.ui.theme.LocalNodelocColors
import kotlinx.coroutines.launch

/** 依照所选节点的发帖规则构建话题和标签。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateTopicScreen(onBack: () -> Unit, onCreated: (Long) -> Unit) {
    val nc = LocalNodelocColors.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var categories by remember { mutableStateOf<List<CategoryDto>>(emptyList()) }
    var selectedSlug by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedCategory = categories.find { it.slug == selectedSlug }
    var categoryMenuOpen by remember { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var submitting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var gifSheetOpen by remember { mutableStateOf(false) }
    var emojiSheetOpen by remember { mutableStateOf(false) }
    var previewMode by remember { mutableStateOf(false) }
    var previewHtml by remember { mutableStateOf("") }
    var uploading by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            uploading = true
            errorMsg = null
            runCatching { app.nodeloc.ui.components.uploadEditorFile(context, uri) }
                .onSuccess { url -> body = MarkdownEditingActions.insertAttachment(body, url) }
                .onFailure { errorMsg = it.message ?: "上传失败，请稍后再试" }
            uploading = false
        }
    }

    LaunchedEffect(Unit) {
        categories = SiteRepo.categories().values.sortedBy { it.position }
    }

    var tagText by rememberSaveable(selectedSlug) { mutableStateOf("") }
    var policy by remember(selectedCategory) { mutableStateOf<app.nodeloc.data.v1.ApiNodePosting?>(null) }
    var checking by remember(selectedCategory) { mutableStateOf(selectedCategory != null) }
    val contextForToast = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(selectedCategory) {
        val category = selectedCategory ?: return@LaunchedEffect
        policy = runCatching { DiscourseApi.posting(category.slug) }.getOrNull()
        checking = false
    }
    val tokens = if (policy?.tagsRestricted == true) tagText.split(',') else tagText.split(',', '，', ' ')
    val tags = tokens.map { it.trim() }.filter { it.isNotBlank() }.distinct()
    val validTags = tags.size >= (policy?.minTags ?: 0) &&
        (policy?.tagsRestricted != true || tags.all { it in policy!!.tagOptions })
    val canSubmit = !checking && !uploading && validTags && title.trim().length >= 3 && body.text.trim().length >= 3 && selectedCategory != null && !submitting

    fun submit() {
        val category = selectedCategory ?: return
        if (!canSubmit) return
        submitting = true
        errorMsg = null
        scope.launch {
            runCatching { DiscourseApi.createTopic(title.trim(), body.text.trim(), category.slug, tags) }
                .onSuccess { result ->
                    val id = result.topic?.id
                    if (result.held || id == null || id <= 0) {
                        android.widget.Toast.makeText(contextForToast,
                            if (result.held) "已提交，等待审核" else "已提交，请在个人主页查看",
                            android.widget.Toast.LENGTH_LONG).show()
                        onBack()
                    } else onCreated(id.toLong())
                }
                .onFailure { errorMsg = it.message ?: "发布失败，请稍后再试" }
            submitting = false
        }
    }

    Column(Modifier.fillMaxSize().background(nc.background)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).background(nc.headerBg).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = nc.onBackground)
            }
            Text(
                "创建话题",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                color = nc.onBackground,
                modifier = Modifier.weight(1f),
            )
            if (submitting) {
                CircularProgressIndicator(color = nc.primary, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(16.dp))
            } else {
                TextButton(onClick = ::submit, enabled = canSubmit) {
                    Text("发布", color = if (canSubmit) nc.primary else nc.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider(color = nc.outlineVariant)

        Surface(
            onClick = { categoryMenuOpen = true },
            shape = RoundedCornerShape(10.dp),
            color = nc.background,
            border = BorderStroke(1.dp, nc.outlineVariant),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                selectedCategory?.let { cat ->
                    CategoryDot(cat, size = 18.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    selectedCategory?.name ?: "选择节点…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (selectedCategory == null) nc.onSurfaceVariant else nc.onBackground,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Filled.ArrowDropDown, null, tint = nc.onSurfaceVariant)
            }
        }
        if (categoryMenuOpen) {
            CategoryPickerSheet(
                categories = categories,
                onDismiss = { categoryMenuOpen = false },
                onPick = { cat -> selectedSlug = cat.slug; categoryMenuOpen = false },
            )
        }

        if (selectedCategory != null) {
            val options = policy?.tagOptions.orEmpty().distinct()
            if (policy?.tagsRestricted == true && options.isNotEmpty()) {
                Text("已选择 ${tags.size} 个标签，至少需要 ${policy?.minTags ?: 0} 个",
                    style = MaterialTheme.typography.labelMedium, color = nc.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(options, key = { it }) { name ->
                        val selected = name in tags
                        FilterChip(selected = selected, onClick = {
                            tagText = (if (selected) tags - name else tags + name).joinToString(",")
                        }, label = { Text(name) })
                    }
                }
            } else OutlinedTextField(
                value = tagText, onValueChange = { tagText = it }, singleLine = true,
                label = { Text(if (checking) "正在加载标签规则…" else "标签 · 用空格分隔") },
                supportingText = {
                    val rule = policy
                    Text(when {
                        rule?.tagsRestricted == true -> "此节点没有可选标签"
                        (rule?.minTags ?: 0) > 0 -> "至少选择 ${rule?.minTags} 个标签"
                        else -> "可选填"
                    }, maxLines = 2)
                },
                isError = !validTags && tags.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            )
        }

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            placeholder = { Text("输入标题，或在此处粘贴链接", color = nc.onSurfaceVariant) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = nc.outlineVariant,
                focusedBorderColor = nc.primary,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
        )

        MarkdownToolbar(
            onAction = { action ->
                when (action) {
                    MarkdownAction.Gif -> if (app.nodeloc.data.GifSearch.configured) gifSheetOpen = true else filePicker.launch("image/gif")
                    MarkdownAction.Emoji -> emojiSheetOpen = true
                    MarkdownAction.Attachment -> filePicker.launch("*/*")
                    MarkdownAction.TogglePreview -> {
                        // 预览在本地渲染:官网 composer 也是客户端渲染,服务端没有预览端点
                        previewHtml = if (previewMode) "" else MarkdownPreview.toHtml(body.text)
                        previewMode = !previewMode
                        errorMsg = null
                    }
                    else -> body = MarkdownEditingActions.apply(action, body)
                }
            },
            previewMode = previewMode,
        )

        errorMsg?.let { msg ->
            Text(
                msg,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        if (previewMode) {
            CookedText(previewHtml, Modifier.fillMaxSize().padding(16.dp))
        } else OutlinedTextField(
            value = body,
            onValueChange = { body = it },
            placeholder = {
                Text(
                    if (selectedCategory == null) "先选择一个节点，然后在此处输入。" else "在此处输入。使用 Markdown 排版。",
                    color = nc.onSurfaceVariant,
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                focusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
        )
    }

    if (gifSheetOpen) {
        GifSearchSheet(
            onDismiss = { gifSheetOpen = false },
            onPick = { gif ->
                body = MarkdownEditingActions.insertGif(body, gif)
                gifSheetOpen = false
            },
        )
    }
    if (emojiSheetOpen) {
        EmojiPickerSheet(
            onDismiss = { emojiSheetOpen = false },
            onPick = { emoji ->
                body = MarkdownEditingActions.insertEmoji(body, emoji)
                emojiSheetOpen = false
            },
        )
    }
}
