# Migration plan

## 1. Monorepo baseline

| Local source | Destination | Source commit |
| --- | --- | --- |
| `../Suwayomi-Server` | `engines/suwayomi/` | `6fb188617d8a0446f10d15c13175fba2218af5a5` |
| `../Suwayomi-WebUI` | `webui/` | `175ce71aac3ad015dba5dc1ac5c2010c7042dcc6` |
| `../Suwayomi-Server-docker` | `deployment/docker/` | `0f31c1be5131aa7ed4a3c592d0db3216e332ca92` |

Import the server as a squashed subtree and the WebUI as a pinned snapshot. Bring over only the app image inputs and their license from the Docker repository. Do not import the private deployment repository, its history, or any local settings, backups, or credentials. Prowl stays an external service.

Build the bundled WebUI and server JAR from these sources without changing GraphQL or data formats. Validate the clean-checkout build and start it with an empty, isolated application root. Keep the existing stack untouched.

The server pins the Android stub repository to upstream commit `3983289d9481a8ba99c0b16350b27f41364906a2`. The moving `android-jar` branch has since removed `Configuration`, `Resources`, and `RenderProcessGoneDetail` while keeping the Maven version at `1.0.0`. The imported server still relies on the stub JAR for those classes.

## Upstream reconciliation

Reconcile the three Suwayomi components after the pinned baseline passes and before extracting the archive core. Compare each fork with its own upstream from their actual merge base. The first merge preview used isolated repositories and did not change the source checkouts.

| Component | Upstream tip | Fork / upstream commits since divergence | Conflicting files |
| --- | --- | ---: | ---: |
| Server | `c10e0a66367bf4053de972d4f55dfeaa27f5ac41` | 32 / 104 | 10 |
| WebUI | `b07e9c225806697a19be90b15c1c899011f54985` | 22 / 54 | 10 |
| Docker | `a44c088ba9c80879fb23c2822cb28ace33f153e1` | 34 / 9 | 3 |

1. Reconcile Server first. Keep the fork's backup and chapter discovery behavior and reconcile the overlapping Android compatibility and WebView changes. Upstream migrations `M0065` through `M0069` overlap the fork's applied archive migrations. The upload-date and chapter-index backports (`M0081` and `M0083`) match upstream after renumbering. The user migration (`M0082`) differs and preserves admin-owned archive enrollment. Keep that migration intact and reconcile upstream fixes forward. Append the new Koreader hash and stub-source changes without reusing applied versions. Verify the stub JAR against the reconciled source rather than carrying the baseline pin forward blindly.
2. Reconcile WebUI against that server. Resolve the GraphQL operations and regenerate the clients from the reconciled schema instead of hand-merging generated files. Run lint, type checking, and the bundled app smoke test.
3. Reconcile the imported Docker image inputs only. Preserve local JAR packaging and compare startup behavior. An upstream PostgreSQL tag bump does not migrate the private deployment.

Prowl remains independently maintained. Reconciliation does not import the private deployment or change its running services.

## 2. Kotlin archive boundary

Start with `ChapterRevisionSourceAccess`. It already fetches fresh chapter pages directly from the extension instead of reading an older download. Replace the Suwayomi revision and Mihon page types at the boundary. Keep acquisition claims, staging, retry, validation, and revision decisions on the archive side. Run both components in the existing process first.

## 3. Suwayomi gRPC adapter

Define the Protobuf contract around the first real revision fetch. Preserve page order, cancellation, and interrupted staging recovery. Verify a live extension through the existing review and archive flow before extending the contract. Keep GraphQL for the WebUI.

## 4. Standalone archive service

Map archive-owned data and the remaining dependencies on Suwayomi, including policy overrides, discovery hooks, and backup bootstrap. Rehearse on copied state and validate PostgreSQL, remote archival and delivery, Komga, and a physical Mihon backup. Cut over only after live parity is established. No alternative engine or language migration is part of this work.
