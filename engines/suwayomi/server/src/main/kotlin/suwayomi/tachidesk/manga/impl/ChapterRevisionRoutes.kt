package suwayomi.tachidesk.manga.impl

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import yominexus.core.ChapterRevisionThumbnailSide

/**
 * The API address of one revision's archived CBZ.
 *
 * The address is this server's own route and never a location the bytes are kept at: a direct remote
 * location is a short-lived bearer credential for the payload, so it is only ever produced by the
 * request that follows this address, and never handed out as part of a URL that a client may store,
 * log or share.
 */
object ChapterRevisionDeliveryRoutes {
    private const val BASE = "/api/v1/archive/revisions"

    fun downloadPath(revisionId: Int): String = "$BASE/$revisionId/download"
}

/**
 * The API addresses of a comparison preview.
 *
 * The controller that serves them and the GraphQL layer that hands them out both build them here, so a
 * URL a client is given is always a URL that is actually routed. Nothing else about an object is part
 * of its address: not a file name, not a candidate key, not a digest.
 *
 * Every address is an API-absolute path - it begins with the `/api/v1` prefix and names a route on this
 * server - and never a full URL, because only the client knows the host and scheme it reached the server
 * through.
 */
object ChapterRevisionComparisonMediaRoutes {
    private const val BASE = "/api/v1/archive/revisions"

    fun thumbnailUrl(
        revisionId: Int,
        ordinal: Int,
        side: ChapterRevisionThumbnailSide,
    ): String = "$BASE/$revisionId/comparison/$ordinal/${side.name.lowercase()}/thumbnail"

    fun pageUrl(
        revisionId: Int,
        ordinal: Int,
        side: ChapterRevisionThumbnailSide,
    ): String = "$BASE/$revisionId/comparison/$ordinal/${side.name.lowercase()}/page"
}
