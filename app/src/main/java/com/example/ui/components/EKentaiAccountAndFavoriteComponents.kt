package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.network.EKentaiAccountSession
import com.example.network.EKentaiFavoriteCategory
import com.example.network.EKentaiFavoritePopupState
import com.example.network.EKentaiGalleryItem
import com.example.network.EKentaiScraper
import com.example.ui.EKentaiAccountUiState
import com.example.ui.theme.LocalAccentColor
import com.example.ui.theme.icons.AppIconRole
import com.example.ui.theme.icons.appIcon
import kotlinx.coroutines.launch

/**
 * Flat matte monochrome E-Hentai Account card matching the app's Account design system.
 * Signs in natively over HTTP; website fallback is revealed ONLY when an error occurs.
 */
@Composable
fun EKentaiAccountSectionCard(
    session: EKentaiAccountSession,
    uiState: EKentaiAccountUiState,
    isSupabaseAuthenticated: Boolean,
    onSignIn: (username: String, password: String) -> Unit,
    onSignOut: () -> Unit,
    onClearStatus: () -> Unit,
    onOpenWebsiteFallback: () -> Unit,
    modifier: Modifier = Modifier,
    onRefreshFavorites: (() -> Unit)? = null,
    showSectionHeader: Boolean = true,
    colors: SettingsColors = rememberSettingsColors()
) {
    val focusManager = LocalFocusManager.current
    var usernameInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(session.isLoggedIn) {
        if (session.isLoggedIn) {
            passwordInput = ""
            showPassword = false
        } else {
            showSignOutConfirm = false
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (showSectionHeader) {
            SettingsSectionHeader(text = "E-Hentai Account")
        }

        if (session.isLoggedIn) {
            val displayName = session.username.ifBlank { "Member #${session.memberId}" }
            val initial = displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "E"
            val subtitleText = buildString {
                if (session.memberId.isNotBlank()) {
                    append("Member #${session.memberId}")
                } else {
                    append("e-hentai.org")
                }
                append(" • ")
                append(
                    if (isSupabaseAuthenticated) {
                        "Session saved in Supabase"
                    } else {
                        "Active on this device"
                    }
                )
            }

            GroupedCard(
                colors = colors,
                modifier = Modifier.testTag("ekentai_account_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(colors.primaryButtonBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = initial,
                            color = colors.primaryButtonText,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = displayName,
                            color = colors.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitleText,
                            color = colors.textSecondary,
                            fontSize = 12.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (onRefreshFavorites != null) {
                    SettingsDivider(colors = colors)
                    SettingsRow(
                        title = "Refresh Account Favorites",
                        subtitle = "Fetch latest Favorites & categories from E-Hentai",
                        iconRole = AppIconRole.REFRESH,
                        onClick = onRefreshFavorites,
                        modifier = Modifier.testTag("ekentai_account_refresh_button")
                    )
                }

                SettingsDivider(colors = colors)
                SettingsRow(
                    title = "Sign Out",
                    subtitle = if (isSupabaseAuthenticated) {
                        "Clear local & saved Supabase E-Hentai session"
                    } else {
                        "Sign out from E-Hentai on this device"
                    },
                    iconRole = AppIconRole.EXTERNAL_PLAYER,
                    danger = true,
                    onClick = { showSignOutConfirm = true },
                    modifier = Modifier.testTag("ekentai_account_signout_button")
                )
            }
        } else {
            val canSubmit = !uiState.isLoading &&
                usernameInput.isNotBlank() &&
                passwordInput.isNotBlank()

            GroupedCard(
                colors = colors,
                modifier = Modifier.testTag("ekentai_account_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Sign In",
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Sign in with your E-Hentai account to sync Favorites directly with your account. Supabase saves only your login session.",
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = colors.textSecondary
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    SettingsCapsuleTextField(
                        value = usernameInput,
                        onValueChange = {
                            usernameInput = it
                            if (uiState.errorMessage != null) onClearStatus()
                        },
                        placeholder = "E-Hentai username",
                        colors = colors,
                        isError = uiState.errorMessage != null && usernameInput.isBlank(),
                        leadingIcon = {
                            Icon(
                                imageVector = appIcon(AppIconRole.ACTOR),
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ekentai_account_username_input")
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    SettingsCapsuleTextField(
                        value = passwordInput,
                        onValueChange = {
                            passwordInput = it
                            if (uiState.errorMessage != null) onClearStatus()
                        },
                        placeholder = "Password",
                        colors = colors,
                        isError = uiState.errorMessage != null && passwordInput.isBlank(),
                        leadingIcon = {
                            Icon(
                                imageVector = appIcon(AppIconRole.KEY),
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        },
                        visualTransformation = if (showPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                focusManager.clearFocus()
                                if (canSubmit) {
                                    onSignIn(usernameInput, passwordInput)
                                }
                            }
                        ),
                        trailingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        role = Role.Button,
                                        onClick = { showPassword = !showPassword }
                                    )
                                    .testTag("ekentai_account_toggle_password"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = appIcon(
                                        if (showPassword) AppIconRole.VISIBILITY_OFF else AppIconRole.VISIBILITY
                                    ),
                                    contentDescription = if (showPassword) "Hide password" else "Show password",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ekentai_account_password_input")
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            onSignIn(usernameInput, passwordInput)
                        },
                        enabled = canSubmit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("ekentai_account_signin_button"),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primaryButtonBg,
                            contentColor = colors.primaryButtonText,
                            disabledContainerColor = colors.buttonContainer,
                            disabledContentColor = colors.textSecondary
                        )
                    ) {
                        if (uiState.isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(17.dp),
                                strokeWidth = 2.dp,
                                color = colors.primaryButtonText
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Signing In...",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.5.sp
                            )
                        } else {
                            Text(
                                text = "Sign In",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.5.sp
                            )
                        }
                    }

                    val hasError = !uiState.errorMessage.isNullOrBlank()
                    val statusText = uiState.errorMessage ?: uiState.statusMessage
                    SettingsExpandableVisibility(
                        visible = !statusText.isNullOrBlank(),
                        label = "ekentai_account_status"
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.fieldContainer)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = statusText.orEmpty(),
                                color = if (hasError) colors.danger else colors.textPrimary,
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp,
                                modifier = Modifier.testTag("ekentai_account_error_text")
                            )

                            if (hasError || uiState.requiresBrowserFallback) {
                                Button(
                                    onClick = onOpenWebsiteFallback,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("ekentai_account_open_website_button"),
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.buttonContainer,
                                        contentColor = colors.textPrimary
                                    )
                                ) {
                                    Text(
                                        text = "Open Website",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSignOutConfirm) {
        SettingsConfirmBottomSheet(
            title = "Sign out of E-Hentai?",
            message = "Your Favorites remain safely stored in your E-Hentai account. Signing out clears this device's active login cookies.",
            confirmLabel = "Sign Out",
            isDanger = true,
            iconRole = AppIconRole.EXTERNAL_PLAYER,
            onConfirm = {
                showSignOutConfirm = false
                onSignOut()
            },
            onDismissRequest = { showSignOutConfirm = false },
            confirmTestTag = "ekentai_account_signout_confirm_button",
            cancelTestTag = "ekentai_account_signout_cancel_button",
            colors = colors
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EKentaiAccountBottomSheet(
    session: EKentaiAccountSession,
    uiState: EKentaiAccountUiState,
    isSupabaseAuthenticated: Boolean,
    onSignIn: (username: String, password: String) -> Unit,
    onSignOut: () -> Unit,
    onClearStatus: () -> Unit,
    onOpenWebsiteFallback: () -> Unit,
    onRefreshFavorites: () -> Unit,
    onDismissRequest: () -> Unit,
    colors: SettingsColors = rememberSettingsColors()
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    SettingsModalBottomSheet(
        title = "E-Hentai Account",
        subtitle = if (session.isLoggedIn) {
            "Signed in as ${session.username.ifBlank { "Member" }}"
        } else {
            "e-hentai.org/?q=1369"
        },
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        colors = colors,
        modifier = Modifier.testTag("ekentai_account_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
        ) {
            EKentaiAccountSectionCard(
                session = session,
                uiState = uiState,
                isSupabaseAuthenticated = isSupabaseAuthenticated,
                onSignIn = onSignIn,
                onSignOut = onSignOut,
                onClearStatus = onClearStatus,
                onOpenWebsiteFallback = onOpenWebsiteFallback,
                onRefreshFavorites = onRefreshFavorites,
                showSectionHeader = false,
                colors = colors
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EKentaiFavoritePickerBottomSheet(
    item: EKentaiGalleryItem,
    categories: List<EKentaiFavoriteCategory>,
    isCurrentlyFavorited: Boolean,
    onFetchPopupState: suspend (gid: String, token: String) -> Result<EKentaiFavoritePopupState>,
    onSaveFavorite: suspend (favCat: Int, note: String) -> Result<Unit>,
    onRemoveFavorite: suspend () -> Result<Unit>,
    onOpenWebsiteFallback: () -> Unit,
    onDismissRequest: () -> Unit,
    colors: SettingsColors = rememberSettingsColors()
) {
    val accent = LocalAccentColor.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    val fallbackCats = remember(categories) {
        if (categories.size == 10) categories else EKentaiScraper.defaultFavoriteCategories()
    }
    var resolvedCategories by remember(item.gid, item.token) { mutableStateOf(fallbackCats) }
    var selectedFavCat by remember(item.gid, item.token) {
        mutableIntStateOf((item.favCat ?: 0).coerceIn(0, 9))
    }
    var noteInput by remember(item.gid, item.token) {
        mutableStateOf(item.favNote.take(200))
    }
    var serverIsFavorited by remember(item.gid, item.token) {
        mutableStateOf(isCurrentlyFavorited || item.favCat != null)
    }
    var isFetchingPopup by remember(item.gid, item.token) { mutableStateOf(true) }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(item.gid, item.token) {
        isFetchingPopup = true
        val res = onFetchPopupState(item.gid, item.token)
        res.onSuccess { popup ->
            if (popup.categories.isNotEmpty()) {
                resolvedCategories = popup.categories
            }
            popup.selectedFavCat?.let { cat ->
                selectedFavCat = cat.coerceIn(0, 9)
                serverIsFavorited = true
            }
            if (popup.note.isNotBlank() || popup.isFavorited) {
                noteInput = popup.note.take(200)
            }
            if (popup.isFavorited) {
                serverIsFavorited = true
            }
        }
        isFetchingPopup = false
    }

    SettingsModalBottomSheet(
        title = if (serverIsFavorited) "Edit Favorite" else "Add to Favorites",
        subtitle = item.title,
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        colors = colors,
        dismissEnabled = !isSubmitting,
        modifier = Modifier.testTag("ekentai_favorite_picker_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 500.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isFetchingPopup) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        color = accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Syncing category slots...",
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            SettingsSectionHeader(
                text = "Favorite Category",
                modifier = Modifier.padding(bottom = 0.dp)
            )

            GroupedCard(colors = colors) {
                resolvedCategories.forEachIndexed { idx, category ->
                    if (idx > 0) SettingsDivider(colors = colors)
                    val isSelected = selectedFavCat == category.index
                    val catColor = Color(category.colorHex)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .clickable(enabled = !isSubmitting, role = Role.RadioButton) {
                                selectedFavCat = category.index
                                errorMsg = null
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("ekentai_fav_cat_slot_${category.index}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(catColor)
                                .border(
                                    width = if (isSelected) 2.dp else 0.dp,
                                    color = if (isSelected) colors.textPrimary else Color.Transparent,
                                    shape = CircleShape
                                )
                        )
                        Text(
                            text = category.name.ifBlank { "Favorites ${category.index}" },
                            color = colors.textPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (category.count != null) {
                            Text(
                                text = "${category.count}",
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        SettingsRadioIndicator(selected = isSelected, colors = colors)
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SettingsSectionHeader(
                    text = "Favorite Note (Optional)",
                    modifier = Modifier.padding(bottom = 0.dp)
                )
                Text(
                    text = "${noteInput.length}/200",
                    color = colors.textSecondary,
                    fontSize = 11.5.sp
                )
            }

            SettingsCapsuleTextField(
                value = noteInput,
                onValueChange = { next ->
                    noteInput = if (next.length <= 200) next else next.take(200)
                },
                placeholder = "Add a private note (up to 200 chars)",
                colors = colors,
                leadingIcon = {
                    Icon(
                        imageVector = appIcon(AppIconRole.EDIT),
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ekentai_favorite_note_input")
            )

            if (!errorMsg.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.fieldContainer)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = errorMsg.orEmpty(),
                        color = colors.danger,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp
                    )
                    Button(
                        onClick = onOpenWebsiteFallback,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.buttonContainer,
                            contentColor = colors.textPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("ekentai_favorite_open_website_button")
                    ) {
                        Text(
                            text = "Open Website",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            SettingsBottomSheetActionRow(
                secondaryLabel = if (serverIsFavorited) "Remove" else "Cancel",
                onSecondaryClick = {
                    if (serverIsFavorited) {
                        coroutineScope.launch {
                            isSubmitting = true
                            errorMsg = null
                            val res = onRemoveFavorite()
                            isSubmitting = false
                            res.onSuccess {
                                onDismissRequest()
                            }.onFailure { err ->
                                errorMsg = err.message ?: "Failed to remove favorite"
                            }
                        }
                    } else {
                        onDismissRequest()
                    }
                },
                primaryLabel = if (serverIsFavorited) "Save Changes" else "Add to Favorites",
                onPrimaryClick = {
                    coroutineScope.launch {
                        isSubmitting = true
                        errorMsg = null
                        val res = onSaveFavorite(selectedFavCat, noteInput)
                        isSubmitting = false
                        res.onSuccess {
                            onDismissRequest()
                        }.onFailure { err ->
                            errorMsg = err.message ?: "Failed to save favorite"
                        }
                    }
                },
                primaryEnabled = !isSubmitting,
                secondaryEnabled = !isSubmitting,
                isPrimaryLoading = isSubmitting,
                useAccentPrimary = true,
                secondaryTestTag = if (serverIsFavorited) "ekentai_favorite_remove_button" else "ekentai_favorite_cancel_button",
                primaryTestTag = "ekentai_favorite_save_button",
                colors = colors
            )
        }
    }
}
