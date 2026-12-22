# Releases

[semantic-release](https://semantic-release.gitbook.io) creates releases from conventional commits. A push to `dev` with a `feat` or `fix` commit publishes a preview such as `0.1.0-dev.3`. A push to `main` publishes a stable version.

Each release has one version for everything:

- `YomiNexus-v<version>.jar` is the server with the WebUI included.
- `YomiNexus-WebUI-v<version>.zip` is the WebUI alone.
- `ghcr.io/yominexus/yominexus:<version>` is the container image for amd64 and arm64.

The changes are listed in [RELEASES.md](../RELEASES.md).

## Image tags

| Tag | Points to |
| --- | --- |
| `stable`, `latest` | The newest stable release |
| `dev` | The newest preview |
| `<version>` | One specific release |

Images of stable releases are kept. For previews, only the last three images are kept. The files on the releases page are not removed.

## Two version numbers

The app shows the release version. The API also reports an engine version such as `v2.4.6028`, which other Suwayomi clients use to check compatibility.
