package com.tvbox.autosource.tv

import com.tvbox.autosource.core.SearchProgress

internal fun SearchProgress.percent(): Int =
    if (total > 0) (done * 100 / total).coerceIn(0, 100) else -1
