package com.example.besoplayer.data.repository

import com.example.besoplayer.data.local.RadioDao
import com.example.besoplayer.data.model.RadioItem
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RadioRepository @Inject constructor(
    private val radioDao: RadioDao
) {
    val allRadios: Flow<List<RadioItem>> = radioDao.getAllRadios()

    suspend fun addRadio(name: String, url: String, logo: String? = null, group: String? = null) {
        val radio = RadioItem(name = name, url = url, logo = logo, group = group ?: "Mes Radios")
        radioDao.insertRadio(radio)
    }

    suspend fun updateRadio(radio: RadioItem) {
        radioDao.insertRadio(radio)
    }

    suspend fun deleteRadio(radio: RadioItem) {
        radioDao.deleteRadio(radio)
    }

    suspend fun deleteRadiosByGroup(groupName: String) {
        radioDao.deleteRadiosByGroup(groupName)
    }

    suspend fun clearAllData() {
        radioDao.deleteAllRadios()
    }
}