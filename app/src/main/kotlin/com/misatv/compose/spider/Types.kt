package com.misatv.compose.spider

/** State of the dynamically loaded spider artifact. */
data class SpiderStateInfo(
    val status: String = "idle",
    val errorMessage: String? = null,
    val url: String = "",
    val md5: String = "",
    val cached: Boolean = false,
    val disabled: Boolean = false,
)

data class SpiderArtifactInfo(
    val url: String,
    val md5: String? = null,
    val name: String? = null,
    val token: String,
)

data class SpiderCallResult(
    val data: String?,
    val errorMessage: String?,
)
