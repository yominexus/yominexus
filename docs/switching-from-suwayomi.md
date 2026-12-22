# Switching from Suwayomi-Server

YomiNexus can take over the data of an official Suwayomi-Server. Your library, categories, reading progress, extensions, downloads and settings stay in place. It works with stable and preview versions, and with both H2 and PostgreSQL.

## Before you start

Stop Suwayomi-Server and copy its whole data folder somewhere safe. With PostgreSQL, also dump the database.

The copy is your way back. YomiNexus changes the database, and Suwayomi-Server cannot open it afterwards.

## Docker

Change the image and keep the volume and settings as they are:

```yaml
image: ghcr.io/yominexus/yominexus:dev
```

Then recreate the container:

```sh
docker compose pull
docker compose up -d
```

## JAR

Run the YomiNexus JAR in place of the Suwayomi-Server one. It uses the same data folder. If you set a custom `rootDir`, pass it again.

If you move to another machine, copy the whole data folder and not only `database.mv.db`. The `settings` folder records which upgrades have already run.

## After the first start

- The first start can take a little longer and may need internet access to convert an H2 database.
- With H2, the database from before the takeover is also saved as `database-before-yominexus.zip` in the data folder.
- YomiNexus brings its own web interface. If you run the JAR with the `Custom` flavor, your own interface stays in place and will not show the archive screens.
- New chapters of series in your library wait for approval under **Archive**. You can change this in the settings.

If the server stops and the log says the database came from a version YomiNexus cannot take over yet, your Suwayomi-Server is newer than this YomiNexus release supports. Go back to Suwayomi-Server using your copy, and try again with a later release.

## Going back

Stop YomiNexus, put the copy of the data folder back and start Suwayomi-Server again. Anything you read or added in the meantime is lost.
