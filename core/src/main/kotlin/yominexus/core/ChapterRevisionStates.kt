package yominexus.core

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

/**
 * What a bound source participates in.
 *
 * The role is what decides whether ordinary discovery records candidates for that manga at all:
 * exactly one role means "this is a source this work is archived from".
 */
enum class CanonicalBindingRole {
    /** the source is used for ordinary discovery and acquisition */
    ACTIVE,

    /** the source is bound and audited but records no candidate until it is promoted */
    FALLBACK,

    /** the source is deliberately excluded from discovery; it is kept for its audit and history */
    DISABLED,
    ;

    val isAcquisitionEligible: Boolean get() = this == ACTIVE
}

/**
 * Result of comparing an acquired revision against the currently active revision of its chapter.
 *
 * This is an independent dimension on purpose. It records *why* a revision is or is not interesting
 * without replacing any lifecycle state: an [EXACT_MATCH] is still a fully acquired revision whose
 * bytes were validated, it simply does not need to be archived because the archive already holds
 * exactly those bytes.
 */
enum class ChapterRevisionComparisonState {
    /**
     * The revision predates content comparison, so none was ever attempted for it.
     *
     * This is what a row that already existed when the comparison dimension was introduced carries.
     * It is deliberately distinct from [PENDING]: "never analysed" is a durable audit fact an operator
     * must not confuse with a comparison that is still owed, and only [PENDING] means the analysis is
     * outstanding. Every candidate recorded after the dimension exists starts at [PENDING].
     */
    NOT_EVALUATED,

    /** no classification was attempted yet */
    PENDING,

    /** nothing was active for this chapter, so there was nothing to compare against */
    NO_BASELINE,

    /** byte-identical content to the active revision: the re-release carries no new content */
    EXACT_MATCH,

    /** the content differs from the active revision */
    CONTENT_CHANGED,

    /** the comparison itself could not be completed */
    ANALYSIS_FAILED,
}

/** Why a durable revision candidate was discovered. */
enum class ChapterRevisionDiscoveryReason {
    NEW_CHAPTER,
    METADATA_CHANGE,

    /**
     * Recorded by an archive bootstrap when it initially visits an already imported series.
     *
     * It is a distinct reason on purpose: an operator can tell the initial backfill apart from later
     * discovery, and a candidate created here is exactly as idempotent as any other candidate.
     */
    BOOTSTRAP_IMPORT,

    /** Recorded by the automatic periodic sweep, which re-checks the newest chapters of a series. */
    PERIODIC_SWEEP,

    /** Recorded by a sweep an operator started explicitly, bounded or over the whole history. */
    MANUAL_SWEEP,
}

/** Acquisition-relevant source metadata which changed from the preceding chapter snapshot. */
enum class ChapterRevisionMetadataField {
    NAME,
    SCANLATOR,
    UPLOAD_DATE,
    CHAPTER_NUMBER,
    MEMO,
    ;

    companion object {
        fun encode(fields: Collection<ChapterRevisionMetadataField>): String =
            fields.distinct().sortedBy { it.ordinal }.joinToString(",") { it.name }

        fun decode(value: String): List<ChapterRevisionMetadataField> =
            value
                .takeIf { it.isNotBlank() }
                ?.split(',')
                ?.map(::valueOf)
                .orEmpty()
    }
}

/** Strength of the evidence recorded for a candidate revision. */
enum class ChapterRevisionSignalConfidence {
    METADATA_HINT,
    MANIFEST_HINT,
    CONTENT_PROOF,
}

/**
 * Why a visual page comparison could not be produced.
 *
 * A category rather than a message: the analysis runs unattended over thousands of chapters, and the
 * one thing every consumer needs from a failure is something stable it can react to. The message
 * below it is a fixed, human readable sentence and never contains a path, a URL or a source error.
 */
enum class ChapterVisualAnalysisFailure(
    val message: String,
) {
    /** the staged pages the comparison would read are gone */
    STAGING_MISSING("the staged pages of the candidate are gone"),

    /** the archived baseline the comparison would read is not on the archive mount */
    BASELINE_MISSING("the archived baseline pages are not available"),

    /** the staged candidate pages could not be enumerated */
    CANDIDATE_UNREADABLE("the staged pages of the candidate could not be read"),

    /** the archived baseline could not be enumerated */
    BASELINE_UNREADABLE("the archived baseline pages could not be read"),

    /** the comparison itself raised something the worker did not anticipate */
    UNEXPECTED("the comparison could not be performed"),
}

/**
 * Progress of the visual page comparison of a revision against its baseline.
 *
 * This is an independent dimension on purpose. A revision can be fully acquired, archived and even
 * published while its visual analysis is still queued, and a visual analysis that failed never
 * invalidates the acquisition: the bytes were downloaded and validated either way, and the only
 * thing that is unknown is *how* they differ from what is already archived.
 *
 * [NOT_REQUIRED] is the state of a revision that has nothing to compare against - either it was the
 * first revision of its chapter, or its whole-chapter digest already matched - and of every revision
 * that existed before this dimension did. It is deliberately the column default, so an upgraded
 * database never wakes up believing it owes thousands of comparisons.
 */
enum class ChapterVisualAnalysisState {
    /** there is no baseline, or the content was already proven byte-identical: nothing to analyse */
    NOT_REQUIRED,

    /** the content changed against a baseline, so an analysis is owed */
    QUEUED,

    /** claimed by the analysis worker */
    ANALYZING,

    /** analysed: the summary describes the whole alignment */
    COMPLETE,

    /** analysed, but part of it could not be done (undecodable page, alignment budget exceeded) */
    COMPLETE_WITH_LIMITATIONS,

    /** the analysis could not be produced; the revision proceeds to archive/review with this audit */
    FAILED,
    ;

    /**
     * True once the revision no longer owes an analysis.
     *
     * The archive worker gates on this, so a revision whose comparison is still outstanding can
     * never be archived: archiving it would turn the missing analysis into a permanent mistake.
     */
    val isTerminal: Boolean
        get() = this == NOT_REQUIRED || this == COMPLETE || this == COMPLETE_WITH_LIMITATIONS || this == FAILED
}
