<template>
  <!-- Fork feature: per-podcast auto-download to this phone (Wi-Fi only) and new-episode notifications -->
  <div class="w-full my-3 py-2 px-3 rounded-md bg-primary bg-opacity-40">
    <div class="flex items-center py-1.5" @click="toggle('autoDownload')">
      <div class="flex-grow">
        <p class="text-sm">Auto-download new episodes</p>
        <p class="text-xs text-fg-muted">To this phone, on Wi-Fi only</p>
      </div>
      <ui-toggle-switch :value="autoDownload" @input="toggle('autoDownload')" />
    </div>
    <div class="flex items-center py-1.5" @click="toggle('notify')">
      <div class="flex-grow">
        <p class="text-sm">Notify me of new episodes</p>
      </div>
      <ui-toggle-switch :value="notify" @input="toggle('notify')" />
    </div>
    <p v-if="statusText" class="text-xs text-fg-muted pt-1">{{ statusText }}</p>
    <p class="text-xxs text-fg-muted pt-1 opacity-60">Fork {{ forkBuild }}</p>
  </div>
</template>

<script>
import { AbsPodcastAuto } from '@/plugins/capacitor'
import forkBuild from '@/plugins/forkBuild'

export default {
  props: {
    libraryItem: {
      type: Object,
      default: () => {}
    }
  },
  data() {
    return {
      saving: false,
      autoDownload: false,
      notify: false,
      lastCheckAt: 0,
      lastResult: '',
      refreshTimer: null,
      forkBuild
    }
  },
  computed: {
    libraryItemId() {
      return this.libraryItem?.id
    },
    title() {
      return this.libraryItem?.media?.metadata?.title || ''
    },
    statusText() {
      if (!this.autoDownload && !this.notify) return ''
      if (!this.lastCheckAt) return 'Checking for new episodes every 2 hours. Only episodes released from now on count as new.'
      return `Last checked ${this.$formatDate(this.lastCheckAt, 'HH:mm')}: ${this.lastResult}. Only episodes released after you turned this on count as new.`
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
    apply(setting) {
      if (!setting) return
      this.autoDownload = !!setting.autoDownload
      this.notify = !!setting.notify
      this.lastCheckAt = Number(setting.lastCheckAt) || 0
      this.lastResult = setting.lastResult || ''
    },
    async load() {
      if (!this.libraryItemId) return
      try {
        this.apply(await AbsPodcastAuto.getSetting({ libraryItemId: this.libraryItemId }))
      } catch (error) {
        console.error('Failed to load podcast auto setting', error)
        this.$toast.error(`Could not load the auto-download setting: ${error?.message || error}`)
      }
    },
    async toggle(key) {
      if (this.saving || !this.libraryItemId) return
      const payload = { libraryItemId: this.libraryItemId, title: this.title, autoDownload: this.autoDownload, notify: this.notify }
      payload[key] = !payload[key]
      // Flip right away so the switch responds, and undo it if saving fails
      this[key] = payload[key]
      this.saving = true
      try {
        this.apply(await AbsPodcastAuto.setSetting(payload))
        // The first check runs in the background straight away; show its result when it is done
        clearTimeout(this.refreshTimer)
        this.refreshTimer = setTimeout(() => this.load(), 8000)
      } catch (error) {
        console.error('Failed to save podcast auto setting', error)
        this[key] = !payload[key]
        this.$toast.error(`Could not save the setting: ${error?.message || error}`)
      }
      this.saving = false
    }
  },
  beforeDestroy() {
    clearTimeout(this.refreshTimer)
  }
}
</script>
