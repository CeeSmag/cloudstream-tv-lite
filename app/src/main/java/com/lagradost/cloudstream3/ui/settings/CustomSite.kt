package com.lagradost.cloudstream3.ui.settings

import com.fasterxml.jackson.annotation.JsonAlias
import com.fasterxml.jackson.annotation.JsonProperty
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

/** A user-made clone of a provider on another domain (stored under USER_PROVIDER_API). */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class CustomSite(
    @JsonProperty("parentClassName") @JsonAlias("parentJavaClass")
    @SerialName("parentClassName") @JsonNames("parentJavaClass")
    val parentClassName: String, // ::class.simpleName
    @JsonProperty("name") @SerialName("name") val name: String,
    @JsonProperty("url") @SerialName("url") val url: String,
    @JsonProperty("lang") @SerialName("lang") val lang: String,
)
