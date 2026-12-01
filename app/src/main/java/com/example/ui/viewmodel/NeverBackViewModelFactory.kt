package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.data.repository.NeverBackRepository

class NeverBackViewModelFactory(
    private val application: Application,
    private val repository: NeverBackRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(DashboardViewModel::class.java) ->
                DashboardViewModel(application, repository) as T
            modelClass.isAssignableFrom(ProtectionViewModel::class.java) ->
                ProtectionViewModel(application, repository) as T
            modelClass.isAssignableFrom(LibraryAndToolsViewModel::class.java) ->
                LibraryAndToolsViewModel(application, repository) as T
            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
