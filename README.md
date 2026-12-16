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
- **Unit Test Suite:** `2,368` JVM unit tests (`2,366` passing, `0` failures, `2` Windows-symlink skipped) via `:app:testAppDebugUnitTest`
- **Recent Fork Updates:**
  - **Waves 21–26 — Backup/WebDAV Atomicity, Core Engine Resilience, UI/DB Speedups, Android 15–17 Modernization & Behavioral Tests (Phases 45–56):**
    - **Backup, Restore, WebDAV & HTTP/MCP/WS Security (Wave 21):** Made `Backup.kt` zip replacement atomic, wrapped `Restore.kt` DB writes in a single transaction with media-space checks and synchronous pref commit, hardened `WebDav.kt`/`AppWebDav.kt` HTTP status/ISO-8601/retry/download caps, enforced `HttpServer`/`McpApplication` body limits, added `AssetsWeb` path-traversal guards, eliminated `McpToolServer`/`CheckSourceService` deadlocks, serialized WebSocket sends, moved `WebService` start/stop off main thread, and added hex-IP SSRF & TTL bounds in `BookController`.
    - **Core Engines, Caches & Executor Resilience (Wave 22):** Offloaded `BackstageWebView` DB fetch to IO, made `BookHelp` text/image writes atomic, bounded `OkHttpUtils` retries & `HttpHelper` proxy cache with dynamic DNS, switched `ConcurrentRateLimiter` to monotonic `System.nanoTime()`, striped `CookieStore` locks (64 stripes), capped content/TOC/RSS pagination, replaced per-instance fixed thread pools with `Dispatchers.IO.limitedParallelism(...)`, per-book TOC locking in `CacheBookService`, and moved `DownloadService` Binder IPC outside locks.
    - **UI Performance, Main-Thread IO & Lifecycle Safety (Wave 23):** Made `FontAdapter` async with `LruCache` & reused card drawables, migrated image pickers to `readUriAsync`, removed main-thread DB fallback in `ExploreAdapter`, replaced `CoverImageView` 1 ms busy-spin with `OnLayoutChangeListener`, coalesced `ChapterListAdapter` display-title updates, moved `RecyclerAdapter`/`DiffRecyclerAdapter` listener registration to `onCreateViewHolder`, debounced `ReadRecordActivity` search, and cleaned up observers/listeners across editors, search, login, and bookshelf adapters.
    - **Room Schema v116, Cold-Start DB Speedup & N+1 Batching (Wave 24):** Upgraded Room schema `115 → 116` with 12 new hot-query indexes across `BookSource`, `Book`, `BookHighlight`, `Bookmark`, `HighlightRule`, and `SearchKeyword`; wrapped `AppDatabase.onOpen` in a single transaction and moved one-time legacy `UPDATE`s into `migration_115_116`; eliminated redundant `BookSourceDao` self-joins, moved `ReadRecordDao.search()` predicate from `HAVING` to `WHERE`, pushed `BookType.notShelf` into SQL, and batched N+1 loops across `BookSourceCheckController`, `CacheBook`, `RuleUpdate`, `RssSourceDao`, and `BookshelfManageViewModel`.
    - **Android 15–17 Modernization, R8 & Submodule Hygiene (Wave 25):** Fixed `ActivityExtensions` landscape inset swap and API 30+ `BaseReadBookActivity`/`BottomWebViewDialog` insets, moved `WebService` FGS from `dataSync` to `specialUse`, migrated Wi-Fi locks to `WIFI_MODE_FULL_LOW_LATENCY` (API 29+), removed `screenOrientation="behind"` from 12 activities, flipped `ReaderInfoBarView` to `RECEIVER_NOT_EXPORTED`, modernized `isWifiConnect`/`AppConst`/`ToastUtils`, tightened R8 View keep rules, and removed dead tracked submodule artifacts (`rhino-1.7.14.jar`, `log4j.properties`).
    - **Pure-JVM Behavioral Test Coverage (Wave 26):** Added behavioral execution suites for `ContentHelp`, `PreferenceSnapshot`, `HttpServer`/`AssetsWeb`/`BookController` security guards, `HighlightSpacing`, and `ConcurrentRateLimiter`.
  - **Waves 18–20 — Bug Sweeps & Stability (Phases 37–44):** Fixed `VelocityTracker` double-recycle crash on Android 17 (`ReadBookActivity.onDestroy`), plus 35+ parser, local-book, reader/media/service, storage/SAF `"wt"`, DAO `coalesce`, export `fixPic`, WebSocket, TTS stream, and web controller bug fixes.
  - **Code Editor, Lint/ProGuard Hardening & Coverage Expansion (Phases 35–36):** Converted `ui.code.config.SettingsDialog` to a zero-arg `DialogFragment`, cleaned up `CodeEditActivity` search watchers and `EditorDraft` JS bridge on destroy, guarded unclosed `<js>` blocks and `16 MiB` transfer caps, resolved targeted Android Lint warnings (`InlinedApi`, `SwitchIntDef`, `PrivateResource`, `UnusedAttribute`, `ObsoleteLayoutParam`, `DrawAllocation`, `DuplicateIncludedIds`), tightened Hutool ProGuard/`RhinoClassShutter` exclusions, made `AnalyzeByXPath` pure JVM, and expanded unit coverage across `QueryTTF`, `AnalyzeByXPath`, `CharsetDetector`, `AsymmetricCrypto`/`Sign`/`JsEncodeUtils`, `Coroutine`, `UrlUtil`, and `JsoupExtensions`.
  - **Services, Glide/Bitmaps, UI Offloading & Room 115 Migration (Phases 32–34):** Hardened Glide (`OkHttpStreamFetcher` bounded TTL cache, `BlurTransformation`, bitmap pools), `DownloadService`, `CacheBookService`, `WebService`/`WebTileService`, and `BaseReadAloudService` locks/receivers; eliminated remaining synchronous UI DB reads across 16+ activities/dialogs/adapters; added transactional `BookChapterDao.replaceByBook`, chunked SQLite `IN` clauses, batched N+1 DAO lookups, and upgraded Room schema to v`115`.
  - **Reader/Media Engine, UMD/PDF Parsers & Sandbox/Sync Security (Phases 28–31):** Hardened `RhinoClassShutter`/`RhinoWrapFactory`/JS extensions, `PreferenceSnapshot` XXE/XML 1.0 safety, strict WebDAV TLS, `HttpServer`/`McpService`/`WebService` security, archive zip-bomb caps (`10k` entries / `512 MiB`), UMD/PDF bounds, `ImageProvider` striped locks & atomic cache writes, `ZhLayout`/`TextLine`/`CanvasRecorderLocked` rendering concurrency, and `HttpReadAloudService`/`AudioPlayService`/`VideoPlay` lifecycle safety.
  - **HTTP/WebView, Parsers, UI Lifecycles & Build/CI Modernization (Phases 19–27):** Hardened HTTP/WebView/cookies and search/source concurrency; hardened MOBI/TXT/EPUB parsers, export service, and archive utilities; hardened UI lifecycles and offloaded main-thread DB/IO with debug-only log `StrictMode`; modernized Gradle (`minSdk = 23`), cleaned unused deps, added `:app:jacocoTestAppDebugUnitTestReport`, cleared all tracked Android Lint errors, and hardened CI workflows.
  - **UI Lifecycle, Room 114 Indexes & Reader/Cache Performance:** Replaced leaking `MainViewModel`/`MainActivity` callbacks with `Channel` Flow + `repeatOnLifecycle`; hardened fragment/dialog/adapter/ViewModel lifecycle & snapshot isolation; upgraded Room schema to v`114` (dropping 7 redundant PK indexes and adding 5 hot query indexes); optimized same-page TTS redraws, reader render-thread attachment safety, empty-highlight fast paths, per-layout paint copies, and `CacheManager` memory/primitive hits; expanded pure-JVM coverage across `lib/mobi`, `CompositeCoroutine`, and `Sign`.
  - **Rule/JS/RSS Engines, Android 14–16 Compat & Import Hardening:** Guarded `RuleAnalyzer`, `AnalyzeByJSoup`, `RssParserDefault`, `SharedJsScope` (`WeakReference`), and `BookChapterList` precompiled `formatJs`; hardened `McpService`, `VideoPlayService`, `AudioPlayService`, `BaseReadAloudService`, `PendingIntent` immutability, `RECEIVER_NOT_EXPORTED`, `TelephonyCallback`, and deep-link/URI import validation.
  - **Reader/Media Core & WebDAV/Backup Sync:** Hardened `BaseReadAloudService`/`TTSReadAloudService` bounds & foreground notifications, `ReadBook`/`CacheBook`/`ReadManga`/`AudioPlay`/`VideoPlay` state & concurrency, `WebDav`/`AppWebDav`/`RemoteBook` sync, and pure-JVM XML preference snapshots.
  - **Security, Web API & Storage/Cache Reliability:** Locked down `ReaderProvider` with signature permission and caller checks; hardened `HttpServer` CORS, `BookController`, `BookSearchWebSocket`, cascade-safe Room upserts, `DirectLinkUpload`, `BookHelp` EPUB/cache locks, and `ConcurrentRateLimiter`.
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
