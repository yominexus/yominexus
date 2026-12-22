package suwayomi.tachidesk.manga.model.dataclass

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import yominexus.core.ChapterRevisionPageAlignmentState

/**
 * Durable summary of one visual comparison.
 *
 * The counts describe the whole alignment, not a sample, so a reader can tell a re-encoded chapter
 * apart from one with a single new page without paging through every row.
 */
data class ChapterRevisionComparisonDataClass(
    val id: Int,
    /** the candidate this comparison describes */
    val revisionId: Int,
    /** the revision that was actually compared against, or null when it was removed afterwards */
    val baselineRevisionId: Int?,
    val baselinePageCount: Int,
    val candidatePageCount: Int,
    val exactCount: Int,
    val visuallyEquivalentCount: Int,
    val modifiedCount: Int,
    val addedCount: Int,
    val removedCount: Int,
    val alignedCount: Int,
    val hammingThreshold: Int,
    val algorithmVersion: String,
    val allPagesVisuallyEquivalent: Boolean,
    val hasLimitations: Boolean,
    val limitations: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * One row of the page alignment behind a comparison.
 *
 * [baselinePerceptualHash]/[candidatePerceptualHash] are 128 bit perceptual fingerprints and are
 * null for a page that could not be decoded - an undecodable page is a limitation, not a failure,
 * so the exact digests of the row stay usable.
 */
data class ChapterRevisionComparisonPageDataClass(
    val id: Int,
    val comparisonId: Int,
    val revisionId: Int,
    /** position of this row in the alignment, which is also its display order */
    val ordinal: Int,
    val baselinePageIndex: Int?,
    val candidatePageIndex: Int?,
    val state: ChapterRevisionPageAlignmentState,
    val baselineExactHash: String?,
    val candidateExactHash: String?,
    val baselinePerceptualHash: String?,
    val candidatePerceptualHash: String?,
    val hammingDistance: Int?,
    val baselineWidth: Int?,
    val baselineHeight: Int?,
    val candidateWidth: Int?,
    val candidateHeight: Int?,
    val baselineSize: Long?,
    val candidateSize: Long?,
    /**
     * Internal staging locations of the two review previews of this row.
     *
     * Never exposed through the API: they name a path inside the server's local staging root, and the
     * GraphQL layer reports only whether each side has a preview. A MODIFIED row carries both so the
     * two versions can be put side by side; an ADDED row only has a candidate and a REMOVED row only a
     * baseline.
     */
    val baselineThumbnailRelativePath: String?,
    val baselineThumbnailSha256: String?,
    val baselineThumbnailSize: Long?,
    val candidateThumbnailRelativePath: String?,
    val candidateThumbnailSha256: String?,
    val candidateThumbnailSize: Long?,
) {
    val hasBaselinePreview: Boolean get() = baselineThumbnailRelativePath != null

    val hasCandidatePreview: Boolean get() = candidateThumbnailRelativePath != null
}
