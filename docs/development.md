# Development

## Layout

| Path | Contents |
| --- | --- |
| `core` | The archive service code that does not depend on Suwayomi |
| `engines/suwayomi` | The server, based on Suwayomi-Server |
| `webui` | The web interface, based on Suwayomi-WebUI |
| `deployment/docker` | The container image |
| `deployment/compose` | A small Compose file for local testing |
| `deployment/stack` | The full Compose stack with object storage and Prowl |

`engines/suwayomi`, `webui` and `deployment/docker` follow their Suwayomi repositories. Read [AGENTS.md](../AGENTS.md) before changing them. It explains how to mark changes and how to merge upstream updates.

## Build

You need JDK 25, Node 24, pnpm 11.1.2 and Bash.

```sh
bash scripts/build.sh
```

This builds the WebUI, bundles it into the server and writes `build/YomiNexus.jar`. If the Kotlin compiler runs out of memory, give it a larger heap:

```sh
bash scripts/build.sh --no-daemon --max-workers=2 -Dorg.gradle.jvmargs=-Xmx5120m -Pkotlin.compiler.execution.strategy=in-process
```

## Test

```sh
python3 tests/smoke.py
bash scripts/test-upgrade.sh
cd engines/suwayomi && ./gradlew ktlintCheck :core:test :server:test
cd webui && pnpm lint && pnpm tsc
```

The first command starts the JAR with empty data and checks the WebUI and the GraphQL API. The second one lets it take over data from official Suwayomi-Server releases. Stop anything that uses port 4567 before you run the server tests, because the server refuses to start twice.

To try the container image, build the JAR first and then run:

```sh
docker compose -f deployment/compose/compose.yaml up --build
```
