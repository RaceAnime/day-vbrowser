'use strict';

const https = require('https');
const http = require('http');

const MEDIA_EXT_RE = /\.(mp4|m4v|webm|mkv|mov|avi|flv|wmv|3gp|mp3|m4a|aac|ogg|oga|opus|wav|flac|m3u8|mpd)(\?|#|$)/i;
const FILE_EXT_RE = /\.(pdf|docx?|xlsx?|pptx?|csv|tsv|txt|md|epub|zip|rar|7z|tar|gz|apk|exe|msi|dmg|iso|torrent|ovpn|conf)(\?|#|$)/i;
const IMAGE_EXT_RE = /\.(jpe?g|png|webp|gif|svg|avif|bmp)(\?|#|$)/i;
const JUNK_EXT_RE = /\.(ts|m4s|m4f|key|vtt|srt|css|js|woff2?|ttf|ico)(\?|#|$)/i;
const SEGMENT_RE = /\/(seg|segment|chunk|frag|fragment|media-\d+)[-_]?\d*/i;

const ITAG_LABELS = {
  18: '360p MP4', 22: '720p MP4', 37: '1080p MP4',
  133: '240p Video', 134: '360p Video', 135: '480p Video', 136: '720p Video', 137: '1080p Video',
  139: '48k M4A', 140: '128k M4A', 141: '256k M4A',
  242: '240p WebM', 243: '360p WebM', 244: '480p WebM', 247: '720p WebM', 248: '1080p WebM',
  251: 'HQ Audio WebM', 271: '1440p WebM', 298: '720p60 MP4', 299: '1080p60 MP4',
  302: '720p60 WebM', 303: '1080p60 WebM', 308: '1440p60 WebM', 313: '4K WebM', 315: '4K60 WebM',
  398: '720p AV1', 399: '1080p AV1', 400: '1440p AV1', 401: '4K AV1', 614: '1080p HLS', 616: '1080p Premium'
};

function classify(url, mime = '') {
  const m = mime.toLowerCase();
  if (m.startsWith('image/') || IMAGE_EXT_RE.test(url)) return 'image';
  if (m.startsWith('audio/') || /\.(mp3|m4a|aac|ogg|oga|opus|wav|flac)(\?|#|$)/i.test(url)) return 'audio';
  if (/\.(m3u8|mpd)(\?|#|$)/i.test(url) || m.includes('mpegurl') || m.includes('dash') || m.startsWith('video/') || /\.(mp4|m4v|webm|mkv|mov|avi|flv|wmv|3gp)(\?|#|$)/i.test(url) || url.includes('/videoplayback')) return 'video';
  if (FILE_EXT_RE.test(url) || m.includes('pdf') || m.includes('zip') || m.includes('octet-stream') || m.includes('openvpn')) return 'file';
  return null;
}

function qualityFromUrl(url) {
  try {
    const u = new URL(url);
    const itag = u.searchParams.get('itag');
    if (itag && ITAG_LABELS[itag]) return ITAG_LABELS[itag];
  } catch (_) {}
  if (/\.m3u8(\?|#|$)/i.test(url)) return 'HLS Stream';
  if (/\.mpd(\?|#|$)/i.test(url)) return 'DASH Stream';
  const m = url.match(/(2160|1440|1080|720|480|360)p/i);
  if (m) return `${m[1]}p`;
  return '';
}

function fetchSmallText(url) {
  return new Promise((resolve, reject) => {
    const mod = url.startsWith('https:') ? https : http;
    const req = mod.get(url, { timeout: 8000, headers: { 'User-Agent': 'Mozilla/5.0 DayVBrowser/1.0' } }, (res) => {
      if (res.statusCode !== 200) return reject(new Error(`HTTP ${res.statusCode}`));
      let body = '';
      res.on('data', (c) => {
        body += c.toString('utf8');
        if (body.length > 512 * 1024) req.destroy();
      });
      res.on('end', () => resolve(body));
    });
    req.on('error', reject);
    req.on('timeout', () => req.destroy(new Error('timeout')));
  });
}

function parseHlsMaster(m3u8Text, baseUrl) {
  if (!m3u8Text.includes('#EXT-X-STREAM-INF')) return [];
  const lines = m3u8Text.split(/\r?\n/);
  const variants = [];
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i].trim();
    if (line.startsWith('#EXT-X-STREAM-INF:')) {
      const resM = line.match(/RESOLUTION=(\d+x\d+)/i);
      const bwM = line.match(/BANDWIDTH=(\d+)/i);
      const next = (lines[i + 1] || '').trim();
      if (next && !next.startsWith('#')) {
        try {
          const url = new URL(next, baseUrl).toString();
          const h = resM ? `${resM[1].split('x')[1]}p HLS` : (bwM ? `${Math.round(Number(bwM[1]) / 1000)}k HLS` : 'HLS Variant');
          variants.push({ url, qualityLabel: h, bandwidth: bwM ? Number(bwM[1]) : 0 });
        } catch (_) {}
      }
    }
  }
  return variants.sort((a, b) => b.bandwidth - a.bandwidth);
}

class MediaGrabber {
  constructor(onEvent = () => {}) {
    this.onEvent = onEvent;
    this.byTab = new Map(); // tabId -> Map<url, item>
    this.expandedHls = new Set();
  }

  clearTab(tabId) {
    this.byTab.delete(tabId);
    this.onEvent('grabber:update', { tabId, items: [] });
  }

  listForTab(tabId) {
    const m = this.byTab.get(tabId);
    if (!m) return [];
    return Array.from(m.values()).sort((a, b) => {
      const rank = { video: 4, audio: 3, file: 2, image: 1 };
      const diff = (rank[b.category] || 0) - (rank[a.category] || 0);
      if (diff !== 0) return diff;
      return (b.sizeBytes || 0) - (a.sizeBytes || 0);
    });
  }

  inspectResponse({ tabId, url, mime = '', sizeBytes = 0, pageUrl = '', pageTitle = '', referer = '' }) {
    if (!tabId || !url || url.startsWith('data:')) return null;
    if (JUNK_EXT_RE.test(url) || SEGMENT_RE.test(url)) return null;
    const category = classify(url, mime);
    if (!category) return null;
    // Skip tiny tracking pixels
    if (category === 'image' && sizeBytes > 0 && sizeBytes < 12 * 1024) return null;
    if (category === 'video' && sizeBytes > 0 && sizeBytes < 16 * 1024 && !/\.m3u8/i.test(url)) return null;

    if (!this.byTab.has(tabId)) this.byTab.set(tabId, new Map());
    const tabMap = this.byTab.get(tabId);
    if (tabMap.size > 120 && !tabMap.has(url)) return null;

    let displayName = '';
    try {
      const u = new URL(url);
      displayName = decodeURIComponent(u.pathname.split('/').pop() || '');
    } catch (_) {}
    if (!displayName || displayName === 'videoplayback') {
      const ext = category === 'audio' ? 'm4a' : category === 'image' ? 'jpg' : category === 'file' ? 'bin' : 'mp4';
      displayName = `${(pageTitle || 'media').replace(/[^\w\s-]/g, '').trim().slice(0, 48) || 'media'}.${ext}`;
    }

    const entry = {
      url,
      category,
      mime,
      sizeBytes: Number(sizeBytes) || 0,
      qualityLabel: qualityFromUrl(url),
      displayName,
      pageUrl,
      pageTitle,
      referer: referer || pageUrl,
      isHls: /\.m3u8(\?|#|$)/i.test(url) || /mpegurl/i.test(mime),
      detectedAt: Date.now()
    };

    tabMap.set(url, entry);
    this.onEvent('grabber:update', { tabId, items: this.listForTab(tabId) });

    // Auto-expand HLS master playlists to expose every resolution
    if (entry.isHls && !this.expandedHls.has(url)) {
      this.expandedHls.add(url);
      fetchSmallText(url).then((text) => {
        const variants = parseHlsMaster(text, url);
        if (variants.length > 0) {
          for (const v of variants) {
            tabMap.set(v.url, {
              ...entry,
              url: v.url,
              qualityLabel: v.qualityLabel,
              detectedAt: Date.now()
            });
          }
          this.onEvent('grabber:update', { tabId, items: this.listForTab(tabId) });
        }
      }).catch(() => {});
    }
    return entry;
  }
}

module.exports = { MediaGrabber, parseHlsMaster, classify };
