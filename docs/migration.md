# Migration plan

## 1. Monorepo baseline

| Imported fork | Destination | Source commit |
| --- | --- | --- |
| Suwayomi-Server | `engines/suwayomi/` | `6fb188617d8a0446f10d15c13175fba2218af5a5` |
| Suwayomi-WebUI | `webui/` | `175ce71aac3ad015dba5dc1ac5c2010c7042dcc6` |
| Suwayomi-Server-docker | `deployment/docker/` | `0f31c1be5131aa7ed4a3c592d0db3216e332ca92` |

The imports keep the full history of each fork. Bring over the app image inputs, their license, and the generic deployment stack from the Docker repository. Do not import the private deployment repository, its history, or any local settings, backups, or credentials. Prowl stays an external service.

Build the bundled WebUI and server JAR from these sources without changing GraphQL or data formats. Validate the clean-checkout build and start it with an empty, isolated application root. Keep the existing stack untouched.

The original baseline pinned the Android stub repository to upstream commit `3983289d9481a8ba99c0b16350b27f41364906a2`. The moving `android-jar` branch has since removed `Configuration`, `Resources`, and `RenderProcessGoneDetail` while keeping the Maven version at `1.0.0`. The original server relied on the stub JAR for those classes.

## Upstream reconciliation

The forks are retired. All changes to these components happen in this repository, and upstream updates come from the Suwayomi organization.

Reconcile the three Suwayomi components after the pinned baseline passes and before extracting the archive core. Compare each fork with its own upstream from their actual merge base. The merge was reconciled in isolated worktrees.

| Component | Upstream tip | Fork / upstream commits since divergence | Conflicting files |
| --- | --- | ---: | ---: |
| Server | `c10e0a66367bf4053de972d4f55dfeaa27f5ac41` | 32 / 104 | 10 |
| WebUI | `b07e9c225806697a19be90b15c1c899011f54985` | 22 / 54 | 10 |
| Docker | `a44c088ba9c80879fb23c2822cb28ace33f153e1` | 34 / 9 | 3 |

1. Reconcile Server first. Keep the fork's backup and chapter discovery behavior and reconcile the overlapping Android compatibility and WebView changes. Upstream migrations `M0065` through `M0069` overlap the fork's applied archive migrations. The upload-date and chapter-index backports (`M0081` and `M0083`) match upstream after renumbering. The user migration (`M0082`) differs and preserves admin-owned archive enrollment. Keep that migration intact and reconcile upstream fixes forward. Append the new Koreader hash and stub-source changes without reusing applied versions. Verify the stub JAR against the reconciled source rather than carrying the baseline pin forward blindly.
2. Reconcile WebUI against that server. Resolve the GraphQL operations and regenerate the clients from the reconciled schema instead of hand-merging generated files. Run lint, type checking, and the bundled app smoke test.
3. Reconcile the imported Docker image inputs only. The image follows upstream's Temurin 25.0.5.1_2 pins and native memory defaults. It keeps local JAR packaging and the archive, WebView, and bundled WebUI startup mappings. The Xvfb launcher follows upstream so that the server shuts down cleanly. The upstream PostgreSQL tag bump is outside this image and does not migrate the private deployment.

The reconciled server uses Android stub repository commit `adb5578fe47f7098b861386635b53e5dec32ea46`, keeping the upstream Maven coordinate at `1.0.0`. The archive download and comparison routes remain. Legacy REST routes removed by upstream are not restored when their functionality has moved to GraphQL.

The reconciled server started against fresh H2 data and against H2 data created by the baseline JAR. The WebUI's GraphQL types were regenerated from its running schema. WebUI lint, typecheck, and production build passed. The bundled JAR smoke test and 28 focused server regression tests passed. The image pins were checked against the registry. The Docker image started on a fresh volume and served the WebUI, GraphQL, and the Archive overview. PostgreSQL and the live private integrations were not validated.

Prowl remains independently maintained. Reconciliation does not import the private deployment or change its running services.

## 2. Kotlin archive boundary

The `core` module holds the archive code that does not depend on Suwayomi or Mihon types. It runs inside the server process.

Done:

- Chapter pages come from a `ChapterSource`. `SuwayomiChapterSource` implements it with the installed extensions.
- Staging, validation, page analysis, thumbnails, the archive format and the rclone checks are in `core`.
- The workers that download, archive, verify, publish and prune chapters are in `core`, and so are page comparison, sweeps, integrity audits, delivery and Komga rescans. They reach the database through store interfaces such as `ChapterRevisionStore`, `ChapterComparisonStore`, `ChapterSweepStore`, `ChapterIntegrityAuditStore` and `KomgaScanStore`, which the server implements next to its tables. The `*Executor` objects in the server only connect them to the settings and folders.

Still in the server: the revision, sweep and audit tables with the decisions made on them, bootstrap from a Mihon backup, canonical works, and the GraphQL and HTTP routes. They share tables and settings with Suwayomi, so they move with the database in step 4.

## 3. Suwayomi gRPC adapter

Define the Protobuf contract around the first real revision fetch. Preserve page order, cancellation, and interrupted staging recovery. Verify a live extension through the existing review and archive flow before extending the contract. Keep GraphQL for the WebUI.

## 4. Standalone archive service

Map archive-owned data and the remaining dependencies on Suwayomi, including policy overrides, discovery hooks, and backup bootstrap. Rehearse on copied state and validate PostgreSQL, remote archival and delivery, Komga, and a physical Mihon backup. Cut over only after live parity is established. No alternative engine or language migration is part of this work.
