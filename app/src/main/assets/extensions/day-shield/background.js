// Day Shield & Universal Media/File Grabber v1.5.0 — Videos + Audio + Files + Images + Blob download bridge
// Made with love by Great Love Sovereign

let port = null;
let reconnectTimer = null;

function connectNativePort() {
  if (port) return;
  try {
    port = browser.runtime.connectNative("day_shield");
    port.onMessage.addListener(handleNativeCommand);
    port.onDisconnect.addListener(() => {
      port = null;
      clearTimeout(reconnectTimer);
      reconnectTimer = setTimeout(connectNativePort, 1500);
    });
  } catch (_) {
    port = null;
    clearTimeout(reconnectTimer);
    reconnectTimer = setTimeout(connectNativePort, 1500);
  }
}

connectNativePort();

let config = {
  adBlockEnabled: true,
  mediaGrabberEnabled: true,
  cookieBlockerEnabled: true
};

const BLOCKED_HOSTS = [
  "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
  "googletagmanager.com", "googletagservices.com", "adservice.google.com", "pagead2.googlesyndication.com",
  "adnxs.com", "adsrvr.org", "advertising.com", "admob.com", "adsafeprotected.com",
  "amazon-adsystem.com", "criteo.com", "criteo.net", "taboola.com", "outbrain.com",
  "pubmatic.com", "rubiconproject.com", "openx.net", "casalemedia.com", "indexww.com",
  "smartadserver.com", "sharethrough.com", "triplelift.com", "mgid.com", "revcontent.com",
  "popads.net", "popcash.net", "propellerads.com", "adcash.com", "exoclick.com",
  "trafficjunky.com", "juicyads.com", "clickadu.com", "hilltopads.com", "adsterra.com",
  "effectivegatecpm.com", "highperformanceformat.com", "profitabledisplaynetwork.com",
  "scorecardresearch.com", "quantserve.com", "hotjar.com", "mixpanel.com", "amplitude.com",
  "segment.io", "segment.com", "branch.io", "appsflyer.com", "adjust.com",
  "newrelic.com", "nr-data.net", "sentry.io", "bugsnag.com", "clarity.ms",
  "facebook.net", "connect.facebook.net", "analytics.tiktok.com", "ads.tiktok.com",
  "ads-twitter.com", "analytics.twitter.com", "ads.yahoo.com", "gemini.yahoo.com",
  "moatads.com", "serving-sys.com", "zedo.com", "unityads.unity3d.com", "applovin.com",
  "vungle.com", "chartboost.com", "inmobi.com", "ironsrc.com", "supersonicads.com",
  "coinhive.com", "coin-hive.com", "crypto-loot.com", "jsecoin.com", "minero.cc"
];

