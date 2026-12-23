package suwayomi.tachidesk.manga.impl

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import io.github.oshai.kotlinlogging.KotlinLogging
import okhttp3.OkHttpClient
import suwayomi.tachidesk.server.serverConfig
import yominexus.core.ChapterRevisionPublicationListenerRegistry
import yominexus.core.DefaultKomgaRescanClient
import yominexus.core.KomgaRescanClient
import yominexus.core.KomgaRescanConfiguration
import yominexus.core.KomgaRescanLoop
import yominexus.core.KomgaRescanProcessor
import yominexus.core.KomgaRescanPublicationListener
import yominexus.core.KomgaScanIntentDataClass
import yominexus.core.applyKomgaConfigurationChange
import yominexus.core.komgaRescanConfiguration
import java.time.Instant

private val logger = KotlinLogging.logger {}

/**
 * The Komga integration's lifecycle and configuration boundary.
 *
 * The publication listener is registered before the publication worker starts, so no publication can
 * ever be delivered without its Komga intent being recorded. Registration is idempotent, and stopping
 * removes the listener again, which is what lets tests cycle the integration without leaking a
 * listener or a coroutine into the next test.
 */
object KomgaRescanExecutor {
    private val httpClient by lazy { OkHttpClient.Builder().build() }

    private val loop by lazy {
        KomgaRescanLoop(
            store = KomgaScanIntent,
            processor =
                KomgaRescanProcessor(
                    store = KomgaScanIntent,
                    configuration = { configuration() },
                    client = { rescanClient() },
                    debounceSeconds = { debounceSeconds() },
                    retryIntervalSeconds = { serverConfig.komgaRescanRetrySeconds.value.toLong() },
                ),
            configuration = { configuration() },
            debounceSeconds = { debounceSeconds() },
        )
    }

    private fun rescanClient(): KomgaRescanClient =
        DefaultKomgaRescanClient(
            client = { httpClient },
            timeoutSeconds = { serverConfig.komgaRequestTimeoutSeconds.value.toLong() },
        )

    private val publicationListener by lazy {
        KomgaRescanPublicationListener(
            store = KomgaScanIntent,
            configuration = { configuration() },
            debounceSeconds = { debounceSeconds() },
            now = { Instant.now().epochSecond },
            onIntentRecorded = { notifyWorkAvailable() },
        )
    }

    fun start() {
        ChapterRevisionPublicationListenerRegistry.register(publicationListener)
        loop.start()
    }

    fun stop() {
        loop.stop()
        ChapterRevisionPublicationListenerRegistry.unregister(publicationListener)
    }

    fun notifyWorkAvailable() = loop.notifyWorkAvailable()

    /** The current, already validated Komga target. */
    internal fun configuration(): KomgaRescanConfiguration =
        komgaRescanConfiguration(
            baseUrl = serverConfig.komgaBaseUrl.value,
            apiKey = serverConfig.komgaApiKey.value,
            libraryId = serverConfig.komgaLibraryId.value,
        )

    /** The quiet period a rescan waits for after the last publication. */
    private fun debounceSeconds(): Long = serverConfig.komgaRescanDebounceSeconds.value.toLong()

    /**
     * Requests a rescan after downloaded files were added, moved or removed.
     *
     * Must be called after the transaction that changed the downloads: the worker reads the request on
     * its own connection. A failure is only logged, because the download itself already succeeded.
     */
    fun downloadsChanged() {
        try {
            publicationListener.requestScan("a change to the downloads")
        } catch (e: Exception) {
            logger.warn(e) { "The Komga rescan for changed downloads could not be requested" }
        }
    }

    /** Records an explicit scan request that runs as soon as possible. */
    fun requestImmediateScan(): KomgaScanIntentDataClass {
        val intent = KomgaScanIntent.requestImmediateScan()
        notifyWorkAvailable()
        return intent
    }

    /** Requeues a failed scan. Returns false when there was nothing to retry. */
    fun retryFailedScan(): Boolean {
        val retried = KomgaScanIntent.retryFailed()
        if (retried) {
            notifyWorkAvailable()
        }
        return retried
    }

    /**
     * Called when the Komga configuration changed.
     *
     * A usable configuration records an immediate scan, so enabling Komga or pointing it somewhere new
     * scans the already-published library even when no publication event is undelivered; a scan of the
     * previous target that is still in flight is fenced by that request. A blank configuration records
     * nothing and can never cause HTTP, but both workers are still woken so the status surface reflects
     * reality and the undelivered publication events are retried as soon as Komga becomes usable.
     */
    fun configurationChanged() {
        applyKomgaConfigurationChange(KomgaScanIntent) { configuration() }
        notifyWorkAvailable()
        ChapterRevisionPublicationExecutor.notifyWorkAvailable()
    }
}
