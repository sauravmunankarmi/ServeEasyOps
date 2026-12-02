package com.android.serveeasyops.catalogue

import android.app.Activity
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CatalogueHost @Inject constructor() {
    val enabled = false
    fun open(activity: Activity) = Unit
    suspend fun followSession() = Unit
}
