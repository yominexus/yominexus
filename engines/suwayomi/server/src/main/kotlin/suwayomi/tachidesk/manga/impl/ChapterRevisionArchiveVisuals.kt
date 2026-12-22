package suwayomi.tachidesk.manga.impl

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import yominexus.core.ChapterRevisionArchiveManifestVisualComparison
import yominexus.core.ChapterRevisionArchiveManifestVisualPage

/**
 * Reads the visual comparison of a revision for the sidecar manifest.
 *
 * Lives here rather than in the comparison store because the manifest is the only caller that needs
 * this exact shape, and a comparison that was never produced has to be absent from the manifest
 * rather than present-but-empty.
 */
object ChapterRevisionArchiveVisuals {
    fun auditOf(revisionId: Int): ChapterRevisionArchiveManifestVisualComparison? {
        val summary = ChapterRevisionComparisonStore.getComparison(revisionId) ?: return null
        val pages = ChapterRevisionComparisonStore.getPages(revisionId)

        return ChapterRevisionArchiveManifestVisualComparison(
            algorithmVersion = summary.algorithmVersion,
            hammingThreshold = summary.hammingThreshold,
            baselineRevisionId = summary.baselineRevisionId,
            baselinePageCount = summary.baselinePageCount,
            candidatePageCount = summary.candidatePageCount,
            exactCount = summary.exactCount,
            visuallyEquivalentCount = summary.visuallyEquivalentCount,
            modifiedCount = summary.modifiedCount,
            addedCount = summary.addedCount,
            removedCount = summary.removedCount,
            allPagesVisuallyEquivalent = summary.allPagesVisuallyEquivalent,
            hasLimitations = summary.hasLimitations,
            limitations = summary.limitations,
            pages =
                pages.map { page ->
                    ChapterRevisionArchiveManifestVisualPage(
                        ordinal = page.ordinal,
                        baselinePageIndex = page.baselinePageIndex,
                        candidatePageIndex = page.candidatePageIndex,
                        state = page.state,
                        baselinePerceptualHash = page.baselinePerceptualHash,
                        candidatePerceptualHash = page.candidatePerceptualHash,
                        hammingDistance = page.hammingDistance,
                    )
                },
        )
    }
}
