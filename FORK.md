# Personal fork notes

Fork of advplyr/audiobookshelf-app with a few Pocket Casts style podcast features. Android only.

## What is changed
- `components/tables/podcast/EpisodesTable.vue`: loads the RSS feed automatically (admins) and lists feed episodes that are not on the server among the server episodes, 30 at a time with Load more. Download asks the server for the episode, then downloads it to the phone when it arrives.
- `components/tables/podcast/FeedEpisodeRow.vue` (new): the row for a feed-only episode. A pending ("Downloading…") row can be tapped to cancel, and pending entries expire after 30 minutes (so a download the server failed does not stay stuck).
- `components/podcast/AutoToggles.vue` (new), shown in `pages/item/_id/index.vue`: per-podcast toggles.
- `plugins/capacitor/AbsPodcastAuto.js` (new) + one line in `plugins/capacitor/index.js`.
- `android/.../podcastauto/` (new): settings store, WorkManager job every hour, episode download helper.
  `PodcastDownloadKickWorker.kt` is an expedited job that starts the download foreground service (Android 12+ refuses that from a plain background job, which silently left auto-downloads waiting until the app was opened).
  `PodcastEpisodeDownloader.kt` mirrors the podcast branch of `AbsDownloader.startLibraryItemDownload`: keep them in step.
- `MainActivity.kt`: one `registerPlugin` line.
- `PlayerNotificationService.kt` `handlePlaybackEnded`: when a podcast episode ends (not Android Auto) the progress syncer sends the final "finished" sync natively, then the player closes and the last session is cleared. `MediaPlayerWidget.kt` shows "Nothing playing" with no session.
- `android/app/src/debug/res/values/strings.xml` (new): the test build is called "ABS Fork <build number>".
- `components/app/SideDrawer.vue`: shows the fork build number next to the version. `plugins/forkBuild.js` is overwritten by the build workflow.

## Updating from upstream
On GitHub press "Sync fork" on the main branch, then merge main into the feature branch. Conflicts, if any, will be in the files above.

## Building
Pushing to the fork runs the "Build APK" workflow (Actions tab), which uploads a debug APK as an artifact. It can also be started by hand there with "Run workflow".
The debug build installs as `com.audiobookshelf.app.debug`, next to the official app. It is signed with `android/app/fork-debug.keystore` (a throwaway debug key, password `android`) so each build installs over the last one. Each build is named `abs-fork-build-<number>` and the number shows at the bottom of the podcast auto-download box.
