package com.example.data.mse

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.util.Log
import com.example.data.bridge.BridgeTemplateDto
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream

@JsonClass(generateAdapter = true)
internal data class GitHubContentItemDto(
    @Json(name = "name") val name: String = "",
    @Json(name = "path") val path: String = "",
    @Json(name = "type") val type: String = "",
    @Json(name = "download_url") val downloadUrl: String? = null,
)

/**
 * Dynamically discovers EVERY `.mse-game`, `.mse-style`, `.mse-include`, and MSE pack font
 * across `MagicSetEditorPacks` using the Zero-Rate-Limit Discovery Strategy:
 *
 * 1. Calls `GET https://api.github.com/repos/MagicSetEditorPacks/{repo}/contents/data`
 *    (strictly 1 ETag-cached API call per enabled repo).
 * 2. Fetches tiny plain-text `game` and `style` files directly from unmetered
 *    `https://raw.githubusercontent.com/MagicSetEditorPacks/{repo}/{branch}/data/{folder}/{game|style}`
 *    with bounded concurrency (`Semaphore(10)`).
 * 3. Persists the entire parsed catalog immediately to local disk JSON cache so subsequent launches
 *    load instantaneously offline.
 * 4. Scans `Magic - Fonts` and `Other - Fonts` via the same 1-call ETag-cached contents endpoint.
 * 5. Resolves real upstream blank base-frame PNG/JPG variants for any `.mse-style` for offline preview.
 */
