# YomiNexus

A self-hosted manga acquisition and archival platform. Suwayomi is the first engine, not the archive's permanent interface.

The first milestone keeps the existing Suwayomi server, GraphQL API, and WebUI together. See [migration plan](docs/migration.md) for the source pins and the steps toward a standalone archive core.

## Build the baseline

Use JDK 25, Node 24, pnpm 11.1.2, and Bash. The Gradle wrapper and WebUI lockfile provide the remaining pins.

```sh
bash scripts/build.sh --no-daemon --max-workers=2 -Dorg.gradle.jvmargs=-Xmx5120m -Pkotlin.compiler.execution.strategy=in-process
python3 tests/smoke.py
docker compose -f deployment/compose/compose.yaml up --build
```

The build uses the fork's CI compiler heap and produces `build/YomiNexus.jar`. The example Compose stack serves the bundled app at `http://127.0.0.1:4567` with a new local data volume. It does not configure Prowl or remote archival storage. The full stack with both is in [deployment/stack](deployment/stack/docs/DEPLOY.md).

## Release

semantic-release publishes from conventional commits: prereleases from `dev`, stable releases from `main`. Each release has one version for the JAR, the WebUI build, and the container image, and is listed in `RELEASES.md`. Container images are kept for all stable releases and the last three prereleases.
