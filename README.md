[![icon_android](https://github.com/gedoor/gedoor.github.io/blob/master/static/img/legado/icon_android.png)](https://play.google.com/store/apps/details?id=io.legado.play.release)
<a href="https://jb.gg/OpenSourceSupport" target="_blank">
<img width="24" height="24" src="https://resources.jetbrains.com/storage/products/company/brand/logos/jb_beam.svg?_gl=1*135yekd*_ga*OTY4Mjg4NDYzLjE2Mzk0NTE3MzQ.*_ga_9J976DJZ68*MTY2OTE2MzM5Ny4xMy4wLjE2NjkxNjMzOTcuNjAuMC4w&_ga=2.257292110.451256242.1669085120-968288463.1639451734" alt="idea"/>
</a>

<div align="center">
  
Legado 是一款免费的 Android 平台开源小说阅读器。
</div>

# Fork & Releases

- **Repository:** [Darren7218/legado](https://github.com/Darren7218/legado) (forked from `LegadoTeam/legado`)
- **Latest Release APK:** [`legado_app_3.26120523`](https://github.com/Darren7218/legado/releases/tag/3.26120523) ([All Releases](https://github.com/Darren7218/legado/releases))
- **Unit Test Suite:** `2,164` JVM unit tests passing (`0` failures) via `:app:testAppDebugUnitTest`
- **Recent Fork Updates:**
  - **Rule Engine, Web Server & Bookshelf Import Hardening:** Fixed optional-group NPEs and regex group bounds in `AnalyzeByRegex`; clamped page indices and hardened JSON upload handling in `AnalyzeUrl`; cleaned up partial startup/locks and synchronized notification tracking in `WebService`; added streaming pipe cancellation in `HttpServer`; moved `AddToBookshelfDialog` lookups off the main thread with proper coroutine cancellation propagation.
  - **Read Record Improvements:** Defaulted Read Record sorting to last-read time (`yyyy-MM-dd HH:mm`) with synced toolbar sort menu indicators, flushed reading time snapshots on `ReadBookActivity.onPause()`, and added automatic previous-chapter/position resume via `ReadRecordNavigation`.
  - **Foreground Services & Local Book Parsers:** Hardened `AudioPlayService`, `CacheBookService`, `CheckSourceService`, `ExportBookService`, `HttpReadAloudService`, `PdfFile`, `MobiFile`, `UmdFile`, and `ZipUtils` with unit test coverage.
  - **Core Reliability & UX:** Hardened WebView/cookie/OkHttp handling, backup/restore/WebDAV, EPUB/TXT/local book loading, and downloads; polished manual browser verification, cookie overrides, image captcha UX, and book/paragraph/manga auto-scroll.

# Sponsor

> 感谢 [PiPio 中转站](https://pipio.io/offer/miaogongzi) 对项目的赞助支持。

# Grateful-感谢 [![](https://img.shields.io/badge/-Grateful-F5F5F5.svg)](#Grateful-感谢-)
> * org.jsoup:jsoup
> * cn.wanghaomiao:JsoupXpath
> * com.jayway.jsonpath:json-path
> * com.github.gedoor:rhino-android
> * com.squareup.okhttp3:okhttp
> * com.github.bumptech.glide:glide
> * org.nanohttpd:nanohttpd
> * org.nanohttpd:nanohttpd-websocket
> * cn.bingoogolapple:bga-qrcode-zxing
> * com.jaredrummler:colorpicker
> * org.apache.commons:commons-text
> * io.noties.markwon:core
> * io.noties.markwon:image-glide
> * com.hankcs:hanlp
> * com.positiondev.epublib:epublib-core
> * com.github.Moriafly:LyricViewX
> * io.github.rosemoe:editor
