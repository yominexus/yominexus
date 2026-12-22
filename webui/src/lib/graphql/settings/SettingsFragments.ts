/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import gql from 'graphql-tag';

export const SERVER_SETTINGS = gql`
    fragment SERVER_SETTINGS on SettingsType {
        # Server ip and port bindings
        ip
        port

        # Socks proxy
        socksProxyEnabled
        socksProxyVersion
        socksProxyHost
        socksProxyPort
        socksProxyUsername
        socksProxyPassword

        # webUI
        webUIFlavor
        initialOpenInBrowserEnabled
        webUIInterface
        electronPath
        webUIChannel
        webUIUpdateCheckInterval

        # downloader
        downloadAsCbz
        downloadsPath
        downloadConversions {
            mimeType
            target
            compressionLevel
            headers {
                name
                value
            }
            callTimeout
            connectTimeout
        }

        # extension/source
        maxSourcesInParallel

        # updater
        globalUpdateInterval

        # Authentication
        authMode
        authPassword
        authUsername
        jwtAudience
        jwtTokenExpiry
        jwtRefreshExpiry

        # misc
        debugLogsEnabled
        systemTrayEnabled
        maxLogFileSize
        maxLogFiles
        maxLogFolderSize

        # backup
        backupPath
        backupTime
        backupInterval
        backupTTL

        autoBackupIncludeCategories
        autoBackupIncludeChapters
        autoBackupIncludeClientData
        autoBackupIncludeHistory
        autoBackupIncludeManga
        autoBackupIncludeServerSettings
        # YN -->
        autoBackupIncludeUserSettings
        # YN <--
        autoBackupIncludeTracking
        autoBackupIncludeUserSettings

        # local source
        localSourcePath

        # Cloudflare bypass
        flareSolverrEnabled
        flareSolverrUrl
        flareSolverrTimeout
        flareSolverrSessionName
        flareSolverrSessionTtl
        flareSolverrAsResponseFallback

        # Database
        databaseType
        databaseUrl
        databaseUsername
        databasePassword
        databaseSchema
        useHikariConnectionPool
        hikariMaxPoolSize

        # YN -->
        # Extensions
        autoUpdateExtensions
        # YN <--

        # WebView
        kcefEnabled
        # YN -->
        # CEF (embedded, default) or PROWL_VNC (the external browser service's browser)
        webViewProvider

        # Archival
        archiveDefaultAcquisitionPolicy

        # Sync
        syncDataCategories
        syncDataChapters
        syncDataHistory
        syncDataManga
        syncDataTracking
        syncInterval
        syncYomiApiKey
        syncYomiEnabled
        syncYomiHost
        # YN <--
    }
`;
