package suwayomi.tachidesk.manga.impl

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import suwayomi.tachidesk.manga.model.dataclass.ChapterRevisionComparisonDataClass
import suwayomi.tachidesk.manga.model.dataclass.ChapterRevisionComparisonPageDataClass
import suwayomi.tachidesk.manga.model.table.ChapterRevisionComparisonPageTable
import suwayomi.tachidesk.manga.model.table.ChapterRevisionComparisonTable
import suwayomi.tachidesk.manga.model.table.ChapterRevisionTable
import suwayomi.tachidesk.manga.model.table.toDataClass
import yominexus.core.ChapterArchiveState
import yominexus.core.ChapterComparisonStore
import yominexus.core.ChapterRevisionComparisonPageRecord
import yominexus.core.ChapterRevisionComparisonState
import yominexus.core.ChapterRevisionComparisonSummary
import yominexus.core.ChapterRevisionDataClass
import yominexus.core.ChapterRevisionDisposition
import yominexus.core.ChapterRevisionVisualCommit
import yominexus.core.ChapterVisualAnalysisFailure
import yominexus.core.ChapterVisualAnalysisState
import yominexus.core.saturatingEpochAdd
import java.time.Instant

/**
 * Durable backlog, results and audit of the visual page comparison.
 *
 * Kept apart from [ChapterRevision] because it is a dimension of its own with its own claim rules;
 * the only thing it shares with that object is the chapter-identity lock, which is what makes a
 * comparison safe against a concurrent acceptance.
 */
object ChapterRevisionComparisonStore : ChapterComparisonStore {
    private const val MAX_LIMITATIONS_LENGTH = 1024

    private val retryableStates =
        listOf(
            ChapterVisualAnalysisState.COMPLETE,
            ChapterVisualAnalysisState.COMPLETE_WITH_LIMITATIONS,
            ChapterVisualAnalysisState.FAILED,
        )

    /**
     * Atomically claims the oldest due candidate whose visual analysis is owed.
     *
     * Only `QUEUED` rows whose persisted due time has passed are claimed, so a requeued row cannot be
     * picked up again before its retry instant and a failed analysis cannot spin.
     */
    override fun claimNext(now: Long): ChapterRevisionDataClass? =
        transaction {
            val candidate =
                ChapterRevisionTable
                    .selectAll()
                    .where { visualAnalysisDueCondition(now) }
                    .orderBy(
                        ChapterRevisionTable.visualAnalysisNextAttemptAt to SortOrder.ASC_NULLS_FIRST,
                        ChapterRevisionTable.id to SortOrder.ASC,
                    ).forUpdate()
                    .limit(1)
                    .firstOrNull()
                    ?: return@transaction null

            val id = candidate[ChapterRevisionTable.id].value

            ChapterRevisionTable.update({
                (ChapterRevisionTable.id eq id) and
                    (ChapterRevisionTable.visualAnalysisState eq ChapterVisualAnalysisState.QUEUED.name)
            }) {
                it[ChapterRevisionTable.visualAnalysisState] = ChapterVisualAnalysisState.ANALYZING.name
                it[visualAnalysisAttempts] = candidate[ChapterRevisionTable.visualAnalysisAttempts] + 1
                it[visualAnalysisLastAttemptAt] = now
                it[visualAnalysisNextAttemptAt] = null
                it[visualAnalysisLastError] = null
                it[visualAnalysisLastFailure] = null
                it[updatedAt] = now
            }

            ChapterRevisionTable
                .selectAll()
                .where { ChapterRevisionTable.id eq id }
                .first()
                .let { ChapterRevisionTable.toDataClass(it) }
        }

    /** Returns analyses a shutdown interrupted to the queue, preserving their attempt count. */
    override fun recoverInterrupted(now: Long): Int =
        transaction {
            ChapterRevisionTable.update({
                ChapterRevisionTable.visualAnalysisState eq ChapterVisualAnalysisState.ANALYZING.name
            }) {
                it[visualAnalysisState] = ChapterVisualAnalysisState.QUEUED.name
                it[visualAnalysisNextAttemptAt] = now
                it[updatedAt] = now
            }
        }

