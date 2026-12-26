# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile
# 混合时不使用大小写混合，混合后的类名为小写
-dontusemixedcaseclassnames

# 保留Annotation不混淆
-keepattributes *Annotation*,InnerClasses

# 避免混淆泛型
-keepattributes Signature

-flattenpackagehierarchy

#############################################
#
# Android开发中一些需要保留的公共部分
#
#############################################
# 屏蔽错误Unresolved class name
#noinspection ShrinkerUnresolvedReference

# 移除Log类打印各个等级日志的代码，打正式包的时候可以做为禁log使用，这里可以作为禁止log打印的功能使用
# 记得proguard-android.txt中一定不要加-dontoptimize才起作用
# 另外的一种实现方案是通过BuildConfig.DEBUG的变量来控制
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int i(...);
    public static int d(...);
}

# 保持js引擎调用的java类
-keep class * extends io.legado.app.help.JsExtensions{*;}
# 数据类
-keep class **.data.entities.**{*;}
# HighlightStyle is serialized outside data.entities; keep nested enum names for Gson.
-keep class io.legado.app.help.HighlightStyle { *; }
-keep class io.legado.app.help.HighlightStyle$** { *; }
# hutool-core hutool-crypto
-keep class
!cn.hutool.core.util.RuntimeUtil,
!cn.hutool.core.util.ClassLoaderUtil,
!cn.hutool.core.util.ReflectUtil,
!cn.hutool.core.util.SerializeUtil,
!cn.hutool.core.util.ClassUtil,
!cn.hutool.core.util.ObjectUtil,
!cn.hutool.core.util.JNDIUtil,
!cn.hutool.core.util.ServiceLoaderUtil,
!cn.hutool.core.util.XmlUtil,
!cn.hutool.core.util.ModifierUtil,
cn.hutool.core.codec.**,
cn.hutool.core.util.**{*;}
-keep class cn.hutool.crypto.**{*;}
-dontwarn cn.hutool.**
# Bouncy Castle registers provider implementations by class name.
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.pqc.jcajce.provider.** { *; }
# 缓存 Cookie
-keep class **.help.http.CookieStore{*;}
-keep class **.help.CacheManager{*;}
# StrResponse
-keep class **.help.http.StrResponse{*;}

# markwon
-dontwarn org.commonmark.ext.gfm.**

# OkHttp and Okio ship consumer rules; keep public response/header/buffer APIs exposed to Rhino JS
-keep class okhttp3.Response { public <methods>; }
-keep class okhttp3.Headers { public <methods>; }
-keep class okhttp3.ResponseBody { public <methods>; }
-keep class okhttp3.Request { public <methods>; }
-keep class okhttp3.HttpUrl { public <methods>; }
-keep class okhttp3.Cookie { public <methods>; }
-keep class okhttp3.MediaType { public <methods>; }
-keep class okio.ByteString { public <methods>; }
-keep class okio.Buffer { public <methods>; }
-keep class com.jayway.jsonpath.* {
    public <fields>;
    public <methods>;
}

# LiveEventBus
-keepclassmembers class androidx.lifecycle.LiveData {
    *** mObservers;
    *** mActiveCount;
}
-keepclassmembers class androidx.arch.core.internal.SafeIterableMap {
    *** size();
    *** putIfAbsent(...);
}

## ChangeBookSourceDialog initNavigationView
-keepclassmembers class androidx.appcompat.widget.Toolbar {
    *** mNavButtonView;
}

# MenuExtensions applyOpenTint
-keepnames class androidx.appcompat.view.menu.SubMenuBuilder
-keep class androidx.appcompat.view.menu.MenuBuilder {
    *** setOptionalIconsVisible(...);
    *** getNonActionItems();
}

# FileDocExtensions.kt treeDocumentFileConstructor
-keep class androidx.documentfile.provider.TreeDocumentFile {
    <init>(...);
}

# JsoupXpath
-keep,allowobfuscation class * implements org.seimicrawler.xpath.core.AxisSelector{*;}
-keep,allowobfuscation class * implements org.seimicrawler.xpath.core.NodeTest{*;}
-keep,allowobfuscation class * implements org.seimicrawler.xpath.core.Function{*;}

## JSOUP
-keep class org.jsoup.Jsoup { public <methods>; }
-keep class org.jsoup.Connection** { public <methods>; }
-keep class org.jsoup.nodes.** { public <methods>; }
-keep class org.jsoup.select.** { public <methods>; }
-keep class org.jsoup.parser.Parser { public <methods>; }
-keep class org.jsoup.parser.Tag { public <methods>; }
-keep class org.jsoup.parser.TagSet { public <methods>; }
-dontwarn org.jspecify.annotations.NullMarked

# Cronet 152 references the API 37 private compute service behind an SDK check.
-dontwarn android.app.privatecompute.PccSandboxManager

# Ktor's optional IDE debugger detector references JDK-only management APIs.
-dontwarn java.lang.management.ManagementFactory
-dontwarn java.lang.management.RuntimeMXBean

# PDFBox reads outline metadata only; Android PdfRenderer renders images.
# Its optional JPEG 2000 decoder is guarded by Class.forName in JPXFilter.
-dontwarn com.gemalto.jp2.JP2Decoder

## 对外提供api
-keep class io.legado.app.api.ReturnData{*;}

# Throwable
-keepnames class * extends java.lang.Throwable
-keepclassmembernames,allowobfuscation class * extends java.lang.Throwable{*;}

# GSYVideoPlayer
-keepclassmembers,allowoptimization,allowobfuscation class * extends com.shuyu.gsyvideoplayer.video.base.GSYBaseVideoPlayer {
    public <init>(android.content.Context);
    public <init>(android.content.Context, java.lang.Boolean);
}
-keepclassmembers,allowoptimization,allowobfuscation class * implements com.shuyu.gsyvideoplayer.player.IPlayerManager {
    public <init>();
}
-keepclassmembers,allowoptimization,allowobfuscation class * implements com.shuyu.gsyvideoplayer.cache.ICacheManager {
    public <init>();
}
-dontwarn com.shuyu.gsyvideoplayer.**
