package org.marareih.haolei.ui.theme

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.marareih.haolei.data.repository.AppTheme
import org.marareih.haolei.data.repository.LayoutDensity
import org.marareih.haolei.data.repository.ThemeMode
import org.marareih.haolei.data.repository.UserPreferencesRepository
import javax.inject.Inject

@HiltViewModel
class ThemeViewModel @Inject constructor(
    private val repository: UserPreferencesRepository
) : ViewModel() {

    val theme: StateFlow<AppTheme> = repository.themeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppTheme.MIDNIGHT_BLUE)

    val themeMode: StateFlow<ThemeMode> = repository.themeModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ThemeMode.SYSTEM)

    val dynamicColor: StateFlow<Boolean> = repository.dynamicColorFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val density: StateFlow<LayoutDensity> = repository.densityFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LayoutDensity.DEFAULT)

    val fontSize: StateFlow<Float> = repository.fontSizeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 15f)

    val lineSpacing: StateFlow<Float> = repository.lineSpacingFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1.4f)

    val reduceMotion: StateFlow<Boolean> = repository.reduceMotionFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
}
