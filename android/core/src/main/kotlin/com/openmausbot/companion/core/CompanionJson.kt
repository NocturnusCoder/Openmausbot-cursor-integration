package com.openmausbot.companion.core

import kotlinx.serialization.json.Json

/** The one JSON configuration every decode goes through. */
val CompanionJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = false
    explicitNulls = false
    encodeDefaults = false
    coerceInputValues = true
}
