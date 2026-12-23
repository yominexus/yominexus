package yominexus.core

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import kotlinx.serialization.Serializable
import java.util.concurrent.CopyOnWriteArrayList

/** Kinds of post-publication event. Only one exists so far, so consumers can switch exhaustively. */
enum class ChapterPublicationEventType {
    CHAPTER_REVISION_PUBLISHED,
}

/**
 * What a published revision looks like to a consumer.
 *
 * The identity fields are the durable ones - the chapter identity key and the record ids - while the
 * display fields are carried along purely as convenience for a reader-facing library. A consumer must
 * not treat the mutable display fields as identity.
 */
@Serializable
data class ChapterRevisionPublishedPayload(
    val schemaVersion: Int,
    val revisionId: Int,
    val chapterKey: String,
    val candidateKey: String,
    val mangaId: Int,
    val chapterId: Int?,
    val sourceId: Long?,
    val sourceMangaUrl: String?,
    val sourceChapterUrl: String,
    val chapterNumber: Float,
    val chapterTitle: String,
    val scanlator: String?,
    val activeCbzPath: String,
    val activeCbzHash: String,
    val activeCbzSize: Long,
    /** the active copy this publication replaced, when there was one */
    val replacedActiveCbzPath: String?,
    val publishedAt: Long,
)

/** One durable post-publication event, as handed to listeners. */
data class ChapterPublicationEvent(
    val id: Int,
    val type: ChapterPublicationEventType,
    val occurredAt: Long,
    val payload: ChapterRevisionPublishedPayload,
)

/**
 * A consumer of post-publication events, for example a library layer that has to rescan.
 *
 * Delivery is at-least-once and only ever happens after the publication transaction committed, so a
 * listener must be idempotent: it can see the same event twice. A listener that throws fails only its
 * own delivery attempt; the publication itself stays committed, and the event stays undelivered so it
 * is retried instead of being lost.
 */
fun interface ChapterRevisionPublicationListener {
    suspend fun onPublished(event: ChapterPublicationEvent)
}

/** Registered [ChapterRevisionPublicationListener]s. Deliberately provider agnostic. */
object ChapterRevisionPublicationListenerRegistry {
    private val listeners = CopyOnWriteArrayList<ChapterRevisionPublicationListener>()

    fun register(listener: ChapterRevisionPublicationListener) {
        listeners.addIfAbsent(listener)
    }

    fun unregister(listener: ChapterRevisionPublicationListener) {
        listeners.remove(listener)
    }

    fun snapshot(): List<ChapterRevisionPublicationListener> = listeners.toList()
}
