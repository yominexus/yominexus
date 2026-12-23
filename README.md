# YomiNexus

YomiNexus is a self-hosted manga server that keeps what it downloads. You follow a series once, it picks up new chapters from the source, and every chapter you accept is stored as a CBZ file in an archive you own. If the source later replaces a chapter or disappears, your copy is still there.

It is built on [Suwayomi](https://github.com/Suwayomi), so it runs Mihon (Tachiyomi) extensions and comes with a complete web reader.

> [!NOTE]
> YomiNexus is in early development. Only previews are published so far, so keep backups of anything you care about.

## What it adds to Suwayomi

- **An archive that lasts.** Accepted chapters are checked and stored separately from normal downloads, on local disk or on object storage through rclone.
- **Control over what gets in.** Each series can archive new chapters automatically, wait for your approval, or stay paused.
- **Revision tracking.** When a source changes a chapter that is already archived, YomiNexus fetches the new version and compares the pages side by side so you can decide which one to keep.
- **Library integration.** It can ask Komga to rescan after new chapters are published.
- **An external browser.** Sources that need a real browser can use [Prowl](https://github.com/IMXEren/prowl) instead of the built-in one.

## Quick start

With Docker:

```sh
docker run -d --name yominexus \
  -p 127.0.0.1:4567:4567 \
  -v yominexus-data:/home/suwayomi/.local/share/Tachidesk \
  ghcr.io/yominexus/yominexus:dev
```

Without Docker, install Java 21 or newer, download the JAR from the [releases page](https://github.com/yominexus/yominexus/releases) and run it:

```sh
java -jar YomiNexus-v<version>.jar
```

Then open <http://127.0.0.1:4567>. Login is turned off by default, so set it up before you make the server reachable from other machines.

New chapters wait for approval until you change the default policy in the settings. You will find them under **Archive**.

## Coming from Suwayomi-Server

YomiNexus takes over an existing Suwayomi-Server with its library, reading progress, extensions and downloads. Back up the data folder, then change the image or JAR. The [switching guide](docs/switching-from-suwayomi.md) has the details.

## Documentation

- [Reading with Komga](docs/komga.md) shows archived and downloaded series in Komga.
- [Container settings](deployment/docker/README.md) lists the environment variables.
- [Full deployment](deployment/stack/docs/DEPLOY.md) covers object storage, Prowl and per-site proxies.
- [How archiving works](engines/suwayomi/docs/Personal-Manga-Archival-and-Update-System.md) explains the design in depth.
- [Development](docs/development.md) covers building, testing and the repository layout.
- [Releases](docs/releases.md) explains versions and image tags.
- [Roadmap](docs/migration.md) describes the path to a standalone archive service.

## Credits

YomiNexus would not exist without the work of the [Suwayomi](https://github.com/Suwayomi) and [Mihon](https://github.com/mihonapp/mihon) contributors. The server, WebUI and container files come from Suwayomi and keep their Mozilla Public License 2.0.
