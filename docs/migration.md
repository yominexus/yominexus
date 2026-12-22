# Migration plan

## 1. Monorepo baseline

| Local source | Destination | Source commit |
| --- | --- | --- |
| `../Suwayomi-Server` | `engines/suwayomi/` | `6fb188617d8a0446f10d15c13175fba2218af5a5` |
| `../Suwayomi-WebUI` | `webui/` | `175ce71aac3ad015dba5dc1ac5c2010c7042dcc6` |
| `../Suwayomi-Server-docker` | `deployment/docker/` | `0f31c1be5131aa7ed4a3c592d0db3216e332ca92` |

Import the server as a squashed subtree and the WebUI as a pinned snapshot. Bring over only the app image inputs and their license from the Docker repository. Do not import the private deployment repository, its history, or any local settings, backups, or credentials. Prowl stays an external service.

Build the bundled WebUI and server JAR from these sources without changing GraphQL or data formats. Validate the clean-checkout build and start it with an empty, isolated application root. Keep the existing stack untouched.

## 2. Kotlin archive boundary

Start with `ChapterRevisionSourceAccess`. It already fetches fresh chapter pages directly from the extension instead of reading an older download. Replace the Suwayomi revision and Mihon page types at the boundary. Keep acquisition claims, staging, retry, validation, and revision decisions on the archive side. Run both components in the existing process first.

## 3. Suwayomi gRPC adapter

Define the Protobuf contract around the first real revision fetch. Preserve page order, cancellation, and interrupted staging recovery. Verify a live extension through the existing review and archive flow before extending the contract. Keep GraphQL for the WebUI.

## 4. Standalone archive service

Map archive-owned data and the remaining dependencies on Suwayomi, including policy overrides, discovery hooks, and backup bootstrap. Rehearse on copied state and validate PostgreSQL, remote archival and delivery, Komga, and a physical Mihon backup. Cut over only after live parity is established. No alternative engine or language migration is part of this work.
