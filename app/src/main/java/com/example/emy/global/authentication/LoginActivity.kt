package com.example.emy.global.authentication

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.emy.BuildConfig
import com.example.emy.R
import com.example.emy.global.navigation.NavigationRequest
import com.example.emy.global.session.TokenManager
import com.example.emy.global.network.ApiClient
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class LoginActivity : ComponentActivity() {
    private lateinit var viewModel: AuthViewModel
    private lateinit var button: Button
    private var authenticationReturned = false
    private val registrationLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) completeAuthentication()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ApiClient.initialize(applicationContext)
        setContentView(R.layout.activity_login2)

        val username = findViewById<EditText>(R.id.etUsuario)
        val password = findViewById<EditText>(R.id.etClave)
        button = findViewById(R.id.btnIngresar)
        findViewById<Button>(R.id.btnRegistrar).setOnClickListener {
            registrationLauncher.launch(Intent(this, RegistrationActivity::class.java))
        }
        findViewById<Button>(R.id.btnInicio).setOnClickListener {
            setResult(RESULT_OK, NavigationRequest.result(NavigationRequest.HOME))
            finish()
        }
        button.isEnabled = true

        val tokenManager = TokenManager(applicationContext)
        val factory = AuthViewModelFactory(
            ApiClient.service,
            tokenManager,
            BuildConfig.API_LOGIN_PATH,
            BuildConfig.API_LOGIN_USER_FIELD,
            BuildConfig.API_LOGIN_PASSWORD_FIELD
        )
        viewModel = ViewModelProvider(this, factory)[AuthViewModel::class.java]

        button.setOnClickListener {
            val usuario = username.text.toString().trim().lowercase()
            val clave = password.text.toString()
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(usuario).matches()) {
                username.error = "Ingresa un correo electrónico válido"
            } else if (clave.isBlank()) {
                password.error = "Ingresa tu contraseña"
            } else if (clave.length < 6) {
                password.error = "La contraseña debe tener al menos 6 caracteres"
            } else {
                viewModel.authenticate(usuario, clave)
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    when (state) {
                        AuthUiState.Idle -> {
                            button.isEnabled = true
                            button.text = getString(R.string.login_button)
                        }
                        AuthUiState.Loading -> {
                            button.isEnabled = false
                            button.text = getString(R.string.login_loading)
                        }
                        AuthUiState.Success -> {
                            button.isEnabled = false
                            if (!authenticationReturned) {
                                authenticationReturned = true
                                Toast.makeText(this@LoginActivity, "¡Bienvenido!", Toast.LENGTH_SHORT).show()
                                viewModel.consumeSuccess()
                                completeAuthentication()
                            }
                        }
                        is AuthUiState.Error -> {
                            button.isEnabled = true
                            button.text = getString(R.string.login_button)
                            Toast.makeText(this@LoginActivity, state.message, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }

    }

    private fun completeAuthentication() {
        setResult(RESULT_OK, NavigationRequest.result(NavigationRequest.AUTHENTICATED))
        finish()
    }
}
