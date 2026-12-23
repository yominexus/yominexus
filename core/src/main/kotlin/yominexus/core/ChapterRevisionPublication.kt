package yominexus.core

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException
import java.time.Instant

private val logger = KotlinLogging.logger {}

/**
 * Sibling temporary file of exactly one publication attempt.
 *
 * The name carries the immutable revision identity and the attempt counter, which the claim
 * increments for every attempt. A stale worker can therefore only ever delete or move a file it
 * wrote itself, never the temporary file a newer attempt of the same chapter identity is using.
 */
fun publicationTemporaryFile(
    destination: File,
    revision: ChapterRevisionDataClass,
): File =
    File(
        destination.parentFile,
        ".${revision.candidateKey}.${revision.id}.${revision.publicationAttempts}.tmp",
    )

/** Raised when the bytes published into the active library view do not match what was accepted. */
class ChapterRevisionPublicationConflictException(
    message: String,
) : Exception(message)

/**
 * Makes the active accepted revision of a chapter visible in the archive's `library/` view.
 *
 * The copy source is the immutable, remotely-confirmed CBZ under `revisions/<candidateKey>`, never
 * the local staging copy, so only content whose durability was confirmed can become visible. The
 * library copy holds the same pages plus a `ComicInfo.xml`, so its digest differs from the archived
 * one. It is written beside its destination and verified before it atomically replaces it, so a
 * reader never observes a half-written chapter and a failed attempt leaves the previous active copy
 * in place.
 *
 * Publication is generic: it emits a durable post-publication event and knows nothing about who
 * consumes it.
 */
class ChapterRevisionPublicationProcessor(
    private val store: ChapterRevisionStore,
    private val events: ChapterPublicationEvents,
    private val archiveRoot: () -> File,
    private val catalog: ChapterLibraryCatalog,
    /**
     * Called after a publication committed, outside any transaction.
     *
     * Publication is what makes an older revision leave the active slot, so it is also what can move
     * that revision outside its retention window; the retention worker owns what happens next.
     */
    private val onPublished: (ChapterRevisionDataClass) -> Unit = {},
) {
    suspend fun process(
        claimed: ChapterRevisionDataClass,
        now: Long = Instant.now().epochSecond,
    ) {
        try {
            if (publish(claimed, now)) {
                onPublished(claimed)
                // delivery happens strictly after the publication transaction committed
                events.deliverPending(now)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Failed to publish chapter revision ${claimed.id}" }
            store.markPublicationFailed(claimed.id, e.message ?: e.javaClass.simpleName, now)
        }
    }

    private suspend fun publish(
        claimed: ChapterRevisionDataClass,
        now: Long,
    ): Boolean {
        if (!claimed.isActiveRevision) {
            // a revision that stopped being the active one must never become visible
            return store.releasePublicationClaim(claimed.id, now)
        }

        val mangaId = claimed.mangaId
        val expectedHash = claimed.archiveCbzHash
        val expectedSize = claimed.archiveCbzSize
        if (mangaId == null || expectedHash == null || expectedSize == null) {
            store.markPublicationFailed(
                claimed.id,
                "the archived artifacts of the active revision are not recorded",
                now,
            )
            return false
        }

        val root = archiveRoot()
        val source = ChapterRevisionArchiveArtifacts.cbzFile(root, claimed.candidateKey)
        if (!source.isFile) {
            throw IOException("the archived copy of the revision is missing: ${source.path}")
        }
        val archived = ChapterRevisionArchiveArtifacts.digestOf(source)
        if (archived.sha256 != expectedHash || archived.size != expectedSize) {
            throw ChapterRevisionPublicationConflictException(
                "the archived copy of revision ${claimed.id} does not match its recorded digest",
            )
        }

        val entry = catalog.entryFor(claimed)
        val knownPaths = store.libraryPaths(mangaId, claimed.chapterKey)
        val relativeActivePath =
            ChapterRevisionLibrary.relativeCbzPath(claimed.chapterKey, entry, knownPaths) { path ->
                store.isLibraryPathTaken(path, claimed.chapterKey)
            }
        val previousPaths = knownPaths[claimed.chapterKey].orEmpty() - relativeActivePath
        val destination = File(root, relativeActivePath)
        val temporary = publicationTemporaryFile(destination, claimed)

        try {
            temporary.parentFile?.mkdirs()
            temporary.delete()
            val written = ChapterRevisionCbz.writeLibraryCopy(source, entry.comicInfo, temporary)

            val published =
                store.publishActiveCopy(
                    id = claimed.id,
                    relativeActivePath = relativeActivePath,
                    now = now,
                    replaceActiveCopy = {
                        ChapterRevisionStaging.moveAtomicallyReplacing(temporary, destination)
                        val landed = ChapterRevisionArchiveArtifacts.digestOf(destination)
                        if (landed != written) {
                            throw ChapterRevisionPublicationConflictException(
                                "the published copy of revision ${claimed.id} does not match what was written",
                            )
                        }
                        previousPaths.forEach { ChapterRevisionLibrary.deleteCopy(root, it) }
                        landed
                    },
                    onPublished = { revision, replacedActiveCbzPath ->
                        events.recordPublished(revision, replacedActiveCbzPath, now)
                    },
                )

            if (!published) {
                // fenced out: this revision is no longer the active one, so the claim is released
                return store.releasePublicationClaim(claimed.id, now)
            }

            return true
        } finally {
            // no-op once the temporary file became the destination
            temporary.delete()
        }
    }
}

/**
 * Single-concurrency publication worker.
 *
 * It only ever claims active, remotely-confirmed revisions, so an accepted-but-unconfirmed candidate
 * and a superseded revision both stay invisible. Undelivered post-publication events are retried on a
 * bounded interval, because a listener that was down has no other way to make its retry happen.
 */
class ChapterRevisionPublicationLoop(
    private val store: ChapterRevisionStore,
    private val events: ChapterPublicationEvents,
    private val processor: ChapterRevisionPublicationProcessor,
) {
    private val worker =
        ChapterRevisionWorkerLoop(
            workerName = "chapter revision publication",
            beforeFirstDrain = {
                store.recoverInterruptedPublications()
                // remote confirmation and activation are two commits, so a crash between them would
                // otherwise leave a confirmed candidate invisible forever; repair that here, before
                // the first drain, so the loop immediately publishes whatever it activates
                store.reconcileConfirmedActivations()
            },
            idleTimeoutMillis = { if (events.hasPending()) EVENT_RETRY_MILLIS else null },
            drainOnce = { drainOnce() },
        )

    fun start() = worker.start()

    fun stop() = worker.stop()

    fun notifyWorkAvailable() = worker.notifyWorkAvailable()

    /** Publishes one revision, or delivers one pending event; false when there is nothing to do. */
    suspend fun drainOnce(): Boolean {
        val claimed = store.claimNextPublication()
        if (claimed != null) {
            try {
                processor.process(claimed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // one broken revision must never end the loop; the startup recovery re-queues it
                logger.error(e) { "Failed to publish chapter revision ${claimed.id}" }
            }
            return true
        }

        return events.deliverPending()
    }

    private companion object {
        /** Bounded so a listener that keeps failing is retried without spinning the worker. */
        const val EVENT_RETRY_MILLIS = 60_000L
    }
}
