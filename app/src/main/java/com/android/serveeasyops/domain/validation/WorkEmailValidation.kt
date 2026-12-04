package com.android.serveeasyops.domain.validation

private val workEmailPattern = Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")

internal fun isValidWorkEmail(email: String): Boolean = workEmailPattern.matches(email)