class MseTemplateCatalogRepository(
    private val context: Context,
    private val moshi: Moshi,
    private val okHttpClient: OkHttpClient,
) {
    private val cacheFile: File
        get() = File(context.filesDir, "mse_template_catalog_v1.json")

    private val cachedFramesDir: File
        get() = File(context.filesDir, "cached_frames").apply { mkdirs() }

    private val cachedSymbolsDir: File
        get() = File(context.filesDir, "cached_symbols").apply { mkdirs() }

    private val cacheAdapter = moshi.adapter(CatalogDiskCache::class.java)
    private val contentListAdapter = moshi.adapter<List<GitHubContentItemDto>>(
        Types.newParameterizedType(List::class.java, GitHubContentItemDto::class.java)
    )

    private val syncMutex = Mutex()
    private val cacheWriteMutex = Mutex()
    private val rawFetchSemaphore = Semaphore(10)

    private var diskCache: CatalogDiskCache = loadDiskCacheSync()
    private var bridgeTemplatesCache: List<BridgeTemplateDto> = emptyList()

    private val _games = MutableStateFlow<List<DiscoveredGame>>(emptyList())
    val games: StateFlow<List<DiscoveredGame>> = _games.asStateFlow()

    private val _styles = MutableStateFlow<List<DiscoveredStyle>>(emptyList())
    val styles: StateFlow<List<DiscoveredStyle>> = _styles.asStateFlow()

    private val _packFonts = MutableStateFlow<List<DiscoveredPackFont>>(emptyList())
    val packFonts: StateFlow<List<DiscoveredPackFont>> = _packFonts.asStateFlow()

    private val _syncState = MutableStateFlow(
        CatalogSyncState(
            syncedGamesCount = diskCache.games.size,
            syncedStylesCount = diskCache.styles.size,
            syncedFontsCount = diskCache.packFonts.size,
            betaEnabled = diskCache.betaEnabled,
            outdatedEnabled = diskCache.outdatedEnabled,
        )
    )
    val syncState: StateFlow<CatalogSyncState> = _syncState.asStateFlow()

    init {
        publishMergedFlows()
    }

    /**
     * Merges locally installed templates reported by the Termux MSE Bridge (`GET /templates`)
     * on top of the dynamically indexed MagicSetEditorPacks catalog.
     */
    fun mergeBridgeTemplates(bridgeTemplates: List<BridgeTemplateDto>) {
        bridgeTemplatesCache = bridgeTemplates
        publishMergedFlows()
    }

    /**
     * Enables/disables opt-in `Beta-Update-Pack` or `Outdated-Templates` pack channels and triggers sync.
     */
    suspend fun setOptInPackEnabled(filter: CatalogPackFilter, enabled: Boolean) {
        val updated = when (filter) {
            CatalogPackFilter.BETA -> diskCache.copy(betaEnabled = enabled)
            CatalogPackFilter.OUTDATED -> diskCache.copy(outdatedEnabled = enabled)
            else -> return
        }
        persistDiskCache(updated)
        publishMergedFlows()
        if (enabled) {
            syncCatalog(forceRefresh = false)
        }
    }

    /**
     * Runs incremental, zero-rate-limit indexing across all enabled MagicSetEditorPacks repos.
     * Skips network sync on launch if fresh cache exists unless [forceRefresh] is true.
     */
    suspend fun syncCatalog(forceRefresh: Boolean = false) {
        syncMutex.withLock {
            withContext(Dispatchers.IO) {
                val enabledPacks = CatalogPackConfig.ALL_PACKS.filter { pack ->
                    when (pack.filterCategory) {
                        CatalogPackFilter.BETA -> diskCache.betaEnabled
                        CatalogPackFilter.OUTDATED -> diskCache.outdatedEnabled
                        else -> pack.defaultEnabled
                    }
                }

                // Determine which packs actually need a check
                val isStarterOnly = workingLastSyncedEpoch(diskCache) == 0L
                val packsToCheck = if (forceRefresh || isStarterOnly || diskCache.games.isEmpty() || diskCache.styles.isEmpty()) {
                    enabledPacks
                } else {
                    val existingRepos = diskCache.styles.map { it.packRepo }.toSet() +
                        diskCache.games.map { it.packRepo }.toSet()
                    enabledPacks.filter { it.repo !in existingRepos }
                }

                if (packsToCheck.isEmpty()) {
                    _syncState.value = _syncState.value.copy(
                        isSyncing = false,
                        progressFraction = 1f,
                        statusMessage = "Catalog up to date",
                        lastError = null,
                        syncedGamesCount = _games.value.size,
                        syncedStylesCount = _styles.value.size,
                        syncedFontsCount = _packFonts.value.size,
                    )
                    return@withContext
                }

                _syncState.value = _syncState.value.copy(
                    isSyncing = true,
                    progressFraction = 0.05f,
                    statusMessage = "Indexing Magic & Non-Magic packs…",
                    lastError = null,
                )

                var workingCache = diskCache
                var lastErr: String? = null

                for ((packIdx, pack) in packsToCheck.withIndex()) {
                    val baseProgress = packIdx.toFloat() / packsToCheck.size.coerceAtLeast(1)
                    val packSpan = 1f / packsToCheck.size.coerceAtLeast(1)

                    _syncState.value = _syncState.value.copy(
                        progressFraction = (baseProgress + packSpan * 0.08f).coerceIn(0.05f, 0.96f),
                        statusMessage = "Scanning ${pack.label}…",
                    )

                    val dataEtagKey = "${pack.repo}:data"
                    val previousEtag = if (forceRefresh) null else workingCache.repoEtags[dataEtagKey]

                    when (
                        val dirFetch = fetchGitHubDirectory(
                            repo = pack.repo,
                            path = "data",
                            previousEtag = previousEtag,
                        )
                    ) {
                        is DirectoryFetchResult.NotModified -> {
                            // 304 Not Modified — keep existing indexed entries for this repo
                        }

                        is DirectoryFetchResult.Success -> {
                            val dirs = dirFetch.items.filter { it.type == "dir" }
                            val gameDirs = dirs.filter { it.name.endsWith(".mse-game", ignoreCase = true) }
                            val styleDirs = dirs.filter { it.name.endsWith(".mse-style", ignoreCase = true) }
                            val includeDirs = dirs.filter { it.name.endsWith(".mse-include", ignoreCase = true) }

                            val totalRawFiles = (gameDirs.size + styleDirs.size).coerceAtLeast(1)
                            val completedCounter = AtomicInteger(0)

                            // Phase 1: Fetch & publish all games immediately so game picker populates right away
                            val parsedGames = coroutineScope {
                                gameDirs.map { item ->
                                    async {
                                        rawFetchSemaphore.withPermit {
                                            val parsed = fetchAndParseGame(pack, item.name)
                                            val done = completedCounter.incrementAndGet()
                                            if (done % 4 == 0 || done == gameDirs.size) {
                                                _syncState.value = _syncState.value.copy(
                                                    progressFraction = (baseProgress + packSpan * (0.12f + 0.18f * (done.toFloat() / totalRawFiles)))
                                                        .coerceIn(0.05f, 0.96f),
                                                    statusMessage = "Indexing ${pack.label} games ($done/${gameDirs.size})…",
                                                )
                                            }
                                            parsed
                                        }
                                    }
                                }.awaitAll().filterNotNull()
                            }

                            val newIncludes = includeDirs.map {
                                DiscoveredInclude(
                                    folderName = it.name,
                                    packRepo = pack.repo,
                                    packBranch = pack.branch,
                                )
                            }
                            workingCache = workingCache.copy(
                                games = workingCache.games.filterNot { it.packRepo == pack.repo } + parsedGames,
                                includes = workingCache.includes.filterNot { it.packRepo == pack.repo } + newIncludes,
                            )
                            diskCache = workingCache
                            publishMergedFlows()

                            // Phase 2: Fetch & publish styles progressively in chunks of 25
                            val accumulatedStyles = mutableListOf<DiscoveredStyle>()
                            val styleChunks = styleDirs.chunked(25)
                            for (chunk in styleChunks) {
                                val chunkParsed = coroutineScope {
                                    chunk.map { item ->
                                        async {
                                            rawFetchSemaphore.withPermit {
                                                val parsed = fetchAndParseStyle(pack, item.name)
                                                val done = completedCounter.incrementAndGet()
                                                if (done % 8 == 0 || done == totalRawFiles) {
                                                    _syncState.value = _syncState.value.copy(
                                                        progressFraction = (baseProgress + packSpan * (0.15f + 0.75f * (done.toFloat() / totalRawFiles)))
                                                            .coerceIn(0.05f, 0.96f),
                                                        statusMessage = "Indexing ${pack.label} ($done/$totalRawFiles)…",
                                                    )
                                                }
                                                parsed
                                            }
                                        }
                                    }.awaitAll().filterNotNull()
                                }
                                accumulatedStyles.addAll(chunkParsed)
                                val progressiveStyles = workingCache.styles.filterNot { it.packRepo == pack.repo } + accumulatedStyles
                                workingCache = workingCache.copy(styles = progressiveStyles)
                                diskCache = workingCache
                                publishMergedFlows()
                            }

                            val mergedEtags = workingCache.repoEtags.toMutableMap().apply {
                                dirFetch.etag?.let { put(dataEtagKey, it) }
                            }
                            workingCache = workingCache.copy(
                                repoEtags = mergedEtags,
                                lastSyncedEpochMs = System.currentTimeMillis(),
                            )
                            persistDiskCache(workingCache)
                            publishMergedFlows()
                        }

                        is DirectoryFetchResult.Error -> {
                            lastErr = "${pack.label}: ${dirFetch.message}"
                        }
                    }

                    // Scan MSE pack fonts (`Magic - Fonts`, `Other - Fonts`) via 1 cached API call
                    pack.fontFolder?.let { fontFolder ->
                        val fontEtagKey = "${pack.repo}:$fontFolder"
                        val prevFontEtag = if (forceRefresh) null else workingCache.repoEtags[fontEtagKey]
                        when (
                            val fontDir = fetchGitHubDirectory(
                                repo = pack.repo,
                                path = fontFolder,
                                previousEtag = prevFontEtag,
                            )
                        ) {
                            is DirectoryFetchResult.Success -> {
                                val foundFonts = fontDir.items
                                    .filter { it.type == "file" }
                                    .filter {
                                        val lower = it.name.lowercase()
                                        lower.endsWith(".ttf") || lower.endsWith(".otf")
                                    }
                                    .map { fileItem ->
                                        val family = inferFontFamilyName(fileItem.name)
                                        val rawUrl = fileItem.downloadUrl?.takeIf { it.isNotBlank() }
                                            ?: MseTemplateCatalog.buildRawRepoFileUrl(
                                                repo = pack.repo,
                                                branch = pack.branch,
                                                repoRelativePath = "$fontFolder/${fileItem.name}",
                                            )
                                        DiscoveredPackFont(
                                            familyName = family,
                                            fileName = fileItem.name,
                                            downloadUrl = rawUrl,
                                            packRepo = pack.repo,
                                            fontFolder = fontFolder,
                                        )
                                    }
                                val mergedFonts = workingCache.packFonts.filterNot { it.packRepo == pack.repo } + foundFonts
                                val mergedEtags = workingCache.repoEtags.toMutableMap().apply {
                                    fontDir.etag?.let { put(fontEtagKey, it) }
                                }
                                workingCache = workingCache.copy(
                                    packFonts = mergedFonts,
                                    repoEtags = mergedEtags,
                                )
                                persistDiskCache(workingCache)
                                publishMergedFlows()
                            }

                            is DirectoryFetchResult.NotModified -> Unit
                            is DirectoryFetchResult.Error -> Unit
                        }
                    }
                }

                _syncState.value = _syncState.value.copy(
                    isSyncing = false,
                    progressFraction = 1f,
                    statusMessage = if (lastErr == null) "All Games & Frames Synced" else "Synced with partial offline cache",
                    lastError = lastErr,
                    syncedGamesCount = _games.value.size,
                    syncedStylesCount = _styles.value.size,
                    syncedFontsCount = _packFonts.value.size,
                    betaEnabled = workingCache.betaEnabled,
                    outdatedEnabled = workingCache.outdatedEnabled,
                )
            }
        }
    }

    /**
     * Finds the matching [DiscoveredStyle] for an open set's `game` and `stylesheet`.
     */
    fun findStyle(gameId: String, stylesheetId: String): DiscoveredStyle? {
        val normGame = gameId.trim().lowercase()
        val normSheet = stylesheetId.trim().lowercase()
            .removePrefix("$normGame-")
            .removeSuffix(".mse-style")
        val all = _styles.value
        return all.firstOrNull {
            it.gameId.equals(normGame, ignoreCase = true) &&
                (it.stylesheetId.equals(normSheet, ignoreCase = true) ||
                    it.folderName.equals("$normGame-$normSheet.mse-style", ignoreCase = true) ||
                    it.folderName.equals("$normSheet.mse-style", ignoreCase = true))
        } ?: all.firstOrNull {
            it.stylesheetId.equals(normSheet, ignoreCase = true)
        }
    }

    /**
     * 100% offline local disk lookup for cached frame PNG/JPG files in `filesDir/cached_frames/`.
     * Strictly scoped per-style so Magic Old Border, Planeswalker, Saga, Battle, Future Sight,
     * and Non-Magic templates NEVER collide with M15 frames. Never performs any network call.
     */
    fun loadCachedFrameVariantsForStyle(
        gameId: String,
        stylesheetId: String,
        folderName: String? = null,
        expectLandscape: Boolean = false,
    ): List<FrameVariantOption> {
        val isMagic = gameId.equals("magic", ignoreCase = true)
        val candidateDirs = buildList {
            if (!folderName.isNullOrBlank()) {
                add(File(cachedFramesDir, sanitizeCacheKey(folderName)))
            }
            if (stylesheetId.isNotBlank()) {
                add(File(cachedFramesDir, "local_${sanitizeCacheKey(stylesheetId)}"))
                add(File(cachedFramesDir, sanitizeCacheKey("$gameId-$stylesheetId")))
                add(File(cachedFramesDir, sanitizeCacheKey(stylesheetId)))
            }
            if (isMagic && isM15AlteredFamily(stylesheetId, folderName)) {
                add(File(cachedFramesDir, MAGIC_M15_CACHE_KEY))
                add(File(cachedFramesDir, sanitizeCacheKey("magic-m15-altered.mse-style")))
            }
        }.distinctBy { it.absolutePath }

        for (dir in candidateDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            val allDirFiles = dir.listFiles()?.filter { it.isFile && it.length() > 128L && isImageFile(it.name) }.orEmpty()
            val ptFilesByKey = allDirFiles
                .filter { it.name.startsWith("pt_", ignoreCase = true) }
                .associateBy { it.nameWithoutExtension.removePrefix("pt_").lowercase() }
            val files = allDirFiles.filter {
                !it.name.startsWith("pt_", ignoreCase = true) && !MseStyleParser.isBlacklistedNonCardAsset(it.name)
            }
            if (files.isEmpty()) continue

            val variants = linkedMapOf<String, FrameVariantOption>()
            for (file in files) {
                val rawKey = file.nameWithoutExtension
                val cleanKey = normalizeVariantKey(rawKey, isMagic)
                if (variants.containsKey(cleanKey)) continue
                val decoded = inspectLocalFrameFile(file, expectLandscape = expectLandscape) ?: continue
                val ptFile = ptFilesByKey[cleanKey.lowercase()] ?: ptFilesByKey["default"]
                variants[cleanKey] = FrameVariantOption(
                    key = cleanKey,
                    label = prettifyVariantLabel(cleanKey),
                    imageUrl = file.toURI().toString(),
                    swatchColorHex = inferSwatchHex(cleanKey),
                    avgLuminance = decoded.avgLuminance,
                    localFilePath = file.absolutePath,
                    ptBoxImageUrl = ptFile?.toURI()?.toString(),
                    ptBoxLocalFilePath = ptFile?.absolutePath,
                )
            }
            if (variants.isNotEmpty()) {
                return sortFrameVariants(variants.values.toList(), gameId)
            }
        }
        return emptyList()
    }

    /**
     * Extracts valid full-card base-frame PNG/JPG images (and optional P/T box overlays)
     * from a locally imported `.mse-style` ZIP directly into `filesDir/cached_frames/local_<styleId>/`
     * for immediate 100% offline display.
     */
    fun extractLocalStyleZipFrames(
        styleId: String,
        zipBytes: ByteArray,
        gameId: String = "magic",
        expectLandscape: Boolean = false,
    ): List<FrameVariantOption> {
        val isZip = zipBytes.size >= 4 &&
            zipBytes[0] == 0x50.toByte() &&
            zipBytes[1] == 0x4B.toByte() &&
            zipBytes[2] == 0x03.toByte() &&
            zipBytes[3] == 0x04.toByte()
        if (!isZip) return emptyList()

        val safeStyleKey = "local_${sanitizeCacheKey(styleId.ifBlank { "custom_style" })}"
        val targetDir = File(cachedFramesDir, safeStyleKey).apply { mkdirs() }
        val isMagic = gameId.equals("magic", ignoreCase = true)
        val extracted = linkedMapOf<String, FrameVariantOption>()
        val extractedPtBoxes = linkedMapOf<String, File>()

        runCatching {
            ZipInputStream(zipBytes.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val fileName = entry.name.substringAfterLast('/')
                        if (isImageFile(fileName)) {
                            if (MseStyleParser.isPtBoxAsset(fileName)) {
                                val ptBytes = zis.readBytes()
                                if (ptBytes.size > 128) {
                                    val ptKey = mapPtFilenameToVariantKey(fileName)
                                    val ext = fileName.substringAfterLast('.', "png").lowercase()
                                    val ptOut = File(targetDir, "pt_${sanitizeCacheKey(ptKey)}.$ext")
                                    ptOut.writeBytes(ptBytes)
                                    extractedPtBoxes[ptKey] = ptOut
                                }
                            } else if (!MseStyleParser.isBlacklistedNonCardAsset(fileName)) {
                                val bytes = zis.readBytes()
                                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                                if (isValidCardDimensions(bounds.outWidth, bounds.outHeight, expectLandscape = expectLandscape)) {
                                    val rawKey = mapMagicFilenameToVariantKey(fileName, isMagic)
                                    if (!extracted.containsKey(rawKey)) {
                                        val ext = fileName.substringAfterLast('.', "jpg").lowercase()
                                        val outFile = File(targetDir, "${sanitizeCacheKey(rawKey)}.$ext")
                                        outFile.writeBytes(bytes)
                                        val sampleOpts = BitmapFactory.Options().apply { inSampleSize = 8 }
                                        val thumb = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sampleOpts)
                                        val lum = thumb?.let { bmp ->
                                            val l = computeBitmapAverageLuminance(bmp)
                                            bmp.recycle()
                                            l
                                        } ?: 0.70f
                                        extracted[rawKey] = FrameVariantOption(
                                            key = rawKey,
                                            label = prettifyVariantLabel(rawKey),
                                            imageUrl = outFile.toURI().toString(),
                                            swatchColorHex = inferSwatchHex(rawKey),
                                            avgLuminance = lum,
                                            localFilePath = outFile.absolutePath,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed extracting frames from local .mse-style ZIP ($styleId): ${err.message}", err)
        }

        val withPt = extracted.values.map { opt ->
            val ptFile = extractedPtBoxes[opt.key.lowercase()] ?: extractedPtBoxes["default"]
            if (ptFile != null) {
                opt.copy(
                    ptBoxImageUrl = ptFile.toURI().toString(),
                    ptBoxLocalFilePath = ptFile.absolutePath,
                )
            } else {
                opt
            }
        }
        return sortFrameVariants(withPt, gameId)
    }

    /**
     * Strict Exact Per-Style Real Full-Card Frame Resolver (ZERO fake Compose frames):
     * - Step A (100% Offline First): Checks `filesDir/cached_frames/<exactStyleCacheKey>` first.
     * - Step B (Exact Style Assets First): Resolves frames parsed directly from this style's
     *   `choice images:` / `default:`, then scans THIS style's own upstream folder & subdirs
     *   (`cards`, `frames`, `bg`), then probes unmetered raw URLs inside THIS style's own folder,
     *   then checks THIS style's own `dependsOn` packages.
     * - Step C (Last-Resort M15 Fallback): Only if a portrait Magic style yields ZERO valid frames
     *   in its own folder & dependencies does it fall back to `magic-m15-altered.mse-style`.
     * - Step D (Persistent Disk Cache + P/T Box Cache): Validates dimensions (portrait or landscape)
     *   and saves both base frames and real P/T box PNGs locally for 100% offline reuse.
     */
    suspend fun resolveOfflineFrameVariants(
        style: DiscoveredStyle,
        allowNetwork: Boolean = true,
    ): List<FrameVariantOption> =
        withContext(Dispatchers.IO) {
            val expectLandscape = style.isLandscape
            // Step A: 100% Offline First — inspect per-style local disk cache before touching network
            val localCached = loadCachedFrameVariantsForStyle(
                gameId = style.gameId,
                stylesheetId = style.stylesheetId,
                folderName = style.folderName,
                expectLandscape = expectLandscape,
            )
            if (localCached.isNotEmpty()) {
                return@withContext localCached
            }
            if (!allowNetwork) {
                return@withContext emptyList()
            }

            val hydratedStyle = hydrateStyleIncludesIfNeeded(style)
            val isMagic = hydratedStyle.gameId.equals("magic", ignoreCase = true)
            val styleCacheKey = resolveStyleCacheKey(
                gameId = hydratedStyle.gameId,
                stylesheetId = hydratedStyle.stylesheetId,
                folderName = hydratedStyle.folderName,
            )
            val candidates = linkedMapOf<String, FrameVariantOption>()
            val discoveredPtUrls = linkedMapOf<String, String>()

            // Capture explicit ptBoxImages parsed from the style file
            if (hydratedStyle.packRepo.isNotBlank() && !hydratedStyle.isFromBridge) {
                hydratedStyle.ptBoxImages.forEach { (ptKey, imgFile) ->
                    val normKey = normalizeVariantKey(ptKey, isMagic)
                    discoveredPtUrls[normKey] = resolveAssetUrlForStyle(hydratedStyle, imgFile)
                }
                addTemplatePrefixSuffixPtUrls(discoveredPtUrls, hydratedStyle)
            }

            // 1. Direct choice images, default image, & template_prefix/template_suffix parsed from `.mse-style/style`
            if (hydratedStyle.packRepo.isNotBlank() && !hydratedStyle.isFromBridge) {
                hydratedStyle.baseFrameChoices.forEach { (choiceKey, imgFile) ->
                    if (!MseStyleParser.isBlacklistedNonCardAsset(imgFile)) {
                        val cleanKey = normalizeVariantKey(choiceKey, isMagic)
                        val url = resolveAssetUrlForStyle(hydratedStyle, imgFile)
                        if (!candidates.containsKey(cleanKey)) {
                            candidates[cleanKey] = FrameVariantOption(
                                key = cleanKey,
                                label = prettifyVariantLabel(cleanKey),
                                imageUrl = url,
                                swatchColorHex = inferSwatchHex(cleanKey),
                            )
                        }
                    }
                }

                // Direct unmetered CDN resolution using MSE `template_prefix` + color code + `template_suffix`
                if (candidates.isEmpty() && isMagic && (!hydratedStyle.cardTemplatePrefix.isNullOrEmpty() || !hydratedStyle.cardTemplateSuffix.isNullOrEmpty())) {
                    addTemplatePrefixSuffixFrames(candidates, hydratedStyle)
                }

                hydratedStyle.defaultFrameImage?.let { defaultImg ->
                    if (candidates.isEmpty() && !MseStyleParser.isBlacklistedNonCardAsset(defaultImg)) {
                        val url = resolveAssetUrlForStyle(hydratedStyle, defaultImg)
                        candidates["default"] = FrameVariantOption(
                            key = "default",
                            label = "Default",
                            imageUrl = url,
                            swatchColorHex = 0xFF8B929E,
                        )
                    }
                }
            }

            // 2. Own Style Folder & Subfolder Discovery FIRST (before any M15 fallback!)
            if (candidates.isEmpty() && hydratedStyle.packRepo.isNotBlank() && !hydratedStyle.isFromBridge && hydratedStyle.folderName.isNotBlank()) {
                val styleListing = fetchOrLoadFolderListing(
                    repo = style.packRepo,
                    branch = style.packBranch,
                    relativeDataPath = style.folderName,
                )
                collectPtBoxUrlsFromListing(
                    into = discoveredPtUrls,
                    repo = style.packRepo,
                    branch = style.packBranch,
                    relativeDataPath = style.folderName,
                    files = styleListing.imageFiles,
                )

                if (isMagic) {
                    addMagicBaseFrames(
                        into = candidates,
                        repo = style.packRepo,
                        branch = style.packBranch,
                        relativeDataPath = style.folderName,
                        files = styleListing.imageFiles,
                    )
                    // Some Magic styles (e.g. Saga, Battle, Showcase, Planeswalker) use non-standard base frame filenames
                    if (candidates.isEmpty()) {
                        addNonMagicFolderFrames(
                            into = candidates,
                            repo = style.packRepo,
                            branch = style.packBranch,
                            relativeDataPath = style.folderName,
                            files = styleListing.imageFiles,
                        )
                    }

                    val subFolderPriority = listOf("cards", "frames", "bg")
                    val matchingSubDirs = subFolderPriority.filter { target ->
                        styleListing.subDirs.any { it.equals(target, ignoreCase = true) }
                    }
                    for (sub in matchingSubDirs) {
                        if (candidates.isNotEmpty()) break
                        val actualName = styleListing.subDirs.first { it.equals(sub, ignoreCase = true) }
                        val subPath = "${style.folderName}/$actualName"
                        val subListing = fetchOrLoadFolderListing(
                            repo = style.packRepo,
                            branch = style.packBranch,
                            relativeDataPath = subPath,
                        )
                        collectPtBoxUrlsFromListing(
                            into = discoveredPtUrls,
                            repo = style.packRepo,
                            branch = style.packBranch,
                            relativeDataPath = subPath,
                            files = subListing.imageFiles,
                        )
                        addMagicBaseFrames(
                            into = candidates,
                            repo = style.packRepo,
                            branch = style.packBranch,
                            relativeDataPath = subPath,
                            files = subListing.imageFiles,
                        )
                        if (candidates.isEmpty()) {
                            addNonMagicFolderFrames(
                                into = candidates,
                                repo = style.packRepo,
                                branch = style.packBranch,
                                relativeDataPath = subPath,
                                files = subListing.imageFiles,
                            )
                        }
                    }

                    // Direct unmetered raw probe inside THIS style's own folder (zero GitHub REST burn when rate-limited!)
                    if (candidates.isEmpty()) {
                        addDirectRawProbeForStyleFolder(
                            into = candidates,
                            repo = style.packRepo,
                            branch = style.packBranch,
                            folderName = style.folderName,
                        )
                    }
                } else {
                    addNonMagicFolderFrames(
                        into = candidates,
                        repo = style.packRepo,
                        branch = style.packBranch,
                        relativeDataPath = style.folderName,
                        files = styleListing.imageFiles,
                    )

                    val subFolderPriority = listOf("cards", "frames", "bg", "card", "images")
                    val matchingSubDirs = subFolderPriority.filter { target ->
                        styleListing.subDirs.any { it.equals(target, ignoreCase = true) }
                    }
                    for (sub in matchingSubDirs) {
                        val actualName = styleListing.subDirs.first { it.equals(sub, ignoreCase = true) }
                        val subPath = "${style.folderName}/$actualName"
                        val subListing = fetchOrLoadFolderListing(
                            repo = style.packRepo,
                            branch = style.packBranch,
                            relativeDataPath = subPath,
                        )
                        addNonMagicFolderFrames(
                            into = candidates,
                            repo = style.packRepo,
                            branch = style.packBranch,
                            relativeDataPath = subPath,
                            files = subListing.imageFiles,
                        )
                        if (candidates.size >= 8) break
                    }
                }
            }

            // Validate candidates discovered from the style's own definition & folder
            var validated = validateCandidateBatch(
                candidates = candidates,
                gameId = hydratedStyle.gameId,
                styleCacheKey = styleCacheKey,
                expectLandscape = expectLandscape,
            )

            // If direct .jpg probe failed for a Magic style, also probe .png directly in THIS style's own folder
            if (validated.isEmpty() && isMagic && hydratedStyle.packRepo.isNotBlank() && !hydratedStyle.isFromBridge && hydratedStyle.folderName.isNotBlank()) {
                val pngProbeCandidates = linkedMapOf<String, FrameVariantOption>()
                addDirectRawProbeForStyleFolder(
                    into = pngProbeCandidates,
                    repo = hydratedStyle.packRepo,
                    branch = hydratedStyle.packBranch,
                    folderName = hydratedStyle.folderName,
                    extension = "png",
                )
                validated = validateCandidateBatch(
                    candidates = pngProbeCandidates,
                    gameId = hydratedStyle.gameId,
                    styleCacheKey = styleCacheKey,
                    expectLandscape = expectLandscape,
                )
            }

            // 3. Inspect THIS style's own `dependsOn` / `includeFiles` packages if own folder yielded zero valid frames
            if (validated.isEmpty() && hydratedStyle.packRepo.isNotBlank() && !hydratedStyle.isFromBridge) {
                val depCandidates = linkedMapOf<String, FrameVariantOption>()
                val depPaths = buildList {
                    hydratedStyle.dependsOn
                        .filter { it.endsWith(".mse-style") || it.endsWith(".mse-include") }
                        .forEach { dep ->
                            add(dep)
                            add("$dep/cards")
                        }
                }.distinct().take(4)

                for (relPath in depPaths) {
                    val rootPkg = relPath.substringBefore('/')
                    val depRepo = findRepoForFolder(rootPkg) ?: hydratedStyle.packRepo
                    val depBranch = findBranchForRepo(depRepo)
                    val listing = fetchOrLoadFolderListing(
                        repo = depRepo,
                        branch = depBranch,
                        relativeDataPath = relPath,
                    )
                    collectPtBoxUrlsFromListing(
                        into = discoveredPtUrls,
                        repo = depRepo,
                        branch = depBranch,
                        relativeDataPath = relPath,
                        files = listing.imageFiles,
                    )
                    if (isMagic) {
                        addMagicBaseFrames(depCandidates, depRepo, depBranch, relPath, listing.imageFiles)
                        if (depCandidates.isEmpty()) {
                            addNonMagicFolderFrames(depCandidates, depRepo, depBranch, relPath, listing.imageFiles)
                        }
                    } else {
                        addNonMagicFolderFrames(depCandidates, depRepo, depBranch, relPath, listing.imageFiles)
                    }
                    if (depCandidates.isNotEmpty()) break
                }
                if (depCandidates.isNotEmpty()) {
                    validated = validateCandidateBatch(
                        candidates = depCandidates,
                        gameId = hydratedStyle.gameId,
                        styleCacheKey = styleCacheKey,
                        expectLandscape = expectLandscape,
                    )
                }
            }

            // 4. Last-Resort Fallback ONLY for portrait Magic styles when own folder & deps had zero valid full-card frames.
            // CRITICAL CACHE ISOLATION: Fallback M15 images MUST be saved ONLY inside `MAGIC_M15_CACHE_KEY`
            // and NEVER inside a non-M15 style's own `cached_frames/<styleCacheKey>/` directory.
            if (validated.isEmpty() && isMagic && !expectLandscape) {
                val fallbackCandidates = linkedMapOf<String, FrameVariantOption>()
                addDirectUnmeteredMagicRawFrames(fallbackCandidates)
                validated = validateCandidateBatch(
                    candidates = fallbackCandidates,
                    gameId = hydratedStyle.gameId,
                    styleCacheKey = MAGIC_M15_CACHE_KEY,
                    expectLandscape = false,
                ).map { it.copy(isFallback = true) }
            }

            if (validated.isEmpty()) {
                return@withContext emptyList()
            }

            val isFallbackBatch = validated.all { it.isFallback }
            val effectivePtCacheKey = if (isFallbackBatch) MAGIC_M15_CACHE_KEY else styleCacheKey

            // 5. Cache matching P/T box overlays alongside base frames for Magic styles (non-blocking if absent)
            if (isMagic && discoveredPtUrls.isEmpty() && hydratedStyle.packRepo.isNotBlank() && hydratedStyle.folderName.isNotBlank()) {
                val ptFolder = if (isFallbackBatch) "magic-m15-altered.mse-style" else hydratedStyle.folderName
                addDirectMagicPtBoxUrls(
                    into = discoveredPtUrls,
                    repo = if (isFallbackBatch) "Full-Magic-Pack" else hydratedStyle.packRepo,
                    branch = if (isFallbackBatch) "main" else hydratedStyle.packBranch,
                    folderName = ptFolder,
                )
            }
            val enrichedWithPt = attachCachedPtBoxes(
                variants = validated,
                ptUrls = discoveredPtUrls,
                styleCacheKey = effectivePtCacheKey,
            )

            sortFrameVariants(enrichedWithPt, hydratedStyle.gameId)
        }

    private suspend fun validateCandidateBatch(
        candidates: LinkedHashMap<String, FrameVariantOption>,
        gameId: String,
        styleCacheKey: String,
        expectLandscape: Boolean,
    ): List<FrameVariantOption> {
        if (candidates.isEmpty()) return emptyList()
        val sortedCandidates = sortFrameVariants(candidates.values.toList(), gameId).take(12)
        return coroutineScope {
            sortedCandidates.map { option ->
                async {
                    val check = validateCardFrameImage(
                        url = option.imageUrl,
                        styleCacheKey = styleCacheKey,
                        variantKey = option.key,
                        expectLandscape = expectLandscape,
                    )
                    if (check.valid) {
                        option.copy(
                            avgLuminance = check.avgLuminance,
                            localFilePath = check.localFilePath,
                        )
                    } else {
                        null
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private suspend fun hydrateStyleIncludesIfNeeded(style: DiscoveredStyle): DiscoveredStyle {
        if (style.packRepo.isBlank() || style.isFromBridge || style.includeFiles.isEmpty()) return style
        val needsHydration = style.hitboxes.size < 3 ||
            style.stylingFields.isEmpty() ||
            (style.cardTemplatePrefix == null && style.cardTemplateSuffix == null && style.baseFrameChoices.isEmpty())
        if (!needsHydration) return style

        val mergedHitboxes = style.hitboxes.map { it.toDomain() }.toMutableList()
        val mergedStyling = style.stylingFields.map { it.toDomain() }.toMutableList()
        val mergedFrames = LinkedHashMap(style.baseFrameChoices)
        val mergedPt = LinkedHashMap(style.ptBoxImages)
        val mergedFonts = LinkedHashSet(style.referencedFonts)
        var cardPrefix = style.cardTemplatePrefix
        var cardSuffix = style.cardTemplateSuffix
        var ptPrefix = style.ptTemplatePrefix
        var ptSuffix = style.ptTemplateSuffix
        var cardColorZIndex = style.cardColorZIndex
        var rarityHitbox = style.rarityHitbox?.toDomain()
        var anyMerged = false

        for (incPath in style.includeFiles.take(3)) {
            val incUrl = resolveAssetUrlForStyle(style, incPath)
            val incText = rawFetchSemaphore.withPermit { fetchRawText(incUrl) } ?: continue
            val incSpec = MseStyleParser.parseStyleText(incText, sourceLabel = style.folderName)
            anyMerged = true
            incSpec.hitboxes.forEach { box ->
                if (mergedHitboxes.none { it.field.equals(box.field, ignoreCase = true) }) {
                    mergedHitboxes.add(box)
                }
            }
            incSpec.stylingFields.forEach { sf ->
                if (mergedStyling.none { it.name.equals(sf.name, ignoreCase = true) }) {
                    mergedStyling.add(sf)
                }
            }
            incSpec.baseFrameChoices.forEach { (k, v) -> mergedFrames.putIfAbsent(k, v) }
            incSpec.ptBoxImages.forEach { (k, v) -> mergedPt.putIfAbsent(k, v) }
            mergedFonts.addAll(incSpec.referencedFonts)
            if (cardPrefix == null && incSpec.cardTemplatePrefix != null) cardPrefix = incSpec.cardTemplatePrefix
            if (cardSuffix == null && incSpec.cardTemplateSuffix != null) cardSuffix = incSpec.cardTemplateSuffix
            if (ptPrefix == null && incSpec.ptTemplatePrefix != null) ptPrefix = incSpec.ptTemplatePrefix
            if (ptSuffix == null && incSpec.ptTemplateSuffix != null) ptSuffix = incSpec.ptTemplateSuffix
            if (cardColorZIndex == 0 && incSpec.cardColorZIndex != 0) cardColorZIndex = incSpec.cardColorZIndex
            if (rarityHitbox == null && incSpec.rarityHitbox != null) rarityHitbox = incSpec.rarityHitbox
        }

        if (!anyMerged) return style

        val updatedStyle = style.copy(
            hitboxes = mergedHitboxes.sortedBy { it.zIndex }.map { MseHitboxRecord.fromDomain(it) },
            stylingFields = mergedStyling.map { MseStylingFieldRecord.fromDomain(it) },
            baseFrameChoices = mergedFrames,
            ptBoxImages = mergedPt,
            referencedFonts = mergedFonts.toList(),
            cardTemplatePrefix = cardPrefix,
            cardTemplateSuffix = cardSuffix,
            ptTemplatePrefix = ptPrefix,
            ptTemplateSuffix = ptSuffix,
            cardColorZIndex = cardColorZIndex,
            rarityHitbox = rarityHitbox?.let { MseHitboxRecord.fromDomain(it) },
        )

        val updatedStylesList = diskCache.styles.map { existing ->
            if (existing.folderName.equals(style.folderName, ignoreCase = true) &&
                existing.packRepo.equals(style.packRepo, ignoreCase = true)
            ) {
                updatedStyle
            } else {
                existing
            }
        }
        persistDiskCache(diskCache.copy(styles = updatedStylesList))
        publishMergedFlows()
        return updatedStyle
    }

    private fun addTemplatePrefixSuffixFrames(
        into: LinkedHashMap<String, FrameVariantOption>,
        style: DiscoveredStyle,
    ) {
        val prefix = style.cardTemplatePrefix.orEmpty()
        val rawSuffix = style.cardTemplateSuffix.orEmpty().ifBlank { "card.jpg" }
        val colorCodes = listOf(
            Triple("colorless", "Colorless", "c"),
            Triple("white", "White", "w"),
            Triple("blue", "Blue", "u"),
            Triple("black", "Black", "b"),
            Triple("red", "Red", "r"),
            Triple("green", "Green", "g"),
            Triple("multicolor", "Gold", "m"),
            Triple("artifact", "Artifact", "a"),
            Triple("land", "Land", "l"),
        )
        for ((key, label, code) in colorCodes) {
            if (!into.containsKey(key)) {
                val combinedRef = "$prefix$code$rawSuffix"
                val url = resolveAssetUrlForStyle(style, combinedRef)
                into[key] = FrameVariantOption(
                    key = key,
                    label = label,
                    imageUrl = url,
                    swatchColorHex = inferSwatchHex(key),
                )
            }
        }
    }

    private fun addTemplatePrefixSuffixPtUrls(
        into: LinkedHashMap<String, String>,
        style: DiscoveredStyle,
    ) {
        if (style.ptTemplatePrefix.isNullOrEmpty() && style.ptTemplateSuffix.isNullOrEmpty()) return
        val prefix = style.ptTemplatePrefix.orEmpty()
        val suffix = style.ptTemplateSuffix.orEmpty().ifBlank { "pt.png" }
        val ptCodes = mapOf(
            "colorless" to "c",
            "white" to "w",
            "blue" to "u",
            "black" to "b",
            "red" to "r",
            "green" to "g",
            "multicolor" to "m",
            "artifact" to "a",
            "land" to "l",
        )
        ptCodes.forEach { (key, code) ->
            into.putIfAbsent(key, resolveAssetUrlForStyle(style, "$prefix$code$suffix"))
        }
    }

    /**
     * Loads already-cached Magic mana symbol PNGs from `filesDir/cached_symbols/` synchronously (100% offline).
     */
    fun loadCachedMagicSymbolsSync(): Map<String, File> {
        val result = linkedMapOf<String, File>()
        for ((token, fileName) in MAGIC_SYMBOL_FILES) {
            val f = File(cachedSymbolsDir, fileName)
            if (f.exists() && f.length() > 64L) {
                result[token] = f
            }
        }
        return result
    }

    /**
     * Lazily caches real upstream Magic mana symbol PNGs (`mana_w.png`..`mana_9.png`, `mana_t.png`,
     * `mana_x.png`, `mana_c.png`) from `MagicSetEditorPacks/Full-Magic-Pack` into `filesDir/cached_symbols/`.
     */
    suspend fun ensureMagicSymbolAssetsCached(allowNetwork: Boolean = true): Map<String, File> =
        withContext(Dispatchers.IO) {
            val existing = loadCachedMagicSymbolsSync()
            if (existing.size == MAGIC_SYMBOL_FILES.size || !allowNetwork) {
                return@withContext existing
            }
            val missing = MAGIC_SYMBOL_FILES.filterKeys { it !in existing }
            val fetched = coroutineScope {
                missing.map { (token, fileName) ->
                    async {
                        val targetFile = File(cachedSymbolsDir, fileName)
                        val url = "$MAGIC_SYMBOL_RAW_BASE/$fileName"
                        val ok = rawFetchSemaphore.withPermit {
                            val req = Request.Builder()
                                .url(url)
                                .header("User-Agent", "TCG-Studio-Android")
                                .get()
                                .build()
                            runCatching {
                                okHttpClient.newCall(req).execute().use { resp ->
                                    if (!resp.isSuccessful) return@use false
                                    val bytes = resp.body?.bytes() ?: return@use false
                                    if (bytes.size < 64) return@use false
                                    targetFile.writeBytes(bytes)
                                    true
                                }
                            }.onFailure { err ->
                                Log.w(TAG, "Optional mana symbol cache skipped for $fileName: ${err.message}")
                            }.getOrDefault(false)
                        }
                        if (ok) token to targetFile else null
                    }
                }.awaitAll().filterNotNull().toMap()
            }
            existing + fetched
        }

    private fun addDirectRawProbeForStyleFolder(
        into: LinkedHashMap<String, FrameVariantOption>,
        repo: String,
        branch: String,
        folderName: String,
        extension: String = "jpg",
    ) {
        val baseUrl = MseTemplateCatalog.buildRawDataUrl(repo, branch, folderName, "").trimEnd('/')
        val probeSpecs = listOf(
            Triple("colorless", "Colorless", "ccard.$extension"),
            Triple("white", "White", "wcard.$extension"),
            Triple("blue", "Blue", "ucard.$extension"),
            Triple("black", "Black", "bcard.$extension"),
            Triple("red", "Red", "rcard.$extension"),
            Triple("green", "Green", "gcard.$extension"),
            Triple("multicolor", "Gold", "mcard.$extension"),
            Triple("artifact", "Artifact", "acard.$extension"),
            Triple("land", "Land", "lcard.$extension"),
        )
        for ((key, label, fileName) in probeSpecs) {
            if (!into.containsKey(key)) {
                into[key] = FrameVariantOption(
                    key = key,
                    label = label,
                    imageUrl = "$baseUrl/$fileName",
                    swatchColorHex = inferSwatchHex(key),
                )
            }
        }
    }

    private fun addDirectMagicPtBoxUrls(
        into: LinkedHashMap<String, String>,
        repo: String,
        branch: String,
        folderName: String,
    ) {
        val baseUrl = MseTemplateCatalog.buildRawDataUrl(repo, branch, folderName, "").trimEnd('/')
        val ptMap = mapOf(
            "colorless" to "cpt.png",
            "white" to "wpt.png",
            "blue" to "upt.png",
            "black" to "bpt.png",
            "red" to "rpt.png",
            "green" to "gpt.png",
            "multicolor" to "mpt.png",
            "artifact" to "apt.png",
            "land" to "lpt.png",
        )
        ptMap.forEach { (key, fileName) ->
            into.putIfAbsent(key, "$baseUrl/$fileName")
        }
    }

    private fun collectPtBoxUrlsFromListing(
        into: LinkedHashMap<String, String>,
        repo: String,
        branch: String,
        relativeDataPath: String,
        files: List<String>,
    ) {
        files.filter { MseStyleParser.isPtBoxAsset(it) }.forEach { file ->
            val key = mapPtFilenameToVariantKey(file)
            into.putIfAbsent(
                key,
                MseTemplateCatalog.buildRawDataUrl(repo, branch, relativeDataPath, file),
            )
        }
    }

    private suspend fun attachCachedPtBoxes(
        variants: List<FrameVariantOption>,
        ptUrls: Map<String, String>,
        styleCacheKey: String,
    ): List<FrameVariantOption> {
        if (ptUrls.isEmpty()) return variants
        val dir = File(cachedFramesDir, sanitizeCacheKey(styleCacheKey)).apply { mkdirs() }
        return coroutineScope {
            variants.map { variant ->
                async {
                    val url = ptUrls[variant.key.lowercase()] ?: ptUrls["default"] ?: return@async variant
                    val ptFile = File(dir, "pt_${sanitizeCacheKey(variant.key)}.png")
                    if (ptFile.exists() && ptFile.length() > 128L) {
                        return@async variant.copy(
                            ptBoxImageUrl = url,
                            ptBoxLocalFilePath = ptFile.absolutePath,
                        )
                    }
                    val savedPath = downloadPtBoxToCache(url, ptFile)
                    if (savedPath != null) {
                        variant.copy(
                            ptBoxImageUrl = url,
                            ptBoxLocalFilePath = savedPath,
                        )
                    } else {
                        variant
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun downloadPtBoxToCache(url: String, targetFile: File): String? {
        return rawFetchSemaphore.withPermit {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "TCG-Studio-Android")
                .get()
                .build()
            runCatching {
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    if (bytes.size < 128) return@use null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@use null
                    targetFile.writeBytes(bytes)
                    targetFile.absolutePath
                }
            }.onFailure { err ->
                Log.w(TAG, "Optional P/T box download skipped for $url: ${err.message}")
            }.getOrNull()
        }
    }

    private fun addDirectUnmeteredMagicRawFrames(into: LinkedHashMap<String, FrameVariantOption>) {
        val baseUrl = "https://raw.githubusercontent.com/MagicSetEditorPacks/Full-Magic-Pack/main/data/magic-m15-altered.mse-style"
        val directFiles = listOf(
            Triple("colorless", "Colorless", "ccard.jpg"),
            Triple("white", "White", "wcard.jpg"),
            Triple("blue", "Blue", "ucard.jpg"),
            Triple("black", "Black", "bcard.jpg"),
            Triple("red", "Red", "rcard.jpg"),
            Triple("green", "Green", "gcard.jpg"),
            Triple("multicolor", "Gold", "mcard.jpg"),
            Triple("artifact", "Artifact", "acard.jpg"),
            Triple("land", "Land", "lcard.jpg"),
        )
        for ((key, label, fileName) in directFiles) {
            if (!into.containsKey(key)) {
                into[key] = FrameVariantOption(
                    key = key,
                    label = label,
                    imageUrl = "$baseUrl/$fileName",
                    swatchColorHex = inferSwatchHex(key),
                )
            }
        }
    }

    private fun inspectLocalFrameFile(
        file: File,
        expectLandscape: Boolean = false,
    ): FrameImageValidationEntry? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (!isValidCardDimensions(bounds.outWidth, bounds.outHeight, expectLandscape = expectLandscape)) {
                return null
            }
            val sampleOpts = BitmapFactory.Options().apply { inSampleSize = 8 }
            val thumb = BitmapFactory.decodeFile(file.absolutePath, sampleOpts)
            val avgLum = thumb?.let { bmp ->
                val lum = computeBitmapAverageLuminance(bmp)
                bmp.recycle()
                lum
            } ?: 0.70f
            FrameImageValidationEntry(
                valid = true,
                width = bounds.outWidth,
                height = bounds.outHeight,
                avgLuminance = avgLum,
                localFilePath = file.absolutePath,
            )
        }.onFailure { err ->
            Log.w(TAG, "Failed inspecting local cached frame ${file.name}: ${err.message}", err)
        }.getOrNull()
    }

    private fun mapPtFilenameToVariantKey(fileName: String): String {
        val base = fileName.substringBeforeLast('.').lowercase()
        return when (base) {
            "wpt", "white_pt" -> "white"
            "upt", "blue_pt" -> "blue"
            "bpt", "black_pt" -> "black"
            "rpt", "red_pt" -> "red"
            "gpt", "green_pt" -> "green"
            "mpt", "gold_pt", "multi_pt" -> "multicolor"
            "apt", "artifact_pt" -> "artifact"
            "cpt", "colorless_pt" -> "colorless"
            "lpt", "land_pt" -> "land"
            else -> "default"
        }
    }

    private fun mapMagicFilenameToVariantKey(fileName: String, isMagic: Boolean): String {
        val base = fileName.substringBeforeLast('.').lowercase()
        if (!isMagic) return normalizeVariantKey(base, isMagic = false)
        return when (base) {
            "ccard", "colorless", "card_c" -> "colorless"
            "wcard", "white", "card_w" -> "white"
            "ucard", "blue", "card_u" -> "blue"
            "bcard", "black", "card_b" -> "black"
            "rcard", "red", "card_r" -> "red"
            "gcard", "green", "card_g" -> "green"
            "mcard", "gold", "multi", "multicolor", "card_m" -> "multicolor"
            "acard", "artifact", "card_a" -> "artifact"
            "lcard", "land", "card_l" -> "land"
            else -> normalizeVariantKey(base, isMagic = true)
        }
    }

    private suspend fun fetchAndParseGame(pack: CatalogPackConfig, folderName: String): DiscoveredGame? {
        val rawUrl = MseTemplateCatalog.buildRawDataUrl(pack.repo, pack.branch, folderName, "game")
        val rawText = fetchRawText(rawUrl) ?: return null
        val meta = MseStyleParser.parseGameText(rawText, folderName)
        val iconUrl = meta.iconFile?.let {
            MseTemplateCatalog.buildRawDataUrl(pack.repo, pack.branch, folderName, it)
        }
        return DiscoveredGame(
            gameId = meta.gameId,
            folderName = folderName,
            fullName = meta.fullName,
            shortName = meta.shortName,
            iconFile = meta.iconFile,
            iconUrl = iconUrl,
            positionHint = meta.positionHint,
            packRepo = pack.repo,
            packBranch = pack.branch,
            packLabel = pack.label,
        )
    }

    private suspend fun fetchAndParseStyle(pack: CatalogPackConfig, folderName: String): DiscoveredStyle? {
        val rawUrl = MseTemplateCatalog.buildRawDataUrl(pack.repo, pack.branch, folderName, "style")
        val rawText = fetchRawText(rawUrl) ?: return null
        val spec = MseStyleParser.parseStyleText(rawText, sourceLabel = folderName)

        val iconUrl = spec.iconFile?.let {
            MseTemplateCatalog.buildRawDataUrl(pack.repo, pack.branch, folderName, it)
        }
        return DiscoveredStyle(
            stylesheetId = spec.stylesheetId,
            folderName = folderName,
            gameId = spec.game,
            fullName = spec.fullName,
            shortName = spec.shortName,
            iconFile = spec.iconFile,
            iconUrl = iconUrl,
            positionHint = spec.positionHint,
            packRepo = pack.repo,
            packBranch = pack.branch,
            packLabel = pack.label,
            cardWidthPx = spec.cardWidthPx,
            cardHeightPx = spec.cardHeightPx,
            cardDpi = spec.cardDpi,
            dependsOn = spec.dependsOn,
            referencedFonts = spec.referencedFonts,
            rawStyleUrl = rawUrl,
            baseFrameChoices = spec.baseFrameChoices,
            defaultFrameImage = spec.defaultFrameImage,
            usesScriptedBackground = spec.usesScriptedBackground,
            hitboxes = spec.hitboxes.map { MseHitboxRecord.fromDomain(it) },
            stylingFields = spec.stylingFields.map { MseStylingFieldRecord.fromDomain(it) },
            ptBoxImages = spec.ptBoxImages,
            symbolFontPackage = spec.symbolFontPackage,
            includeFiles = spec.includeFiles,
            cardTemplatePrefix = spec.cardTemplatePrefix,
            cardTemplateSuffix = spec.cardTemplateSuffix,
            ptTemplatePrefix = spec.ptTemplatePrefix,
            ptTemplateSuffix = spec.ptTemplateSuffix,
            cardColorZIndex = spec.cardColorZIndex,
            rarityHitbox = spec.rarityHitbox?.let { MseHitboxRecord.fromDomain(it) },
        )
    }

    private data class FolderListing(
        val imageFiles: List<String>,
        val subDirs: List<String>,
    )

    private suspend fun fetchOrLoadFolderListing(
        repo: String,
        branch: String,
        relativeDataPath: String,
    ): FolderListing {
        val cacheKey = "v2:$repo/$relativeDataPath"
        diskCache.folderAssetCache[cacheKey]?.let { cached ->
            val files = cached.imageFiles.filterNot { it.startsWith("dir:") }
            val dirs = cached.imageFiles.filter { it.startsWith("dir:") }.map { it.removePrefix("dir:") }
            if (files.isNotEmpty() || dirs.isNotEmpty()) {
                return FolderListing(imageFiles = files, subDirs = dirs)
            }
        }

        val dirResult = fetchGitHubDirectory(
            repo = repo,
            path = "data/$relativeDataPath",
            previousEtag = diskCache.folderAssetCache[cacheKey]?.etag,
        )

        return when (dirResult) {
            is DirectoryFetchResult.Success -> {
                val images = dirResult.items
                    .filter { it.type == "file" }
                    .map { it.name }
                    .filter { isImageFile(it) }
                val subDirs = dirResult.items
                    .filter { it.type == "dir" }
                    .map { it.name }
                val encodedCacheItems = images + subDirs.map { "dir:$it" }
                val entry = FolderAssetCacheEntry(
                    repo = repo,
                    branch = branch,
                    folderName = relativeDataPath,
                    etag = dirResult.etag,
                    imageFiles = encodedCacheItems,
                )
                val updatedMap = diskCache.folderAssetCache.toMutableMap().apply {
                    put(cacheKey, entry)
                }
                persistDiskCache(diskCache.copy(folderAssetCache = updatedMap))
                FolderListing(imageFiles = images, subDirs = subDirs)
            }

            is DirectoryFetchResult.NotModified -> {
                val cached = diskCache.folderAssetCache[cacheKey]?.imageFiles.orEmpty()
                FolderListing(
                    imageFiles = cached.filterNot { it.startsWith("dir:") },
                    subDirs = cached.filter { it.startsWith("dir:") }.map { it.removePrefix("dir:") },
                )
            }

            is DirectoryFetchResult.Error -> FolderListing(emptyList(), emptyList())
        }
    }

    private suspend fun validateCardFrameImage(
        url: String,
        styleCacheKey: String,
        variantKey: String,
        expectLandscape: Boolean = false,
    ): FrameImageValidationEntry {
        diskCache.frameValidationCache[url]?.let { cached ->
            if (!cached.valid) return cached
            val cachedPath = cached.localFilePath
            if (!cachedPath.isNullOrBlank() && File(cachedPath).exists()) {
                return cached
            }
        }

        val result = rawFetchSemaphore.withPermit {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "TCG-Studio-Android")
                .get()
                .build()
            runCatching {
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@use FrameImageValidationEntry(valid = false)
                    }
                    val bytes = resp.body?.bytes() ?: return@use FrameImageValidationEntry(valid = false)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    val w = bounds.outWidth
                    val h = bounds.outHeight
                    if (!isValidCardDimensions(w, h, expectLandscape = expectLandscape)) {
                        return@use FrameImageValidationEntry(valid = false, width = w, height = h)
                    }
                    val sampleOpts = BitmapFactory.Options().apply { inSampleSize = 8 }
                    val thumb = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sampleOpts)
                    val avgLum = thumb?.let { bmp ->
                        val lum = computeBitmapAverageLuminance(bmp)
                        bmp.recycle()
                        lum
                    } ?: 0.70f

                    val ext = url.substringAfterLast('.').substringBefore('?').lowercase()
                        .takeIf { it in setOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
                    val dir = File(cachedFramesDir, sanitizeCacheKey(styleCacheKey)).apply { mkdirs() }
                    val localFile = File(dir, "${sanitizeCacheKey(variantKey)}.$ext")
                    val savedPath = runCatching {
                        localFile.writeBytes(bytes)
                        localFile.absolutePath
                    }.onFailure { writeErr ->
                        Log.w(TAG, "Failed saving cached frame to ${localFile.absolutePath}: ${writeErr.message}", writeErr)
                    }.getOrNull()

                    FrameImageValidationEntry(
                        valid = true,
                        width = w,
                        height = h,
                        avgLuminance = avgLum,
                        localFilePath = savedPath,
                    )
                }
            }.onFailure { err ->
                Log.w(TAG, "Frame image validation fetch failed for $url: ${err.message}", err)
            }.getOrDefault(FrameImageValidationEntry(valid = false))
        }

        val updatedMap = diskCache.frameValidationCache.toMutableMap().apply {
            put(url, result)
        }
        persistDiskCache(diskCache.copy(frameValidationCache = updatedMap))
        return result
    }

    private fun computeBitmapAverageLuminance(bitmap: android.graphics.Bitmap): Float {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return 0.70f
        var sum = 0.0
        var count = 0
        val stepX = (w / 10).coerceAtLeast(1)
        val stepY = (h / 14).coerceAtLeast(1)
        var y = (h * 0.08f).toInt().coerceIn(0, h - 1)
        val maxY = (h * 0.92f).toInt().coerceIn(1, h)
        while (y < maxY) {
            var x = (w * 0.12f).toInt().coerceIn(0, w - 1)
            val maxX = (w * 0.88f).toInt().coerceIn(1, w)
            while (x < maxX) {
                val pixel = bitmap.getPixel(x, y)
                val alpha = AndroidColor.alpha(pixel)
                if (alpha >= 128) {
                    val r = AndroidColor.red(pixel) / 255.0
                    val g = AndroidColor.green(pixel) / 255.0
                    val b = AndroidColor.blue(pixel) / 255.0
                    sum += 0.2126 * r + 0.7152 * g + 0.0722 * b
                    count++
                }
                x += stepX
            }
            y += stepY
        }
        return if (count > 0) (sum / count).toFloat().coerceIn(0f, 1f) else 0.70f
    }

    private fun addMagicBaseFrames(
        into: LinkedHashMap<String, FrameVariantOption>,
        repo: String,
        branch: String,
        relativeDataPath: String,
        files: List<String>,
    ) {
        val candidates = files.filterNot { MseStyleParser.isBlacklistedNonCardAsset(it) }
        if (candidates.isEmpty()) return

        val magicSpecs = listOf(
            Triple("colorless", "Colorless", listOf("c", "colorless")),
            Triple("white", "White", listOf("w", "white")),
            Triple("blue", "Blue", listOf("u", "blue")),
            Triple("black", "Black", listOf("b", "black")),
            Triple("red", "Red", listOf("r", "red")),
            Triple("green", "Green", listOf("g", "green")),
            Triple("multicolor", "Gold", listOf("m", "gold", "multi", "multicolor")),
            Triple("artifact", "Artifact", listOf("a", "artifact")),
            Triple("land", "Land", listOf("l", "land")),
        )

        for ((key, label, codes) in magicSpecs) {
            val shortCode = codes.first()
            val exactNames = buildList {
                for (ext in listOf("png", "jpg", "jpeg", "webp")) {
                    add("${shortCode}card.$ext")
                    add("${shortCode}card3.$ext")
                    add("${shortCode}card2.$ext")
                    add("${shortCode}card4.$ext")
                    add("pw_${shortCode}card.$ext")
                    add("${shortCode}saga.$ext")
                    add("${shortCode}frame.$ext")
                    add("${shortCode}bg.$ext")
                    add("${shortCode}front.$ext")
                    add("${shortCode}borderless.$ext")
                    add("borderless_${shortCode}card.$ext")
                    add("${shortCode}card_borderless.$ext")
                    add("card_${shortCode}.$ext")
                    add("${shortCode}_card.$ext")
                    for (alias in codes.drop(1)) {
                        add("$alias.$ext")
                        add("${alias}_card.$ext")
                        add("card-$alias.$ext")
                        add("card_$alias.$ext")
                    }
                }
            }
            val matched = exactNames.firstNotNullOfOrNull { target ->
                candidates.firstOrNull { it.equals(target, ignoreCase = true) }
            } ?: candidates.firstOrNull { file ->
                val base = file.substringBeforeLast('.').lowercase()
                base == "${shortCode}card" ||
                    base.endsWith("_${shortCode}card") ||
                    base.startsWith("${shortCode}card_") ||
                    base.startsWith("${shortCode}card") && base.removePrefix("${shortCode}card").all { it.isDigit() }
            }
            if (matched != null && !into.containsKey(key)) {
                into[key] = FrameVariantOption(
                    key = key,
                    label = label,
                    imageUrl = MseTemplateCatalog.buildRawDataUrl(repo, branch, relativeDataPath, matched),
                    swatchColorHex = inferSwatchHex(key),
                )
            }
        }
    }

    private fun addNonMagicFolderFrames(
        into: LinkedHashMap<String, FrameVariantOption>,
        repo: String,
        branch: String,
        relativeDataPath: String,
        files: List<String>,
    ) {
        val candidates = files.filterNot { MseStyleParser.isBlacklistedNonCardAsset(it) }
        if (candidates.isEmpty()) return

        val prioritized = candidates.sortedByDescending { scoreFrameCandidate(it) }.take(12)
        prioritized.forEach { file ->
            val baseName = file.substringBeforeLast('.')
            val key = baseName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
            if (key.isNotEmpty() && !into.containsKey(key)) {
                into[key] = FrameVariantOption(
                    key = key,
                    label = prettifyVariantLabel(baseName),
                    imageUrl = MseTemplateCatalog.buildRawDataUrl(repo, branch, relativeDataPath, file),
                    swatchColorHex = inferSwatchHex(baseName),
                )
            }
        }
    }

    private fun resolveAssetUrlForStyle(style: DiscoveredStyle, rawRef: String): String {
        val clean = rawRef.trim().trim('"')
        if (clean.startsWith("/")) {
            val targetPkg = clean.trimStart('/').substringBefore('/')
            val repo = findRepoForFolder(targetPkg) ?: style.packRepo
            val branch = findBranchForRepo(repo)
            return MseTemplateCatalog.buildRawDataUrl(repo, branch, style.folderName, clean)
        }
        return MseTemplateCatalog.buildRawDataUrl(style.packRepo, style.packBranch, style.folderName, clean)
    }

    private fun findRepoForFolder(folderName: String): String? {
        diskCache.styles.firstOrNull { it.folderName.equals(folderName, ignoreCase = true) }?.let { return it.packRepo }
        diskCache.includes.firstOrNull { it.folderName.equals(folderName, ignoreCase = true) }?.let { return it.packRepo }
        diskCache.games.firstOrNull { it.folderName.equals(folderName, ignoreCase = true) }?.let { return it.packRepo }
        return null
    }

    private fun findBranchForRepo(repo: String): String =
        CatalogPackConfig.ALL_PACKS.firstOrNull { it.repo.equals(repo, ignoreCase = true) }?.branch ?: "main"

    private fun fetchGitHubDirectory(
        repo: String,
        path: String,
        previousEtag: String?,
    ): DirectoryFetchResult {
        val encodedPath = MseTemplateCatalog.encodePathSegments(path)
        val url = "https://api.github.com/repos/${CatalogPackConfig.ORG}/$repo/contents/$encodedPath"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "TCG-Studio-Android")
        if (!previousEtag.isNullOrBlank()) {
            reqBuilder.header("If-None-Match", previousEtag)
        }
        return runCatching {
            okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                when (resp.code) {
                    304 -> DirectoryFetchResult.NotModified
                    in 200..299 -> {
                        val body = resp.body?.string().orEmpty()
                        val items = contentListAdapter.fromJson(body).orEmpty()
                        DirectoryFetchResult.Success(items = items, etag = resp.header("ETag"))
                    }

                    else -> DirectoryFetchResult.Error("HTTP ${resp.code}")
                }
            }
        }.getOrElse { err ->
            DirectoryFetchResult.Error(err.message ?: "Network error")
        }
    }

    private fun fetchRawText(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "TCG-Studio-Android")
            .get()
            .build()
        return runCatching {
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun publishMergedFlows() {
        val enabledRepos = CatalogPackConfig.ALL_PACKS.filter { pack ->
            when (pack.filterCategory) {
                CatalogPackFilter.BETA -> diskCache.betaEnabled
                CatalogPackFilter.OUTDATED -> diskCache.outdatedEnabled
                else -> pack.defaultEnabled
            }
        }.map { it.repo }.toSet()

        val activeStyles = diskCache.styles.filter { it.packRepo in enabledRepos }.toMutableList()
        val activeGames = diskCache.games.filter { it.packRepo in enabledRepos }.toMutableList()

        // Merge local MSE Bridge templates (`GET /templates`)
        val styleKeys = activeStyles.map { "${it.gameId.lowercase()}::${it.stylesheetId.lowercase()}" }.toMutableSet()
        val gameIds = activeGames.map { it.gameId.lowercase() }.toMutableSet()

        for (dto in bridgeTemplatesCache) {
            val gId = dto.game.trim().lowercase().ifEmpty { "custom" }
            if (gId !in gameIds) {
                gameIds.add(gId)
                activeGames.add(
                    DiscoveredGame(
                        gameId = gId,
                        folderName = "$gId.mse-game",
                        fullName = MseTemplateCatalog.displayGameName(gId),
                        shortName = MseTemplateCatalog.displayGameName(gId),
                        packRepo = "",
                        packLabel = dto.sourceSplit.ifBlank { "MSE Bridge" },
                        isFromBridge = true,
                    )
                )
            }
            val cleanStyleId = dto.id.removePrefix("$gId-").removeSuffix(".mse-style")
            val sKey = "$gId::${cleanStyleId.lowercase()}"
            if (sKey !in styleKeys) {
                styleKeys.add(sKey)
                activeStyles.add(
                    DiscoveredStyle(
                        stylesheetId = cleanStyleId,
                        folderName = dto.id,
                        gameId = gId,
                        fullName = dto.shortName.ifBlank { cleanStyleId },
                        shortName = dto.shortName.ifBlank { cleanStyleId },
                        packRepo = "",
                        packLabel = if (dto.isCustom) "Custom Template" else dto.sourceSplit.ifBlank { "MSE Bridge" },
                        isFromBridge = true,
                    )
                )
            }
        }

        // Synthesize any game referenced by styles (e.g., Beta-Update-Pack styles referencing `magic`)
        val gamesById = linkedMapOf<String, DiscoveredGame>()
        activeGames
            .sortedWith(compareBy<DiscoveredGame> { it.positionHint }.thenBy { it.displayName.lowercase() })
            .forEach { g ->
                val key = g.gameId.lowercase()
                val existing = gamesById[key]
                if (existing == null || (existing.iconUrl == null && g.iconUrl != null)) {
                    gamesById[key] = g
                }
            }

        activeStyles.forEach { s ->
            val key = s.gameId.lowercase()
            if (!gamesById.containsKey(key)) {
                gamesById[key] = DiscoveredGame(
                    gameId = key,
                    folderName = "$key.mse-game",
                    fullName = MseTemplateCatalog.displayGameName(key),
                    shortName = MseTemplateCatalog.displayGameName(key),
                    iconUrl = s.iconUrl,
                    packRepo = s.packRepo,
                    packBranch = s.packBranch,
                    packLabel = s.packLabel,
                )
            }
        }

        // Deduplicate styles by (gameId, folderName, packRepo) and sort authentically like MSE
        val dedupedStyles = activeStyles
            .distinctBy { "${it.packRepo}::${it.folderName.lowercase()}" }
            .sortedWith(
                compareBy<DiscoveredStyle> { it.positionHint }
                    .thenBy { it.displayName.lowercase() }
            )

        val finalGames = gamesById.values.sortedWith(
            compareBy<DiscoveredGame> { if (it.gameId == "magic") 0 else 1 }
                .thenBy { it.positionHint }
                .thenBy { it.displayName.lowercase() }
        )

        _games.value = finalGames
        _styles.value = dedupedStyles
        _packFonts.value = diskCache.packFonts
            .filter { it.packRepo in enabledRepos }
            .distinctBy { it.familyName.lowercase() }
            .sortedBy { it.familyName.lowercase() }

        _syncState.value = _syncState.value.copy(
            syncedGamesCount = finalGames.size,
            syncedStylesCount = dedupedStyles.size,
            syncedFontsCount = _packFonts.value.size,
            betaEnabled = diskCache.betaEnabled,
            outdatedEnabled = diskCache.outdatedEnabled,
        )
    }

    private fun workingLastSyncedEpoch(cache: CatalogDiskCache): Long = cache.lastSyncedEpochMs

    private fun loadDiskCacheSync(): CatalogDiskCache {
        val loaded = if (cacheFile.exists() && cacheFile.length() > 0L) {
            runCatching {
                cacheAdapter.fromJson(cacheFile.readText()) ?: CatalogDiskCache()
            }.onFailure { err ->
                Log.w(TAG, "Failed reading disk catalog cache; falling back to starter metadata: ${err.message}")
            }.getOrDefault(CatalogDiskCache())
        } else {
            CatalogDiskCache()
        }
        if (loaded.styles.isNotEmpty()) return loaded
        return loadBundledStarterCatalog()
    }

    private fun loadBundledStarterCatalog(): CatalogDiskCache {
        return runCatching {
            context.assets.open("starter_mse_catalog.json").bufferedReader().use { reader ->
                cacheAdapter.fromJson(reader.readText()) ?: CatalogDiskCache()
            }
        }.onFailure { err ->
            Log.w(TAG, "Starter catalog asset unavailable: ${err.message}")
        }.getOrDefault(CatalogDiskCache())
    }

    private suspend fun persistDiskCache(updated: CatalogDiskCache) {
        cacheWriteMutex.withLock {
            diskCache = updated
            runCatching {
                val tmp = File(context.filesDir, "mse_template_catalog_v1.tmp")
                tmp.writeText(cacheAdapter.toJson(updated))
                if (tmp.exists()) {
                    tmp.renameTo(cacheFile)
                }
            }
        }
    }

    private fun isImageFile(name: String): Boolean {
        val low = name.lowercase()
        return low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".webp")
    }

    private fun scoreFrameCandidate(fileName: String): Int {
        val low = fileName.lowercase()
        var score = 0
        if (low.contains("card")) score += 50
        if (low.contains("frame")) score += 45
        if (low.contains("bg") || low.contains("background")) score += 40
        if (low.contains("base") || low.contains("blank")) score += 35
        if (low.endsWith(".jpg") || low.endsWith(".jpeg")) score += 12
        if (low.endsWith(".png")) score += 8
        return score
    }

    private fun normalizeVariantKey(raw: String, isMagic: Boolean): String {
        val low = raw.trim().lowercase()
        if (!isMagic) return low.replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "default" }
        return when (low) {
            "w", "white" -> "white"
            "u", "blue" -> "blue"
            "b", "black" -> "black"
            "r", "red" -> "red"
            "g", "green" -> "green"
            "c", "colorless" -> "colorless"
            "m", "multi", "multicolor", "gold" -> "multicolor"
            "a", "artifact" -> "artifact"
            "l", "land" -> "land"
            else -> low.replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "default" }
        }
    }

    private fun sortFrameVariants(
        list: List<FrameVariantOption>,
        gameId: String,
    ): List<FrameVariantOption> {
        if (!gameId.equals("magic", ignoreCase = true)) return list
        val order = listOf("colorless", "white", "blue", "black", "red", "green", "multicolor", "artifact", "land")
        return list.sortedBy { opt ->
            val idx = order.indexOf(opt.key.lowercase())
            if (idx >= 0) idx else 100
        }
    }

    private fun prettifyVariantLabel(raw: String): String {
        val clean = raw.trim()
            .removeSuffix("card")
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
        return when (clean.lowercase()) {
            "w", "white" -> "White"
            "u", "blue" -> "Blue"
            "b", "black" -> "Black"
            "r", "red" -> "Red"
            "g", "green" -> "Green"
            "c", "colorless" -> "Colorless"
            "m", "multi", "multicolor", "gold" -> "Gold"
            "a", "artifact" -> "Artifact"
            "l", "land" -> "Land"
            else -> clean.split(' ')
                .filter { it.isNotBlank() }
                .joinToString(" ") { it.replaceFirstChar { ch -> ch.uppercase() } }
                .ifBlank { "Frame" }
        }
    }

    private fun inferSwatchHex(raw: String): Long? {
        return when (raw.lowercase()) {
            "w", "white", "light" -> 0xFFF3E9C9
            "u", "blue", "water" -> 0xFF3E88C7
            "b", "black", "dark" -> 0xFF453D4F
            "r", "red", "fire" -> 0xFFC9513E
            "g", "green", "earth", "grass" -> 0xFF3C8A57
            "m", "gold", "multicolor", "hybrid" -> 0xFFD4A84B
            "a", "artifact", "metal", "steel" -> 0xFF8B99A8
            "l", "land" -> 0xFF9C8468
            "c", "colorless" -> 0xFFAAB0BC
            else -> null
        }
    }

    private fun inferFontFamilyName(fileName: String): String {
        return fileName.substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifEmpty { fileName }
    }

    private sealed class DirectoryFetchResult {
        data class Success(val items: List<GitHubContentItemDto>, val etag: String?) : DirectoryFetchResult()
        data object NotModified : DirectoryFetchResult()
        data class Error(val message: String) : DirectoryFetchResult()
    }

    companion object {
        private const val TAG = "MseTemplateCatalogRepo"
        const val MAGIC_M15_CACHE_KEY = "magic-m15-altered"
        private const val MAGIC_SYMBOL_RAW_BASE =
            "https://raw.githubusercontent.com/MagicSetEditorPacks/Full-Magic-Pack/main/data/magic-mana-small.mse-symbol-font"

        private val MAGIC_SYMBOL_FILES: Map<String, String> = linkedMapOf(
            "W" to "mana_w.png",
            "U" to "mana_u.png",
            "B" to "mana_b.png",
            "R" to "mana_r.png",
            "G" to "mana_g.png",
            "C" to "mana_c.png",
            "T" to "mana_t.png",
            "X" to "mana_x.png",
            "0" to "mana_0.png",
            "1" to "mana_1.png",
            "2" to "mana_2.png",
            "3" to "mana_3.png",
            "4" to "mana_4.png",
            "5" to "mana_5.png",
            "6" to "mana_6.png",
            "7" to "mana_7.png",
            "8" to "mana_8.png",
            "9" to "mana_9.png",
        )

        /**
         * Determines the exact cache directory key to write frames into.
         * Guarantees fallback M15 frames are strictly isolated under [MAGIC_M15_CACHE_KEY]
         * and NEVER poison a non-M15 style's own cache directory.
         */
        fun cacheKeyForResolvedBatch(styleCacheKey: String, isFallback: Boolean): String =
            if (isFallback) MAGIC_M15_CACHE_KEY else styleCacheKey

        fun sanitizeCacheKey(raw: String): String =
            raw.trim().lowercase().replace(Regex("[^a-z0-9._-]+"), "_").trim('_').ifEmpty { "default" }

        /**
         * Resolves a strictly isolated per-style cache key so Magic variants (Old Border,
         * Planeswalker, Saga, Future Sight, Showcase, Battle) and Non-Magic styles NEVER
         * overwrite or collide with `magic-m15-altered`.
         */
        fun resolveStyleCacheKey(
            gameId: String,
            stylesheetId: String,
            folderName: String? = null,
        ): String {
            if (!folderName.isNullOrBlank()) return sanitizeCacheKey(folderName)
            if (stylesheetId.isNotBlank()) return sanitizeCacheKey("$gameId-$stylesheetId")
            return if (gameId.equals("magic", ignoreCase = true)) MAGIC_M15_CACHE_KEY else "default"
        }

        fun isM15AlteredFamily(stylesheetId: String, folderName: String? = null): Boolean {
            val s = stylesheetId.trim().lowercase()
            val f = folderName.orEmpty().trim().lowercase()
            return s == "m15-altered" ||
                s == "m15" ||
                f == "magic-m15-altered.mse-style" ||
                f == "magic-m15.mse-style"
        }

        /**
         * Mandatory Portrait Card Bitmap Validation Gate:
         * Accepts ONLY real portrait TCG card base frames (`width >= 250`, `height >= 350`,
         * portrait aspect ratio `height / width in 1.25f..1.65f`).
         * Automatically rejects tiny icons, square badges, and horizontal strips.
         */
        fun isValidPortraitCardDimensions(width: Int, height: Int): Boolean {
            if (width < 250 || height < 350) return false
            val ratio = height.toFloat() / width.toFloat()
            return ratio in 1.25f..1.65f
        }

        /**
         * Orientation-aware full-card bitmap validation gate.
         * Supports both standard portrait cards AND authentic landscape card templates
         * (e.g., MTG Battles `523×375`, Planechase, horizontal sports/TCG cards).
         */
        fun isValidCardDimensions(
            width: Int,
            height: Int,
            expectLandscape: Boolean = false,
        ): Boolean {
            if (!expectLandscape) return isValidPortraitCardDimensions(width, height)
            if (width < 350 || height < 250) return false
            val ratio = width.toFloat() / height.toFloat()
            return ratio in 1.20f..1.72f
        }
    }
}
