package com.android.serveeasyops.ui.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.serveeasyops.data.repository.SessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class SessionViewModel @Inject constructor(
    private val repository: SessionRepository,
) : ViewModel() {
    val sessionState = repository.state

    init {
        viewModelScope.launch { repository.restore() }
    }

    fun signOut() {
        viewModelScope.launch { repository.signOut() }
    }
}
