package com.dlawregiets.baassh.core.session

import com.dlawregiets.baassh.core.model.SessionId

data class SessionSummary(
    val id: SessionId,
    val title: String,
    val state: String,
)
