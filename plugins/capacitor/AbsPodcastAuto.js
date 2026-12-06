import { registerPlugin, WebPlugin } from '@capacitor/core'

// Fork feature: per-podcast auto-download and new-episode notifications (Android only)
class AbsPodcastAutoWeb extends WebPlugin {
  async getSetting() {
    return { autoDownload: false, notify: false }
  }
  async setSetting(data) {
    return { autoDownload: !!data?.autoDownload, notify: !!data?.notify }
  }
  async checkNow() {}
}

const AbsPodcastAuto = registerPlugin('AbsPodcastAuto', {
  web: () => new AbsPodcastAutoWeb()
})

export { AbsPodcastAuto }
