package com.srkmodular.srkwork

import android.webkit.JavascriptInterface

class ScrollStateBridge {
    @Volatile
    var canPullToRefresh: Boolean = true
        private set

    @JavascriptInterface
    fun setCanPullToRefresh(allowed: Boolean) {
        canPullToRefresh = allowed
    }
}
