package com.socaline.app.ui.settings

import android.content.ClipData
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.socaline.app.R
import com.socaline.app.core.locale.LocaleHelper
import com.socaline.app.core.logging.AppLogger
import com.socaline.app.core.logging.LogLevel
import com.socaline.app.core.soundcloud.models.AudioQuality
import com.socaline.app.core.soundcloud.models.SearchTab
import com.socaline.app.core.storage.MediaStorageHelper
import com.socaline.app.core.storage.SettingsRepository
import java.io.File
import java.util.Collections
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Корень настроек: список категорий с иконками (как в системных настройках). */
private data class SettingsCategory(val id: String, val titleRes: Int, val icon: ImageVector)

private val CATEGORIES = listOf(
    SettingsCategory("sound", R.string.settings_audio_title, Icons.Default.GraphicEq),
    SettingsCategory("network", R.string.settings_network_title, Icons.Default.Wifi),
    SettingsCategory("search", R.string.settings_search_title, Icons.Default.Search),
    SettingsCategory("texts", R.string.settings_texts_title, Icons.Default.Lyrics),
    SettingsCategory("downloads", R.string.settings_download_path_title, Icons.Default.Download),
    SettingsCategory("interface", R.string.settings_interface_title, Icons.Default.Palette),
    SettingsCategory("language", R.string.settings_language_title, Icons.Default.Translate),
    SettingsCategory("logs", R.string.settings_logs_title, Icons.Default.Description),
)

