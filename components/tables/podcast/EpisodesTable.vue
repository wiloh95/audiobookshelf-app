<template>
  <div class="w-full">
    <!-- Podcast episode downloads queue -->
    <div v-if="episodeDownloadsQueued.length" class="px-4 py-2 my-2 bg-info bg-opacity-40 text-sm font-semibold rounded-md text-fg relative w-full">
      <div class="flex items-center">
        <p class="text-sm py-1">{{ $getString('MessageEpisodesQueuedForDownload', [episodeDownloadsQueued.length]) }}</p>
        <div class="flex-grow" />
        <span v-if="isAdminOrUp" class="material-symbols text-xl ml-3 cursor-pointer" @click="clearDownloadQueue">close</span>
      </div>
    </div>

    <!-- Podcast episodes currently downloading -->
    <div v-if="episodesDownloading.length" class="px-4 py-2 my-2 bg-success bg-opacity-20 text-sm font-semibold rounded-md text-fg relative w-full">
      <div v-for="episode in episodesDownloading" :key="episode.id" class="flex items-center">
        <widgets-loading-spinner />
        <p class="text-sm py-1 pl-4">{{ $strings.MessageDownloadingEpisode }} "{{ episode.episodeDisplayTitle }}"</p>
      </div>
    </div>

    <div class="flex items-center">
      <p class="text-lg mb-1 font-semibold">{{ $strings.HeaderEpisodes }} ({{ episodesFiltered.length }})</p>

      <div class="flex-grow" />

      <button v-if="isAdminOrUp && !fetchingRSSFeed" class="outline:none mx-1 pt-0.5 relative" @click="searchEpisodes">
        <span class="material-symbols text-xl text-fg">search</span>
      </button>
      <widgets-loading-spinner v-else-if="fetchingRSSFeed" class="mx-1" />

      <button class="outline:none mx-3 pt-0.5 relative" @click="showFilters">
        <span class="material-symbols text-xl text-fg">filter_alt</span>
        <div v-show="filterKey !== 'all' && episodesAreFiltered" class="absolute top-0 right-0 w-1.5 h-1.5 rounded-full bg-success border border-green-300 shadow-sm z-10 pointer-events-none" />
      </button>

      <div class="flex items-center border border-white border-opacity-25 rounded px-2" @click="clickSort">
        <p class="text-sm text-fg">{{ sortText }}</p>
        <span class="material-symbols ml-1 text-fg">{{ sortDesc ? 'arrow_drop_down' : 'arrow_drop_up' }}</span>
      </div>
    </div>

    <template v-for="episode in episodesVisible">
      <tables-podcast-feed-episode-row v-if="episode.isFeedOnly" :episode="episode" :pending="!!pendingFeedDownloads[episode.enclosure.url]" :key="'feed-' + episode.enclosure.url" @download="downloadFeedEpisode" @cancel="cancelFeedDownload" />
      <tables-podcast-episode-row v-else :episode="episode" :local-episode="localEpisodeMap[episode.id]" :library-item-id="libraryItemId" :local-library-item-id="localLibraryItemId" :is-local="isLocal" :sort-key="sortKey" :key="episode.id" @addToPlaylist="addEpisodeToPlaylist" />
    </template>

    <!-- Fork feature: feed episodes are listed with the server episodes, rendered a page at a time -->
    <div v-if="loadingFeed" class="flex items-center justify-center py-3">
      <widgets-loading-spinner />
      <p class="text-sm text-fg-muted pl-3">Loading episodes from the feed…</p>
    </div>
    <ui-btn v-if="episodesWithFeed.length > visibleCount" class="w-full my-2" small @click="visibleCount += pageSize">Load more ({{ episodesWithFeed.length - visibleCount }} older)</ui-btn>

    <!-- Huhhh?
        Without anything below the template it will not re-render -->
    <p>&nbsp;</p>

    <modals-dialog v-model="showFiltersModal" title="Episode Filter" :items="filterItems" :selected="filterKey" @action="setFilter" />

    <modals-podcast-episodes-feed-modal v-model="showPodcastEpisodeFeed" :library-item="libraryItem" :episodes="podcastFeedEpisodes" />

    <modals-order-modal v-model="showSortModal" :order-by.sync="sortKey" :descending.sync="sortDesc" episodes />
  </div>
</template>

<script>
import { Dialog } from '@capacitor/dialog'
import { AbsDownloader } from '@/plugins/capacitor'

// Fork feature: feed lookups are cached for a while so going back and forth between pages is quick
const FEED_CACHE_MS = 10 * 60 * 1000
const feedCache = {}
const PENDING_KEY = 'fork.pendingFeedDownloads'
// A feed download that has not reached the server after this long is forgotten (the server may have failed it)
const PENDING_MAX_AGE_MS = 30 * 60 * 1000

