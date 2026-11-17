package com.example.besoplayer.data.model

import androidx.annotation.Keep

@Keep
data class UserProfile(
    val id: String,
    val name: String,
    val iconName: String = "Person",
    val avatarColorHex: String = "#3F51B5",
    val isDefault: Boolean = false
) {
    companion object {
        val DEFAULT_USER = UserProfile(
            id = "default",
            name = "Mon Profil",
            iconName = "Person",
            avatarColorHex = "#3F51B5",
            isDefault = true
        )
    }
}