@Composable
fun SettingsScreen(
    onBackClick: () -> Unit,
    onLanguageChanged: (String) -> Unit,
    onAudioSettingsChanged: () -> Unit,
    onFontScaleChanged: (Float) -> Unit,
    onUiSettingsChanged: () -> Unit
) {
    val context = LocalContext.current
    val settings = remember { SettingsRepository(context) }
    val scheme = MaterialTheme.colorScheme

    var audioQuality by rememberDeferred(settings.audioQuality) { settings.audioQuality = it }
    var audioBufferMs by rememberDeferred(settings.audioBufferMs) {
        settings.audioBufferMs = it
        onAudioSettingsChanged()
    }
    var audioFocus by rememberDeferred(settings.audioFocusEnabled) {
        settings.audioFocusEnabled = it
        onAudioSettingsChanged()
    }
    var handleNoisy by rememberDeferred(settings.handleAudioNoisy) {
        settings.handleAudioNoisy = it
        onAudioSettingsChanged()
    }
    var repeatMode by rememberDeferred(settings.repeatMode) {
        settings.repeatMode = it
        onAudioSettingsChanged()
    }
    var shuffle by rememberDeferred(settings.shuffleEnabled) {
        settings.shuffleEnabled = it
        onAudioSettingsChanged()
    }
    var imageQuality by rememberDeferred(settings.imageQuality) {
        settings.imageQuality = it
        onUiSettingsChanged()
    }
    var fontScale by rememberDeferred(settings.fontScale) { settings.fontScale = it }

    var keyCacheHours by rememberDeferred(settings.keyCacheHours) { settings.keyCacheHours = it }
    var defaultSearchTab by rememberDeferred(settings.defaultSearchTab) { settings.defaultSearchTab = it }
    var autoPlayRelated by rememberDeferred(settings.autoPlayRelated) { settings.autoPlayRelated = it }
    var drmSkipSec by rememberDeferred(settings.drmSkipDelaySeconds) { settings.drmSkipDelaySeconds = it }

    var countdownSec by rememberDeferred(settings.countdownThresholdSec) { settings.countdownThresholdSec = it }
    var cacheRetentionDays by rememberDeferred(settings.lyricsCacheRetentionDays) { settings.lyricsCacheRetentionDays = it }
    var providerOrder by rememberDeferred(settings.lyricsProviderOrder) { settings.lyricsProviderOrder = it }
    var providerEnabled by rememberDeferred(settings.lyricsProviderEnabled) { settings.lyricsProviderEnabled = it }

    var downloadPath by rememberDeferred(settings.downloadPath) { settings.downloadPath = it }
    var showPathDialog by remember { mutableStateOf(false) }

    var logLevel by rememberDeferred(settings.logLevel) { AppLogger.setLevel(context, LogLevel.from(it)) }

    val languages = remember { LocaleHelper.availableLanguages(context) }
    var selectedLanguage by remember { mutableStateOf(settings.appLanguage) }
    val systemLanguageName = remember {
        val tag = LocaleHelper.resolveLanguageTag(context, LocaleHelper.LANGUAGE_SYSTEM)
        languages.firstOrNull { it.tag == tag }?.displayName ?: tag
    }

    val orderedProviders = remember(providerOrder) {
        providerOrder.split(",").map { it.trim() }.filter { it in SettingsRepository.PROVIDER_IDS }
    }
    val enabledProviders = remember(providerEnabled) {
        providerEnabled.split(",").map { it.trim() }.toSet()
    }

    // Диалог правки папки загрузки: путь проверяется по тем же правилам, что и в репозитории.
    if (showPathDialog) {
        var pathInput by remember { mutableStateOf(downloadPath) }
        val inputValid = remember(pathInput) { MediaStorageHelper.isAllowedDownloadPath(context, pathInput) }
        AlertDialog(
            onDismissRequest = { showPathDialog = false },
            title = { Text(stringResource(R.string.settings_download_path_title)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = pathInput,
                        onValueChange = { pathInput = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.settings_download_hint)) },
                        supportingText = if (!inputValid) {
                            { Text(stringResource(R.string.settings_download_invalid), color = scheme.error) }
                        } else {
                            null
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = inputValid,
                    onClick = {
                        downloadPath = pathInput.trim()
                        showPathDialog = false
                    }
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showPathDialog = false }) {
                    Text(stringResource(R.string.search_cancel))
                }
            }
        )
    }

    var selectedCategory by remember { mutableStateOf<String?>(null) }
    val category = CATEGORIES.firstOrNull { it.id == selectedCategory }

    // Внутри категории Back сначала возвращает к корню настроек.
    BackHandler(enabled = selectedCategory != null) { selectedCategory = null }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { if (selectedCategory != null) selectedCategory = null else onBackClick() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = scheme.onSurface)
            }
            Text(
                text = stringResource(category?.titleRes ?: R.string.nav_settings),
                color = scheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 8.dp)
            )
        }

        if (category == null) {
            // Корень: список категорий с иконками.
            LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                items(CATEGORIES.size, key = { CATEGORIES[it].id }) { index ->
                    val cat = CATEGORIES[index]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedCategory = cat.id }
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .background(scheme.primaryContainer, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                cat.icon,
                                contentDescription = null,
                                tint = scheme.onPrimaryContainer,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = stringResource(cat.titleRes),
                            color = scheme.onSurface,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant
                        )
                    }
                }
                item { Spacer(modifier = Modifier.height(180.dp)) }
            }
        } else {
            // Подэкран категории: настройки принадлежат только этому пункту.
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (category.id) {
                    "sound" -> item(key = "body") {
                        SettingsCard {
                            AudioQuality.values().forEach { quality ->
                                RadioOption(
                                    label = stringResource(quality.titleRes),
                                    subtitle = stringResource(quality.descriptionRes),
                                    selected = audioQuality == quality,
                                    onClick = { audioQuality = quality }
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            SwitchOption(
                                label = stringResource(R.string.settings_audio_focus),
                                subtitle = stringResource(R.string.settings_audio_focus_desc),
                                checked = audioFocus,
                                onCheckedChange = { audioFocus = it }
                            )
                            SwitchOption(
                                label = stringResource(R.string.settings_noisy),
                                subtitle = stringResource(R.string.settings_noisy_desc),
                                checked = handleNoisy,
                                onCheckedChange = { handleNoisy = it }
                            )
                            Text(
                                text = stringResource(R.string.settings_repeat),
                                color = scheme.onSurface,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                            listOf(
                                SettingsRepository.REPEAT_OFF to R.string.settings_repeat_off,
                                SettingsRepository.REPEAT_ONE to R.string.settings_repeat_one,
                                SettingsRepository.REPEAT_ALL to R.string.settings_repeat_all
                            ).forEach { (mode, labelRes) ->
                                RadioOption(
                                    label = stringResource(labelRes),
                                    subtitle = null,
                                    selected = repeatMode == mode,
                                    onClick = { repeatMode = mode }
                                )
                            }
                            SwitchOption(
                                label = stringResource(R.string.settings_shuffle),
                                subtitle = null,
                                checked = shuffle,
                                onCheckedChange = { shuffle = it }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            SectionHeader(stringResource(R.string.settings_drm_skip_title))
                            SectionDescription(stringResource(R.string.settings_drm_skip_desc))
                            Text(
                                text = if (drmSkipSec == 0) {
                                    stringResource(R.string.settings_drm_skip_off)
                                } else {
                                    stringResource(R.string.settings_drm_skip_value, drmSkipSec)
                                },
                                color = scheme.primary,
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = drmSkipSec.toFloat(),
                                onValueChange = { drmSkipSec = it.toInt() },
                                valueRange = 0f..10f,
                                steps = 9
                            )
                        }
                    }

                    "network" -> item(key = "body") {
                        SettingsCard {
                            Text(
                                text = stringResource(R.string.settings_buffer_title),
                                color = scheme.onSurface,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.settings_buffer_value, audioBufferMs),
                                color = scheme.primary,
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = audioBufferMs.toFloat(),
                                onValueChange = {
                                    audioBufferMs = (250 + (((it.toInt() - 250) / 250) * 250)).coerceIn(250, 5000)
                                },
                                valueRange = 250f..5000f,
                                steps = 18
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.settings_key_cache_title),
                                color = scheme.onSurface,
                                style = MaterialTheme.typography.titleSmall
                            )
                            SectionDescription(stringResource(R.string.settings_key_cache_desc))
                            SettingsRepository.KEY_CACHE_OPTIONS.forEach { hours ->
                                val labelRes = when (hours) {
                                    1 -> R.string.key_cache_1h
                                    6 -> R.string.key_cache_6h
                                    24 -> R.string.key_cache_24h
                                    else -> R.string.key_cache_7d
                                }
                                RadioOption(
                                    label = stringResource(labelRes),
                                    subtitle = null,
                                    selected = keyCacheHours == hours,
                                    onClick = { keyCacheHours = hours }
                                )
                            }
                        }
                    }

                    "search" -> item(key = "body") {
                        SettingsCard {
                            SectionHeader(stringResource(R.string.settings_default_tab_title))
                            SectionDescription(stringResource(R.string.settings_default_tab_desc))
                            SearchTab.values().forEach { tab ->
                                RadioOption(
                                    label = stringResource(tab.titleRes),
                                    subtitle = null,
                                    selected = defaultSearchTab == tab,
                                    onClick = { defaultSearchTab = tab }
                                )
                            }
                            SwitchOption(
                                label = stringResource(R.string.settings_autoplay_related),
                                subtitle = null,
                                checked = autoPlayRelated,
                                onCheckedChange = { autoPlayRelated = it }
                            )
                        }
                    }

                    "texts" -> item(key = "body") {
                        SettingsCard {
                            SectionHeader(stringResource(R.string.settings_countdown_title))
                            SectionDescription(stringResource(R.string.settings_countdown_desc, countdownSec))
                            Slider(
                                value = countdownSec.toFloat(),
                                onValueChange = { countdownSec = it.toInt() },
                                valueRange = 2f..10f,
                                steps = 7
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            SectionHeader(stringResource(R.string.settings_cache_title))
                            SectionDescription(stringResource(R.string.settings_cache_desc))
                            listOf(
                                7 to stringResource(R.string.cache_7_days),
                                30 to stringResource(R.string.cache_30_days),
                                -1 to stringResource(R.string.cache_forever)
                            ).forEach { (days, label) ->
                                RadioOption(
                                    label = label,
                                    subtitle = null,
                                    selected = cacheRetentionDays == days,
                                    onClick = { cacheRetentionDays = days }
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            // Источники текстов: включение галочкой и приоритет стрелками вверх/вниз.
                            SectionHeader(stringResource(R.string.settings_providers_title))
                            SectionDescription(stringResource(R.string.settings_providers_desc))
                            orderedProviders.forEachIndexed { index, id ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = id in enabledProviders,
                                        onCheckedChange = {
                                            val next = enabledProviders.toMutableSet()
                                            if (it) next.add(id) else if (next.size > 1) next.remove(id)
                                            providerEnabled = SettingsRepository.PROVIDER_IDS.filter { p -> p in next }.joinToString(",")
                                        }
                                    )
                                    Text(
                                        text = stringResource(providerNameRes(id)),
                                        color = scheme.onSurface,
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
                                    )
                                    IconButton(onClick = {
                                        if (index > 0) {
                                            val next = orderedProviders.toMutableList()
                                            Collections.swap(next, index, index - 1)
                                            providerOrder = next.joinToString(",")
                                        }
                                    }) {
                                        Icon(
                                            Icons.Default.KeyboardArrowUp,
                                            contentDescription = stringResource(R.string.provider_up),
                                            tint = scheme.primary
                                        )
                                    }
                                    IconButton(onClick = {
                                        if (index < orderedProviders.lastIndex) {
                                            val next = orderedProviders.toMutableList()
                                            Collections.swap(next, index, index + 1)
                                            providerOrder = next.joinToString(",")
                                        }
                                    }) {
                                        Icon(
                                            Icons.Default.KeyboardArrowDown,
                                            contentDescription = stringResource(R.string.provider_down),
                                            tint = scheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    "downloads" -> item(key = "body") {
                        SettingsCard {
                            SectionDescription(stringResource(R.string.settings_download_path_desc))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = scheme.surfaceContainerLowest,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showPathDialog = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = downloadPath,
                                        color = scheme.primary,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = stringResource(R.string.cd_options),
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    "interface" -> item(key = "body") {
                        SettingsCard {
                            // Размер текста: живой предпросмотр через onFontScaleChanged (масштабирует всю M3-шкалу).
                            Text(
                                text = stringResource(R.string.settings_font_scale),
                                color = scheme.onSurface,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.settings_font_scale_value, (fontScale * 100).toInt()),
                                color = scheme.primary,
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = fontScale,
                                onValueChange = {
                                    val next = (Math.round(it / 0.05f) * 0.05f).coerceIn(0.8f, 1.3f)
                                    fontScale = next
                                    onFontScaleChanged(next)
                                },
                                valueRange = 0.8f..1.3f,
                                steps = 9
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            // Качество изображений: варианты URL SC (t67x67/t120x120/t500x500).
                            Text(
                                text = stringResource(R.string.settings_image_quality),
                                color = scheme.onSurface,
                                style = MaterialTheme.typography.titleSmall
                            )
                            SectionDescription(stringResource(R.string.settings_image_quality_desc))
                            listOf(
                                "low" to R.string.image_quality_low,
                                "medium" to R.string.image_quality_medium,
                                "high" to R.string.image_quality_high
                            ).forEach { (quality, labelRes) ->
                                RadioOption(
                                    label = stringResource(labelRes),
                                    subtitle = null,
                                    selected = imageQuality == quality,
                                    onClick = { imageQuality = quality }
                                )
                            }
                        }
                    }

                    "language" -> item(key = "body") {
                        SettingsCard {
                            SectionDescription(stringResource(R.string.settings_language_hint))
                            LanguageOption(
                                label = stringResource(R.string.settings_language_system),
                                subtitle = systemLanguageName,
                                selected = selectedLanguage == LocaleHelper.LANGUAGE_SYSTEM,
                                onClick = {
                                    selectedLanguage = LocaleHelper.LANGUAGE_SYSTEM
                                    settings.appLanguage = LocaleHelper.LANGUAGE_SYSTEM
                                    onLanguageChanged(LocaleHelper.LANGUAGE_SYSTEM)
                                }
                            )
                            languages.forEach { language ->
                                LanguageOption(
                                    label = language.displayName,
                                    subtitle = if (language.englishName.equals(language.displayName, ignoreCase = true)) null else language.englishName,
                                    selected = selectedLanguage == language.tag,
                                    onClick = {
                                        selectedLanguage = language.tag
                                        settings.appLanguage = language.tag
                                        onLanguageChanged(language.tag)
                                    }
                                )
                            }
                        }
                    }

                    "logs" -> item(key = "body") {
                        // Логи видны прямо в меню: последняя порция строк текущего файла.
                        var logLines by remember { mutableStateOf<List<String>>(emptyList()) }
                        LaunchedEffect(Unit) {
                            logLines = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                val file = AppLogger.currentLogFile() ?: return@withContext emptyList()
                                runCatching { file.useLines { lines -> lines.toList().takeLast(500) } }
                                    .getOrDefault(emptyList())
                            }
                        }

                        SettingsCard {
                            // Уровень логирования — выпадающее меню: открывается тапом
                            // по всей области поля (не только по стрелке).
                            var levelMenuOpen by remember { mutableStateOf(false) }
                            Box {
                                OutlinedTextField(
                                    value = stringResource(logLevelRes(LogLevel.from(logLevel))),
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text(stringResource(R.string.settings_logs_level)) },
                                    trailingIcon = {
                                        Icon(
                                            Icons.Default.KeyboardArrowDown,
                                            contentDescription = stringResource(R.string.cd_options),
                                            tint = scheme.onSurfaceVariant
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                // Прозрачный слой поверх поля: перехватывает весь тап.
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .clickable { levelMenuOpen = true }
                                )
                                androidx.compose.material3.DropdownMenu(
                                    expanded = levelMenuOpen,
                                    onDismissRequest = { levelMenuOpen = false }
                                ) {
                                    LogLevel.values().forEach { level ->
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = { Text(stringResource(logLevelRes(level))) },
                                            onClick = {
                                                logLevel = level.name
                                                levelMenuOpen = false
                                            }
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))

                            val logFile = AppLogger.currentLogFile()
                            SectionDescription(
                                if (logFile != null) {
                                    stringResource(R.string.log_current_file, logFile.name)
                                } else {
                                    stringResource(R.string.log_no_file)
                                }
                            )

                            // Содержимое лога: прокручиваемый список строк (моно-шрифт).
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = scheme.surfaceContainerLowest,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (logLines.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.log_no_file),
                                        color = scheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                } else {
                                    LazyColumn(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(360.dp)
                                            .padding(8.dp)
                                    ) {
                                        itemsIndexed(logLines) { _, line ->
                                            Text(
                                                text = line,
                                                color = scheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))

                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        AppLogger.clearLogs()
                                        logLines = emptyList()
                                        Toast.makeText(context, context.getString(R.string.toast_logs_cleared), Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Text(stringResource(R.string.log_clear))
                                }
                                Button(
                                    onClick = {
                                        val file = AppLogger.currentLogFile()
                                        if (file == null) {
                                            Toast.makeText(context, context.getString(R.string.log_no_file), Toast.LENGTH_SHORT).show()
                                            return@Button
                                        }
                                        try {
                                            val logsRoot = File(context.filesDir, "logs").canonicalPath + File.separator
                                            if (!file.isFile || !file.canonicalPath.startsWith(logsRoot)) {
                                                Toast.makeText(context, context.getString(R.string.toast_logs_share_failed), Toast.LENGTH_SHORT).show()
                                                return@Button
                                            }
                                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                            val share = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                // Явный грант через ClipData: выбирающее приложение
                                                // обязательно получает read-доступ к content:// файлу.
                                                clipData = ClipData.newUri(context.contentResolver, context.getString(R.string.log_share), uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            val chooser = Intent.createChooser(share, context.getString(R.string.log_share))
                                            // LocalContext здесь — configuration context из MainActivity,
                                            // а не Activity: без NEW_TASK startActivity() бросает исключение.
                                            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            context.startActivity(chooser)
                                        } catch (e: Exception) {
                                            AppLogger.e("SettingsScreen", "Log share failed", e)
                                            Toast.makeText(context, context.getString(R.string.toast_logs_share_failed), Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                ) {
                                    Text(stringResource(R.string.log_share))
                                }
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(180.dp)) }
            }
        }
    }
}

@Composable
private fun <T> rememberDeferred(initial: T, save: (T) -> Unit): MutableState<T> {
    val state = remember { mutableStateOf(initial) }
    val first = remember { mutableStateOf(true) }
    val dirty = remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(state.value) {
        if (first.value) {
            first.value = false
        } else {
            dirty.value = true
            pending?.cancel()
            pending = launch {
                delay(350)
                dirty.value = false
                save(state.value)
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            pending?.cancel()
            if (dirty.value) {
                dirty.value = false
                save(state.value)
            }
        }
    }
    return state
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(text = title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun SectionDescription(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
    )
}

@Composable
private fun RadioOption(label: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(text = label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
            if (subtitle != null) {
                Text(text = subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SwitchOption(label: String, subtitle: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
            if (subtitle != null) {
                Text(text = subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
fun LanguageOption(label: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(text = label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
            if (subtitle != null) {
                Text(text = subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun providerNameRes(id: String): Int = when (id) {
    "lrclib" -> R.string.provider_lrclib
    "musixmatch" -> R.string.provider_musixmatch
    "lrcred" -> R.string.provider_lrcred
    "netease" -> R.string.provider_netease
    "kugou" -> R.string.provider_kugou
    "petitlyrics" -> R.string.provider_petitlyrics
    else -> R.string.provider_genius
}

private fun logLevelRes(level: LogLevel): Int = when (level) {
    LogLevel.OFF -> R.string.log_level_OFF
    LogLevel.VERBOSE -> R.string.log_level_VERBOSE
    LogLevel.DEBUG -> R.string.log_level_DEBUG
    LogLevel.INFO -> R.string.log_level_INFO
    LogLevel.WARN -> R.string.log_level_WARN
    LogLevel.ERROR -> R.string.log_level_ERROR
}
