package yominexus.core

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Instant

/**
 * Durable state of every chapter revision, as the archive workers need it.
 *
 * Each `mark` and `claim` is one atomic transition that only succeeds from the state it expects, so
 * the workers stay safe to interrupt and restart at any point.
 */
interface ChapterRevisionStore {
    // Acquisition

    fun claimNextQueued(now: Long = Instant.now().epochSecond): ChapterRevisionDataClass?

    fun recoverInterrupted(now: Long = Instant.now().epochSecond): Int

    fun markDownloadedLocal(
        id: Int,
        candidatePath: String,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun markDownloadFailed(
        id: Int,
        error: String,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun markValidating(
        id: Int,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun markValidationFailed(
        id: Int,
        error: String,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun markCompleteAndClassify(
        id: Int,
        pageCount: Int,
        contentHash: String,
        candidatePath: String,
        now: Long = Instant.now().epochSecond,
    ): ChapterRevisionCompletion?

    /** Unchanged revisions whose staged pages are due for removal, oldest first. */
    fun unchangedRevisionsAwaitingCleanup(
        limit: Int,
        now: Long = Instant.now().epochSecond,
    ): List<ChapterRevisionDataClass>

    fun deferUnchangedStagingCleanup(
        id: Int,
        retryIntervalSeconds: Long,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun markUnchangedStagingCleaned(
        id: Int,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    // Archive commit

    fun claimNextArchiveCommit(now: Long = Instant.now().epochSecond): ChapterRevisionDataClass?

    fun recoverInterruptedArchives(now: Long = Instant.now().epochSecond): Int

    fun markArchiveCommitFailed(
        id: Int,
        error: String,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun markRemotePending(
        id: Int,
        cbzPath: String,
        manifestPath: String,
        cbzHash: String,
        cbzSize: Long,
        manifestHash: String,
        manifestSize: Long,
        archivedAt: Long,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    // Remote verification

    fun claimNextDueVerification(
        now: Long = Instant.now().epochSecond,
        leaseSeconds: Long,
    ): ChapterRevisionDataClass?

    fun nextVerificationDueAt(now: Long = Instant.now().epochSecond): Long?

    fun markRemoteConfirmed(
        id: Int,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun markVerificationPending(
        id: Int,
        reason: String,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun markArchiveUnconfirmed(
        id: Int,
        error: String,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun activateIfFirstConfirmed(
        id: Int,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun revisionsAwaitingCleanup(limit: Int): List<ChapterRevisionDataClass>

    fun markCandidateCleanupComplete(
        id: Int,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun deferCandidateCleanup(
        id: Int,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    // Publication

    fun claimNextPublication(now: Long = Instant.now().epochSecond): ChapterRevisionDataClass?

    fun recoverInterruptedPublications(now: Long = Instant.now().epochSecond): Int

    fun reconcileConfirmedActivations(now: Long = Instant.now().epochSecond): List<Int>

    /** Library paths given to the chapters of a series and to [chapterKey] itself, by chapter key. */
    fun libraryPaths(
        mangaId: Int,
        chapterKey: String,
    ): Map<String, Set<String>>

    /** True when a chapter other than [chapterKey] was published under [path]. */
    fun isLibraryPathTaken(
        path: String,
        chapterKey: String,
    ): Boolean

    fun publishActiveCopy(
        id: Int,
        relativeActivePath: String,
        now: Long = Instant.now().epochSecond,
        replaceActiveCopy: () -> ChapterRevisionArtifactDigest,
        onPublished: (published: ChapterRevisionDataClass, replacedActiveCbzPath: String?) -> Unit = { _, _ -> },
    ): Boolean

    fun releasePublicationClaim(
        id: Int,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun markPublicationFailed(
        id: Int,
        error: String,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    // Retention

    fun publishedActiveRevisionIdentities(
        afterChapterKey: String?,
        limit: Int,
    ): List<String>

    fun publishedActiveRevisionIdentitiesForMangas(mangaIds: List<Int>): List<String>

    fun reconcileRetention(
        chapterKey: String,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun recoverInterruptedPruning(now: Long = Instant.now().epochSecond): Int

    fun claimNextPruneQueued(now: Long = Instant.now().epochSecond): ChapterRevisionDataClass?

    fun authorizePruneDeletion(
        id: Int,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun markRemoteDeletePending(
        id: Int,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun markPruned(
        id: Int,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun markPruneFailed(
        id: Int,
        error: String,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun deferPruneFailure(
        id: Int,
        error: String,
        retryIntervalSeconds: Long,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun claimNextDueRetentionVerification(
        now: Long = Instant.now().epochSecond,
        leaseSeconds: Long,
    ): ChapterRevisionDataClass?

    fun nextRetentionDueAt(now: Long = Instant.now().epochSecond): Long?

    fun markRetentionVerificationPending(
        id: Int,
        reason: String,
        nextVerificationAt: Long?,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    fun schedulePendingRetentionVerifications(now: Long = Instant.now().epochSecond): Int

    /** The page comparison recorded for a revision, or null when none was produced. */
    fun visualComparisonOf(id: Int): ChapterRevisionArchiveManifestVisualComparison?
}

/** Durable events that tell other systems about a published chapter. */
interface ChapterPublicationEvents {
    fun recordPublished(
        revision: ChapterRevisionDataClass,
        replacedActiveCbzPath: String?,
        now: Long = Instant.now().epochSecond,
    ): Int

    fun hasPending(): Boolean

    suspend fun deliverPending(now: Long = Instant.now().epochSecond): Boolean
}

/** What a completed acquisition did to the revision queue. */
enum class ChapterRevisionClassificationOutcome {
    /** the content differs from the active revision, or nothing was active: continue normally */
    CONTINUE,

    /** byte-identical to the already archived active revision: terminal, never archived */
    UNCHANGED,
}

/** One completed acquisition together with its classification. */
data class ChapterRevisionCompletion(
    val revision: ChapterRevisionDataClass,
    val outcome: ChapterRevisionClassificationOutcome,
)

/**
 * Canonical form of a source memo: object keys sorted recursively, array order retained.
 *
 * The candidate key and the durable sidecar manifest both build on it, so two equivalent memos
 * which only differ in key order can neither produce two candidates nor two different manifest
 * byte sequences for the same revision.
 */
fun canonicalMemoObject(memo: JsonObject): JsonObject = canonicalJsonElement(memo) as JsonObject

private fun canonicalJsonElement(element: JsonElement): JsonElement =
    when (element) {
        is JsonObject -> JsonObject(element.entries.sortedBy { it.key }.associate { it.key to canonicalJsonElement(it.value) })
        is JsonArray -> JsonArray(element.map(::canonicalJsonElement))
        else -> element
    }
