<template>
  <!-- Fork feature: per-podcast auto-download to this phone (Wi-Fi only) and new-episode notifications -->
  <div class="w-full my-3 py-2 px-3 rounded-md bg-primary bg-opacity-40">
    <div class="flex items-center py-1.5" @click="toggle('autoDownload')">
      <div class="flex-grow">
        <p class="text-sm">Auto-download new episodes</p>
        <p class="text-xs text-fg-muted">To this phone, on Wi-Fi only</p>
      </div>
      <ui-toggle-switch :value="autoDownload" :disabled="loading" @input="toggle('autoDownload')" />
    </div>
    <div class="flex items-center py-1.5" @click="toggle('notify')">
      <div class="flex-grow">
        <p class="text-sm">Notify me of new episodes</p>
      </div>
      <ui-toggle-switch :value="notify" :disabled="loading" @input="toggle('notify')" />
    </div>
  </div>
</template>

<script>
import { AbsPodcastAuto } from '@/plugins/capacitor'

export default {
  props: {
    libraryItem: {
      type: Object,
      default: () => {}
    }
  },
  data() {
    return {
      loading: true,
      autoDownload: false,
      notify: false
    }
  },
  computed: {
    libraryItemId() {
      return this.libraryItem?.id
    },
    title() {
      return this.libraryItem?.media?.metadata?.title || ''
    }
  },
  watch: {
    libraryItemId: {
      immediate: true,
      handler() {
        this.load()
      }
    }
  },
  methods: {
    async load() {
      if (!this.libraryItemId) return
      this.loading = true
      const setting = await AbsPodcastAuto.getSetting({ libraryItemId: this.libraryItemId }).catch((error) => {
        console.error('Failed to load podcast auto setting', error)
        return null
      })
      this.autoDownload = !!setting?.autoDownload
      this.notify = !!setting?.notify
      this.loading = false
    },
    async toggle(key) {
      if (this.loading) return
      const wasOff = !this.autoDownload && !this.notify
      const payload = { libraryItemId: this.libraryItemId, title: this.title, autoDownload: this.autoDownload, notify: this.notify }
      payload[key] = !payload[key]
      this.loading = true
      const setting = await AbsPodcastAuto.setSetting(payload).catch((error) => {
        console.error('Failed to save podcast auto setting', error)
        this.$toast.error('Could not save the setting')
        return null
      })
      if (setting) {
        this.autoDownload = !!setting.autoDownload
        this.notify = !!setting.notify
        if (wasOff && (setting.autoDownload || setting.notify)) {
          this.$toast.info('Episodes published from now on count as new')
        }
      }
      this.loading = false
    }
  }
}
