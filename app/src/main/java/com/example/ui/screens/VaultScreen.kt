package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.Skill
import com.example.data.model.VaultNote
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisCyan
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisPurple
import com.example.ui.theme.JarvisRose
import com.example.ui.viewmodel.DataState
import com.example.ui.viewmodel.JarvisUiState
import com.example.ui.viewmodel.VaultSortOrder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(
    uiState: JarvisUiState,
    vaultState: DataState<List<VaultNote>>,
    skillsState: DataState<List<Skill>> = DataState.Success(emptyList()),
    interviewQuestions: List<String>,
    onSaveNote: (String, String, String, String, String?) -> Unit,
    onDeleteNote: (String) -> Unit,
    onDeleteSkill: (String) -> Unit = {},
    onCompileInterview: (List<String>, () -> Unit) -> Unit,
    onRunSkillFromVault: (Skill) -> Unit = {},
    onTeachSkillWithAi: (String, () -> Unit) -> Unit = { _, done -> done() },
    onGenerateVaultBrief: () -> Unit = {},
    onEnhanceNoteWithAi: (VaultNote) -> Unit = {},
    onRunBusinessTask: (String) -> Unit = {},
    onClearBusinessTaskResult: () -> Unit = {},
    onSearchQueryChange: (String) -> Unit = {},
    onSortOrderChange: (VaultSortOrder) -> Unit = {},
    onToggleAudioRecordVoice: () -> Unit = {},
    onReadNoteSummaryAloud: (VaultNote) -> Unit = {},
    onSpeakText: (String) -> Unit = {},
    onStopTts: () -> Unit = {},
    onExecuteKeywordPhrase: (String) -> Unit = {},
    onConsumeOpenNewNoteDialog: () -> Unit = {}
) {
    val context = LocalContext.current
    var editingNote by remember { mutableStateOf<VaultNote?>(null) }
    var isCreatingNewNote by remember { mutableStateOf(false) }
    var showInterviewWizard by remember { mutableStateOf(false) }
    var showTeachSkillDialog by remember { mutableStateOf(false) }
    var selectedCategoryFilter by remember { mutableStateOf("all") }
    var businessTaskInput by remember { mutableStateOf("") }

    LaunchedEffect(uiState.requestOpenNewNoteDialog) {
        if (uiState.requestOpenNewNoteDialog) {
            isCreatingNewNote = true
            onConsumeOpenNewNoteDialog()
        }
    }

    val audioRecordPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onToggleAudioRecordVoice()
        }
    }

    val handleAudioRecordMicClick = {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            onToggleAudioRecordVoice()
        } else {
            audioRecordPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    var localSearchQuery by remember(uiState.vaultSearchQuery) { mutableStateOf(uiState.vaultSearchQuery) }
    var localSortOrder by remember(uiState.vaultSortOrder) { mutableStateOf(uiState.vaultSortOrder) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val updateSearch: (String) -> Unit = { newQuery ->
        localSearchQuery = newQuery
        onSearchQueryChange(newQuery)
    }
    val updateSort: (VaultSortOrder) -> Unit = { newSort ->
        localSortOrder = newSort
        onSortOrderChange(newSort)
    }

    if (showInterviewWizard) {
        BackHandler { showInterviewWizard = false }
        BusinessInterviewWizard(
            questions = interviewQuestions,
            isCompiling = uiState.isCompilingInterview,
            onCancel = { showInterviewWizard = false },
            onFinish = { answers ->
                onCompileInterview(answers) {
                    showInterviewWizard = false
                }
            }
        )
        return
    }

    if (editingNote != null || isCreatingNewNote) {
        BackHandler {
            editingNote = null
            isCreatingNewNote = false
        }
        VaultNoteEditorDialog(
            initialNote = editingNote,
            onDismiss = {
                editingNote = null
                isCreatingNewNote = false
            },
            onSave = { fileName, title, category, content, existingId ->
                onSaveNote(fileName, title, category, content, existingId)
                editingNote = null
                isCreatingNewNote = false
            }
        )
    }

    if (showTeachSkillDialog) {
        BackHandler { showTeachSkillDialog = false }
        QuickTeachSkillDialog(
            isBuilding = uiState.isBuildingSkill,
            onDismiss = { showTeachSkillDialog = false },
            onTeach = { description ->
                onTeachSkillWithAi(description) {
                    showTeachSkillDialog = false
                }
            }
        )
    }

    val rawNotesList = (vaultState as? DataState.Success)?.data.orEmpty()
    val rawSkillsList = (skillsState as? DataState.Success)?.data.orEmpty()
    val trimmedQuery = localSearchQuery.trim()

    val filteredAndSortedSkills = remember(rawSkillsList, trimmedQuery, localSortOrder) {
        val keywordFiltered = if (trimmedQuery.isEmpty()) {
            rawSkillsList
        } else {
            rawSkillsList.filter { skill ->
                skill.command.contains(trimmedQuery, ignoreCase = true) ||
                    skill.name.contains(trimmedQuery, ignoreCase = true) ||
                    skill.description.contains(trimmedQuery, ignoreCase = true) ||
                    skill.instructions.contains(trimmedQuery, ignoreCase = true) ||
                    skill.requiredFiles.contains(trimmedQuery, ignoreCase = true)
            }
        }
        when (localSortOrder) {
            VaultSortOrder.MOST_RECENT -> keywordFiltered.sortedByDescending { skill ->
                skill.updatedAt?.toDate()?.time ?: skill.createdAt?.toDate()?.time ?: 0L
            }
            VaultSortOrder.ALPHABETICAL -> keywordFiltered.sortedWith(
                compareBy({ it.name.lowercase() }, { it.command.lowercase() })
            )
            VaultSortOrder.CATEGORY -> keywordFiltered.sortedWith(
                compareBy({ it.requiredFiles.lowercase() }, { it.command.lowercase() })
            )
        }
    }

    val filteredAndSortedNotes = remember(rawNotesList, selectedCategoryFilter, trimmedQuery, localSortOrder) {
        val categoryFiltered = if (selectedCategoryFilter == "all") {
            rawNotesList
        } else {
            rawNotesList.filter { it.category.equals(selectedCategoryFilter, ignoreCase = true) }
        }
        val keywordFiltered = if (trimmedQuery.isEmpty()) {
            categoryFiltered
        } else {
            categoryFiltered.filter { note ->
                note.fileName.contains(trimmedQuery, ignoreCase = true) ||
                    note.title.contains(trimmedQuery, ignoreCase = true) ||
                    note.category.contains(trimmedQuery, ignoreCase = true) ||
                    note.content.contains(trimmedQuery, ignoreCase = true)
            }
        }
        when (localSortOrder) {
            VaultSortOrder.MOST_RECENT -> keywordFiltered.sortedByDescending { note ->
                note.updatedAt?.toDate()?.time ?: note.createdAt?.toDate()?.time ?: 0L
            }
            VaultSortOrder.ALPHABETICAL -> keywordFiltered.sortedWith(
                compareBy({ it.fileName.lowercase() }, { it.title.lowercase() })
            )
            VaultSortOrder.CATEGORY -> keywordFiltered.sortedWith(
                compareBy({ it.category.lowercase() }, { it.fileName.lowercase() })
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // TOP SEARCH BAR & SORT DROPDOWN MENU BAR
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = localSearchQuery,
                    onValueChange = updateSearch,
                    placeholder = {
                        Text("Search notes & skills…")
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search Vault",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    trailingIcon = {
                        if (localSearchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { updateSearch("") },
                                modifier = Modifier.testTag("vault_search_clear_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear search query"
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_search_bar")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${filteredAndSortedNotes.size} Notes · ${filteredAndSortedSkills.size} Skills",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Box {
                        OutlinedButton(
                            onClick = { sortMenuExpanded = true },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("vault_sort_dropdown_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = "Sort Vault items",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Sort: ${localSortOrder.label}",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false },
                            modifier = Modifier.testTag("vault_sort_dropdown_menu")
                        ) {
                            VaultSortOrder.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = option.label,
                                            fontWeight = if (localSortOrder == option) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    leadingIcon = {
                                        if (localSortOrder == option) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    },
                                    onClick = {
                                        updateSort(option)
                                        sortMenuExpanded = false
                                    },
                                    modifier = Modifier.testTag("vault_sort_option_${option.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("vault_dashboard_list"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)
        ) {
            // 1. Vault Action Header
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.FolderSpecial,
                                    contentDescription = "Vault",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Memory Vault",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            FilledTonalButton(
                                onClick = { isCreatingNewNote = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("vault_new_file_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("New Note")
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            VaultStatPill(
                                label = "Notes",
                                value = "${rawNotesList.size}",
                                accent = JarvisCyan,
                                modifier = Modifier.weight(1f)
                            )
                            VaultStatPill(
                                label = "Skills",
                                value = "${rawSkillsList.size}",
                                accent = JarvisAmber,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { showInterviewWizard = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("vault_interview_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.QuestionAnswer, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Profile Setup")
                            }

                            OutlinedButton(
                                onClick = { showTeachSkillDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("vault_teach_skill_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("New Skill")
                            }
                        }
                    }
                }
            }

            // 1B. Summary Dashboard Widget: Notes Distribution by Category Pie Chart
            item {
                VaultCategoryDistributionPieChart(
                    notes = rawNotesList,
                    selectedCategory = selectedCategoryFilter,
                    onSelectCategory = { cat ->
                        selectedCategoryFilter = if (selectedCategoryFilter == cat) "all" else cat
                    }
                )
            }

            // 2. Task, Keyword Triggers & Executive Brief Card
            item {
                ElevatedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gemini_business_task_card"),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Psychology,
                                    contentDescription = "Intelligence",
                                    tint = JarvisEmerald
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Vault Intelligence & Voice Triggers",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            FilledTonalButton(
                                onClick = onGenerateVaultBrief,
                                enabled = !uiState.isGeneratingVaultBrief,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("generate_vault_brief_button")
                            ) {
                                if (uiState.isGeneratingVaultBrief) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Analyzing…")
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Executive Brief")
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Voice & Keyword Trigger Quick Row ("Create new note", "Search vault ...", Task presets)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val keywordAndQuickActions = listOf(
                                Triple("Create new note", "Create New Note", true),
                                Triple("Search vault offers", "Search: Offers", true),
                                Triple("Search vault goals", "Search: Goals", true),
                                Triple("Draft 3 high-ROI priorities for today", "Daily Priorities", false),
                                Triple("Identify the top KPI bottleneck and propose 1 fix", "KPI Analysis", false)
                            )
                            keywordAndQuickActions.forEach { (phrase, label, isKeywordTrigger) ->
                                AssistChip(
                                    onClick = {
                                        if (isKeywordTrigger) {
                                            onExecuteKeywordPhrase(phrase)
                                        } else {
                                            businessTaskInput = phrase
                                            onRunBusinessTask(phrase)
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (isKeywordTrigger) Icons.Default.Mic else Icons.Default.AutoAwesome,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    modifier = Modifier.testTag(
                                        "keyword_chip_${label.lowercase().replace(Regex("[^a-z0-9]+"), "_")}"
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = handleAudioRecordMicClick,
                                enabled = !uiState.isProcessingVoiceCommand,
                                colors = IconButtonDefaults.iconButtonColors(
                                    containerColor = if (uiState.isRecordingAudio)
                                        JarvisRose
                                    else
                                        MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = if (uiState.isRecordingAudio)
                                        Color.White
                                    else
                                        MaterialTheme.colorScheme.secondary
                                ),
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("vault_audio_record_mic_button")
                            ) {
                                if (uiState.isProcessingVoiceCommand) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (uiState.isRecordingAudio) Icons.Default.Stop else Icons.Default.Mic,
                                        contentDescription = if (uiState.isRecordingAudio)
                                            "Stop Voice Recording"
                                        else
                                            "Record Voice Note or Skill"
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = businessTaskInput,
                                onValueChange = { businessTaskInput = it },
                                placeholder = { Text("Run task or tap Mic…") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("vault_business_task_input")
                            )
                            Button(
                                onClick = {
                                    if (businessTaskInput.isNotBlank()) {
                                        onRunBusinessTask(businessTaskInput)
                                    }
                                },
                                enabled = businessTaskInput.isNotBlank() && !uiState.isRunningVaultTask,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("vault_business_task_submit")
                            ) {
                                if (uiState.isRunningVaultTask) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Run Task"
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(visible = uiState.isRecordingAudio || uiState.isProcessingVoiceCommand) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp)
                                    .testTag("vault_voice_recording_banner"),
                                shape = RoundedCornerShape(12.dp),
                                color = if (uiState.isRecordingAudio)
                                    JarvisRose.copy(alpha = 0.14f)
                                else
                                    MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (uiState.isRecordingAudio) JarvisRose else JarvisCyan
                                )
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (uiState.isRecordingAudio)
                                                "Recording voice… Speak note or skill command"
                                            else
                                                "Processing voice command…",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (uiState.isRecordingAudio) JarvisRose else JarvisCyan,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (uiState.isRecordingAudio) {
                                            TextButton(
                                                onClick = handleAudioRecordMicClick,
                                                modifier = Modifier.testTag("vault_stop_recording_button")
                                            ) {
                                                Text("Done", color = JarvisRose, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    if (uiState.isRecordingAudio) {
                                        LinearProgressIndicator(
                                            progress = { uiState.recordingAudioLevel.coerceIn(0.08f, 1f) },
                                            modifier = Modifier.fillMaxWidth(),
                                            color = JarvisRose
                                        )
                                    } else {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(visible = !uiState.vaultTaskResult.isNullOrBlank()) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, JarvisCyan.copy(alpha = 0.4f))
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "RESULT",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = JarvisCyan,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = {
                                                    if (uiState.isSpeakingTts) {
                                                        onStopTts()
                                                    } else {
                                                        onSpeakText(uiState.vaultTaskResult.orEmpty())
                                                    }
                                                },
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .testTag("speak_vault_task_result_button")
                                            ) {
                                                Icon(
                                                    imageVector = if (uiState.isSpeakingTts)
                                                        Icons.Default.Stop
                                                    else
                                                        Icons.AutoMirrored.Filled.VolumeUp,
                                                    contentDescription = "Read Result Aloud",
                                                    tint = JarvisCyan,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = onClearBusinessTaskResult,
                                                modifier = Modifier.size(24.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = "Clear",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = uiState.vaultTaskResult.orEmpty(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        val brief = uiState.vaultBrief
                        AnimatedVisibility(visible = brief != null) {
                            if (brief != null) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 10.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    color = JarvisEmerald.copy(alpha = 0.1f),
                                    border = BorderStroke(1.dp, JarvisEmerald.copy(alpha = 0.45f))
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = brief.headline,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(
                                                onClick = {
                                                    if (uiState.isSpeakingTts) {
                                                        onStopTts()
                                                    } else {
                                                        val briefSpeech = buildString {
                                                            append(brief.headline)
                                                            append(". ")
                                                            if (brief.topPriorities.isNotEmpty()) {
                                                                append("Top priorities: ")
                                                                append(brief.topPriorities.joinToString(". "))
                                                                append(". ")
                                                            }
                                                            append(brief.kpiInsight)
                                                        }
                                                        onSpeakText(briefSpeech)
                                                    }
                                                },
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .testTag("speak_vault_brief_button")
                                            ) {
                                                Icon(
                                                    imageVector = if (uiState.isSpeakingTts)
                                                        Icons.Default.Stop
                                                    else
                                                        Icons.AutoMirrored.Filled.VolumeUp,
                                                    contentDescription = "Read Executive Brief Aloud",
                                                    tint = JarvisEmerald,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        if (brief.topPriorities.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(6.dp))
                                            for (priority in brief.topPriorities) {
                                                Text(
                                                    text = "• $priority",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                        if (brief.kpiInsight.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = brief.kpiInsight,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = JarvisAmber
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Stored Notes Section Header + Category Filter Chips
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Notes (${filteredAndSortedNotes.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val categories = listOf(
                            "all" to "All",
                            "index" to "Index",
                            "memory" to "Memory",
                            "data" to "Metrics"
                        )
                        categories.forEach { (key, label) ->
                            FilterChip(
                                selected = selectedCategoryFilter == key,
                                onClick = { selectedCategoryFilter = key },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            // 4. Swipe-to-Delete + Expandable Business Note Cards
            when (vaultState) {
                is DataState.Loading -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
                is DataState.Error -> {
                    item {
                        Text(
                            text = vaultState.message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
                is DataState.Success -> {
                    if (filteredAndSortedNotes.isEmpty()) {
                        item {
                            Text(
                                text = "No matching notes.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    } else {
                        items(filteredAndSortedNotes, key = { it.id.ifBlank { it.fileName } }) { note ->
                            VaultSwipeToDeleteContainer(
                                itemKey = note.id.ifBlank { note.fileName },
                                testTag = "swipe_delete_note_${note.fileName}",
                                onDelete = {
                                    if (note.id.isNotBlank()) {
                                        onDeleteNote(note.id)
                                    }
                                }
                            ) {
                                ExpandableVaultNoteCard(
                                    note = note,
                                    isEnhancing = uiState.enhancingNoteId == note.id,
                                    isSpeaking = uiState.isSpeakingTts && uiState.speakingNoteId == note.id,
                                    onReadAloud = { onReadNoteSummaryAloud(note) },
                                    onEnhanceWithAi = { onEnhanceNoteWithAi(note) },
                                    onEdit = { editingNote = note },
                                    onDelete = { if (note.id.isNotBlank()) onDeleteNote(note.id) }
                                )
                            }
                        }
                    }
                }
            }

            item {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            }

            // 5. Stored Skills Section (Swipe-to-Delete + Expandable)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Skills (${filteredAndSortedSkills.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    TextButton(onClick = { showTeachSkillDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            }

            when (skillsState) {
                is DataState.Loading -> {
                    item {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                is DataState.Error -> {
                    item {
                        Text(
                            text = skillsState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                is DataState.Success -> {
                    items(filteredAndSortedSkills, key = { it.id.ifBlank { it.command } }) { skill ->
                        VaultSwipeToDeleteContainer(
                            itemKey = skill.id.ifBlank { skill.command },
                            testTag = "swipe_delete_skill_${skill.command}",
                            onDelete = {
                                if (skill.id.isNotBlank()) {
                                    onDeleteSkill(skill.id)
                                }
                            }
                        ) {
                            VaultSkillCompactCard(
                                skill = skill,
                                onRun = { onRunSkillFromVault(skill) },
                                onDelete = {
                                    if (skill.id.isNotBlank()) {
                                        onDeleteSkill(skill.id)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Reusable Material 3 SwipeToDismissBox wrapper for Vault notes and skills.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultSwipeToDeleteContainer(
    itemKey: String,
    testTag: String,
    onDelete: () -> Unit,
    content: @Composable () -> Unit
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { dismissValue ->
            if (dismissValue == SwipeToDismissBoxValue.EndToStart ||
                dismissValue == SwipeToDismissBoxValue.StartToEnd
            ) {
                onDelete()
                true
            } else {
                false
            }
        }
    )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        backgroundContent = {
            val isDismissing = dismissState.targetValue != SwipeToDismissBoxValue.Settled
            val bgColor by animateColorAsState(
                targetValue = if (isDismissing) JarvisRose.copy(alpha = 0.85f) else Color.Transparent,
                label = "swipe_delete_bg_$itemKey"
            )
            val alignment = when (dismissState.dismissDirection) {
                SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart
                else -> Alignment.CenterEnd
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(bgColor)
                    .padding(horizontal = 20.dp),
                contentAlignment = alignment
            ) {
                if (isDismissing) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = Color.White
                        )
                        Text(
                            text = "Delete",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        },
        content = {
            content()
        }
    )
}

/**
 * Expandable card component for the Vault dashboard that shows a concise summary of a note
 * when collapsed and expands to show full details and actions upon clicking.
 */
@Composable
fun ExpandableVaultNoteCard(
    note: VaultNote,
    isEnhancing: Boolean,
    isSpeaking: Boolean = false,
    onReadAloud: () -> Unit = {},
    onEnhanceWithAi: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isExpanded by rememberSaveable(note.id, note.fileName) { mutableStateOf(false) }

    val isCsv = note.fileName.endsWith(".csv", ignoreCase = true)
    val isIndex = note.fileName.equals("CLAUDE.md", ignoreCase = true)
    val accentColor = when {
        isIndex -> MaterialTheme.colorScheme.primary
        isCsv -> JarvisEmerald
        else -> JarvisAmber
    }

    val summaryPreview = remember(note.content) {
        note.content
            .lineSequence()
            .map { it.trim().removePrefix("#").trim() }
            .filter { it.isNotEmpty() }
            .take(2)
            .joinToString(" • ")
            .ifBlank { note.title }
    }
    val lineCount = remember(note.content) { note.content.lines().size }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .clip(RoundedCornerShape(16.dp))
            .clickable { isExpanded = !isExpanded }
            .testTag("vault_note_card_${note.fileName}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accentColor.copy(alpha = if (isExpanded) 0.75f else 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accentColor.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isCsv) Icons.Default.TableChart else Icons.Default.Description,
                            contentDescription = null,
                            tint = accentColor
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = note.fileName,
                                style = MaterialTheme.typography.labelLarge,
                                color = accentColor,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = accentColor.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = note.category.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accentColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Text(
                            text = note.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onReadAloud,
                        modifier = Modifier.testTag("speak_note_${note.fileName}")
                    ) {
                        Icon(
                            imageVector = if (isSpeaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (isSpeaking)
                                "Stop reading ${note.fileName}"
                            else
                                "Read summary of ${note.fileName}",
                            tint = if (isSpeaking) JarvisRose else accentColor
                        )
                    }

                    IconButton(
                        onClick = { isExpanded = !isExpanded },
                        modifier = Modifier.testTag("expand_toggle_${note.fileName}")
                    ) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (isExpanded) "Collapse ${note.fileName}" else "Expand ${note.fileName}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Collapsed Summary View
            if (!isExpanded) {
                Text(
                    text = summaryPreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("note_summary_${note.fileName}")
                )
            }

            // Expanded Full Details View
            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .testTag("note_expanded_details_${note.fileName}")
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = note.content,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$lineCount lines · ${note.content.length} chars",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onEnhanceWithAi,
                                enabled = !isEnhancing,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.testTag("enhance_note_${note.fileName}")
                            ) {
                                if (isEnhancing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = "Polish ${note.fileName}",
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Polish", style = MaterialTheme.typography.labelMedium)
                                }
                            }

                            IconButton(
                                onClick = onEdit,
                                modifier = Modifier.testTag("edit_note_${note.fileName}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Edit ${note.fileName}",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }

                            IconButton(
                                onClick = onDelete,
                                modifier = Modifier.testTag("delete_note_${note.fileName}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete ${note.fileName}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class CategorySlice(
    val key: String,
    val label: String,
    val count: Int,
    val percentage: Int,
    val color: Color
)

/**
 * Summary dashboard widget that displays the distribution of stored Vault notes
 * by category in a compact, interactive pie/donut chart with clickable legend rows.
 */
@Composable
fun VaultCategoryDistributionPieChart(
    notes: List<VaultNote>,
    selectedCategory: String,
    onSelectCategory: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = listOf(JarvisCyan, JarvisAmber, JarvisEmerald, JarvisPurple, JarvisRose)

    val slices = remember(notes) {
        if (notes.isEmpty()) {
            emptyList()
        } else {
            val total = notes.size.coerceAtLeast(1)
            val grouped = notes.groupBy { it.category.lowercase().trim().ifBlank { "memory" } }
            grouped.entries
                .sortedByDescending { it.value.size }
                .mapIndexed { idx, (key, list) ->
                    val displayLabel = when (key) {
                        "index" -> "Index"
                        "memory" -> "Memory"
                        "data" -> "Metrics"
                        else -> key.replaceFirstChar { c -> c.uppercase() }
                    }
                    val pct = ((list.size * 100f) / total).toInt().coerceIn(1, 100)
                    CategorySlice(
                        key = key,
                        label = displayLabel,
                        count = list.size,
                        percentage = pct,
                        color = palette[idx % palette.size]
                    )
                }
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("vault_category_pie_chart_widget"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Notes by Category",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold
                )
                if (selectedCategory != "all") {
                    TextButton(
                        onClick = { onSelectCategory("all") },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Show All", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (slices.isEmpty()) {
                Text(
                    text = "No notes stored yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Pie / Donut Chart Canvas
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .testTag("vault_category_pie_canvas"),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.size(88.dp)) {
                            val totalCount = notes.size.coerceAtLeast(1).toFloat()
                            val strokeWidth = 18.dp.toPx()
                            val diameter = size.minDimension - strokeWidth
                            val topLeft = Offset(
                                (size.width - diameter) / 2f,
                                (size.height - diameter) / 2f
                            )
                            var startAngle = -90f
                            slices.forEach { slice ->
                                val sweep = (slice.count / totalCount) * 360f
                                val isSelected = selectedCategory == "all" ||
                                    selectedCategory.equals(slice.key, ignoreCase = true)
                                drawArc(
                                    color = slice.color.copy(alpha = if (isSelected) 0.95f else 0.3f),
                                    startAngle = startAngle,
                                    sweepAngle = (sweep - 3f).coerceAtLeast(4f),
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = Size(diameter, diameter),
                                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                                )
                                startAngle += sweep
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${notes.size}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Total",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Interactive Category Distribution Legend
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        slices.forEach { slice ->
                            val isSelected = selectedCategory.equals(slice.key, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected)
                                    slice.color.copy(alpha = 0.18f)
                                else
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) slice.color else Color.Transparent
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectCategory(slice.key) }
                                    .testTag("pie_legend_${slice.key}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(slice.color)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = slice.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                    Text(
                                        text = "${slice.count} (${slice.percentage}%)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = slice.color,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultStatPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = accent,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun VaultSkillCompactCard(
    skill: Skill,
    onRun: () -> Unit,
    onDelete: () -> Unit = {}
) {
    var expanded by rememberSaveable(skill.id, skill.command) { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable { expanded = !expanded }
            .testTag("vault_skill_card_${skill.command}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, JarvisAmber.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = JarvisAmber.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = skill.command,
                                style = MaterialTheme.typography.labelLarge,
                                color = JarvisAmber,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = skill.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = skill.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded) 10 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                FilledTonalButton(
                    onClick = onRun,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("vault_run_skill_${skill.command}")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Run ${skill.command}", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Run")
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = skill.instructions,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${skill.requiredFiles} · Runs: ${skill.runCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("vault_delete_skill_${skill.command}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete ${skill.command}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTeachSkillDialog(
    isBuilding: Boolean,
    onDismiss: () -> Unit,
    onTeach: (String) -> Unit
) {
    var description by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isBuilding) onDismiss() },
        title = { Text("New Skill") },
        text = {
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Skill Description") },
                placeholder = { Text("e.g. /weekly-review from goals.md and numbers.csv") },
                minLines = 4,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { if (description.isNotBlank()) onTeach(description) },
                enabled = !isBuilding && description.isNotBlank()
            ) {
                if (isBuilding) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Saving…")
                } else {
                    Text("Save")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBuilding) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun VaultNoteEditorDialog(
    initialNote: VaultNote?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String?) -> Unit
) {
    var fileName by remember { mutableStateOf(initialNote?.fileName ?: "note.md") }
    var title by remember { mutableStateOf(initialNote?.title ?: "Note") }
    var category by remember { mutableStateOf(initialNote?.category ?: "memory") }
    var content by remember { mutableStateOf(initialNote?.content ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialNote == null) "New Note" else initialNote.fileName,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("File Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Content") },
                    minLines = 7,
                    maxLines = 12,
                    textStyle = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (fileName.isNotBlank()) {
                        onSave(fileName.trim(), title.trim(), category, content, initialNote?.id)
                    }
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun BusinessInterviewWizard(
    questions: List<String>,
    isCompiling: Boolean,
    onCancel: () -> Unit,
    onFinish: (List<String>) -> Unit
) {
    var currentIndex by remember { mutableIntStateOf(0) }
    val answers = remember {
        mutableStateListOf(
            "PathionAI Growth Studio — B2B AI automation and growth systems.",
            "1) AI Foundation Sprint ($2,500), 2) Fractional AI Retainer ($4,500/mo), 3) Audit ($750).",
            "14-day turnaround with full Vault and custom skill setup.",
            "B2B founders and agencies doing $30k–$150k/month.",
            "Context repetition, inbox overload, and missing weekly KPI tracking.",
            "14-day deployment with measurable time savings.",
            "Direct, warm, concise founder tone.",
            "Avoid corporate buzzwords or filler.",
            "$35,000 MRR within 90 days.",
            "Weekly revenue, new leads, calls booked, and proposals sent."
        )
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                answers[currentIndex] = spoken
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Vault Profile Setup",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )

        LinearProgressIndicator(
            progress = { (currentIndex + 1).toFloat() / questions.size.toFloat() },
            modifier = Modifier.fillMaxWidth()
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "${currentIndex + 1} / ${questions.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = questions[currentIndex],
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = answers[currentIndex],
                    onValueChange = { answers[currentIndex] = it },
                    label = { Text("Response") },
                    minLines = 4,
                    maxLines = 7,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_PROMPT, questions[currentIndex])
                        }
                        try {
                            speechLauncher.launch(intent)
                        } catch (ignored: Exception) {
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Voice Input")
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(
                onClick = {
                    if (currentIndex > 0) currentIndex-- else onCancel()
                },
                enabled = !isCompiling
            ) {
                Text(if (currentIndex > 0) "Back" else "Cancel")
            }

            if (currentIndex < questions.lastIndex) {
                Button(onClick = { currentIndex++ }) {
                    Text("Next")
                }
            } else {
                Button(
                    onClick = { onFinish(answers.toList()) },
                    enabled = !isCompiling
                ) {
                    if (isCompiling) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Saving…")
                    } else {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Apply Profile")
                    }
                }
            }
        }
    }
}