    /** Earliest instant an owed analysis may run, or null when nothing is queued. */
    override fun nextDueAt(now: Long): Long? =
        transaction {
            val row =
                ChapterRevisionTable
                    .selectAll()
                    .where { ChapterRevisionTable.visualAnalysisState eq ChapterVisualAnalysisState.QUEUED.name }
                    .orderBy(
                        ChapterRevisionTable.visualAnalysisNextAttemptAt to SortOrder.ASC_NULLS_FIRST,
                        ChapterRevisionTable.id to SortOrder.ASC,
                    ).limit(1)
                    .firstOrNull()
                    ?: return@transaction null

            val due = row[ChapterRevisionTable.visualAnalysisNextAttemptAt] ?: return@transaction now
            if (due <= now) now else due
        }

    /**
     * Pushes a failed analysis attempt forward to a persisted, retryable instant.
     *
     * The delay saturates, so a due time can never wrap into the past and turn the retry into a hot
     * loop.
     */
    override fun requeue(
        id: Int,
        retryIntervalSeconds: Long,
        now: Long,
    ): Boolean =
        transaction {
            ChapterRevisionTable.update({
                (ChapterRevisionTable.id eq id) and
                    (ChapterRevisionTable.visualAnalysisState eq ChapterVisualAnalysisState.ANALYZING.name)
            }) {
                it[visualAnalysisState] = ChapterVisualAnalysisState.QUEUED.name
                it[visualAnalysisNextAttemptAt] = saturatingEpochAdd(now, retryIntervalSeconds)
                it[updatedAt] = now
            } > 0
        }

    /** Records that the revision never owed an analysis after all and opens the archive gate. */
    override fun markNotRequired(
        id: Int,
        now: Long,
    ): Boolean =
        transaction {
            ChapterRevisionTable.update({
                (ChapterRevisionTable.id eq id) and
                    (ChapterRevisionTable.visualAnalysisState eq ChapterVisualAnalysisState.ANALYZING.name)
            }) {
                it[visualAnalysisState] = ChapterVisualAnalysisState.NOT_REQUIRED.name
                it[visualAnalysisNextAttemptAt] = null
                it[visualAnalysisCompletedAt] = now
                it[visualAnalysisLastError] = null
                it[visualAnalysisLastFailure] = null
                it[updatedAt] = now
            } > 0
        }

    /**
     * Records that the analysis is over without a summary.
     *
     * The revision keeps its acquired bytes and proceeds to archival and review with this audit
     * attached: a comparison that could not be produced must never cost the content it describes.
     *
     * [failure] is a category rather than a message, so nothing that happened on disk - a path, a URL,
     * a source error - can ever reach the stored audit or the archive manifest.
     */
    override fun markFailed(
        id: Int,
        failure: ChapterVisualAnalysisFailure,
        now: Long,
    ): Boolean =
        transaction {
            ChapterRevisionTable.update({
                (ChapterRevisionTable.id eq id) and
                    (ChapterRevisionTable.visualAnalysisState eq ChapterVisualAnalysisState.ANALYZING.name)
            }) {
                it[visualAnalysisState] = ChapterVisualAnalysisState.FAILED.name
                it[visualAnalysisLastError] = failure.message
                it[visualAnalysisLastFailure] = failure.name
                it[visualAnalysisNextAttemptAt] = null
                it[visualAnalysisCompletedAt] = now
                it[updatedAt] = now
            } > 0
        }

    /**
     * Re-queues analyses an operator asked for again.
     *
     * Only a revision that has not been archived yet may be re-analysed. The comparison is part of the
     * immutable archive manifest of a committed revision, so replacing it would leave that manifest
     * describing a comparison the archive no longer holds; re-comparing a committed revision would
     * need a new, versioned derived artifact rather than an overwrite of this one.
     *
     * Every settled state may still be retried, because the analysis is derived data: re-running it
     * replaces the stored summary and never touches the revision's content or acquisition. The
     * previous summary is left in place until the new one commits, so a retry that fails does not
     * destroy the audit it was meant to improve.
     */
    fun retry(
        ids: List<Int>,
        now: Long = Instant.now().epochSecond,
    ): List<ChapterRevisionDataClass> {
        if (ids.isEmpty()) {
            return emptyList()
        }

        return transaction {
            // the ids are selected before the update, under their own lock, so the result is exactly
            // what this call re-queued. Selecting after the update would also return rows that were
            // already queued when the call arrived, and report them as freshly retried.
            val retriedIds =
                ChapterRevisionTable
                    .selectAll()
                    .where { retryableCondition(ids) }
                    .forUpdate()
                    .orderBy(ChapterRevisionTable.id to SortOrder.ASC)
                    .map { it[ChapterRevisionTable.id].value }

            if (retriedIds.isEmpty()) {
                return@transaction emptyList()
            }

            ChapterRevisionTable.update({ ChapterRevisionTable.id inList retriedIds }) {
                it[visualAnalysisState] = ChapterVisualAnalysisState.QUEUED.name
                it[visualAnalysisNextAttemptAt] = now
                it[visualAnalysisLastError] = null
                it[visualAnalysisLastFailure] = null
                it[updatedAt] = now
            }

            ChapterRevisionTable
                .selectAll()
                .where { ChapterRevisionTable.id inList retriedIds }
                .orderBy(ChapterRevisionTable.id to SortOrder.ASC)
                .map { ChapterRevisionTable.toDataClass(it) }
        }
    }

