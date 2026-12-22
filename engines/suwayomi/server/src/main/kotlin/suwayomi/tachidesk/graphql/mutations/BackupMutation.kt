@file:Suppress("RedundantNullableReturnType", "unused")

package suwayomi.tachidesk.graphql.mutations

import com.expediagroup.graphql.generator.annotations.GraphQLDeprecated
import com.expediagroup.graphql.generator.annotations.GraphQLIgnore
import io.javalin.http.UploadedFile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.withTimeout
import suwayomi.tachidesk.graphql.directives.RequireAuth
import suwayomi.tachidesk.graphql.server.TemporaryFileStorage
import suwayomi.tachidesk.graphql.types.BackupRestoreStatus
import suwayomi.tachidesk.graphql.types.PartialBackupFlags
import suwayomi.tachidesk.graphql.types.toStatus
import suwayomi.tachidesk.manga.impl.backup.BackupFlags
import suwayomi.tachidesk.manga.impl.backup.proto.BackupRestoreJob
import suwayomi.tachidesk.manga.impl.backup.proto.ProtoBackupExport
import suwayomi.tachidesk.manga.impl.backup.proto.ProtoBackupImport
import suwayomi.tachidesk.manga.impl.backup.proto.models.Backup
import suwayomi.tachidesk.manga.model.dataclass.BackupRestoreCategoryPolicy
import suwayomi.tachidesk.manga.model.dataclass.MangaAcquisitionPolicy
import suwayomi.tachidesk.server.JavalinSetup.future
import suwayomi.tachidesk.server.user.UserPermission
import suwayomi.tachidesk.server.user.hasPermission
import java.util.concurrent.CompletableFuture
import kotlin.time.Duration.Companion.seconds

class BackupMutation {
    // YN -->
    data class RestoreBackupInput(
        val clientMutationId: String? = null,
        val backup: UploadedFile,
        val flags: PartialBackupFlags? = null,
        /**
         * Optional: start an archive bootstrap for the imported series once the import succeeded.
         *
         * It is expressed here rather than as a separate call because the categories the overrides name
         * are the ones this import restores, so the handoff has to be decided before it runs.
         */
        val bootstrapDefaultPolicy: MangaAcquisitionPolicy? = null,
        /** Ordered: the first override whose category matches a series wins. */
        val bootstrapCategoryOverrides: List<BootstrapCategoryPolicyInput>? = null,
    ) {
        data class BootstrapCategoryPolicyInput(
            val categoryName: String,
            val policy: MangaAcquisitionPolicy,
        )
    }
    // YN <--

    data class RestoreBackupPayload(
        val clientMutationId: String?,
        val id: String,
        val status: BackupRestoreStatus?,
    )

    @RequireAuth
    fun restoreBackup(
        @GraphQLIgnore
        userId: Int,
        input: RestoreBackupInput,
    ): CompletableFuture<RestoreBackupPayload> {
        val (clientMutationId, backup, flags) = input
        // YN -->
        require(userId == 1 || (input.bootstrapDefaultPolicy == null && input.bootstrapCategoryOverrides.isNullOrEmpty())) {
            "Only the built-in admin can start an archive bootstrap"
        }
        // YN <--

        return future {
            // YN -->
            val effectiveFlags = BackupFlags.fromPartial(flags)
            // YN <--

            val restoreId =
                ProtoBackupImport.restore(
                    userId,
                    backup.content(),
                    // YN -->
                    effectiveFlags,
                    options =
                        input.bootstrapDefaultPolicy?.let { policy ->
                            BackupRestoreJob.Request(
                                flags = effectiveFlags,
                                handoffDefaultPolicy = policy,
                                handoffCategoryOverrides =
                                    input.bootstrapCategoryOverrides.orEmpty().map {
                                        BackupRestoreCategoryPolicy(it.categoryName, it.policy)
                                    },
                            )
                        },
                )

            // A durable restore reports its queued state synchronously. Other restores publish state asynchronously.
            if (ProtoBackupImport.getRestoreState(restoreId, userId) == null) {
                withTimeout(10.seconds) {
                    ProtoBackupImport.notifyFlow
                        .onSubscription {
                            if (ProtoBackupImport.getRestoreState(restoreId, userId) != null) emit(Unit)
                        }.first {
                            ProtoBackupImport.getRestoreState(restoreId, userId) != null
                        }
                }
            }

            RestoreBackupPayload(clientMutationId, restoreId, ProtoBackupImport.getRestoreState(restoreId, userId)?.toStatus())
            // YN <--
        }
    }

    data class CreateBackupInput(
        val clientMutationId: String? = null,
        val flags: PartialBackupFlags? = null,
        @GraphQLDeprecated("Will get removed", replaceWith = ReplaceWith("flags"))
        val includeChapters: Boolean? = null,
        @GraphQLDeprecated("Will get removed", replaceWith = ReplaceWith("flags"))
        val includeCategories: Boolean? = null,
        @GraphQLDeprecated("Will get removed", replaceWith = ReplaceWith("flags"))
        val includeTracking: Boolean? = null,
        @GraphQLDeprecated("Will get removed", replaceWith = ReplaceWith("flags"))
        val includeHistory: Boolean? = null,
        @GraphQLDeprecated("Will get removed", replaceWith = ReplaceWith("flags"))
        val includeClientData: Boolean? = null,
        @GraphQLDeprecated("Will get removed", replaceWith = ReplaceWith("flags"))
        val includeServerSettings: Boolean? = null,
    )

    data class CreateBackupPayload(
        val clientMutationId: String?,
        val url: String,
    )

    @RequireAuth
    fun createBackup(
        @GraphQLIgnore
        userId: Int,
        @GraphQLIgnore
        permissions: List<UserPermission>,
        input: CreateBackupInput? = null,
    ): CreateBackupPayload {
        val filename = Backup.getFilename()

        val backupFlags =
            if (input?.flags != null) {
                BackupFlags.fromPartial(input.flags)
            } else {
                BackupFlags(
                    includeManga = BackupFlags.DEFAULT.includeManga,
                    includeCategories = input?.includeCategories ?: BackupFlags.DEFAULT.includeCategories,
                    includeChapters = input?.includeChapters ?: BackupFlags.DEFAULT.includeChapters,
                    includeTracking = input?.includeTracking ?: BackupFlags.DEFAULT.includeTracking,
                    includeHistory = input?.includeHistory ?: BackupFlags.DEFAULT.includeHistory,
                    includeClientData = input?.includeClientData ?: BackupFlags.DEFAULT.includeClientData,
                    includeServerSettings = input?.includeServerSettings ?: BackupFlags.DEFAULT.includeServerSettings,
                    includeUserSettings = BackupFlags.DEFAULT.includeUserSettings,
                )
            }

        // users without the MANAGE_SETTINGS permission may not export the global server settings
        val effectiveFlags =
            if (permissions.hasPermission(UserPermission.MANAGE_SETTINGS)) {
                backupFlags
            } else {
                backupFlags.copy(includeServerSettings = false)
            }

        val backup = ProtoBackupExport.createBackup(userId, effectiveFlags)

        val token = TemporaryFileStorage.saveFile(filename, backup)

        return CreateBackupPayload(
            clientMutationId = input?.clientMutationId,
            url = "/api/graphql/files/backup/$token",
        )
    }
}
