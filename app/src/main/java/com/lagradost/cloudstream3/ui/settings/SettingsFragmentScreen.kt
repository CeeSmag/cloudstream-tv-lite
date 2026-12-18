package com.lagradost.cloudstream3.ui.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.lagradost.cloudstream4.compose.TV
import com.lagradost.cloudstream4.compose.focusOutline
import com.lagradost.cloudstream4.compose.isLayout
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityOptionsCompat
import com.lagradost.cloudstream3.BuildConfig
import com.lagradost.cloudstream3.CommonActivity.activity
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.GitInfo.currentCommitHash
import com.lagradost.cloudstream3.utils.UIHelper.navigate
import com.lagradost.cloudstream4.compose.Screen
import com.mihon.presentation.settings.Preference
import com.mihon.presentation.settings.TvSettingsCategory
import com.mihon.presentation.settings.TvSettingsScreen
import com.mihon.presentation.settings.TvSettingsState
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object SettingsFragmentScreen : Screen {
    fun <I> ActivityResultLauncher<I>.launchSafe(input : I, options: ActivityOptionsCompat? = null) {
        try {
            this.launch(input = input, options = options)
        } catch (_ : ActivityNotFoundException) {
            showToast(R.string.app_not_found_error)
        } catch (t : Throwable) {
            /** This should not ever happen, but again Java is wack */
            showToast(t.toString())
            logError(t)
        }
    }

    /** Kept for the whole app session, so the screen reopens where it was left. */
    private val tvState = TvSettingsState()

    @Composable
    override fun Content() {
        BackHandler(enabled = tvState.canGoBack) { tvState.back() }

        val subtitles = stringResource(R.string.pref_category_subtitles)
        val (commitHash, buildDate) = remember {
            val commitHash = activity?.currentCommitHash() ?: ""
            val buildDate = SimpleDateFormat.getDateTimeInstance(
                DateFormat.LONG, DateFormat.SHORT, Locale.getDefault()
            ).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.format(Date(BuildConfig.BUILD_DATE)).replace("UTC", "").trim()
            commitHash to buildDate
        }

        val categories = listOf(
            TvSettingsCategory(
                title = stringResource(R.string.category_general),
                icon = painterResource(R.drawable.build_24px),
            ) { SettingsGeneralScreen.getPreferences() },
            TvSettingsCategory(
                title = stringResource(R.string.category_player),
                icon = painterResource(R.drawable.play_arrow_24px),
            ) {
                SettingsPlayerScreen.getPreferences()
                    .filterNot { it is Preference.PreferenceGroup && it.title == subtitles }
            },
            TvSettingsCategory(
                title = subtitles,
                icon = painterResource(R.drawable.subtitles_gear_24px),
            ) {
                SettingsPlayerScreen.getPreferences()
                    .filter { it is Preference.PreferenceGroup && it.title == subtitles }
                    .map { (it as Preference.PreferenceGroup).copy(title = "") }
            },
            TvSettingsCategory(
                title = stringResource(R.string.tv_settings_look),
                icon = painterResource(R.drawable.palette_24px),
            ) { SettingsUIScreen.getPreferences() },
            TvSettingsCategory(
                title = stringResource(R.string.category_updates),
                icon = painterResource(R.drawable.mobile_arrow_down_24px),
            ) { SettingsUpdatesScreen.getPreferences() },
            TvSettingsCategory(
                title = stringResource(R.string.pref_category_extensions),
                icon = painterResource(R.drawable.extension_24px),
            ) {
                listOf(
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.tv_settings_manage_extensions),
                        subtitle = stringResource(R.string.tv_settings_manage_extensions_des),
                        icon = painterResource(R.drawable.extension_24px),
                        onClick = {
                            activity?.navigate(R.id.action_navigation_global_to_navigation_settings_extensions)
                        }
                    )
                )
            },
            TvSettingsCategory(
                title = stringResource(R.string.tv_settings_about),
                icon = painterResource(R.drawable.ic_outline_info_24),
            ) {
                listOfNotNull(
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.tv_settings_version),
                        subtitle = BuildConfig.VERSION_NAME,
                    ),
                    commitHash.takeIf { it.isNotBlank() }?.let {
                        Preference.PreferenceItem.TextPreference(
                            title = stringResource(R.string.tv_settings_build),
                            subtitle = it,
                        )
                    },
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.tv_settings_build_date),
                        subtitle = buildDate,
                    ),
                )
            },
        )

        Surface(color = MaterialTheme.colorScheme.background) {
            TvSettingsScreen(
                title = stringResource(R.string.title_settings),
                categories = categories,
                state = tvState,
                onLabel = stringResource(R.string.tv_settings_on),
                offLabel = stringResource(R.string.tv_settings_off),
                categoryHint = stringResource(R.string.tv_settings_category_hint),
                pickerHint = stringResource(R.string.tv_settings_picker_hint),
            )
        }
    }

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    fun SettingsSearch(textFieldState: TextFieldState) {
        var hasFocus by remember { mutableStateOf(false) }
        var isWritable by remember { mutableStateOf(false) }
        val focusProgress by animateFloatAsState(targetValue = if (hasFocus) 1.0f else 0.0f)
        val focusManager = LocalFocusManager.current
        val focusRequester = remember { FocusRequester() }
        val isTv = isLayout(TV)
        TextField(
            state = textFieldState,
            keyboardOptions = KeyboardOptions.Default.copy(
                imeAction = ImeAction.Search,
                /**
                 * We do not want to pull up the keyboard when navigating to the item on TV, therefore
                 * we listen to when the TV user presses some key to "extra" focus it
                 *
                 * showKeyboardOnFocus is somewhat bugged, so need to change this to true when you
                 * press it, as otherwise no keyboard will show even with keyboardController
                 * */
                showKeyboardOnFocus = if (isTv) isWritable else true
            ),
            lineLimits = TextFieldLineLimits.SingleLine,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp - 12.dp * focusProgress)
                .focusOutline(enabled = isTv, CircleShape)
                .onFocusChanged { newFocus ->
                    hasFocus = newFocus.hasFocus
                    /** Loss of focus -> readonly */
                    if (!newFocus.hasFocus) {
                        isWritable = false
                    }
                }
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { keyEvent ->
                    if (isWritable || !isTv || !hasFocus || keyEvent.type != KeyEventType.KeyUp) {
                        return@onPreviewKeyEvent false
                    }

                    /** Focus + press once -> writable */
                    return@onPreviewKeyEvent when (keyEvent.key) {
                        Key.Enter, Key.DirectionCenter, Key.NumPadEnter, Key.Spacebar -> {
                            isWritable = true
                            true
                        }

                        else -> false
                    }
                },
            placeholder = {
                Text(text = stringResource(R.string.search_hint))
            },
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedLeadingIconColor = MaterialTheme.colorScheme.onBackground,
                unfocusedTrailingIconColor = MaterialTheme.colorScheme.onBackground,
                focusedTrailingIconColor = MaterialTheme.colorScheme.onBackground,
                focusedLeadingIconColor = MaterialTheme.colorScheme.onBackground,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                cursorColor = MaterialTheme.colorScheme.onBackground,
            ),
            leadingIcon = {
                Crossfade(
                    targetState = hasFocus,
                    label = "leftsearch",
                ) { value ->
                    if (value) {
                        IconButton(onClick = {
                            textFieldState.edit { replace(0, length, "") }
                            focusManager.clearFocus()
                        }) {
                            Icon(
                                painter = painterResource(R.drawable.keyboard_arrow_left_24px),
                                contentDescription = null
                            )
                        }
                    } else {
                        IconButton(onClick = {
                            focusRequester.requestFocus()
                        }) {
                            Icon(
                                painter = painterResource(R.drawable.search_icon),
                                contentDescription = null
                            )
                        }
                    }
                }
            },
            trailingIcon = {
                Crossfade(
                    targetState = hasFocus,
                    label = "rightsearch",
                ) { value ->
                    if (value) {
                        IconButton(onClick = {
                            textFieldState.edit { replace(0, length, "") }
                        }) {
                            Icon(
                                painter = painterResource(R.drawable.close_24px),
                                contentDescription = null
                            )
                        }
                    }
                }
            },
        )

        val keyboardController = LocalSoftwareKeyboardController.current
        DisposableEffect(Unit) {
            onDispose {
                keyboardController?.hide()
            }
        }
    }
}