    /** The revisions an explicit retry may re-queue: settled, and not yet archived. */
    private fun retryableCondition(ids: List<Int>): Op<Boolean> =
        (ChapterRevisionTable.id inList ids) and
            (ChapterRevisionTable.visualAnalysisState inList retryableStates.map { it.name }) and
            (ChapterRevisionTable.archiveState eq ChapterArchiveState.NOT_COMMITTED.name)

    /** The stored summary of one revision, or null when it was never analysed. */
    fun getComparison(revisionId: Int): ChapterRevisionComparisonDataClass? =
        transaction {
            ChapterRevisionComparisonTable
                .selectAll()
                .where { ChapterRevisionComparisonTable.revision eq revisionId }
                .firstOrNull()
                ?.let { ChapterRevisionComparisonTable.toDataClass(it) }
        }

    /** The ordered alignment of one revision. */
    fun getPages(revisionId: Int): List<ChapterRevisionComparisonPageDataClass> =
        transaction {
            ChapterRevisionComparisonPageTable
                .selectAll()
                .where { ChapterRevisionComparisonPageTable.revision eq revisionId }
                .orderBy(ChapterRevisionComparisonPageTable.ordinal to SortOrder.ASC)
                .map { ChapterRevisionComparisonPageTable.toDataClass(it) }
        }

    /**
     * One aligned row of one revision, or null when that revision has no such ordinal.
     *
     * Addressing a row by its revision is what authorises it: a row belongs to the candidate it was
     * stored under, so asking with a different revision can never reach another one's alignment.
     */
    fun getPage(
        revisionId: Int,
        ordinal: Int,
    ): ChapterRevisionComparisonPageDataClass? =
        transaction {
            ChapterRevisionComparisonPageTable
                .selectAll()
                .where {
                    (ChapterRevisionComparisonPageTable.revision eq revisionId) and
                        (ChapterRevisionComparisonPageTable.ordinal eq ordinal)
                }.firstOrNull()
                ?.let { ChapterRevisionComparisonPageTable.toDataClass(it) }
        }

    /**
     * How many aligned rows one revision has.
     *
     * A client that pages through an alignment has to know how many rows exist in total, and counting
     * them here is one indexed count instead of loading every row the connection is about to page past.
     */
    fun countPages(revisionId: Int): Int =
        transaction {
            ChapterRevisionComparisonPageTable
                .selectAll()
                .where { ChapterRevisionComparisonPageTable.revision eq revisionId }
                .count()
                .toInt()
        }