export default {
  props: {
    libraryItem: {
      type: Object,
      default: () => {}
    },
    episodes: {
      type: Array,
      default: () => []
    },
    localLibraryItemId: String,
    localEpisodes: {
      type: Array,
      default: () => []
    },
    isLocal: Boolean // If is local then episodes and libraryItemId are local, otherwise local is passed in localLibraryItemId and localEpisodes
  },
  data() {
    return {
      episodesCopy: [],
      showFiltersModal: false,
      showSortModal: false,
      fetchingRSSFeed: false,
      podcastFeedEpisodes: [],
      showPodcastEpisodeFeed: false,
      episodesDownloading: [],
      episodeDownloadsQueued: [],
      feedEpisodes: [],
      loadingFeed: false,
      pageSize: 30,
      visibleCount: 30,
      pendingFeedDownloads: {}
    }
  },
  watch: {
    episodes: {
      immediate: true,
      handler() {
        this.init()
        this.downloadPendingToPhone()
      }
    },
    libraryItemId() {
      this.visibleCount = this.pageSize
      this.loadFeed()
    }
  },
  computed: {
    isAdminOrUp() {
      return this.$store.getters['user/getIsAdminOrUp']
    },
    socketConnected() {
      return this.$store.state.socketConnected
    },
    libraryItemId() {
      return this.libraryItem?.id || null
    },
    media() {
      return this.libraryItem?.media || {}
    },
    mediaMetadata() {
      return this.media.metadata || {}
    },
    episodesAreFiltered() {
      return this.episodesFiltered.length !== this.episodesCopy.length
    },
    episodeSortItems() {
      return [
        {
          text: this.$strings.LabelPubDate,
          value: 'publishedAt'
        },
        {
          text: this.$strings.LabelTitle,
          value: 'title'
        },
        {
          text: this.$strings.LabelSeason,
          value: 'season'
        },
        {
          text: this.$strings.LabelEpisode,
          value: 'episode'
        },
        {
          text: this.$strings.LabelFilename,
          value: 'audioFile.metadata.filename'
        }
      ]
    },
    filterItems() {
      return [
        {
          text: this.$strings.LabelShowAll,
          value: 'all'
        },
        {
          text: this.$strings.LabelIncomplete,
          value: 'incomplete'
        },
        {
          text: this.$strings.LabelInProgress,
          value: 'inProgress'
        },
        {
          text: this.$strings.LabelComplete,
          value: 'complete'
        },
        {
          text: this.$strings.LabelDownloaded,
          value: 'downloaded'
        }
      ]
    },
    episodesFiltered() {
      return this.episodesCopy.filter((ep) => {
        if (this.filterKey === 'downloaded') {
          return !!this.localEpisodeMap[ep.id]
        }
        var mediaProgress = this.getEpisodeProgress(ep)
        if (this.filterKey === 'incomplete') {
          return !mediaProgress?.isFinished
        } else if (this.filterKey === 'complete') {
          return mediaProgress?.isFinished
        } else if (this.filterKey === 'inProgress') {
          return mediaProgress && !mediaProgress.isFinished
        } else if (this.filterKey === 'all') {
          console.log('Filter key is all')
          return true
        }
        return true
      })
    },
    episodesSorted() {
      return this.episodesFiltered.sort((a, b) => {
        let aValue
        let bValue

        if (this.sortKey.includes('.')) {
          const getNestedValue = (ob, s) => s.split('.').reduce((o, k) => o?.[k], ob)
          aValue = getNestedValue(a, this.sortKey)
          bValue = getNestedValue(b, this.sortKey)
        } else {
          aValue = a[this.sortKey]
          bValue = b[this.sortKey]
        }

        // Sort episodes with no pub date as the oldest
        if (this.sortKey === 'publishedAt') {
          if (!aValue) aValue = Number.MAX_VALUE
          if (!bValue) bValue = Number.MAX_VALUE
        }

        if (this.sortDesc) {
          return String(bValue).localeCompare(String(aValue), undefined, { numeric: true, sensitivity: 'base' })
        }
        return String(aValue).localeCompare(String(bValue), undefined, { numeric: true, sensitivity: 'base' })
      })
    },
    // Fork feature: feed episodes that are not on the server, shown with the "Show all" and "Incomplete" filters
    feedOnlyEpisodes() {
      if (this.isLocal || !this.feedEpisodes.length) return []
      if (this.filterKey !== 'all' && this.filterKey !== 'incomplete') return []
      const serverUrls = new Set(this.episodes.map((ep) => ep.enclosure?.url).filter(Boolean))
      return this.feedEpisodes.filter((ep) => ep.enclosure?.url && !serverUrls.has(ep.enclosure.url)).map((ep) => ({ ...ep, isFeedOnly: true }))
    },
    episodesWithFeed() {
      if (!this.feedOnlyEpisodes.length) return this.episodesSorted
      if (this.sortKey !== 'publishedAt') return [...this.episodesSorted, ...this.feedOnlyEpisodes]
      const date = (ep) => ep.publishedAt || 0
      return [...this.episodesSorted, ...this.feedOnlyEpisodes].sort((a, b) => (this.sortDesc ? date(b) - date(a) : date(a) - date(b)))
    },
    episodesVisible() {
      return this.episodesWithFeed.slice(0, this.visibleCount)
    },
    // Map of local episodes where server episode id is key
    localEpisodeMap() {
      var epmap = {}
      this.localEpisodes.forEach((localEp) => {
        if (localEp.serverEpisodeId) {
          epmap[localEp.serverEpisodeId] = localEp
        }
      })
      return epmap
    },
    sortText() {
      if (!this.sortKey) return ''
      const _sel = this.episodeSortItems.find((i) => i.value === this.sortKey)
      return _sel?.text || ''
    },
    filterKey() {
      return this.$store.getters['user/getUserSetting']('podcastEpisodesFilterBy') || 'incomplete'
    },
    sortKey: {
      get() {
        return this.$store.getters['user/getUserSetting']('podcastEpisodesOrderBy') || 'publishedAt'
      },
      set(val) {
        this.$store.dispatch('user/updateUserSettings', { podcastEpisodesOrderBy: val })
      }
    },
    sortDesc: {
      get() {
        const desc = this.$store.getters['user/getUserSetting']('podcastEpisodesOrderDesc')
        if (desc == null) return this.mediaMetadata.type === 'episodic'
        return desc
      },
      set(val) {
        this.$store.dispatch('user/updateUserSettings', { podcastEpisodesOrderDesc: val })
      }
    }
  },
  methods: {
    async clearDownloadQueue() {
      const { value } = await Dialog.confirm({
        title: this.$strings.HeaderConfirm,
        message: this.$strings.MessageConfirmDeleteEpisodeDownloadQueue
      })

      if (value) {
        this.$nativeHttp
          .get(`/api/podcasts/${this.libraryItemId}/clear-queue`)
          .then(() => {
            this.$toast.success('Episode download queue cleared')
            this.episodeDownloadQueued = []
          })
          .catch((error) => {
            console.error('Failed to clear queue', error)
            this.$toast.error('Failed to clear queue')
          })
      }
    },
    async searchEpisodes() {
      if (!this.socketConnected) {
        return this.$toast.error(this.$strings.MessageNoNetworkConnection)
      }

      if (!this.mediaMetadata.feedUrl) {
        return this.$toast.error('Podcast does not have an RSS Feed')
      }
      this.fetchingRSSFeed = true
      const payload = await this.$nativeHttp.post(`/api/podcasts/feed`, { rssFeed: this.mediaMetadata.feedUrl }).catch((error) => {
        console.error('Failed to get feed', error)
        this.$toast.error('Failed to get podcast feed')
        return null
      })
      this.fetchingRSSFeed = false
      if (!payload) return

      console.log('Podcast feed', payload)
      const podcastfeed = payload.podcast
      if (!podcastfeed.episodes || !podcastfeed.episodes.length) {
        this.$toast.info('No episodes found in RSS feed')
        return
      }

      this.podcastFeedEpisodes = podcastfeed.episodes
      this.showPodcastEpisodeFeed = true
    },
    addEpisodeToPlaylist(episode) {
      this.$store.commit('globals/setSelectedPlaylistItems', [{ libraryItem: this.libraryItem, episode }])
      this.$store.commit('globals/setShowPlaylistsAddCreateModal', true)
    },
    setFilter(filter) {
      this.showFiltersModal = false
      this.$store.dispatch('user/updateUserSettings', { podcastEpisodesFilterBy: filter })
    },
    showFilters() {
      this.showFiltersModal = true
    },
    clickSort() {
      this.showSortModal = true
    },
    getEpisodeProgress(episode) {
      if (this.isLocal) return this.$store.getters['globals/getLocalMediaProgressById'](this.libraryItemId, episode.id)
      return this.$store.getters['user/getUserMediaProgress'](this.libraryItemId, episode.id)
    },
    async loadFeed() {
      const feedUrl = this.mediaMetadata.feedUrl
      if (this.isLocal || !this.isAdminOrUp || !feedUrl || !this.libraryItemId) {
        this.feedEpisodes = []
        return
      }
      const cached = feedCache[feedUrl]
      if (cached && Date.now() - cached.at < FEED_CACHE_MS) {
        this.feedEpisodes = cached.episodes
        return
      }
      this.loadingFeed = true
      const payload = await this.$nativeHttp.post(`/api/podcasts/feed`, { rssFeed: feedUrl }).catch((error) => {
        console.error('Failed to get feed', error)
        return null
      })
      this.loadingFeed = false
      if (feedUrl !== this.mediaMetadata.feedUrl) return // navigated to another podcast meanwhile
      const episodes = payload?.podcast?.episodes || []
      feedCache[feedUrl] = { at: Date.now(), episodes }
      this.feedEpisodes = episodes
    },
    // Pending entries look like { [enclosureUrl]: { id: libraryItemId, at: timestamp } }. Old entries without a time, and entries older than 30 minutes, are dropped.
    loadPending() {
      let stored = {}
      try {
        stored = JSON.parse(localStorage.getItem(PENDING_KEY) || '{}')
      } catch (error) {
        stored = {}
      }
      const now = Date.now()
      const pending = {}
      Object.entries(stored).forEach(([url, entry]) => {
        if (entry && typeof entry === 'object' && entry.at && now - entry.at < PENDING_MAX_AGE_MS) pending[url] = entry
      })
      return pending
    },
    savePending(pending) {
      localStorage.setItem(PENDING_KEY, JSON.stringify(pending))
      this.pendingFeedDownloads = Object.fromEntries(Object.entries(pending).filter(([, entry]) => entry.id === this.libraryItemId))
    },
    // Stop waiting for an episode that never arrived (the "Downloading..." button is tapped again)
    cancelFeedDownload(episode) {
      const pending = this.loadPending()
      delete pending[episode.enclosure.url]
      this.savePending(pending)
      this.$toast.info('Download cancelled')
    },
    async downloadFeedEpisode(episode) {
      const pending = this.loadPending()
      pending[episode.enclosure.url] = { id: this.libraryItemId, at: Date.now() }
      this.savePending(pending)
      // Same request the feed window makes: the server downloads it, then this page downloads it to the phone
      const { isFeedOnly, ...feedEpisode } = episode
      await this.$nativeHttp.post(`/api/podcasts/${this.libraryItemId}/download-episodes`, [feedEpisode]).catch((error) => {
        console.error('Failed to download episode', error)
        this.$toast.error(error?.response?.data || 'Failed to download episode')
        const current = this.loadPending()
        delete current[episode.enclosure.url]
        this.savePending(current)
      })
    },
    // When an episode asked for from the feed shows up on the server, download it to the phone
    downloadPendingToPhone() {
      if (this.isLocal || !this.libraryItemId) return
      const pending = this.loadPending()
      let changed = false
      this.episodes.forEach((ep) => {
        const url = ep.enclosure?.url
        if (!url || pending[url]?.id !== this.libraryItemId) return
        delete pending[url]
        changed = true
        if (this.localEpisodeMap[ep.id]) return
        AbsDownloader.downloadLibraryItem({ libraryItemId: this.libraryItemId, episodeId: ep.id, localFolderId: `internal-podcast` }).then((res) => {
          if (res?.error) this.$toast.error(res.error)
        })
      })
      if (changed) this.savePending(pending)
      else this.pendingFeedDownloads = Object.fromEntries(Object.entries(pending).filter(([, entry]) => entry.id === this.libraryItemId))
    },
    init() {
      this.episodesCopy = this.episodes.map((ep) => {
        return { ...ep }
      })
    },
    episodeDownloadQueued(episodeDownload) {
      if (episodeDownload.libraryItemId === this.libraryItemId) {
        this.episodeDownloadsQueued.push(episodeDownload)
      }
    },
    episodeDownloadStarted(episodeDownload) {
      if (episodeDownload.libraryItemId === this.libraryItemId) {
        this.episodeDownloadsQueued = this.episodeDownloadsQueued.filter((d) => d.id !== episodeDownload.id)
        this.episodesDownloading.push(episodeDownload)
      }
    },
    episodeDownloadFinished(episodeDownload) {
      if (episodeDownload.libraryItemId === this.libraryItemId) {
        this.episodeDownloadsQueued = this.episodeDownloadsQueued.filter((d) => d.id !== episodeDownload.id)
        this.episodesDownloading = this.episodesDownloading.filter((d) => d.id !== episodeDownload.id)
      }
    }
  },
  mounted() {
    if (this.$route.query['episodefilter'] === 'downloaded') {
      this.$store.dispatch('user/updateUserSettings', { podcastEpisodesFilterBy: 'downloaded' })
    }
    this.$socket.$on('episode_download_queued', this.episodeDownloadQueued)
    this.$socket.$on('episode_download_started', this.episodeDownloadStarted)
    this.$socket.$on('episode_download_finished', this.episodeDownloadFinished)
    this.loadFeed()
  },
  beforeDestroy() {
    this.$socket.$off('episode_download_queued', this.episodeDownloadQueued)
    this.$socket.$off('episode_download_started', this.episodeDownloadStarted)
    this.$socket.$off('episode_download_finished', this.episodeDownloadFinished)
  }
}
</script>
