package com.example.emy.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.example.emy.global.authentication.LoginActivity
import com.example.emy.global.authentication.RegistrationActivity
import com.example.emy.global.navigation.MenuActivity
import com.example.emy.global.navigation.MobileModuleActivity
import com.example.emy.global.navigation.NavigationRequest
import com.example.emy.global.navigation.PUBLIC_CATALOG_PATH
import com.example.emy.global.navigation.PUBLIC_HOME_PATH
import com.example.emy.global.navigation.StartupStatusScreen
import com.example.emy.global.navigation.readRoles
import com.example.emy.global.network.ApiClient
import com.example.emy.global.session.TokenManager
import com.example.emy.global.theme.EmyTheme
import com.example.emy.modules.cliente.presentation.screens.StoreActivity
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private enum class ChildDestination {
        STORE,
        MENU,
        MODULE,
        LOGIN,
        REGISTRATION
    }

    private val tokenManager by lazy { TokenManager(applicationContext) }
    private var activeDestination: ChildDestination? = null

    private val childActivity = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val request = result.data
        if (result.resultCode != RESULT_OK || request == null) {
            when (activeDestination) {
                ChildDestination.STORE, ChildDestination.MENU -> finish()
                ChildDestination.MODULE -> openMenu()
                ChildDestination.LOGIN, ChildDestination.REGISTRATION, null -> routeFromSession()
            }
            return@registerForActivityResult
        }
        when (request?.getStringExtra(NavigationRequest.EXTRA_ACTION)) {
            NavigationRequest.AUTHENTICATED -> routeFromSession()
            NavigationRequest.NAVIGATE -> openDestination(
                request.getStringExtra(NavigationRequest.EXTRA_PATH).orEmpty(),
                request.getStringExtra(NavigationRequest.EXTRA_TITLE).orEmpty()
            )
            NavigationRequest.OPEN_MENU -> openMenu()
            NavigationRequest.LOGIN -> openLogin()
            NavigationRequest.REGISTER -> openRegistration()
            NavigationRequest.LOGOUT -> {
                lifecycleScope.launch {
                    tokenManager.clearToken()
                    openLogin()
                }
            }
            NavigationRequest.HOME -> openStore(PUBLIC_HOME_PATH)
            else -> routeFromSession()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ApiClient.initialize(applicationContext)
        setContent {
            EmyTheme {
                StartupStatusScreen("Preparando HappyKids…")
            }
        }
        routeFromSession()
    }

    private fun routeFromSession() {
        lifecycleScope.launch {
            val token = tokenManager.getToken()
            if (token.isNullOrBlank()) {
                if (tokenManager.getUser() != null) {
                    tokenManager.clearToken()
                }
                openStore(PUBLIC_HOME_PATH)
                return@launch
            }

            try {
                val response = ApiClient.service.get("me")
                if (response.code() == 401 || response.code() == 403) {
                    tokenManager.clearToken()
                    openStore(PUBLIC_HOME_PATH)
                    return@launch
                }
                if (!response.isSuccessful) {
                    showSessionError("No se pudo validar la sesión (HTTP ${response.code()}).")
                    return@launch
                }

                val user = response.body()?.asJsonObject?.get("user")
                    ?.takeIf { it.isJsonObject }?.asJsonObject
                if (user == null) {
                    showSessionError("La API no devolvió los datos de usuario de la sesión.")
                    return@launch
                }
                tokenManager.saveUser(user.toString())
                if (readRoles(user) == setOf("cliente")) {
                    openStore(PUBLIC_CATALOG_PATH)
                } else {
                    openMenu(user)
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                showSessionError(exception.message ?: "No se pudo validar la sesión.")
            }
        }
    }

    private fun showSessionError(message: String) {
        setContent {
            EmyTheme {
                StartupStatusScreen(message, onRetry = ::routeFromSession)
            }
        }
    }

    private fun openStore(path: String, productId: Int? = null) {
        activeDestination = ChildDestination.STORE
        val intent = Intent(this, StoreActivity::class.java)
            .putExtra(StoreActivity.EXTRA_PATH, path)
        productId?.let { intent.putExtra(StoreActivity.EXTRA_PRODUCT_ID, it) }
        childActivity.launch(intent)
    }

    private fun openMenu() {
        routeFromSession()
    }

    private fun openMenu(user: JsonObject) {
        val roles = readRoles(user)
        activeDestination = ChildDestination.MENU
        val intent = Intent(this, MenuActivity::class.java)
            .putExtra(
                NavigationRequest.EXTRA_USER_NAME,
                user.get("nombre")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            )
            .putExtra(
                NavigationRequest.EXTRA_EMAIL,
                user.get("correo")?.takeIf { it.isJsonPrimitive }?.asString
                    ?: user.get("email")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            )
            .putStringArrayListExtra(NavigationRequest.EXTRA_ROLES, ArrayList(roles))
        childActivity.launch(intent)
    }

    private fun openLogin() {
        activeDestination = ChildDestination.LOGIN
        childActivity.launch(Intent(this, LoginActivity::class.java))
    }

    private fun openRegistration() {
        activeDestination = ChildDestination.REGISTRATION
        childActivity.launch(Intent(this, RegistrationActivity::class.java))
    }

    private fun openDestination(path: String, title: String) {
        if (path in CLIENT_DESTINATIONS) {
            openStore(path)
        } else {
            activeDestination = ChildDestination.MODULE
            childActivity.launch(
                Intent(this, MobileModuleActivity::class.java)
                    .putExtra(MobileModuleActivity.EXTRA_PATH, path)
                    .putExtra(MobileModuleActivity.EXTRA_TITLE, title)
            )
        }
    }

    private companion object {
        val CLIENT_DESTINATIONS = setOf(
            PUBLIC_HOME_PATH,
            PUBLIC_CATALOG_PATH,
            "carrito",
            "confirmar-compra",
            "favoritos",
            "mis-pedidos",
            "me"
        )
    }
}
