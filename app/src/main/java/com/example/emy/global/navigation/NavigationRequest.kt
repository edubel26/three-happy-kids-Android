package com.example.emy.global.navigation

import android.content.Intent

object NavigationRequest {
    const val EXTRA_ACTION = "navigation_action"
    const val EXTRA_PATH = "navigation_path"
    const val EXTRA_TITLE = "navigation_title"
    const val EXTRA_USER_NAME = "navigation_user_name"
    const val EXTRA_EMAIL = "navigation_email"
    const val EXTRA_ROLES = "navigation_roles"

    const val AUTHENTICATED = "authenticated"
    const val NAVIGATE = "navigate"
    const val OPEN_MENU = "open_menu"
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val LOGOUT = "logout"
    const val HOME = "home"

    fun result(action: String, path: String? = null, title: String? = null): Intent =
        Intent().apply {
            putExtra(EXTRA_ACTION, action)
            path?.let { putExtra(EXTRA_PATH, it) }
            title?.let { putExtra(EXTRA_TITLE, it) }
        }
}
