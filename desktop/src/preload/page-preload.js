'use strict';

const { ipcRenderer } = require('electron');

// Only run on HTTP(S) pages
if (location.protocol === 'http:' || location.protocol === 'https:') {
  let pageCfg = {
    adBlockEnabled: true,
    cookieBlockerEnabled: true,
    mediaGrabberEnabled: true,
    promptSavePasswords: true,
    autoFillPasswords: true,
    fingerprintProtection: 'standard',
    mouseGesturesEnabled: true
  };

  ipcRenderer.invoke('page:getConfig').then((cfg) => {
    if (cfg) pageCfg = { ...pageCfg, ...cfg };
    applyProtections();
  }).catch(() => {});

  function applyProtections() {
    // 1. Cosmetic ad hiding & cookie banner suppression (ported from day-shield content.js)
    if (pageCfg.adBlockEnabled || pageCfg.cookieBlockerEnabled) {
      const injectCss = () => {
        if (document.getElementById('__day_shield_css__')) return;
        const style = document.createElement('style');
        style.id = '__day_shield_css__';
        let css = '';
        if (pageCfg.adBlockEnabled) {
          css += `
            ins.adsbygoogle, [id^="google_ads_"], [id^="div-gpt-ad"], .adsbygoogle,
            .ad-banner, .ad-slot, .ad-wrapper, .sponsored-content, .taboola-widget,
            .outbrain-widget, [data-ad-slot], [aria-label="advertisement"] {
              display: none !important;
              visibility: hidden !important;
              height: 0 !important;
            }
          `;
        }
        if (pageCfg.cookieBlockerEnabled) {
          css += `
            #onetrust-consent-sdk, #CybotCookiebotDialog, .cc-window, .cookie-banner,
            .cookie-consent, #cookie-notice, .qc-cmp2-container, [id*="cookie-consent"],
            [class*="cookie-banner"], .evidon-banner, .didomi-popup-backdrop {
              display: none !important;
              opacity: 0 !important;
              pointer-events: none !important;
            }
          `;
        }
        style.textContent = css;
        (document.head || document.documentElement)?.appendChild(style);
      };
      if (document.documentElement) injectCss();
      else document.addEventListener('DOMContentLoaded', injectCss, { once: true });
    }

    // 2. Auto-detect <video> / <audio> streams for Media Grabber
    if (pageCfg.mediaGrabberEnabled) {
      const reported = new Set();
      const scanMedia = () => {
        document.querySelectorAll('video, audio').forEach((el) => {
          const srcs = [el.currentSrc, el.src];
          el.querySelectorAll('source').forEach((s) => srcs.push(s.src));
          srcs.forEach((src) => {
            if (src && /^https?:/i.test(src) && !reported.has(src)) {
              reported.add(src);
              ipcRenderer.send('page:mediaFound', {
                url: src,
                category: el.tagName === 'AUDIO' ? 'audio' : 'video',
                pageUrl: location.href,
                pageTitle: document.title
              });
            }
          });
        });
      };
      setTimeout(scanMedia, 1500);
      setInterval(scanMedia, 4500);
    }

    // 3. Password capture on form submit (only sends when user actually submits a password!)
    if (pageCfg.promptSavePasswords) {
      document.addEventListener('submit', (ev) => {
        try {
          const form = ev.target;
          if (!form || !form.querySelector) return;
          const pwInput = form.querySelector('input[type="password"]');
          if (!pwInput || !pwInput.value) return;
          const userInput = form.querySelector('input[type="email"], input[name*="user" i], input[name*="email" i], input[name*="login" i], input[type="text"]');
          ipcRenderer.send('page:credentialSubmitted', {
            url: location.href,
            title: document.title || location.hostname,
            username: userInput ? userInput.value.trim() : '',
            password: pwInput.value
          });
        } catch (_) {}
      }, true);
    }

    // 4. Vivaldi-style mouse gestures (right-drag Left=Back, Right=Forward, Up=Reload, Down=New Tab, Down+Right=Close Tab)
    if (pageCfg.mouseGesturesEnabled) {
      let gActive = false;
      let startX = 0;
      let startY = 0;
      let suppressCtx = false;
      document.addEventListener('mousedown', (e) => {
        if (e.button === 2) {
          gActive = true;
          suppressCtx = false;
          startX = e.screenX;
          startY = e.screenY;
        }
      }, true);
      document.addEventListener('mouseup', (e) => {
        if (!gActive || e.button !== 2) return;
        gActive = false;
        const dx = e.screenX - startX;
        const dy = e.screenY - startY;
        if (Math.hypot(dx, dy) < 55) return;
        suppressCtx = true;
        if (Math.abs(dx) > Math.abs(dy)) {
          ipcRenderer.send('page:gesture', dx < 0 ? 'back' : 'forward');
        } else {
          ipcRenderer.send('page:gesture', dy < 0 ? 'reload' : 'newtab');
        }
      }, true);
      document.addEventListener('contextmenu', (e) => {
        if (suppressCtx) {
          e.preventDefault();
          suppressCtx = false;
        }
      }, true);
    }
  }

  // Receive secure autofill payload from main process when user clicks Autofill
  ipcRenderer.on('page:autofill', (_e, { username, password }) => {
    try {
      const pwInput = document.querySelector('input[type="password"]');
      const userInput = document.querySelector('input[type="email"], input[name*="user" i], input[name*="email" i], input[name*="login" i], input[type="text"]');
      const setNativeValue = (el, val) => {
        if (!el) return;
        const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value')?.set;
        if (setter) setter.call(el, val);
        else el.value = val;
        el.dispatchEvent(new Event('input', { bubbles: true }));
        el.dispatchEvent(new Event('change', { bubbles: true }));
      };
      if (userInput && username) setNativeValue(userInput, username);
      if (pwInput && password) setNativeValue(pwInput, password);
    } catch (_) {}
  });
}
