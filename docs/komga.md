# Reading with Komga

[Komga](https://komga.org) can show everything YomiNexus has archived or downloaded, next to each other in one library. YomiNexus tells it to look again whenever a chapter is archived, downloaded or deleted.

Keep a series either archived or downloaded, not both. Komga treats each folder as its own series, so a series in both places shows up twice.

## Set it up

1. Turn on `downloadAsCbz` in YomiNexus (`DOWNLOAD_AS_CBZ=true` in Docker). Komga cannot open chapters saved as image folders.
2. Give Komga both folders, read-only, inside one parent folder:

   ```yaml
   komga:
     image: gotson/komga
     volumes:
       - ./komga:/config
       - /path/to/archive/library:/data/archive:ro
       - /path/to/yominexus/downloads/mangas:/data/downloads:ro
   ```

   Only mount `library` from the archive. The `revisions` folder next to it holds the originals and older versions.
3. In Komga, add one library with the root folder `/data`. Keep importing metadata from ComicInfo turned on.
4. In Komga, create an API key under your account.
5. In YomiNexus, set the Komga address, the API key and the library ID. The ID is the last part of the address when the library is open in Komga.

YomiNexus asks for the first scan as soon as these settings are saved.

## Good to know

- Archived chapters are named `<source>/<series>/<scanlator>_<chapter>.cbz`, the same way as downloads. The names stay the same if the source renames a series or chapter later, so your reading progress is kept.
- Each chapter carries what the source says about it: title, number, authors, genres, summary, language, release date and links to the chapter and series pages. Sources that only carry adult content are rated 18+, so Komga can hide them from accounts with an age limit.
- Deleting a download removes it from Komga after the next scan. Empty the trash in Komga to remove its reading progress too.
- Leave Komga's automatic trash emptying turned off. If the archive is ever offline during a scan, Komga hides those chapters and brings them back later, but emptying the trash would erase their reading progress.
- [komf](https://github.com/Snd-R/komf) can add posters and more metadata to Komga. Leave its `updateModes` on `API`. With `COMIC_INFO` it tries to write into the chapter files.
