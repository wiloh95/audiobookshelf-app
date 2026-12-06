# Personal fork notes

Fork of advplyr/audiobookshelf-app with a few Pocket Casts style podcast features. Android only.

## What is changed
- `components/modals/PodcastEpisodesFeedModal.vue`: renders the newest 25 feed episodes with a Load more button.
- `components/tables/podcast/EpisodesTable.vue`: the feed button is labelled "Feed" instead of a search icon.
- `components/podcast/AutoToggles.vue` (new), shown in `pages/item/_id/index.vue`: per-podcast toggles.
- `plugins/capacitor/AbsPodcastAuto.js` (new) + one line in `plugins/capacitor/index.js`.
- `android/.../podcastauto/` (new): settings store, WorkManager job every 2 hours, episode download helper.
  `PodcastEpisodeDownloader.kt` mirrors the podcast branch of `AbsDownloader.startLibraryItemDownload`: keep them in step.
- `MainActivity.kt`: one `registerPlugin` line.

## Updating from upstream
On GitHub press "Sync fork" on the main branch, then merge main into the feature branch. Conflicts, if any, will be in the files above.

## Building
Pushing to the fork runs the "Build APK" workflow (Actions tab), which uploads a debug APK as an artifact. It can also be started by hand there with "Run workflow".
The debug build installs as `com.audiobookshelf.app.debug`, next to the official app.
