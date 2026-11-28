package com.buildxhue.smartguard.ui.auth

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.SmartGuardApp
import com.buildxhue.smartguard.ui.MainViewModel
import com.buildxhue.smartguard.ui.components.InlineNotice
import com.buildxhue.smartguard.ui.components.PrimaryButton
import com.buildxhue.smartguard.ui.icons.SgIcons
import com.buildxhue.smartguard.ui.theme.Sg
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import kotlinx.coroutines.launch

enum class AuthMode { LOGIN, REGISTER, RESET }

class AuthViewModel(app: Application) : AndroidViewModel(app) {
    private val cloud = (app as SmartGuardApp).container.cloud
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<Int?>(null); private set
    var info by mutableStateOf<Int?>(null); private set

    fun run(block: suspend () -> Unit, onOk: () -> Unit = {}) {
        busy = true; error = null; info = null
        viewModelScope.launch {
            try { block(); onOk() } catch (e: Exception) { error = map(e) } finally { busy = false }
        }
    }

    fun login(email: String, pw: String, onOk: () -> Unit) = run({ cloud.signIn(email, pw) }, onOk)
    fun register(name: String, email: String, pw: String, onOk: () -> Unit) = run({ cloud.signUp(email, pw, name) }, onOk)
    fun reset(email: String) = run({ cloud.sendPasswordReset(email) }) { info = R.string.auth_reset_sent }

    private fun map(e: Exception): Int = when (e) {
        is FirebaseAuthWeakPasswordException -> R.string.auth_err_weak
        is FirebaseAuthUserCollisionException -> R.string.auth_err_exists
        is FirebaseAuthInvalidUserException, is FirebaseAuthInvalidCredentialsException -> R.string.auth_err_credentials
        is FirebaseNetworkException -> R.string.err_offline
        is FirebaseTooManyRequestsException -> R.string.auth_err_too_many
        else -> R.string.err_generic
    }
}

@Composable
fun AuthScreen(main: MainViewModel, onSignedIn: () -> Unit) {
    val vm: AuthViewModel = viewModel()
    var mode by rememberSaveable { mutableStateOf(AuthMode.LOGIN) }
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    val emailOk = android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Spacer(Modifier.height(24.dp))
        Icon(SgIcons.Shield, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(16.dp))
        Text(stringResource(when (mode) { AuthMode.LOGIN -> R.string.auth_login_title; AuthMode.REGISTER -> R.string.auth_register_title; AuthMode.RESET -> R.string.auth_reset_title }),
            style = MaterialTheme.typography.displaySmall)
        Text(stringResource(R.string.auth_subtitle), color = Sg.colors.textMuted, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(24.dp))
        if (mode == AuthMode.REGISTER) {
            OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.auth_name)) }, singleLine = true)
            Spacer(Modifier.height(12.dp))
        }
        OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.auth_email)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            isError = email.isNotEmpty() && !emailOk)
        if (mode != AuthMode.RESET) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(pw, { pw = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.auth_password)) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                supportingText = { if (mode == AuthMode.REGISTER) Text(stringResource(R.string.auth_password_hint)) })
        }
        vm.error?.let { Spacer(Modifier.height(12.dp)); InlineNotice(stringResource(it), Sg.colors.danger) }
        vm.info?.let { Spacer(Modifier.height(12.dp)); InlineNotice(stringResource(it), Sg.colors.normal) }
        Spacer(Modifier.height(20.dp))
        when (mode) {
            AuthMode.LOGIN -> PrimaryButton(stringResource(R.string.auth_login), { vm.login(email, pw, onSignedIn) }, enabled = emailOk && pw.length >= 6, loading = vm.busy)
            AuthMode.REGISTER -> PrimaryButton(stringResource(R.string.auth_register), { vm.register(name, email, pw, onSignedIn) },
                enabled = emailOk && pw.length >= 8 && name.isNotBlank(), loading = vm.busy)
            AuthMode.RESET -> PrimaryButton(stringResource(R.string.auth_send_reset), { vm.reset(email) }, enabled = emailOk, loading = vm.busy)
        }
        Spacer(Modifier.height(8.dp))
        if (mode != AuthMode.LOGIN) TextButton({ mode = AuthMode.LOGIN }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.auth_have_account)) }
        if (mode != AuthMode.REGISTER) TextButton({ mode = AuthMode.REGISTER }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.auth_create_account)) }
        if (mode == AuthMode.LOGIN) TextButton({ mode = AuthMode.RESET }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.auth_forgot)) }
        TextButton({ main.update { it.copy(localOnly = true) }; onSignedIn() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.continue_local_only)) }
    }
}