    /**
     * Stores a finished analysis and opens the archive gate for the revision.
     *
     * The active baseline is re-read under the chapter-identity lock, so a comparison can only ever be
     * committed against the revision that is active at that instant. A revision whose baseline moved is
     * requeued instead of being published with a summary of a baseline nobody is comparing to.
     */
    override fun commit(
        revisionId: Int,
        summary: ChapterRevisionComparisonSummary,
        pages: List<ChapterRevisionComparisonPageRecord>,
        autoDismissVisuallyEquivalent: Boolean,
        retryIntervalSeconds: Long,
        now: Long,
    ): ChapterRevisionVisualCommit =
        transaction {
            val claimed =
                ChapterRevisionTable
                    .selectAll()
                    .where {
                        (ChapterRevisionTable.id eq revisionId) and
                            (ChapterRevisionTable.visualAnalysisState eq ChapterVisualAnalysisState.ANALYZING.name)
                    }.forUpdate()
                    .firstOrNull()
                    ?.let { ChapterRevisionTable.toDataClass(it) }
                    ?: return@transaction ChapterRevisionVisualCommit.Stale

            // the same lock an acceptance decision takes, so the baseline cannot move between the read
            // below and the write that follows it
            ChapterRevision.lockChapterIdentityForComparison(claimed.chapterKey)

            val active =
                ChapterRevisionTable
                    .selectAll()
                    .where { ChapterRevisionTable.activeChapterKey eq claimed.chapterKey }
                    .limit(1)
                    .firstOrNull()
                    ?.let { ChapterRevisionTable.toDataClass(it) }

            if (active == null) {
                // nothing is active any more, so there is no baseline to compare against at all
                return@transaction applyWithoutComparison(
                    revisionId = claimed.id,
                    comparisonState = ChapterRevisionComparisonState.NO_BASELINE,
                    baselineId = null,
                    now = now,
                )
            }

            if (active.id != claimed.comparisonBaselineRevisionId) {
                // the exact digest is re-checked first: the move may have made the analysis moot
                if (active.contentHash != null && active.contentHash == claimed.contentHash) {
                    return@transaction applyWithoutComparison(
                        revisionId = claimed.id,
                        comparisonState = ChapterRevisionComparisonState.EXACT_MATCH,
                        baselineId = active.id,
                        now = now,
                    )
                }

                ChapterRevisionTable.update({
                    (ChapterRevisionTable.id eq revisionId) and
                        (ChapterRevisionTable.visualAnalysisState eq ChapterVisualAnalysisState.ANALYZING.name)
                }) {
                    it[visualAnalysisState] = ChapterVisualAnalysisState.QUEUED.name
                    it[comparisonBaselineRevision] = active.id
                    it[visualAnalysisNextAttemptAt] = saturatingEpochAdd(now, retryIntervalSeconds)
                    it[updatedAt] = now
                }

                return@transaction ChapterRevisionVisualCommit.BaselineMoved
            }

            // auto-dismissal is only honest when the whole alignment proved equivalence *and* nothing
            // about it was degraded: a bounded anchor alignment or an undecodable page means part of
            // the chapter was never actually compared, and that is exactly what a human must look at
            val autoDismiss =
                autoDismissVisuallyEquivalent && summary.allPagesVisuallyEquivalent && !summary.hasLimitations

            ChapterRevisionComparisonTable.deleteWhere { ChapterRevisionComparisonTable.revision eq revisionId }
            ChapterRevisionComparisonPageTable.deleteWhere { ChapterRevisionComparisonPageTable.revision eq revisionId }

            val comparisonId =
                ChapterRevisionComparisonTable
                    .insertAndGetId {
                        it[revision] = revisionId
                        it[baselineRevision] = active.id
                        it[baselinePageCount] = summary.baselinePageCount
                        it[candidatePageCount] = summary.candidatePageCount
                        it[exactCount] = summary.exactCount
                        it[visuallyEquivalentCount] = summary.visuallyEquivalentCount
                        it[modifiedCount] = summary.modifiedCount
                        it[addedCount] = summary.addedCount
                        it[removedCount] = summary.removedCount
                        it[alignedCount] = pages.size
                        it[hammingThreshold] = summary.hammingThreshold
                        it[algorithmVersion] = summary.algorithmVersion
                        it[allPagesVisuallyEquivalent] = summary.allPagesVisuallyEquivalent
                        it[hasLimitations] = summary.hasLimitations
                        it[limitations] = summary.limitations?.take(MAX_LIMITATIONS_LENGTH)
                        it[createdAt] = now
                        it[updatedAt] = now
                    }

            pages.forEach { page ->
                ChapterRevisionComparisonPageTable.insert {
                    it[comparison] = comparisonId.value
                    it[revision] = revisionId
                    it[ordinal] = page.ordinal
                    it[baselinePageIndex] = page.baselinePageIndex
                    it[candidatePageIndex] = page.candidatePageIndex
                    it[state] = page.state.name
                    it[baselineExactHash] = page.baselineExactHash
                    it[candidateExactHash] = page.candidateExactHash
                    it[baselinePerceptualHash] = page.baselinePerceptualHash
                    it[candidatePerceptualHash] = page.candidatePerceptualHash
                    it[hammingDistance] = page.hammingDistance
                    it[baselineWidth] = page.baselineWidth
                    it[baselineHeight] = page.baselineHeight
                    it[candidateWidth] = page.candidateWidth
                    it[candidateHeight] = page.candidateHeight
                    it[baselineSize] = page.baselineSize
                    it[candidateSize] = page.candidateSize
                    it[baselineThumbnailRelativePath] = page.baselineThumbnailRelativePath
                    it[baselineThumbnailSha256] = page.baselineThumbnailSha256
                    it[baselineThumbnailSize] = page.baselineThumbnailSize
                    it[candidateThumbnailRelativePath] = page.candidateThumbnailRelativePath
                    it[candidateThumbnailSha256] = page.candidateThumbnailSha256
                    it[candidateThumbnailSize] = page.candidateThumbnailSize
                    it[createdAt] = now
                }
            }

            ChapterRevisionTable.update({ ChapterRevisionTable.id eq revisionId }) {
                it[visualAnalysisState] =
                    if (summary.hasLimitations) {
                        ChapterVisualAnalysisState.COMPLETE_WITH_LIMITATIONS.name
                    } else {
                        ChapterVisualAnalysisState.COMPLETE.name
                    }
                it[visualAnalysisNextAttemptAt] = null
                it[visualAnalysisCompletedAt] = now
                it[visualAnalysisLastError] = null
                it[visualAnalysisLastFailure] = null
                it[visualAnalysisLastAttemptAt] = now
                it[comparisonBaselineRevision] = active.id
                it[comparedAt] = now
                if (autoDismiss) {
                    // the whole alignment proved the candidate carries nothing new, so it is terminal
                    // exactly like a byte-identical duplicate - but the schedule of its staged removal
                    // is written here so a crash cannot leak the pages
                    it[disposition] = ChapterRevisionDisposition.UNCHANGED.name
                    it[comparisonCleanupDueAt] = now
                }
                it[updatedAt] = now
            }

            val stored =
                ChapterRevisionTable
                    .selectAll()
                    .where { ChapterRevisionTable.id eq revisionId }
                    .first()
                    .let { ChapterRevisionTable.toDataClass(it) }

            ChapterRevisionVisualCommit.Applied(stored, unchanged = autoDismiss, summaryStored = true)
        }

