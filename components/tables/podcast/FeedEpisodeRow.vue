<template>
  <!-- Fork feature: an episode that is in the podcast's RSS feed but not on the server yet -->
  <div class="w-full py-4 overflow-hidden relative border-b border-white border-opacity-10">
    <div class="w-full px-1">
      <p v-if="episode.publishedAt" class="text-xs text-fg-muted mb-1">{{ $getString('LabelPublishedDate', [$formatDate(episode.publishedAt, 'MMM do, yyyy')]) }}</p>

      <p class="text-sm font-semibold text-fg">{{ episode.title }}</p>

      <p v-if="subtitle" class="text-sm text-fg-muted episode-subtitle mt-1.5 mb-0.5">{{ subtitle }}</p>

      <div class="flex items-center pt-2">
        <div class="h-10 px-4 border border-border rounded-full flex items-center justify-center cursor-pointer" :class="pending ? 'text-warning' : ''" @click.stop="downloadClick">
          <span class="material-symbols text-2xl leading-none" :class="pending ? 'animate-bounce' : ''">{{ pending ? 'downloading' : 'download' }}</span>
          <p class="pl-2 pr-1 text-sm font-semibold">{{ pending ? 'Downloading… tap to cancel' : 'Download' }}</p>
        </div>
        <p v-if="durationText" class="pl-3 text-sm text-fg-muted">{{ durationText }}</p>
        <div class="flex-grow" />
        <span class="material-symbols text-lg text-fg-muted px-2" title="Not on your server yet">rss_feed</span>
      </div>
    </div>
  </div>
</template>

<script>
export default {
  props: {
    episode: {
      type: Object,
      default: () => {}
    },
    pending: Boolean
  },
  computed: {
    subtitle() {
      const text = this.episode.subtitle || ''
      // Feeds sometimes put HTML in the subtitle; show it as plain text
      return text.replace(/<[^>]*>/g, '').trim()
    },
    durationText() {
      const duration = this.episode.duration
      if (!duration) return ''
      // The feed duration is either seconds or "HH:MM:SS"
      let seconds = Number(duration)
      if (isNaN(seconds)) {
        seconds = String(duration)
          .split(':')
          .reduce((total, part) => total * 60 + Number(part), 0)
      }
      if (!seconds || isNaN(seconds)) return ''
      const hours = Math.floor(seconds / 3600)
      const minutes = Math.round((seconds % 3600) / 60)
      return hours ? `${hours} h ${minutes} min` : `${minutes} min`
    }
  },
  methods: {
    async downloadClick() {
      await this.$hapticsImpact()
      this.$emit(this.pending ? 'cancel' : 'download', this.episode)
    }
  }
}
</script>
