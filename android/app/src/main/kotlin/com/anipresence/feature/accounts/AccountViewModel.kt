package com.anipresence.feature.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.anipresence.data.UserPreferencesRepository
import com.anipresence.data.account.AccountRepository
import com.anipresence.data.account.AuthCompletion
import com.anipresence.data.account.AuthStart
import com.anipresence.data.account.Provider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** User-facing account messages; the screen maps them to string resources. */
enum class AccountMessage {
    Connected,
    Disconnected,
    ClientIdSaved,
    MissingClientId,
    AuthorizationFailed,
    ProfileUnavailable,
}

data class AccountUiState(
    val connected: Boolean = false,
    val userName: String? = null,
    val clientId: String = "",
    val clientIdLoaded: Boolean = false,
    val busy: Boolean = false,
    val launchUrl: String? = null,
    val message: AccountMessage? = null,
    val messageIsError: Boolean = false,
    val messageDetail: String? = null,
)

class AccountViewModel(
    private val provider: Provider,
    private val accountRepository: AccountRepository,
    private val preferences: UserPreferencesRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(AccountUiState())
    val uiState: StateFlow<AccountUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            accountRepository.states.collect { states ->
                val account = states[provider] ?: return@collect
                _uiState.update { state ->
                    state.copy(connected = account.connected, userName = account.userName)
                }
            }
        }
        viewModelScope.launch {
            clientIdFlow().collect { clientId ->
                _uiState.update { state ->
                    state.copy(clientId = clientId, clientIdLoaded = true)
                }
            }
        }
        viewModelScope.launch { accountRepository.state(provider) }
    }

    fun onClientIdChange(value: String) {
        _uiState.update { it.copy(clientId = value, message = null) }
    }

    fun saveClientId() {
        viewModelScope.launch {
            setClientId(_uiState.value.clientId)
            _uiState.update {
                it.copy(message = AccountMessage.ClientIdSaved, messageIsError = false)
            }
        }
    }

    fun connect() {
        if (_uiState.value.busy) return
        val clientId = _uiState.value.clientId.trim()
        if (clientId.isBlank()) {
            _uiState.update {
                it.copy(message = AccountMessage.MissingClientId, messageIsError = true)
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, message = null) }
            setClientId(clientId)
            when (val start = accountRepository.startAuthorization(provider)) {
                is AuthStart.Ready -> {
                    _uiState.update { it.copy(launchUrl = start.url, busy = false) }
                }

                is AuthStart.MissingClientId -> {
                    _uiState.update {
                        it.copy(
                            busy = false,
                            message = AccountMessage.MissingClientId,
                            messageIsError = true,
                        )
                    }
                }
            }
        }
    }

    /** Called after the browser intent was launched. */
    fun onLaunchHandled() {
        _uiState.update { it.copy(launchUrl = null) }
    }

    fun handleRedirect(uri: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, message = null) }
            val result = accountRepository.completeAuthorization(uri)
            _uiState.update { state ->
                when (result) {
                    is AuthCompletion.Connected -> state.copy(
                        busy = false,
                        message = AccountMessage.Connected,
                        messageIsError = false,
                        messageDetail = null,
                    )

                    is AuthCompletion.Failed -> state.copy(
                        busy = false,
                        message = AccountMessage.AuthorizationFailed,
                        messageIsError = true,
                        messageDetail = result.reason,
                    )
                }
            }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true) }
            accountRepository.disconnect(provider)
            _uiState.update {
                it.copy(
                    busy = false,
                    connected = false,
                    userName = null,
                    message = AccountMessage.Disconnected,
                    messageIsError = false,
                )
            }
        }
    }

    private fun clientIdFlow() = when (provider) {
        Provider.AniList -> preferences.anilistClientId
        Provider.MyAnimeList -> preferences.malClientId
    }

    private suspend fun setClientId(value: String) {
        when (provider) {
            Provider.AniList -> preferences.setAnilistClientId(value)
            Provider.MyAnimeList -> preferences.setMalClientId(value)
        }
    }

    companion object {
        fun factory(
            provider: Provider,
            accountRepository: AccountRepository,
            preferences: UserPreferencesRepository,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(AccountViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                @Suppress("UNCHECKED_CAST")
                return AccountViewModel(provider, accountRepository, preferences) as T
            }
        }
    }
}