    /**
     * Records that there is no comparison to make after all.
     *
     * This is the path for "nothing is active" and for "the exact digest already matched": both mean
     * the revision owes no analysis, so the archive gate opens and the staged pages become cleanable
     * in the byte-identical case.
     *
     * A comparison that was already committed is deleted in the same transaction. The schema holds at
     * most one summary per revision and both the manifest writer and the review query read it as the
     * *current* comparison, so leaving a summary of the baseline this analysis just refused to compare
     * against would present a comparison nobody can reproduce as the revision's answer.
     */
    private fun applyWithoutComparison(
        revisionId: Int,
        comparisonState: ChapterRevisionComparisonState,
        baselineId: Int?,
        now: Long,
    ): ChapterRevisionVisualCommit {
        // pages first, then the parent: rows before the summary they belong to, so the deletion is
        // correct whether or not the parent's cascade runs
        ChapterRevisionComparisonPageTable.deleteWhere { ChapterRevisionComparisonPageTable.revision eq revisionId }
        ChapterRevisionComparisonTable.deleteWhere { ChapterRevisionComparisonTable.revision eq revisionId }

        ChapterRevisionTable.update({
            (ChapterRevisionTable.id eq revisionId) and
                (ChapterRevisionTable.visualAnalysisState eq ChapterVisualAnalysisState.ANALYZING.name)
        }) {
            it[ChapterRevisionTable.comparisonState] = comparisonState.name
            it[comparisonBaselineRevision] = baselineId
            it[comparedAt] = now
            it[ChapterRevisionTable.visualAnalysisState] = ChapterVisualAnalysisState.NOT_REQUIRED.name
            it[visualAnalysisNextAttemptAt] = null
            it[visualAnalysisCompletedAt] = now
            it[visualAnalysisLastError] = null
            it[visualAnalysisLastFailure] = null
            if (comparisonState == ChapterRevisionComparisonState.EXACT_MATCH) {
                it[disposition] = ChapterRevisionDisposition.UNCHANGED.name
                it[comparisonCleanupDueAt] = now
            }
            it[updatedAt] = now
        }

        val stored =
            ChapterRevisionTable
                .selectAll()
                .where { ChapterRevisionTable.id eq revisionId }
                .first()
                .let { ChapterRevisionTable.toDataClass(it) }

        return ChapterRevisionVisualCommit.Applied(
            stored,
            unchanged = comparisonState == ChapterRevisionComparisonState.EXACT_MATCH,
            summaryStored = false,
        )
    }

    private fun visualAnalysisDueCondition(now: Long): Op<Boolean> =
        (ChapterRevisionTable.visualAnalysisState eq ChapterVisualAnalysisState.QUEUED.name) and
            (
                (ChapterRevisionTable.visualAnalysisNextAttemptAt.isNull()) or
                    (ChapterRevisionTable.visualAnalysisNextAttemptAt lessEq now)
            )
}