const MEDIA_EXT_RE = /\.(mp4|m4v|webm|mkv|mov|avi|flv|wmv|3gp|mp3|m4a|aac|ogg|oga|opus|wav|flac|m3u8|mpd)(\?|#|$)/i;
const FILE_EXT_RE = /\.(pdf|docx?|xlsx?|pptx?|csv|tsv|txt|md|rtf|odt|ods|odp|epub|mobi|azw3?|zip|rar|7z|tar|gz|tgz|bz2|xz|apk|xapk|apks|aab|exe|msi|dmg|pkg|deb|rpm|iso|img|torrent|ovpn|conf|cfg|ini|json|xml|yaml|yml|sql|db)(\?|#|$)/i;
const IMAGE_EXT_RE = /\.(jpe?g|png|webp|gif|svg|avif|bmp|tiff?|heic)(\?|#|$)/i;
const PLAYLIST_RE = /\.(m3u8|mpd)(\?|#|$)/i;
const JUNK_EXT_RE = /\.(ts|m4s|m4f|cmfv|cmfa|key|vtt|srt|ass|ssa|ico|css|js|woff2?|ttf)(\?|#|$)/i;
const SEGMENT_PATH_RE = /\/(seg|segment|chunk|frag|fragment|media-\d+|video\d+\.ts|audio\d+\.ts)[-_]?\d*/i;
const AD_PATH_RE = /(\/ads\/|\/adserver|\/pagead|\/popunder|\/doubleclick|\/track\?|\/pixel\?)/i;

const ITAG_LABELS = {
  "18": "360p MP4", "22": "720p MP4", "37": "1080p MP4",
  "133": "240p Video", "134": "360p Video", "135": "480p Video", "136": "720p Video", "137": "1080p Video",
  "139": "48k Audio M4A", "140": "128k Audio M4A", "141": "256k Audio M4A", "160": "144p Video",
  "242": "240p WebM", "243": "360p WebM", "244": "480p WebM", "247": "720p WebM", "248": "1080p WebM",
  "249": "Audio WebM", "250": "Audio WebM", "251": "HQ Audio WebM",
  "271": "1440p WebM", "278": "144p WebM",
  "298": "720p60 MP4", "299": "1080p60 MP4", "302": "720p60 WebM", "303": "1080p60 WebM",
  "308": "1440p60 WebM", "313": "2160p (4K) WebM", "315": "2160p60 (4K) WebM",
  "394": "144p AV1", "395": "240p AV1", "396": "360p AV1", "397": "480p AV1",
  "398": "720p AV1", "399": "1080p AV1", "400": "1440p AV1", "401": "2160p (4K) AV1",
  "598": "144p WebM", "605": "360p HLS", "606": "480p HLS", "609": "720p HLS", "614": "1080p HLS", "616": "1080p Premium"
};

const seenByTab = new Map();       // tabId -> Map(url -> {size, label})
const tabMeta = new Map();         // tabId -> { url, title, thumb }
const reqHeadersCache = new Map(); // url -> { referer, origin, cookie }
let blockedCount = 0;

function extractHost(url) {
  try { return new URL(url).hostname.toLowerCase(); } catch (_) { return ""; }
}

function isBlockedHost(host) {
  if (!host) return false;
  for (let i = 0; i < BLOCKED_HOSTS.length; i++) {
    const b = BLOCKED_HOSTS[i];
    if (host === b || host.endsWith("." + b)) return true;
  }
  return false;
}

function safePost(payload) {
  try {
    if (port) {
      port.postMessage(payload);
      return;
    }
  } catch (_) {
    port = null;
  }
  try {
    browser.runtime.sendNativeMessage("day_shield", payload).catch(() => {});
  } catch (_) {}
  connectNativePort();
}

function normalizeStreamUrl(rawUrl) {
  try {
    const u = new URL(rawUrl);
    if (u.pathname.includes("/videoplayback")) {
      ["range", "rbuf", "rn", "alr", "ump", "srfvp"].forEach((k) => u.searchParams.delete(k));
      return u.toString();
    }
    return rawUrl;
  } catch (_) {
    return rawUrl;
  }
}

function isFileMime(ctype) {
  if (!ctype) return false;
  return (
    ctype === "application/pdf" ||
    ctype === "application/zip" ||
    ctype === "application/x-zip-compressed" ||
    ctype === "application/x-rar-compressed" ||
    ctype === "application/vnd.rar" ||
    ctype === "application/x-7z-compressed" ||
    ctype === "application/gzip" ||
    ctype === "application/x-gzip" ||
    ctype === "application/x-tar" ||
    ctype === "application/x-bzip2" ||
    ctype === "application/x-xz" ||
    ctype === "application/vnd.android.package-archive" ||
    ctype === "application/epub+zip" ||
    ctype === "application/x-mobipocket-ebook" ||
    ctype === "application/msword" ||
    ctype === "application/rtf" ||
    ctype === "application/x-bittorrent" ||
    ctype === "application/x-openvpn-profile" ||
    ctype === "application/x-wireguard-config" ||
    ctype.startsWith("application/vnd.ms-") ||
    ctype.startsWith("application/vnd.openxmlformats-") ||
    ctype.startsWith("application/vnd.oasis.opendocument.") ||
    ctype === "text/csv" ||
    ctype === "text/markdown"
  );
}

function classifyCategory(url, mime, explicitCategory) {
  if (explicitCategory) return explicitCategory;
  const m = (mime || "").toLowerCase();
  if (m.startsWith("image/") || IMAGE_EXT_RE.test(url)) return "image";
  if (m.startsWith("audio/") || /\.(mp3|m4a|aac|ogg|oga|opus|wav|flac)(\?|#|$)/i.test(url)) return "audio";
  if (PLAYLIST_RE.test(url) || m.includes("mpegurl") || m.includes("dash+xml") || m.startsWith("video/") || /\.(mp4|m4v|webm|mkv|mov|avi|flv|wmv|3gp)(\?|#|$)/i.test(url) || url.includes("/videoplayback")) return "video";
  return "file";
}

function isSegmentOrJunk(url, mime, sizeBytes, category) {
  const m = (mime || "").toLowerCase();
  if (m === "video/mp2t" || m === "audio/mp2t" || m === "video/iso.segment" || m === "audio/iso.segment") {
    return true;
  }
  if (category === "file") {
    // Only filter obviously broken empty files or CSS/JS bundles
    if (/\.(css|js|woff2?|ttf|ico)(\?|#|$)/i.test(url)) return true;
    return false;
  }
  if (category === "image") {
    if (/favicon|sprite|pixel|1x1/i.test(url)) return true;
    if (sizeBytes > 0 && sizeBytes < 20 * 1024 && !/\.svg(\?|#|$)/i.test(url)) return true;
    return false;
  }
  const isPlaylist = PLAYLIST_RE.test(url) || m.includes("mpegurl") || m.includes("dash+xml");
  if (!isPlaylist) {
    if (JUNK_EXT_RE.test(url)) return true;
    if (SEGMENT_PATH_RE.test(url) && !url.includes("/videoplayback")) return true;
    if (sizeBytes > 0 && sizeBytes < 150 * 1024 && !m.startsWith("audio/")) return true;
    if (sizeBytes > 0 && sizeBytes < 20 * 1024 && m.startsWith("audio/")) return true;
  }
  if (isPlaylist && sizeBytes > 0 && sizeBytes < 40) return true;
  return false;
}

function deriveStreamInfo(url, mime, sizeBytes, explicitLabel) {
  let label = explicitLabel || "";
  let size = Number(sizeBytes) || -1;
  let finalMime = mime || "";
  try {
    const u = new URL(url);
    if (u.pathname.includes("/videoplayback")) {
      const m = u.searchParams.get("mime") || "";
      const itag = u.searchParams.get("itag") || "";
      const clen = parseInt(u.searchParams.get("clen") || "-1", 10);
      if (m) finalMime = decodeURIComponent(m).split(";")[0].trim();
      if (clen > 0 && size <= 0) size = clen;
      if (!label && ITAG_LABELS[itag]) label = ITAG_LABELS[itag];
      if (!label) {
        if (finalMime.startsWith("audio/")) label = "Audio Stream";
        else if (finalMime.startsWith("video/")) label = "Video Stream";
      }
    } else if (/preview/i.test(u.pathname) && !label) {
      label = "Preview Clip";
    } else if (PLAYLIST_RE.test(url) && !label) {
      if (/master|playlist|index/i.test(u.pathname)) label = "HLS Master";
      else if (/\d{3,4}p/i.test(url)) {
        const q = url.match(/(\d{3,4}p)/i);
        label = q ? `${q[1]} HLS` : "HLS Stream";
      } else {
        label = url.toLowerCase().includes(".mpd") ? "DASH Stream" : "HLS Stream";
      }
    }
  } catch (_) {}
  return { mime: finalMime, size, label };
}

function reportMedia(rawUrl, mime, sizeBytes, sourcePage, title, explicitLabel, tabId, thumbUrl, explicitCategory) {
  if (!config.mediaGrabberEnabled || !rawUrl) return;
  if (!/^https?:\/\//i.test(rawUrl)) return;
  if (rawUrl.length > 16384) return;
  if (isBlockedHost(extractHost(rawUrl))) return;

  const url = normalizeStreamUrl(rawUrl);
  const info = deriveStreamInfo(url, mime, sizeBytes, explicitLabel);
  const category = classifyCategory(url, info.mime, explicitCategory);
  if (isSegmentOrJunk(url, info.mime, info.size, category)) return;

  const tid = typeof tabId === "number" && tabId >= 0 ? tabId : -1;
  let seen = seenByTab.get(tid);
  if (!seen) {
    seen = new Map();
    seenByTab.set(tid, seen);
  }
  const prev = seen.get(url);
  if (prev && (info.size <= prev.size || info.size < 0) && (!info.label || prev.label) && (!thumbUrl || prev.thumb)) {
    return;
  }
  if (seen.size > 400) seen.clear();
  seen.set(url, { size: info.size, label: info.label, thumb: thumbUrl || (prev && prev.thumb) || "" });

  const cached = reqHeadersCache.get(rawUrl) || reqHeadersCache.get(url) || {};
  const tMeta = tabMeta.get(tid) || {};
  const page = sourcePage || tMeta.url || cached.referer || "";
  const finalTitle = title || tMeta.title || "";
  const finalThumb = thumbUrl || (category === "image" ? url : tMeta.thumb || "");

  safePost({
    type: "media",
    url: url,
    mime: info.mime,
    size: info.size,
    page: page,
    title: finalTitle,
    label: info.label || (category === "file" ? "File" : category === "image" ? "Image" : ""),
    category: category,
    thumb: finalThumb,
    tabId: tid,
    referer: cached.referer || page,
    origin: cached.origin || "",
    cookie: cached.cookie || ""
  });
}

function handleNativeCommand(msg) {
  if (!msg || typeof msg !== "object") return;
  if (msg.type === "config") {
    config = {
      adBlockEnabled: Boolean(msg.adBlockEnabled),
      mediaGrabberEnabled: Boolean(msg.mediaGrabberEnabled),
      cookieBlockerEnabled: Boolean(msg.cookieBlockerEnabled)
    };
  } else if (msg.type === "clear_media") {
    seenByTab.clear();
  } else if (msg.type === "reset_stats") {
    blockedCount = 0;
  } else if (msg.type === "rescan") {
    // Clear dedup cache so Rescan ALWAYS re-emits fresh streams with updated headers/thumbnails!
    seenByTab.clear();
    const targetUrl = msg.pageUrl || "";
    browser.tabs.query({}).then((tabs) => {
      let sent = 0;
      for (const tab of tabs) {
        if (tab.id == null) continue;
        // Prefer matching URL if given, otherwise scan every open web tab
        if (targetUrl && tab.url && tab.url !== targetUrl && tabs.length > 1) continue;
        sent++;
        browser.tabs.sendMessage(tab.id, { type: "rescan_media" }).catch(() => {});
        // Also re-inject content.js in case page loaded before extension attached
        browser.tabs.executeScript(tab.id, { file: "content.js", allFrames: true, runAt: "document_idle" }).catch(() => {});
      }
      if (sent === 0) {
        for (const tab of tabs) {
          if (tab.id == null) continue;
          browser.tabs.sendMessage(tab.id, { type: "rescan_media" }).catch(() => {});
        }
      }
      safePost({ type: "rescan_ack", tabs: sent });
    }).catch(() => {});
  }
}

// Track main_frame navigations to keep per-tab media cleanly isolated
browser.tabs.onUpdated.addListener((tabId, changeInfo, tab) => {
  if (changeInfo.url) {
    const prev = tabMeta.get(tabId);
    if (!prev || prev.url !== changeInfo.url) {
      seenByTab.delete(tabId);
      tabMeta.set(tabId, { url: changeInfo.url, title: tab.title || "", thumb: "" });
    }
  } else if (changeInfo.title) {
    const prev = tabMeta.get(tabId) || { url: tab.url || "", title: "", thumb: "" };
    prev.title = changeInfo.title;
    tabMeta.set(tabId, prev);
  }
});

browser.tabs.onRemoved.addListener((tabId) => {
  seenByTab.delete(tabId);
  tabMeta.delete(tabId);
});

// Capture Referer/Origin/Cookie for media & XHR/tokenized CDN requests so protected streams download cleanly
browser.webRequest.onBeforeSendHeaders.addListener(
  (details) => {
    if (!config.mediaGrabberEnabled || !details.requestHeaders) return;
    const url = details.url || "";
    const dtype = details.type || "";
    const interesting =
      dtype === "media" || dtype === "xmlhttprequest" || dtype === "object" || dtype === "other" || dtype === "image" ||
      MEDIA_EXT_RE.test(url) || FILE_EXT_RE.test(url) || url.includes("/videoplayback") || PLAYLIST_RE.test(url);
    if (!interesting) return;
    let referer = "", origin = "", cookie = "";
    for (const h of details.requestHeaders) {
      const n = (h.name || "").toLowerCase();
      if (n === "referer") referer = h.value || "";
      else if (n === "origin") origin = h.value || "";
      else if (n === "cookie") cookie = h.value || "";
    }
    if (!referer && !origin && !cookie) return;
    if (reqHeadersCache.size > 400) reqHeadersCache.clear();
    const norm = normalizeStreamUrl(url);
    reqHeadersCache.set(url, { referer, origin, cookie });
    reqHeadersCache.set(norm, { referer, origin, cookie });
  },
  { urls: ["http://*/*", "https://*/*"] },
  ["requestHeaders"]
);

// Request-level ad/tracker blocking + instant URL stream capture
browser.webRequest.onBeforeRequest.addListener(
  (details) => {
    const url = details.url || "";
    const host = extractHost(url);

    if (config.adBlockEnabled && details.type !== "main_frame") {
      if (isBlockedHost(host) || (AD_PATH_RE.test(url) && details.type !== "document")) {
        blockedCount++;
        safePost({ type: "blocked", count: blockedCount, host: host });
        return { cancel: true };
      }
    }

    if (config.mediaGrabberEnabled) {
      if (url.includes("/videoplayback") || url.includes("googlevideo.com/")) {
        reportMedia(url, "", -1, details.originUrl || details.documentUrl || "", "", "", details.tabId, "", "video");
      } else if (PLAYLIST_RE.test(url) || MEDIA_EXT_RE.test(url)) {
        const m = url.match(MEDIA_EXT_RE);
        const ext = m ? m[1].toLowerCase() : "";
        const isAud = ["mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac"].includes(ext);
        const guessMime =
          ext === "m3u8" ? "application/vnd.apple.mpegurl" :
          ext === "mpd" ? "application/dash+xml" :
          isAud ? `audio/${ext}` :
          `video/${ext || "mp4"}`;
        reportMedia(url, guessMime, -1, details.originUrl || details.documentUrl || "", "", "", details.tabId, "", isAud ? "audio" : "video");
      } else if (FILE_EXT_RE.test(url) && details.type !== "stylesheet" && details.type !== "script" && details.type !== "font") {
        const fm = url.match(FILE_EXT_RE);
        const ext = fm ? fm[1].toUpperCase() : "FILE";
        reportMedia(url, "", -1, details.originUrl || details.documentUrl || "", "", `${ext} File`, details.tabId, "", "file");
      }
    }
    return {};
  },
  { urls: ["http://*/*", "https://*/*"] },
  ["blocking"]
);

// Header-level MIME, Content-Length & Content-Range sniffing
browser.webRequest.onHeadersReceived.addListener(
  (details) => {
    if (!config.mediaGrabberEnabled || !details.responseHeaders) return;
    let ctype = "";
    let clen = -1;
    let crangeTotal = -1;
    let isAttachment = false;
    for (const h of details.responseHeaders) {
      const n = (h.name || "").toLowerCase();
      const v = h.value || "";
      if (n === "content-type") ctype = v.split(";")[0].trim().toLowerCase();
      else if (n === "content-length") clen = parseInt(v, 10);
      else if (n === "content-range") {
        const slash = v.lastIndexOf("/");
        if (slash >= 0) crangeTotal = parseInt(v.slice(slash + 1), 10);
      } else if (n === "content-disposition" && v.toLowerCase().includes("attachment")) {
        isAttachment = true;
      }
    }
    const finalSize = crangeTotal > 0 ? crangeTotal : clen;
    const isStreamMime =
      ctype === "application/vnd.apple.mpegurl" ||
      ctype === "application/x-mpegurl" ||
      ctype === "application/dash+xml" ||
      ctype === "audio/opus" ||
      ctype === "video/x-flv" ||
      ctype === "video/quicktime" ||
      (ctype.startsWith("video/") && ctype !== "video/mp2t" && ctype !== "video/iso.segment") ||
      (ctype.startsWith("audio/") && ctype !== "audio/mp2t" && ctype !== "audio/iso.segment");

    const isFileMatch =
      isAttachment ||
      isFileMime(ctype) ||
      ((ctype === "application/octet-stream" || ctype === "binary/octet-stream") &&
        (crangeTotal > 100 * 1024 || FILE_EXT_RE.test(details.url || "") || MEDIA_EXT_RE.test(details.url || ""))) ||
      (FILE_EXT_RE.test(details.url || "") && ctype !== "text/html" && ctype !== "text/css" && ctype !== "application/javascript");

    const isImageMatch =
      ctype.startsWith("image/") &&
      ctype !== "image/x-icon" &&
      (finalSize >= 25 * 1024 || ctype === "image/svg+xml" || isAttachment);

    if (isStreamMime) {
      reportMedia(details.url, ctype, finalSize, details.originUrl || details.documentUrl || "", "", "", details.tabId, "", ctype.startsWith("audio/") ? "audio" : "video");
    } else if (isFileMatch) {
      reportMedia(details.url, ctype, finalSize, details.originUrl || details.documentUrl || "", "", isAttachment ? "Attachment" : "", details.tabId, "", "file");
    } else if (isImageMatch) {
      reportMedia(details.url, ctype, finalSize, details.originUrl || details.documentUrl || "", "", "Image", details.tabId, details.url, "image");
    }
  },
  { urls: ["http://*/*", "https://*/*"] },
  ["responseHeaders"]
);

browser.runtime.onMessage.addListener((msg, sender) => {
  if (!msg || typeof msg !== "object") return;
  if (msg.type === "get_config") return Promise.resolve(config);

  const tid = (sender && sender.tab && typeof sender.tab.id === "number") ? sender.tab.id : -1;
  if (msg.type === "page_meta") {
    const prev = tabMeta.get(tid) || { url: "", title: "", thumb: "" };
    if (msg.page) prev.url = msg.page;
    if (msg.title) prev.title = msg.title;
    if (msg.thumb) prev.thumb = msg.thumb;
    tabMeta.set(tid, prev);
    // Notify Kotlin so existing grabbed items on this page get enriched with thumbnail too!
    if (msg.thumb && msg.page) {
      safePost({ type: "page_thumb", page: msg.page, title: msg.title || "", thumb: msg.thumb });
    }
    return;
  }
  if (msg.type === "blob_meta" && msg.url) {
    safePost({
      type: "blob_meta",
      url: msg.url,
      name: msg.name || ""
    });
    return;
  }
  if (msg.type === "blob_download" && msg.dataUrl) {
    safePost({
      type: "blob_download",
      url: msg.url || "",
      name: msg.name || "",
      mime: msg.mime || "",
      dataUrl: msg.dataUrl
    });
    return;
  }
  if (msg.type === "dom_media") {
    reportMedia(
      msg.url,
      msg.mime || "",
      msg.size || -1,
      msg.page || (sender && sender.tab && sender.tab.url) || "",
      msg.title || "",
      msg.label || "",
      tid,
      msg.thumb || "",
      msg.category || ""
    );
  }
});
