package com.mw.churchattendance.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mw.churchattendance.data.auth.AuthRepository
import com.mw.churchattendance.data.auth.SignInResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun signIn(email: String, password: String, onResult: (SignInResult) -> Unit) {
        if (_busy.value) return
        if (email.isBlank() || password.isBlank()) {
            onResult(SignInResult.Failure("Enter your email and password"))
            return
        }

        _busy.value = true
        viewModelScope.launch {
            val result = try {
                authRepository.signIn(email, password)
            } catch (e: Exception) {
                SignInResult.Failure(e.message ?: "Sign in failed")
            }
            _busy.value = false
            onResult(result)
        }
    }
}
