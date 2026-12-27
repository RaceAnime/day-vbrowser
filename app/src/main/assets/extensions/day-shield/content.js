// Day Shield content script v1.5.0: cookie hider + thumbnails + blob/data download bridge + video/file/image scanner
(function () {
  if (window.__dayShieldLoaded__) {
    // Allow re-injection from Rescan to trigger a fresh scan immediately
    if (typeof window.__dayShieldRescan__ === "function") window.__dayShieldRescan__();
    return;
  }
  window.__dayShieldLoaded__ = true;

  const COOKIE_CSS = `
    #onetrust-consent-sdk, .onetrust-pc-dark-filter,
    #CybotCookiebotDialog, #CybotCookiebotDialogBodyUnderlay,
    .qc-cmp2-container, #usercentrics-root,
    .cc-window, .cc-banner, .cookie-consent, .cookie-banner,
    #cookie-notice, #cookie-law-info-bar, #cookiebanner,
    .gdpr-banner, .cmp-container, [id*="sp_message_container_"] {
      display: none !important;
      visibility: hidden !important;
      pointer-events: none !important;
    }
  `;

  const sentUrls = new Set();

  function injectCookieHider() {
    try {
      if (document.getElementById("__day_shield_css__")) return;
      const style = document.createElement("style");
      style.id = "__day_shield_css__";
      style.textContent = COOKIE_CSS;
      (document.head || document.documentElement).appendChild(style);
    } catch (_) {}
  }

  function cleanTitle() {
    return (document.title || "").replace(/\s*-\s*YouTube$/i, "").trim();
  }

  function findPageThumbnail() {
    try {
      // 1. OpenGraph / Twitter / link image_src
      const meta = document.querySelector(
        'meta[property="og:image:secure_url"], meta[property="og:image"], meta[name="twitter:image"], meta[name="twitter:image:src"], link[rel="image_src"]'
      );
      const fromMeta = meta && (meta.getAttribute("content") || meta.getAttribute("href"));
      if (fromMeta && /^https?:\/\//i.test(fromMeta)) return fromMeta;

      // 2. <video poster="...">
      const vid = document.querySelector("video[poster]");
      if (vid) {
        const p = vid.getAttribute("poster");
        if (p) return new URL(p, location.href).href;
      }

      // 3. JSON-LD thumbnailUrl
      const lds = document.querySelectorAll('script[type="application/ld+json"]');
      for (const sc of lds) {
        const m = (sc.textContent || "").match(/"thumbnailUrl"\s*:\s*(?:\[\s*)?"(https?:[^"]+)"/);
        if (m && m[1]) return m[1].replace(/\\\//g, "/");
      }
    } catch (_) {}
    return "";
  }

  function sendPageMeta() {
    try {
      const thumb = findPageThumbnail();
      browser.runtime.sendMessage({
        type: "page_meta",
        page: location.href,
        title: cleanTitle(),
        thumb: thumb
      }).catch(() => {});
      return thumb;
    } catch (_) {
      return "";
    }
  }

  function emitMedia(rawUrl, mime, label, size, thumbOverride, categoryOverride) {
    if (!rawUrl || typeof rawUrl !== "string") return;
    const url = rawUrl.trim();
    if (!/^https?:\/\//i.test(url)) return;
    if (sentUrls.has(url)) return;
    if (sentUrls.size > 600) sentUrls.clear();
    sentUrls.add(url);
    try {
      browser.runtime.sendMessage({
        type: "dom_media",
        url: url,
        mime: mime || "",
        label: label || "",
        size: Number(size) || -1,
        category: categoryOverride || "",
        page: location.href,
        title: cleanTitle(),
        thumb: thumbOverride || (categoryOverride === "image" ? url : findPageThumbnail())
      }).catch(() => {});
    } catch (_) {}
  }

  const FILE_EXT_RE = /\.(pdf|docx?|xlsx?|pptx?|csv|tsv|txt|md|rtf|odt|ods|odp|epub|mobi|azw3?|zip|rar|7z|tar|gz|tgz|bz2|xz|apk|xapk|apks|aab|exe|msi|dmg|pkg|deb|rpm|iso|img|torrent|ovpn|conf|cfg|ini|json|xml|yaml|yml|sql|db)(\?|#|$)/i;
  const IMAGE_EXT_RE = /\.(jpe?g|png|webp|gif|svg|avif|bmp|tiff?|heic)(\?|#|$)/i;

  function fileLabelFromUrl(u, downloadAttr, text) {
    const extM = (downloadAttr || u.split("?")[0].split("#")[0]).match(/\.([A-Za-z0-9]{2,5})$/);
    const ext = extM ? extM[1].toUpperCase() : "";
    if (downloadAttr) return ext ? `${ext} File (${downloadAttr.slice(0, 22)})` : downloadAttr.slice(0, 26);
    if (ext) return `${ext} File`;
    const cleanTxt = (text || "").trim().replace(/\s+/g, " ").slice(0, 24);
    return cleanTxt || "Download File";
  }

  function scanFileLinksAndImages() {
    // 1. Scan <a href> pointing to downloadable files OR carrying [download]
    const anchors = document.querySelectorAll("a[href]");
    let fileCount = 0;
    for (const a of anchors) {
      if (fileCount >= 80) break;
      const rawHref = a.getAttribute("href") || "";
      if (!rawHref || rawHref.startsWith("#") || rawHref.startsWith("javascript:") || rawHref.startsWith("mailto:")) continue;
      let abs = "";
      try { abs = new URL(rawHref, location.href).href; } catch (_) { continue; }
      if (!/^https?:\/\//i.test(abs)) continue;
      const hasDl = a.hasAttribute("download");
      if (hasDl || FILE_EXT_RE.test(abs)) {
        fileCount++;
        const dlName = a.getAttribute("download") || "";
        const lbl = fileLabelFromUrl(abs, dlName, a.textContent || "");
        emitMedia(abs, "", lbl, -1, "", "file");
      }
    }

    // 2. Scan notable <img> elements (skip tiny tracking pixels / UI icons)
    const imgs = document.querySelectorAll("img[src], img[data-src]");
    let imgCount = 0;
    for (const img of imgs) {
      if (imgCount >= 40) break;
      const rawSrc = img.currentSrc || img.getAttribute("data-src") || img.getAttribute("src") || "";
      if (!rawSrc || rawSrc.startsWith("data:")) continue;
      let abs = "";
      try { abs = new URL(rawSrc, location.href).href; } catch (_) { continue; }
      if (!/^https?:\/\//i.test(abs)) continue;
      const w = img.naturalWidth || img.width || 0;
      const h = img.naturalHeight || img.height || 0;
      if ((w > 0 && w < 140) || (h > 0 && h < 140)) continue;
      if (w === 0 && h === 0 && !IMAGE_EXT_RE.test(abs)) continue;
      if (/favicon|sprite|emoji|pixel|tracking|analytics|1x1/i.test(abs)) continue;
      imgCount++;
      const dim = (w > 0 && h > 0) ? `${w}×${h} Image` : "Image";
      emitMedia(abs, "image/*", dim, -1, abs, "image");
    }
  }

  function unescapeJsonUrl(s) {
    return s
      .replace(/\\\//g, "/")
      .replace(/\\u0026/gi, "&")
      .replace(/\\u003d/gi, "=")
      .replace(/\\u002f/gi, "/")
      .replace(/&amp;/g, "&");
  }

  const sentBlobs = new Set();

  function sendBlobOrDataFromIsolated(href, dlName) {
    try {
      if (!href || typeof href !== "string") return;
      if (sentBlobs.has(href)) return;
      if (sentBlobs.size > 100) sentBlobs.clear();
      sentBlobs.add(href);

      // Send filename hint synchronously FIRST so GeckoView onExternalResponse gets exact filename!
      browser.runtime.sendMessage({
        type: "blob_meta",
        url: href,
        name: dlName || ""
      }).catch(() => {});

      if (href.startsWith("data:")) {
        if (href.length > 28 * 1024 * 1024) return;
        browser.runtime.sendMessage({
          type: "blob_download",
          url: href,
          name: dlName || "",
          mime: "",
          dataUrl: href
        }).catch(() => {});
        return;
      }

      if (href.startsWith("blob:")) {
        fetch(href)
          .then((r) => r.blob())
          .then((b) => {
            if (!b || b.size === 0 || b.size > 20 * 1024 * 1024) return;
            const fr = new FileReader();
            fr.onloadend = () => {
              if (typeof fr.result === "string") {
                browser.runtime.sendMessage({
                  type: "blob_download",
                  url: href,
                  name: dlName || "",
                  mime: b.type || "",
                  dataUrl: fr.result
                }).catch(() => {});
              }
            };
            fr.readAsDataURL(b);
          })
          .catch(() => {});
      }
    } catch (_) {}
  }

  // CSP-proof blob/data download interceptor (works even on strict CSP sites like Proton VPN!)
  function installCspProofBlobHook() {
    document.addEventListener("click", (ev) => {
      try {
        const a = ev.target && ev.target.closest ? ev.target.closest("a[href]") : null;
        if (!a) return;
        const href = a.getAttribute("href") || a.href || "";
        const dl = a.getAttribute("download") || a.download || "";
        if (href.startsWith("blob:") || (href.startsWith("data:") && dl)) {
          sendBlobOrDataFromIsolated(href, dl);
        }
      } catch (_) {}
    }, true);

    try {
      const wObj = window.wrappedJSObject;
      if (wObj && wObj.HTMLAnchorElement && wObj.HTMLAnchorElement.prototype && typeof exportFunction === "function") {
        if (!wObj.__dsAnchorHooked) {
          wObj.__dsAnchorHooked = true;
          const origClick = wObj.HTMLAnchorElement.prototype.click;
          wObj.HTMLAnchorElement.prototype.click = exportFunction(function () {
            try {
              const href = String(this.getAttribute("href") || this.href || "");
              const dl = String(this.getAttribute("download") || this.download || "");
              if (href.startsWith("blob:") || (href.startsWith("data:") && dl)) {
                sendBlobOrDataFromIsolated(href, dl);
              }
            } catch (_) {}
            return origClick.call(this);
          }, wObj);
        }
        // Delay revokeObjectURL by 5s so blob stays alive while Kotlin/GeckoView saves it
        if (wObj.URL && typeof wObj.URL.revokeObjectURL === "function" && !wObj.__dsRevokeHooked) {
          wObj.__dsRevokeHooked = true;
          const origRevoke = wObj.URL.revokeObjectURL;
          wObj.URL.revokeObjectURL = exportFunction(function (u) {
            try {
              const s = String(u || "");
              setTimeout(() => {
                try { origRevoke.call(wObj.URL, s); } catch (_) {}
              }, 5000);
              return;
            } catch (_) {}
            return origRevoke.call(wObj.URL, u);
          }, wObj);
        }
      }
    } catch (_) {}
  }

  installCspProofBlobHook();

  // Inject lightweight page-context fetch/XHR/blob-download hook to catch dynamic SPA playlists & blob: downloads!
  function injectNetworkHook() {
    try {
      if (document.getElementById("__day_shield_hook__")) return;
      const sc = document.createElement("script");
      sc.id = "__day_shield_hook__";
      sc.textContent = `(function(){
        if(window.__dsHooked) return; window.__dsHooked = true;
        var re = /\\.(m3u8|mpd|mp4|m4v|webm|mkv|mov|avi|flv|wmv|3gp|mp3|m4a|aac|ogg|oga|opus|wav|flac)(\\?|#|$)|\\/videoplayback/i;
        function post(u){
          if(typeof u === 'string' && re.test(u)){
            try{ window.postMessage({__dsMedia: u}, '*'); }catch(e){}
          }
        }
        function handleBlobOrData(href, name){
          try{
            if(!href || typeof href !== 'string') return false;
            if(href.indexOf('data:') === 0){
              if(href.length > 28 * 1024 * 1024) return false;
              window.postMessage({__dsBlobDownload: {name: name || '', mime: '', dataUrl: href}}, '*');
              return true;
            }
            if(href.indexOf('blob:') === 0){
              fetch(href).then(function(r){ return r.blob(); }).then(function(b){
                if(!b || b.size > 20 * 1024 * 1024) return;
                var fr = new FileReader();
                fr.onloadend = function(){
                  if(typeof fr.result === 'string'){
                    window.postMessage({__dsBlobDownload: {name: name || '', mime: b.type || '', dataUrl: fr.result}}, '*');
                  }
                };
                fr.readAsDataURL(b);
              }).catch(function(){});
              return true;
            }
          }catch(e){}
          return false;
        }
        var origFetch = window.fetch;
        if(origFetch){
          window.fetch = function(input){
            try{ post(typeof input === 'string' ? input : (input && input.url)); }catch(e){}
            return origFetch.apply(this, arguments);
          };
        }
        var origOpen = XMLHttpRequest.prototype.open;
        XMLHttpRequest.prototype.open = function(m, u){
          try{ post(typeof u === 'string' ? u : (u && u.toString())); }catch(e){}
          return origOpen.apply(this, arguments);
        };
        var origAnchorClick = HTMLAnchorElement.prototype.click;
        HTMLAnchorElement.prototype.click = function(){
          try{
            var href = this.getAttribute('href') || this.href || '';
            var dl = this.getAttribute('download') || this.download || '';
            if(href.indexOf('blob:') === 0 || (href.indexOf('data:') === 0 && dl)){
              handleBlobOrData(href, dl);
            }
          }catch(e){}
          return origAnchorClick.apply(this, arguments);
        };
        document.addEventListener('click', function(ev){
          try{
            var a = ev.target && ev.target.closest ? ev.target.closest('a[href]') : null;
            if(!a) return;
            var href = a.getAttribute('href') || a.href || '';
            var dl = a.getAttribute('download') || a.download || '';
            if(href.indexOf('blob:') === 0 || (href.indexOf('data:') === 0 && dl)){
              handleBlobOrData(href, dl);
            }
          }catch(e){}
        }, true);
        // Hook Hls.js / JWPlayer / Video.js dynamic sources when exposed
        var origAttachMedia = window.Hls && window.Hls.prototype && window.Hls.prototype.loadSource;
        if(origAttachMedia){
          window.Hls.prototype.loadSource = function(src){
            try{ post(src); }catch(e){}
            return origAttachMedia.apply(this, arguments);
          };
        }
      })();`;
      (document.head || document.documentElement).appendChild(sc);
      sc.remove();
    } catch (_) {}
  }

  window.addEventListener("message", (ev) => {
    try {
      if (ev && ev.data && typeof ev.data.__dsMedia === "string") {
        emitMedia(ev.data.__dsMedia, "", "", -1, "");
      } else if (ev && ev.data && ev.data.__dsBlobDownload && ev.data.__dsBlobDownload.dataUrl) {
        const bd = ev.data.__dsBlobDownload;
        browser.runtime.sendMessage({
          type: "blob_download",
          url: bd.url || "",
          name: bd.name || "",
          mime: bd.mime || "",
          dataUrl: bd.dataUrl
        }).catch(() => {});
      }
    } catch (_) {}
  });

  function scanMediaTags() {
    const els = document.querySelectorAll("video, audio, video source, audio source");
    for (const el of els) {
      const poster = el.getAttribute("poster") || "";
      const absPoster = poster ? (function () { try { return new URL(poster, location.href).href; } catch (_) { return ""; } })() : "";
      const attrs = [
        el.currentSrc, el.getAttribute("src"), el.getAttribute("data-src"),
        el.getAttribute("data-video-url"), el.getAttribute("data-mp4"), el.getAttribute("data-hls"),
        el.getAttribute("data-file"), el.getAttribute("data-stream")
      ];
      for (const a of attrs) {
        if (a && /^https?:\/\//i.test(a)) {
          emitMedia(a, el.getAttribute("type") || (el.tagName.toLowerCase().includes("audio") ? "audio/*" : "video/*"), "", -1, absPoster);
        }
      }
    }
    // Check embedded player iframes for direct stream URL hints in query params
    const iframes = document.querySelectorAll("iframe[src]");
    for (const fr of iframes) {
      const s = fr.getAttribute("src") || "";
      if (!s) continue;
      if (/\.(m3u8|mpd|mp4|webm|mp3)(\?|#|$)/i.test(s)) {
        try { emitMedia(new URL(s, location.href).href, "", "Embed Video", -1, ""); } catch (_) {}
      } else {
        try {
          const u = new URL(s, location.href);
          for (const key of ["url", "src", "file", "source", "stream", "video"]) {
            const val = u.searchParams.get(key);
            if (val && /^https?:\/\//i.test(val) && /\.(m3u8|mpd|mp4|webm|mp3)/i.test(val)) {
              emitMedia(val, "", "Embed Stream", -1, "");
            }
          }
        } catch (_) {}
      }
    }
  }

  function scanMetaAndLdJson() {
    const metas = document.querySelectorAll(
      'meta[property="og:video"], meta[property="og:video:url"], meta[property="og:video:secure_url"], meta[name="twitter:player:stream"]'
    );
    for (const m of metas) {
      const c = m.getAttribute("content");
      if (c && /^https?:\/\//i.test(c)) emitMedia(c, "video/mp4", "Meta Video", -1, "");
    }
    const ldScripts = document.querySelectorAll('script[type="application/ld+json"]');
    for (const sc of ldScripts) {
      const txt = sc.textContent || "";
      if (!txt) continue;
      const matches = txt.match(/"contentUrl"\s*:\s*"([^"]+)"/g) || [];
      for (const hit of matches) {
        const u = unescapeJsonUrl(hit.replace(/"contentUrl"\s*:\s*"/, "").replace(/"$/, ""));
        emitMedia(u, "", "Page Video", -1, "");
      }
    }
  }

  function scanScripts() {
    const STREAM_RE = /https?:\\?\/\\?\/[^\s"'<>\\)]+?\.(?:m3u8|mpd|mp4|m4v|webm|mkv|mov|avi|flv|wmv|3gp|mp3|m4a|opus|oga)(?:\?[^\s"'<>\\)]*)?/gi;
    const scripts = document.querySelectorAll("script:not([src])");
    for (const sc of scripts) {
      const txt = sc.textContent || "";
      if (txt.length < 20 || txt.length > 2000000) continue;

      if (txt.includes("streamingData") && txt.includes('"formats"')) {
        try {
          const idx = txt.indexOf("ytInitialPlayerResponse");
          const jsonStart = idx >= 0 ? txt.indexOf("{", idx) : -1;
          if (jsonStart >= 0) {
            const sub = txt.slice(jsonStart);
            const fmtUrlRe = /"url"\s*:\s*"(https:[^"]+videoplayback[^"]+)"[^}]{0,350}/g;
            let fm;
            while ((fm = fmtUrlRe.exec(sub)) !== null) {
              const rawU = unescapeJsonUrl(fm[1]);
              const chunk = fm[0];
              const qm = chunk.match(/"qualityLabel"\s*:\s*"([^"]+)"/);
              const mm = chunk.match(/"mimeType"\s*:\s*"([^";]+)/);
              const cm = chunk.match(/"contentLength"\s*:\s*"(\d+)"/);
              const mime = mm ? unescapeJsonUrl(mm[1]) : "";
              const label = qm ? `${qm[1]} ${mime.includes("audio") ? "Audio" : mime.includes("webm") ? "WebM" : "MP4"}` : (mime.includes("audio") ? "Audio" : "Video");
              emitMedia(rawU, mime, label, cm ? parseInt(cm[1], 10) : -1, "");
            }
          }
        } catch (_) {}
      }

      const normalized = unescapeJsonUrl(txt);
      let m, count = 0;
      STREAM_RE.lastIndex = 0;
      while ((m = STREAM_RE.exec(normalized)) !== null && count < 40) {
        count++;
        const hit = m[0].replace(/[),.;]+$/, "");
        if (!/doubleclick|googlesyndication|adserver|analytics/i.test(hit)) {
          emitMedia(hit, "", "", -1, "");
        }
      }
    }
  }

  function scanPerformanceEntries() {
    try {
      const entries = performance.getEntriesByType("resource") || [];
      for (const e of entries) {
        const u = e.name || "";
        if (/\.(m3u8|mpd|mp4|m4v|webm|mkv|mov|avi|flv|wmv|3gp|mp3|m4a|ogg|oga|opus|wav|flac)(\?|#|$)/i.test(u) || u.includes("/videoplayback")) {
          emitMedia(u, "", "", e.transferSize > 0 ? e.transferSize : -1, "");
        }
      }
    } catch (_) {}
  }

  function runFullScan() {
    sendPageMeta();
    try { scanMediaTags(); } catch (_) {}
    try { scanMetaAndLdJson(); } catch (_) {}
    try { scanScripts(); } catch (_) {}
    try { scanPerformanceEntries(); } catch (_) {}
    try { scanFileLinksAndImages(); } catch (_) {}
  }

  window.__dayShieldRescan__ = () => {
    sentUrls.clear();
    runFullScan();
  };

  let enabled = true;
  let lastHref = location.href;

  try {
    browser.runtime.sendMessage({ type: "get_config" }).then((cfg) => {
      if (cfg && cfg.cookieBlockerEnabled) injectCookieHider();
      if (cfg && cfg.mediaGrabberEnabled === false) { enabled = false; return; }
      injectNetworkHook();
      runFullScan();
      setTimeout(runFullScan, 1000);
      setTimeout(runFullScan, 3000);
      const obs = new MutationObserver(() => {
        if (!enabled) return;
        if (location.href !== lastHref) {
          lastHref = location.href;
          sentUrls.clear();
          setTimeout(runFullScan, 700);
        } else {
          scanMediaTags();
        }
      });
      obs.observe(document.documentElement || document, { childList: true, subtree: true });
    }).catch(() => {
      injectNetworkHook();
      runFullScan();
    });
  } catch (_) {}

  document.addEventListener("DOMContentLoaded", () => { if (enabled) runFullScan(); }, { passive: true });
  window.addEventListener("load", () => { if (enabled) runFullScan(); }, { passive: true });

  try {
    browser.runtime.onMessage.addListener((msg) => {
      if (msg && msg.type === "rescan_media") {
        window.__dayShieldRescan__();
      }
    });
  } catch (_) {}
})();
