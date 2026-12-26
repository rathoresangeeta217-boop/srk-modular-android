# Keep JavaScriptInterface bridge methods intact under R8
-keepclassmembers class com.srkmodular.srkwork.BlobDownloadBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class com.srkmodular.srkwork.ScrollStateBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes *Annotation*
