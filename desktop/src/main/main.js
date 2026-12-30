'use strict';

const fs = require('fs');
const path = require('path');
const https = require('https');
const {
  app,
  BrowserWindow,
  WebContentsView,
  ipcMain,
  dialog,
  shell,
  Menu,
  clipboard,
  session,
  safeStorage
} = require('electron');

const {
  APP_VERSION,
  APP_NAME,
  GITHUB_REPO,
  SEARCH_ENGINES,
  DOH_PROVIDERS,
  THEMES,
  POPULAR_ADDONS,
  INTERNAL_PAGES
} = require('./constants');
const { BrowserStore, uid } = require('./store');
const { PasswordManager, generatePassword } = require('./password-manager');
const { ShieldEngine, extractHostname } = require('./shield-engine');
const { VpnEngine, generateWireGuardTemplate } = require('./vpn-engine');
const { SyncEngine, generateSyncPasskey } = require('./sync-engine');
const { DownloadEngine } = require('./download-engine');
const { MediaGrabber } = require('./media-grabber');
const { FfmpegStudio, PrivateVault, LanShareServer, extractArchiveSafe } = require('./power-tools');
const { exportBookmarksHtml, importBookmarksHtml, findDuplicateBookmarks } = require('./bookmark-io');

const ASSETS_DIR = path.join(__dirname, '..', '..', 'assets');
const UI_PRELOAD = path.join(__dirname, '..', 'preload', 'ui-preload.js');
const PAGE_PRELOAD = path.join(__dirname, '..', 'preload', 'page-preload.js');
const RENDERER_INDEX = path.join(__dirname, '..', 'renderer', 'index.html');

// Single-instance lock for dependability (like Chrome/Brave)
const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
  process.exit(0);
}

let store;
let passwordManager;
let shield;
let vpn;
let syncEngine;
let downloader;
let grabber;
let ffmpegStudio;
let vault;
let lanShare;

let mainWindow = null;
let mainViewportBounds = { x: 0, y: 120, width: 1280, height: 680 };
let overlayActive = false;
let activeTabId = null;
let splitPair = { leftId: null, rightId: null };
let activeWorkspaceId = 'ws-default';
let tabs = []; // { id, title, url, favicon, isLoading, canGoBack, canGoForward, isPrivate, pinned, muted, group, workspaceId, hibernated, securityState, warning, lastActiveAt }
let closedTabs = [];
const views = new Map(); // tabId -> WebContentsView
const bypassedWarnings = new Set(); // `${tabId}:${host}`
const pendingSavePrompts = new Map();
const loadedExtensions = new Map();

function broadcast(channel, payload) {
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send(channel, payload);
  }
}

function getTabPublic(t) {
  return {
    ...t,
    blockedCount: shield ? shield.getTabBlockCount(t.id) : 0,
    grabbedCount: grabber ? grabber.listForTab(t.id).length : 0,
    savedLoginsCount: (!t.isPrivate && passwordManager && /^https?:/i.test(t.url))
      ? passwordManager.findForUrl(t.url).length
      : 0
  };
}

function emitTabsState() {
  broadcast('tabs:state', {
    tabs: tabs.map(getTabPublic),
    activeTabId,
    splitPair,
    activeWorkspaceId,
    closedCount: closedTabs.length
  });
  persistSessionSoon();
}

let sessionTimer = null;
function persistSessionSoon() {
  clearTimeout(sessionTimer);
  sessionTimer = setTimeout(() => {
    try {
      store.saveSession({
        activeWorkspaceId,
        activeTabId,
        tabs: tabs.filter((t) => !t.isPrivate).map((t) => ({
          id: t.id, title: t.title, url: t.url, pinned: t.pinned,
          group: t.group || null, workspaceId: t.workspaceId || 'ws-default'
        })),
        closedTabs: closedTabs.slice(0, 25)
      });
    } catch (_) {}
  }, 500);
}

function resolveInputToUrl(rawInput) {
  const input = String(rawInput || '').trim();
  if (!input) return 'day://newtab';
  if (INTERNAL_PAGES.has(input)) return input;
  if (/^(https?|file|about):\/\//i.test(input)) return input;
  // Vivaldi-style search engine nickname prefix (e.g., "g rust async", "yt lofi", "d privacy")
  const nick = input.match(/^([a-z]{1,2})\s+(.+)$/i);
  if (nick) {
    const match = Object.values(SEARCH_ENGINES).find((e) => e.shortcut === nick[1].toLowerCase());
    if (match) return match.url.replace('%s', encodeURIComponent(nick[2]));
  }
  const looksLikeHost = !input.includes(' ') && (input.includes('.') || input === 'localhost' || /^localhost:\d+/.test(input));
  if (looksLikeHost) {
    if (/^(localhost|127\.0\.0\.1|192\.168\.|10\.)/.test(input)) return `http://${input}`;
    return `https://${input}`;
  }
  const engine = SEARCH_ENGINES[store.getSettings().searchEngine] || SEARCH_ENGINES.duckduckgo;
  return engine.url.replace('%s', encodeURIComponent(input));
}

function applyNetworkSecurity(targetSession) {
  const s = store.getSettings();

  // DNS-over-HTTPS
  try {
    const customDoh = (s.customDohUrl || '').trim();
    const provider = DOH_PROVIDERS[s.dohProvider] || DOH_PROVIDERS.cloudflare;
    if (customDoh) {
      app.configureHostResolver({ secureDnsMode: 'secure', secureDnsServers: [customDoh] });
    } else if (provider.mode === 'secure' && provider.uri) {
      app.configureHostResolver({ secureDnsMode: 'secure', secureDnsServers: [provider.uri] });
    } else {
      app.configureHostResolver({ secureDnsMode: 'off', secureDnsServers: [] });
    }
  } catch (_) {}

  // Proxy / Kill Switch
  if (s.proxyEnabled && s.proxyHost && s.proxyPort) {
    const scheme = s.proxyType === 'http' ? 'http' : 'socks5';
    targetSession.setProxy({
      proxyRules: `${scheme}://${s.proxyHost}:${s.proxyPort}`,
      proxyBypassRules: 'localhost,127.0.0.1'
    }).catch(() => {});
  } else if (s.vpnKillSwitch && !vpn.state.connected) {
    // Route to closed loopback port to block non-VPN traffic (fail-closed kill switch)
    targetSession.setProxy({ proxyRules: 'http://127.0.0.1:9', proxyBypassRules: 'localhost,127.0.0.1' }).catch(() => {});
  } else {
    targetSession.setProxy({ mode: 'system' }).catch(() => {});
  }

  // Permissions handler (Brave-style granular permissions)
  targetSession.setPermissionRequestHandler((wc, permission, callback, details) => {
    const settings = store.getSettings();
    let origin = '';
    try { origin = new URL(details.requestingUrl || wc.getURL()).origin; } catch (_) {}
    const sitePerms = (origin && settings.sitePermissions[origin]) || {};
    if (sitePerms[permission] === 'allow') return callback(true);
    if (sitePerms[permission] === 'block') return callback(false);
    if (permission === 'notifications' && settings.blockNotifications) return callback(false);
    if (permission === 'openExternal') return callback(false);
    if (['clipboard-sanitized-write', 'fullscreen', 'mediaKeySystem'].includes(permission)) return callback(true);
    callback(false); // secure default: deny unsolicited camera/mic/geo/usb unless allowed per-site
  });

  // WebRequest Shields (AdBlock, Tracker Block, Malware Block, GPC/DNT, 3P Cookie block)
  targetSession.webRequest.onBeforeRequest((details, callback) => {
    const url = details.url || '';
    if (!url.startsWith('http://') && !url.startsWith('https://')) return callback({});
    const tabId = findTabIdByWebContentsId(details.webContentsId);
    const tab = tabs.find((t) => t.id === tabId);
    const pageUrl = (tab && tab.url) || details.referrer || '';

    const reason = shield.shouldBlockSubresource(url, pageUrl, details.resourceType);
    if (reason) {
      shield.recordBlock(tabId, reason);
      return callback({ cancel: true });
    }
    callback({});
  });

  targetSession.webRequest.onBeforeSendHeaders((details, callback) => {
    const sNow = store.getSettings();
    const headers = { ...details.requestHeaders };
    if (sNow.sendGpcAndDnt) {
      headers['Sec-GPC'] = '1';
      headers['DNT'] = '1';
    }
    if (sNow.blockThirdPartyCookies && details.resourceType !== 'mainFrame') {
      const reqHost = extractHostname(details.url);
      const refHost = extractHostname(details.referrer || headers.Referer || '');
      if (reqHost && refHost && reqHost !== refHost && !reqHost.endsWith(`.${refHost}`) && !refHost.endsWith(`.${reqHost}`)) {
        delete headers.Cookie;
        delete headers.cookie;
      }
    }
    callback({ requestHeaders: headers });
  });

  targetSession.webRequest.onHeadersReceived((details, callback) => {
    const sNow = store.getSettings();
    if (sNow.mediaGrabberEnabled && (details.statusCode === 200 || details.statusCode === 206)) {
      const tabId = findTabIdByWebContentsId(details.webContentsId);
      if (tabId) {
        const hdr = details.responseHeaders || {};
        const ct = (hdr['content-type'] || hdr['Content-Type'] || [''])[0];
        const cl = (hdr['content-length'] || hdr['Content-Length'] || ['0'])[0];
        const tab = tabs.find((t) => t.id === tabId);
        grabber.inspectResponse({
          tabId,
          url: details.url,
          mime: ct,
          sizeBytes: Number(cl) || 0,
          pageUrl: tab?.url || '',
          pageTitle: tab?.title || '',
          referer: details.referrer || tab?.url || ''
        });
      }
    }
    callback({});
  });

  // Track downloads WITH exact sourcePageUrl for "Open Webpage" button!
  targetSession.removeAllListeners('will-download');
  targetSession.on('will-download', (_event, item, webContents) => {
    const tabId = webContents ? findTabIdByWebContentsId(webContents.id) : null;
    const tab = tabs.find((t) => t.id === tabId);
    const sourcePageUrl = (tab && tab.url && /^https?:/i.test(tab.url)) ? tab.url : (webContents ? webContents.getURL() : '');
    downloader.trackElectronDownload(item, sourcePageUrl);
  });
}

function findTabIdByWebContentsId(wcId) {
  if (!wcId) return null;
  for (const [tabId, view] of views.entries()) {
    if (view && !view.webContents.isDestroyed() && view.webContents.id === wcId) {
      return tabId;
    }
  }
  return null;
}

function ensureViewForTab(tab) {
  if (views.has(tab.id)) return views.get(tab.id);
  const partition = tab.isPrivate ? `private-${tab.id}` : 'persist:dayvbrowser';
  const viewSession = session.fromPartition(partition);
  if (!viewSession.__dayConfigured) {
    viewSession.__dayConfigured = true;
    applyNetworkSecurity(viewSession);
  }

  const view = new WebContentsView({
    webPreferences: {
      preload: PAGE_PRELOAD,
      session: viewSession,
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      safeDialogs: true,
      plugins: true,
      webgl: true,
      spellcheck: true
    }
  });

  // WebRTC IP leak hardening
  try {
    view.webContents.setWebRTCIPHandlingPolicy(store.getSettings().webRtcPolicy || 'disable_non_proxied_udp');
  } catch (_) {}

  const wc = view.webContents;

  // Handle popups cleanly (open in new tab instead of rogue popup windows)
  wc.setWindowOpenHandler(({ url }) => {
    if (store.getSettings().blockPopups && !/^https?:/i.test(url)) return { action: 'deny' };
    if (/^https?:/i.test(url)) {
      createTab({ url, isPrivate: tab.isPrivate, workspaceId: tab.workspaceId, activate: true });
    }
    return { action: 'deny' };
  });

  // Right-click desktop context menu (Back, Forward, Copy, Open Link in New Tab, Save Image, Inspect, Download Link with 16x Engine!)
  wc.on('context-menu', (_e, params) => {
    const template = [];
    if (params.linkURL) {
      template.push(
        { label: 'Open Link in New Tab', click: () => createTab({ url: params.linkURL, isPrivate: tab.isPrivate, workspaceId: tab.workspaceId, activate: true }) },
        { label: 'Open Link in Private Tab', click: () => createTab({ url: params.linkURL, isPrivate: true, workspaceId: tab.workspaceId, activate: true }) },
        { label: 'Download Link (16x Parallel)', click: () => downloader.startParallelDownload({ url: params.linkURL, sourcePageUrl: tab.url }) },
        { label: 'Copy Link Address', click: () => clipboard.writeText(params.linkURL) },
        { type: 'separator' }
      );
    }
    if (params.srcURL && params.mediaType === 'image') {
      template.push(
        { label: 'Open Image in New Tab', click: () => createTab({ url: params.srcURL, isPrivate: tab.isPrivate, activate: true }) },
        { label: 'Save Image to Downloads', click: () => downloader.startParallelDownload({ url: params.srcURL, sourcePageUrl: tab.url }) },
        { label: 'Copy Image Address', click: () => clipboard.writeText(params.srcURL) },
        { type: 'separator' }
      );
    }
    if (params.selectionText) {
      template.push(
        { role: 'copy' },
        { label: `Search "${params.selectionText.slice(0, 24)}"`, click: () => createTab({ url: resolveInputToUrl(params.selectionText), isPrivate: tab.isPrivate, activate: true }) },
        { type: 'separator' }
      );
    }
    if (params.isEditable) {
      template.push({ role: 'cut' }, { role: 'copy' }, { role: 'paste' }, { role: 'selectAll' }, { type: 'separator' });
    }
    template.push(
      { label: 'Back', enabled: wc.navigationHistory.canGoBack(), click: () => wc.navigationHistory.goBack() },
      { label: 'Forward', enabled: wc.navigationHistory.canGoForward(), click: () => wc.navigationHistory.goForward() },
      { label: 'Reload', click: () => wc.reload() },
      { type: 'separator' },
      { label: 'Bookmark Page', click: () => { store.addBookmark({ title: tab.title, url: tab.url }); broadcast('bookmarks:updated', store.getBookmarks()); } },
      { label: 'Save to Reading List', click: () => { const rl = store.getReadingList(); rl.unshift({ id: uid('rl'), title: tab.title, url: tab.url, addedAt: Date.now(), read: false }); store.saveReadingList(rl); broadcast('reading:updated', rl); } },
      { type: 'separator' },
      { label: 'Inspect Element', click: () => wc.inspectElement(params.x, params.y) }
    );
    Menu.buildFromTemplate(template).popup({ window: mainWindow });
  });

  // Security inspection on every navigation
  const guardNav = (event, url) => {
    if (!url || !url.startsWith('http')) return;
    const host = extractHostname(url);
    if (bypassedWarnings.has(`${tab.id}:${host}`)) return;
    const verdict = shield.inspectNavigation(url);
    if (verdict.action === 'block' || verdict.action === 'warn') {
      event.preventDefault();
      tab.warning = { ...verdict, url, host };
      tab.securityState = verdict.action === 'block' ? 'danger' : 'warning';
      tab.url = url;
      tab.isLoading = false;
      shield.recordBlock(tab.id, verdict.category || 'malware');
      syncViewsLayout();
      emitTabsState();
    } else if (verdict.action === 'redirect' || verdict.action === 'upgrade-https') {
      event.preventDefault();
      shield.recordBlock(tab.id, verdict.reason || 'upgrade-https');
      wc.loadURL(verdict.url).catch(() => {});
    }
  };

  wc.on('will-navigate', guardNav);
  wc.on('did-start-loading', () => {
    tab.isLoading = true;
    emitTabsState();
  });
  wc.on('did-stop-loading', () => {
    tab.isLoading = false;
    tab.canGoBack = wc.navigationHistory.canGoBack();
    tab.canGoForward = wc.navigationHistory.canGoForward();
    emitTabsState();
  });
  wc.on('page-title-updated', (_e, title) => {
    tab.title = title || tab.url;
    emitTabsState();
  });
  wc.on('page-favicon-updated', (_e, favs) => {
    if (favs && favs[0]) tab.favicon = favs[0];
    emitTabsState();
  });
  wc.on('did-navigate', (_e, url) => {
    tab.warning = null;
    tab.url = url;
    tab.securityState = url.startsWith('https://') ? 'secure' : (url.startsWith('http://') ? 'insecure' : 'internal');
    tab.canGoBack = wc.navigationHistory.canGoBack();
    tab.canGoForward = wc.navigationHistory.canGoForward();
    shield.resetTabBlockCount(tab.id);
    grabber.clearTab(tab.id);
    if (!tab.isPrivate) store.addHistory({ title: tab.title, url });
    emitTabsState();
  });
  wc.on('did-navigate-in-page', (_e, url) => {
    tab.url = url;
    tab.canGoBack = wc.navigationHistory.canGoBack();
    tab.canGoForward = wc.navigationHistory.canGoForward();
    emitTabsState();
  });
  wc.on('did-fail-load', (_e, errCode, errDesc, validatedUrl, isMainFrame) => {
    if (!isMainFrame || errCode === -3) return; // -3 is aborted
    tab.isLoading = false;
    tab.warning = { action: 'error', category: 'network', host: extractHostname(validatedUrl), url: validatedUrl, reason: `${errDesc} (${errCode})` };
    syncViewsLayout();
    emitTabsState();
  });
  wc.on('render-process-gone', (_e, details) => {
    tab.isLoading = false;
    tab.warning = { action: 'error', category: 'crash', host: extractHostname(tab.url), url: tab.url, reason: `This tab crashed (${details.reason}). Click Reload to recover safely.` };
    syncViewsLayout();
    emitTabsState();
  });

  // Certificate error hardening (refuse invalid certs by default, warn user clearly!)
  wc.on('certificate-error', (event, url, error) => {
    event.preventDefault();
    tab.warning = {
      action: 'warn',
      category: 'ssl',
      host: extractHostname(url),
      url,
      reason: `Invalid TLS certificate (${error}). This connection may be intercepted.`
    };
    tab.securityState = 'danger';
    syncViewsLayout();
    emitTabsState();
  });

  wc.on('found-in-page', (_e, result) => {
    broadcast('find:result', result);
  });

  views.set(tab.id, view);
  return view;
}

function isWebTabVisible(tab) {
  return tab && !tab.hibernated && !tab.warning && tab.url && !INTERNAL_PAGES.has(tab.url) && /^https?:|^file:/i.test(tab.url);
}

function syncViewsLayout() {
  if (!mainWindow || mainWindow.isDestroyed()) return;
  const cv = mainWindow.contentView;
  // Remove all currently attached web views first
  for (const v of views.values()) {
    try { cv.removeChildView(v); } catch (_) {}
  }
  if (overlayActive) return;

  const b = {
    x: Math.max(0, Math.round(mainViewportBounds.x || 0)),
    y: Math.max(0, Math.round(mainViewportBounds.y || 0)),
    width: Math.max(100, Math.round(mainViewportBounds.width || 800)),
    height: Math.max(100, Math.round(mainViewportBounds.height || 600))
  };

  if (splitPair.leftId && splitPair.rightId) {
    const leftTab = tabs.find((t) => t.id === splitPair.leftId);
    const rightTab = tabs.find((t) => t.id === splitPair.rightId);
    const halfW = Math.floor(b.width / 2) - 2;
    if (isWebTabVisible(leftTab)) {
      const lv = ensureViewForTab(leftTab);
      cv.addChildView(lv);
      lv.setBounds({ x: b.x, y: b.y, width: halfW, height: b.height });
    }
    if (isWebTabVisible(rightTab)) {
      const rv = ensureViewForTab(rightTab);
      cv.addChildView(rv);
      rv.setBounds({ x: b.x + halfW + 4, y: b.y, width: b.width - halfW - 4, height: b.height });
    }
    return;
  }

  const active = tabs.find((t) => t.id === activeTabId);
  if (isWebTabVisible(active)) {
    const v = ensureViewForTab(active);
    cv.addChildView(v);
    v.setBounds(b);
  }
}

function createTab({ url = 'day://newtab', isPrivate = false, workspaceId = activeWorkspaceId, activate = true, pinned = false, group = null } = {}) {
  const targetUrl = resolveInputToUrl(url);
  const tab = {
    id: uid('tab'),
    title: INTERNAL_PAGES.has(targetUrl) ? targetUrl.replace('day://', '').replace(/^./, (c) => c.toUpperCase()) : targetUrl,
    url: targetUrl,
    favicon: '',
    isLoading: false,
    canGoBack: false,
    canGoForward: false,
    isPrivate: Boolean(isPrivate),
    pinned: Boolean(pinned),
    muted: false,
    group,
    workspaceId: workspaceId || 'ws-default',
    hibernated: false,
    securityState: targetUrl.startsWith('https://') ? 'secure' : (targetUrl.startsWith('http://') ? 'insecure' : 'internal'),
    warning: null,
    lastActiveAt: Date.now()
  };
  tabs.push(tab);
  if (activate) activeTabId = tab.id;
  if (!INTERNAL_PAGES.has(targetUrl)) {
    const view = ensureViewForTab(tab);
    view.webContents.loadURL(targetUrl).catch(() => {});
  }
  syncViewsLayout();
  emitTabsState();
  return getTabPublic(tab);
}

function closeTab(tabId) {
  const idx = tabs.findIndex((t) => t.id === tabId);
  if (idx < 0) return;
  const [removed] = tabs.splice(idx, 1);
  if (!removed.isPrivate && removed.url) {
    closedTabs.unshift({ title: removed.title, url: removed.url, group: removed.group, workspaceId: removed.workspaceId });
    closedTabs = closedTabs.slice(0, 30);
  }
  const view = views.get(tabId);
  if (view) {
    try { mainWindow?.contentView.removeChildView(view); } catch (_) {}
    try { view.webContents.close(); } catch (_) {}
    views.delete(tabId);
  }
  if (splitPair.leftId === tabId || splitPair.rightId === tabId) splitPair = { leftId: null, rightId: null };
  if (activeTabId === tabId) {
    const wsTabs = tabs.filter((t) => t.workspaceId === activeWorkspaceId);
    const next = wsTabs[Math.min(idx, wsTabs.length - 1)] || tabs[Math.max(0, idx - 1)];
    if (next) activeTabId = next.id;
    else { createTab({ url: 'day://newtab', activate: true }); return; }
  }
  syncViewsLayout();
  emitTabsState();
}

function navigateTab(tabId, rawInput) {
  const tab = tabs.find((t) => t.id === tabId);
  if (!tab) return;
  const targetUrl = resolveInputToUrl(rawInput);
  tab.warning = null;
  tab.hibernated = false;
  tab.url = targetUrl;
  if (INTERNAL_PAGES.has(targetUrl)) {
    tab.title = targetUrl.replace('day://', '').replace(/^./, (c) => c.toUpperCase());
    tab.securityState = 'internal';
    tab.isLoading = false;
    syncViewsLayout();
    emitTabsState();
    return;
  }
  const view = ensureViewForTab(tab);
  tab.securityState = targetUrl.startsWith('https://') ? 'secure' : 'insecure';
  syncViewsLayout();
  view.webContents.loadURL(targetUrl).catch(() => {});
  emitTabsState();
}

function createMainWindow() {
  mainWindow = new BrowserWindow({
    width: 1440,
    height: 900,
    minWidth: 880,
    minHeight: 560,
    frame: false,
    title: APP_NAME,
    icon: path.join(ASSETS_DIR, 'app-icon.png'),
    backgroundColor: '#060D19',
    webPreferences: {
      preload: UI_PRELOAD,
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false
    }
  });

  mainWindow.loadFile(RENDERER_INDEX);
  mainWindow.on('maximize', () => broadcast('win:maximized', true));
  mainWindow.on('unmaximize', () => broadcast('win:maximized', false));
  mainWindow.on('resize', () => syncViewsLayout());
  mainWindow.on('closed', () => { mainWindow = null; });
}

function registerIpc() {
  // Window & Layout
  ipcMain.handle('win:minimize', () => mainWindow?.minimize());
  ipcMain.handle('win:maximize', () => {
    if (!mainWindow) return;
    if (mainWindow.isMaximized()) mainWindow.unmaximize();
    else mainWindow.maximize();
  });
  ipcMain.handle('win:close', () => mainWindow?.close());
  ipcMain.handle('win:isMaximized', () => Boolean(mainWindow?.isMaximized()));
  ipcMain.handle('win:newPrivate', () => createTab({ url: 'day://newtab', isPrivate: true, activate: true }));
  ipcMain.handle('ui:setOverlayActive', (_e, active) => { overlayActive = Boolean(active); syncViewsLayout(); });
  ipcMain.handle('ui:setViewportBounds', (_e, bounds) => { mainViewportBounds = bounds || mainViewportBounds; syncViewsLayout(); });
  ipcMain.handle('ui:captureActivePage', async () => {
    const view = views.get(activeTabId);
    if (!view || view.webContents.isDestroyed()) return null;
    try {
      const img = await view.webContents.capturePage();
      return img.toDataURL();
    } catch (_) {
      return null;
    }
  });

  // Bootstrap
  ipcMain.handle('app:bootstrap', () => ({
    version: APP_VERSION,
    appName: APP_NAME,
    platform: process.platform,
    settings: store.getSettings(),
    themes: THEMES,
    searchEngines: SEARCH_ENGINES,
    dohProviders: DOH_PROVIDERS,
    popularAddons: POPULAR_ADDONS,
    bookmarks: store.getBookmarks(),
    workspaces: store.getWorkspaces(),
    activeWorkspaceId,
    tabs: tabs.map(getTabPublic),
    activeTabId,
    splitPair,
    downloads: downloader.list(),
    vpnStatus: vpn.getStatus(),
    shieldStatus: shield.getStatus(),
    syncStatus: syncEngine.getStatus(),
    pwStatus: passwordManager.getStatus(),
    assets: {
      icon: `file://${path.join(ASSETS_DIR, 'app-icon.png').replace(/\\/g, '/')}`,
      avatar: `file://${path.join(ASSETS_DIR, 'sovereign_avatar.jpg').replace(/\\/g, '/')}`,
      symbol: `file://${path.join(ASSETS_DIR, 'sovereign-symbol.png').replace(/\\/g, '/')}`
    }
  }));

  ipcMain.handle('settings:update', (_e, patch) => {
    const next = store.updateSettings(patch);
    applyNetworkSecurity(session.fromPartition('persist:dayvbrowser'));
    for (const v of views.values()) {
      try { v.webContents.setWebRTCIPHandlingPolicy(next.webRtcPolicy || 'disable_non_proxied_udp'); } catch (_) {}
    }
    broadcast('settings:updated', next);
    return next;
  });

  ipcMain.handle('app:openExternal', (_e, url) => shell.openExternal(url));
  ipcMain.handle('app:checkUpdates', () => new Promise((resolve) => {
    https.get({
      hostname: 'api.github.com',
      path: `/repos/${GITHUB_REPO}/releases/latest`,
      headers: { 'User-Agent': 'DayVBrowser-Desktop/1.0' },
      timeout: 10000
    }, (res) => {
      let body = '';
      res.on('data', (c) => body += c);
      res.on('end', () => {
        try {
          const j = JSON.parse(body);
          resolve({ ok: true, current: APP_VERSION, latest: j.tag_name || APP_VERSION, url: j.html_url || `https://github.com/${GITHUB_REPO}/releases` });
        } catch (e) { resolve({ ok: false, error: e.message }); }
      });
    }).on('error', (e) => resolve({ ok: false, error: e.message }));
  }));

  ipcMain.handle('privacy:clearData', async (_e, opts = {}) => {
    const ses = session.fromPartition('persist:dayvbrowser');
    if (opts.cache !== false) await ses.clearCache();
    if (opts.cookies) await ses.clearStorageData({ storages: ['cookies'] });
    if (opts.storage) await ses.clearStorageData({ storages: ['localstorage', 'indexeddb', 'serviceworkers'] });
    if (opts.history) store.clearHistory(0);
    return { ok: true };
  });

  // File dialogs
  ipcMain.handle('dialog:pickFile', async (_e, opts = {}) => {
    const r = await dialog.showOpenDialog(mainWindow, { properties: ['openFile'], ...opts });
    return r.canceled ? null : r.filePaths[0];
  });
  ipcMain.handle('dialog:pickFolder', async () => {
    const r = await dialog.showOpenDialog(mainWindow, { properties: ['openDirectory', 'createDirectory'] });
    return r.canceled ? null : r.filePaths[0];
  });
  ipcMain.handle('dialog:pickSaveFile', async (_e, opts = {}) => {
    const r = await dialog.showSaveDialog(mainWindow, opts);
    return r.canceled ? null : r.filePath;
  });

  // Tabs
  ipcMain.handle('tab:create', (_e, opts) => createTab(opts));
  ipcMain.handle('tab:close', (_e, tabId) => closeTab(tabId));
  ipcMain.handle('tab:activate', (_e, tabId) => {
    const t = tabs.find((x) => x.id === tabId);
    if (!t) return;
    activeTabId = tabId;
    t.lastActiveAt = Date.now();
    if (t.hibernated) {
      t.hibernated = false;
      if (!INTERNAL_PAGES.has(t.url)) ensureViewForTab(t).webContents.loadURL(t.url).catch(() => {});
    }
    syncViewsLayout();
    emitTabsState();
  });
  ipcMain.handle('tab:navigate', (_e, tabId, input) => navigateTab(tabId, input));
  ipcMain.handle('tab:reopenClosed', () => {
    const last = closedTabs.shift();
    if (!last) return null;
    return createTab({ url: last.url, group: last.group, workspaceId: last.workspaceId || activeWorkspaceId, activate: true });
  });
  ipcMain.handle('tab:setSplit', (_e, leftId, rightId) => {
    splitPair = (leftId && rightId && leftId !== rightId) ? { leftId, rightId } : { leftId: null, rightId: null };
    syncViewsLayout();
    emitTabsState();
    return splitPair;
  });
  ipcMain.handle('tab:hibernate', (_e, tabId) => {
    const t = tabs.find((x) => x.id === tabId);
    if (!t || INTERNAL_PAGES.has(t.url)) return;
    t.hibernated = true;
    const v = views.get(tabId);
    if (v) {
      try { mainWindow?.contentView.removeChildView(v); } catch (_) {}
      try { v.webContents.close(); } catch (_) {}
      views.delete(tabId);
    }
    syncViewsLayout();
    emitTabsState();
  });
  ipcMain.handle('tab:setGroup', (_e, tabId, group) => {
    const t = tabs.find((x) => x.id === tabId);
    if (t) { t.group = group || null; emitTabsState(); }
  });
  ipcMain.handle('tab:reorder', (_e, orderedIds) => {
    const map = new Map(tabs.map((t) => [t.id, t]));
    const next = [];
    for (const id of orderedIds) if (map.has(id)) { next.push(map.get(id)); map.delete(id); }
    for (const rest of map.values()) next.push(rest);
    tabs = next;
    emitTabsState();
  });
  ipcMain.handle('tab:action', (_e, tabId, action, arg) => {
    const t = tabs.find((x) => x.id === tabId);
    if (!t) return;
    const v = views.get(tabId);
    switch (action) {
      case 'back': if (v && v.webContents.navigationHistory.canGoBack()) v.webContents.navigationHistory.goBack(); break;
      case 'forward': if (v && v.webContents.navigationHistory.canGoForward()) v.webContents.navigationHistory.goForward(); break;
      case 'reload':
        t.warning = null;
        if (v) v.webContents.reload();
        else if (!INTERNAL_PAGES.has(t.url)) navigateTab(tabId, t.url);
        syncViewsLayout();
        break;
      case 'stop': v?.webContents.stop(); break;
      case 'mute': t.muted = !t.muted; v?.webContents.setAudioMuted(t.muted); emitTabsState(); break;
      case 'pin': t.pinned = !t.pinned; emitTabsState(); break;
      case 'duplicate': createTab({ url: t.url, isPrivate: t.isPrivate, workspaceId: t.workspaceId, group: t.group }); break;
      case 'devtools': v?.webContents.openDevTools({ mode: 'detach' }); break;
      case 'print': v?.webContents.print(); break;
      case 'zoom': if (v) v.webContents.setZoomFactor(Math.max(0.25, Math.min(3, Number(arg) || 1))); break;
      case 'closeOthers':
        tabs.filter((x) => x.id !== tabId && !x.pinned && x.workspaceId === t.workspaceId).forEach((x) => closeTab(x.id));
        break;
    }
  });
  ipcMain.handle('tab:find', (_e, text, opts = {}) => {
    const v = views.get(activeTabId);
    if (v && text) v.webContents.findInPage(text, opts);
  });
  ipcMain.handle('tab:stopFind', () => {
    views.get(activeTabId)?.webContents.stopFindInPage('clearSelection');
  });

  // Workspaces
  ipcMain.handle('workspace:save', (_e, list) => store.saveWorkspaces(list));
  ipcMain.handle('workspace:switch', (_e, id) => {
    activeWorkspaceId = id;
    const wsTabs = tabs.filter((t) => t.workspaceId === id);
    if (wsTabs.length) activeTabId = wsTabs[0].id;
    else createTab({ url: 'day://newtab', workspaceId: id, activate: true });
    syncViewsLayout();
    emitTabsState();
    return { activeWorkspaceId, activeTabId };
  });

  // Bookmarks
  ipcMain.handle('bookmarks:list', () => store.getBookmarks());
  ipcMain.handle('bookmarks:add', (_e, entry) => {
    const added = store.addBookmark(entry);
    broadcast('bookmarks:updated', store.getBookmarks());
    return added;
  });
  ipcMain.handle('bookmarks:update', (_e, id, patch) => {
    const u = store.updateBookmark(id, patch);
    broadcast('bookmarks:updated', store.getBookmarks());
    return u;
  });
  ipcMain.handle('bookmarks:delete', (_e, id) => {
    const ok = store.deleteBookmark(id);
    broadcast('bookmarks:updated', store.getBookmarks());
    return ok;
  });
  ipcMain.handle('bookmarks:exportHtml', async () => {
    const r = await dialog.showSaveDialog(mainWindow, { defaultPath: 'DayVBrowser-Bookmarks.html', filters: [{ name: 'HTML Bookmarks', extensions: ['html'] }] });
    if (r.canceled || !r.filePath) return { ok: false };
    fs.writeFileSync(r.filePath, exportBookmarksHtml(store.getBookmarks()), 'utf8');
    return { ok: true, filePath: r.filePath };
  });
  ipcMain.handle('bookmarks:importHtml', async () => {
    const r = await dialog.showOpenDialog(mainWindow, { filters: [{ name: 'HTML Bookmarks', extensions: ['html', 'htm'] }], properties: ['openFile'] });
    if (r.canceled || !r.filePaths[0]) return { ok: false };
    const html = fs.readFileSync(r.filePaths[0], 'utf8');
    const state = store.getBookmarkState();
    const { imported, skipped } = importBookmarksHtml(html, state.items);
    state.items.push(...imported);
    store.saveBookmarkState(state);
    broadcast('bookmarks:updated', state.items);
    return { ok: true, imported: imported.length, skipped };
  });
  ipcMain.handle('bookmarks:findDupes', () => findDuplicateBookmarks(store.getBookmarks()));

  // History, Notes, Reading List
  ipcMain.handle('history:list', () => store.getHistory());
  ipcMain.handle('history:delete', (_e, id) => { store.deleteHistoryItem(id); return store.getHistory(); });
  ipcMain.handle('history:deleteBulk', (_e, ids) => store.deleteHistoryBulk(ids));
  ipcMain.handle('history:deleteDomain', (_e, domain) => store.deleteHistoryByDomain(domain));
  ipcMain.handle('history:topSites', (_e, limit) => store.getTopHistorySites(limit || 8));
  ipcMain.handle('history:clear', (_e, sinceMs) => { store.clearHistory(sinceMs); return store.getHistory(); });
  ipcMain.handle('history:export', async (_e, format = 'json') => {
    const ext = format === 'csv' ? 'csv' : 'json';
    const r = await dialog.showSaveDialog(mainWindow, {
      defaultPath: `DayVBrowser-History.${ext}`,
      filters: [{ name: ext.toUpperCase(), extensions: [ext] }]
    });
    if (r.canceled || !r.filePath) return { ok: false };
    const hist = store.getHistory();
    if (ext === 'csv') {
      const escCsv = (v) => {
        const s = String(v ?? '');
        return /[",\n\r]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
      };
      const lines = ['title,url,visitedAt,visitCount', ...hist.map((h) => [h.title, h.url, new Date(h.visitedAt).toISOString(), h.visitCount || 1].map(escCsv).join(','))];
      fs.writeFileSync(r.filePath, lines.join('\n'), 'utf8');
    } else {
      fs.writeFileSync(r.filePath, JSON.stringify(hist, null, 2), 'utf8');
    }
    return { ok: true, filePath: r.filePath, count: hist.length };
  });
  ipcMain.handle('notes:list', () => store.getNotes());
  ipcMain.handle('notes:save', (_e, list) => store.saveNotes(list));
  ipcMain.handle('reading:list', () => store.getReadingList());
  ipcMain.handle('reading:save', (_e, list) => store.saveReadingList(list));

  // Password Manager
  ipcMain.handle('pw:status', () => passwordManager.getStatus());
  ipcMain.handle('pw:unlock', (_e, pw) => passwordManager.unlock(pw));
  ipcMain.handle('pw:lock', () => passwordManager.lock());
  ipcMain.handle('pw:setMaster', (_e, newPw, curPw) => passwordManager.setMasterPassword(newPw, curPw));
  ipcMain.handle('pw:list', () => passwordManager.list({ includePasswords: false }));
  ipcMain.handle('pw:reveal', (_e, id) => passwordManager.reveal(id));
  ipcMain.handle('pw:save', (_e, entry) => passwordManager.save(entry));
  ipcMain.handle('pw:delete', (_e, id) => passwordManager.delete(id));
  ipcMain.handle('pw:generate', (_e, opts) => generatePassword(opts));
  ipcMain.handle('pw:audit', () => passwordManager.audit());
  ipcMain.handle('pw:importCsv', async () => {
    const r = await dialog.showOpenDialog(mainWindow, { filters: [{ name: 'CSV Passwords', extensions: ['csv'] }], properties: ['openFile'] });
    if (r.canceled || !r.filePaths[0]) return { ok: false };
    const res = passwordManager.importCsv(fs.readFileSync(r.filePaths[0], 'utf8'));
    return { ok: true, ...res };
  });
  ipcMain.handle('pw:exportCsv', async () => {
    const r = await dialog.showSaveDialog(mainWindow, { defaultPath: 'DayVBrowser-Passwords.csv', filters: [{ name: 'CSV Passwords', extensions: ['csv'] }] });
    if (r.canceled || !r.filePath) return { ok: false };
    fs.writeFileSync(r.filePath, passwordManager.exportCsv(), 'utf8');
    return { ok: true, filePath: r.filePath };
  });
  ipcMain.handle('pw:autofillActive', (_e, id) => {
    const v = views.get(activeTabId);
    if (!v || passwordManager.isLocked()) return { ok: false };
    const item = passwordManager.list({ includePasswords: true }).find((x) => x.id === id);
    if (!item) return { ok: false };
    v.webContents.send('page:autofill', { username: item.username, password: item.password });
    return { ok: true };
  });
  ipcMain.handle('pw:promptDecision', (_e, save, promptId) => {
    const entry = pendingSavePrompts.get(promptId);
    pendingSavePrompts.delete(promptId);
    if (save && entry && !passwordManager.isLocked()) {
      passwordManager.save(entry);
      emitTabsState();
    }
    return { ok: true };
  });

  // Page preload events
  ipcMain.handle('page:getConfig', () => {
    const s = store.getSettings();
    return {
      adBlockEnabled: s.adBlockEnabled,
      cookieBlockerEnabled: s.cookieBlockerEnabled,
      mediaGrabberEnabled: s.mediaGrabberEnabled,
      promptSavePasswords: s.promptSavePasswords,
      autoFillPasswords: s.autoFillPasswords,
      fingerprintProtection: s.fingerprintProtection,
      mouseGesturesEnabled: s.mouseGesturesEnabled
    };
  });
  ipcMain.on('page:mediaFound', (e, payload) => {
    const tabId = findTabIdByWebContentsId(e.sender.id);
    if (tabId) grabber.inspectResponse({ tabId, ...payload });
  });
  ipcMain.on('page:credentialSubmitted', (e, payload) => {
    const tabId = findTabIdByWebContentsId(e.sender.id);
    const tab = tabs.find((t) => t.id === tabId);
    if (!tab || tab.isPrivate || !store.getSettings().promptSavePasswords || passwordManager.isLocked()) return;
    const promptId = uid('pwprompt');
    pendingSavePrompts.set(promptId, payload);
    broadcast('pw:savePrompt', { promptId, url: payload.url, title: payload.title, username: payload.username });
  });
  ipcMain.on('page:gesture', (_e, gesture) => {
    const v = views.get(activeTabId);
    if (gesture === 'back' && v?.webContents.navigationHistory.canGoBack()) v.webContents.navigationHistory.goBack();
    if (gesture === 'forward' && v?.webContents.navigationHistory.canGoForward()) v.webContents.navigationHistory.goForward();
    if (gesture === 'reload') v?.webContents.reload();
    if (gesture === 'newtab') createTab({ url: 'day://newtab', activate: true });
  });

  // Shield & Anti-Malware
  ipcMain.handle('shield:status', () => shield.getStatus());
  ipcMain.handle('shield:toggleSite', (_e, rawUrl) => {
    const host = extractHostname(rawUrl);
    if (!host) return false;
    const s = store.getSettings();
    const list = new Set(s.shieldAllowlist || []);
    if (list.has(host)) list.delete(host);
    else list.add(host);
    store.updateSettings({ shieldAllowlist: Array.from(list) });
    return list.has(host);
  });
  ipcMain.handle('shield:refreshThreatFeed', () => shield.refreshThreatFeed());
  ipcMain.handle('shield:bypassWarning', (_e, tabId, url) => {
    const host = extractHostname(url);
    bypassedWarnings.add(`${tabId}:${host}`);
    navigateTab(tabId, url);
  });
  ipcMain.handle('shield:checkVT', (_e, sha256) => shield.checkVirusTotalHash(sha256));
  ipcMain.handle('shield:setPermission', (_e, origin, perm, val) => {
    const s = store.getSettings();
    const sp = { ...(s.sitePermissions || {}) };
    sp[origin] = { ...(sp[origin] || {}), [perm]: val };
    store.updateSettings({ sitePermissions: sp });
    return sp;
  });

  // Downloads & Grabber
  ipcMain.handle('dl:list', () => downloader.list());
  ipcMain.handle('dl:startParallel', (_e, opts) => downloader.startParallelDownload(opts));
  ipcMain.handle('dl:pause', (_e, id) => downloader.pause(id));
  ipcMain.handle('dl:resume', (_e, id) => downloader.resume(id));
  ipcMain.handle('dl:cancel', (_e, id) => downloader.cancel(id));
  ipcMain.handle('dl:remove', (_e, id) => downloader.remove(id));
  ipcMain.handle('dl:clearCompleted', () => downloader.clearCompleted());
  ipcMain.handle('dl:openFile', (_e, p) => shell.openPath(p));
  ipcMain.handle('dl:showInFolder', (_e, p) => { if (p) shell.showItemInFolder(p); });
  ipcMain.handle('grabber:list', (_e, tabId) => grabber.listForTab(tabId || activeTabId));

  // VPN Hub
  ipcMain.handle('vpn:status', () => vpn.getStatus());
  ipcMain.handle('vpn:profiles', () => vpn.getProfiles());
  ipcMain.handle('vpn:servers', () => vpn.loadServersOrSeed());
  ipcMain.handle('vpn:refreshServers', (_e, url) => vpn.refreshVpnGateServers(url));
  ipcMain.handle('vpn:importCsv', (_e, text) => vpn.importVpnGateCsv(text));
  ipcMain.handle('vpn:connectServer', (_e, server) => vpn.connectVpnGateServer(server));
  ipcMain.handle('vpn:connectOvpn', (_e, payload) => vpn.connectOpenVpn(payload));
  ipcMain.handle('vpn:connectWg', (_e, profile) => vpn.connectWireGuard(profile));
  ipcMain.handle('vpn:disconnect', () => vpn.disconnect());
  ipcMain.handle('vpn:checkIp', () => vpn.checkPublicIp());
  ipcMain.handle('vpn:saveWg', (_e, p) => vpn.saveWgProfile(p));
  ipcMain.handle('vpn:deleteWg', (_e, id) => vpn.deleteWgProfile(id));
  ipcMain.handle('vpn:saveOvpn', (_e, p) => vpn.saveOvpnProfile(p));
  ipcMain.handle('vpn:deleteOvpn', (_e, id) => vpn.deleteOvpnProfile(id));
  ipcMain.handle('vpn:newWgKey', (_e, name) => generateWireGuardTemplate(name));
  ipcMain.handle('vpn:applyProxy', (_e, cfg) => {
    const next = store.updateSettings({
      proxyEnabled: Boolean(cfg.enabled),
      proxyType: cfg.type || 'socks5',
      proxyHost: cfg.host || '127.0.0.1',
      proxyPort: Number(cfg.port) || 9050,
      vpnKillSwitch: Boolean(cfg.killSwitch)
    });
    applyNetworkSecurity(session.fromPartition('persist:dayvbrowser'));
    if (next.proxyEnabled) {
      vpn.state.protocol = 'proxy';
      vpn.state.serverLabel = `${next.proxyType.toUpperCase()} ${next.proxyHost}:${next.proxyPort}`;
    } else if (vpn.state.protocol === 'proxy') {
      vpn.state.protocol = 'none';
      vpn.state.serverLabel = '';
    }
    broadcast('vpn:status', vpn.getStatus());
    return next;
  });

  // Sync
  ipcMain.handle('sync:status', () => syncEngine.getStatus());
  ipcMain.handle('sync:generatePasskey', () => generateSyncPasskey());
  ipcMain.handle('sync:setPasskey', (_e, pk) => syncEngine.setPasskey(pk));
  ipcMain.handle('sync:exportFile', async (_e, pk) => {
    const r = await dialog.showSaveDialog(mainWindow, { defaultPath: 'day-vbrowser-sync.dvbsync', filters: [{ name: 'Day VBrowser Sync', extensions: ['dvbsync'] }] });
    if (r.canceled || !r.filePath) return { ok: false };
    return syncEngine.exportBundleToFile(r.filePath, pk, tabs);
  });
  ipcMain.handle('sync:importFile', async (_e, pk) => {
    const r = await dialog.showOpenDialog(mainWindow, { filters: [{ name: 'Day VBrowser Sync', extensions: ['dvbsync'] }], properties: ['openFile'] });
    if (r.canceled || !r.filePaths[0]) return { ok: false };
    const res = syncEngine.importBundleFromFile(r.filePaths[0], pk);
    broadcast('bookmarks:updated', store.getBookmarks());
    broadcast('settings:updated', store.getSettings());
    return res;
  });
  ipcMain.handle('sync:startLan', (_e, pk) => syncEngine.startLanSyncHost(pk, tabs));
  ipcMain.handle('sync:stopLan', () => syncEngine.stopLanSyncHost());
  ipcMain.handle('sync:withLanPeer', (_e, url, pk) => syncEngine.syncWithLanPeer(url, pk, tabs));
  ipcMain.handle('sync:withGist', (_e, opts) => syncEngine.syncWithGitHubGist({ ...opts, openTabs: tabs }));
  ipcMain.handle('sync:withWebDav', (_e, opts) => syncEngine.syncWithWebDav({ ...opts, openTabs: tabs }));

  // Power Tools
  ipcMain.handle('tools:ffmpegCaps', () => ffmpegStudio.getCapabilities());
  ipcMain.handle('tools:ffmpegRun', (_e, opts) => ffmpegStudio.run({ ...opts, outDir: path.join(downloader.getDownloadDir(), 'Studio') }));
  ipcMain.handle('tools:vaultStatus', () => vault.getStatus());
  ipcMain.handle('tools:vaultSetPin', (_e, pin) => vault.setPin(pin));
  ipcMain.handle('tools:vaultUnlock', (_e, pin) => vault.unlock(pin));
  ipcMain.handle('tools:vaultLock', () => vault.lock());
  ipcMain.handle('tools:vaultList', () => vault.listItems());
  ipcMain.handle('tools:vaultImport', (_e, fp) => vault.importFile(fp));
  ipcMain.handle('tools:vaultRestore', (_e, id) => vault.restoreItem(id, path.join(downloader.getDownloadDir(), 'Restored')));
  ipcMain.handle('tools:vaultDelete', (_e, id) => vault.deleteItem(id));
  ipcMain.handle('tools:lanShareStart', (_e, fp) => lanShare.start(fp));
  ipcMain.handle('tools:lanShareStop', () => lanShare.stop());
  ipcMain.handle('tools:lanShareStatus', () => lanShare.getStatus());
  ipcMain.handle('tools:archiveExtract', (_e, fp) => extractArchiveSafe(fp));

  // Extensions (Chromium unpacked extension loader)
  ipcMain.handle('ext:list', () => Array.from(loadedExtensions.values()).map((e) => ({ id: e.id, name: e.name, version: e.version, path: e.path })));
  ipcMain.handle('ext:loadUnpacked', async () => {
    const r = await dialog.showOpenDialog(mainWindow, { properties: ['openDirectory'], title: 'Select Unpacked Chrome/Chromium Extension Folder' });
    if (r.canceled || !r.filePaths[0]) return { ok: false };
    try {
      const ses = session.fromPartition('persist:dayvbrowser');
      const ext = await ses.extensions.loadExtension(r.filePaths[0], { allowFileAccess: false });
      loadedExtensions.set(ext.id, ext);
      return { ok: true, id: ext.id, name: ext.name, version: ext.version };
    } catch (e) {
      return { ok: false, error: e.message };
    }
  });
  ipcMain.handle('ext:remove', async (_e, id) => {
    try {
      const ses = session.fromPartition('persist:dayvbrowser');
      await ses.extensions.removeExtension(id);
      loadedExtensions.delete(id);
      return { ok: true };
    } catch (e) { return { ok: false, error: e.message }; }
  });
}

app.whenReady().then(() => {
  const userData = app.getPath('userData');
  store = new BrowserStore(userData);
  passwordManager = new PasswordManager(userData, safeStorage);
  shield = new ShieldEngine(store);
  vpn = new VpnEngine(store, ASSETS_DIR, userData, broadcast);
  syncEngine = new SyncEngine(store, passwordManager, safeStorage, broadcast);
  downloader = new DownloadEngine(store, shield, broadcast);
  grabber = new MediaGrabber(broadcast);
  ffmpegStudio = new FfmpegStudio();
  vault = new PrivateVault(userData);
  lanShare = new LanShareServer();

  applyNetworkSecurity(session.fromPartition('persist:dayvbrowser'));
  registerIpc();
  createMainWindow();

  // Restore previous session if configured
  const s = store.getSettings();
  if (s.startupBehavior === 'restore') {
    const prev = store.getSession();
    activeWorkspaceId = prev.activeWorkspaceId || 'ws-default';
    closedTabs = Array.isArray(prev.closedTabs) ? prev.closedTabs : [];
    if (Array.isArray(prev.tabs) && prev.tabs.length > 0) {
      for (const t of prev.tabs.slice(0, 40)) {
        createTab({ url: t.url, pinned: t.pinned, group: t.group, workspaceId: t.workspaceId || 'ws-default', activate: false });
      }
      activeTabId = tabs[0]?.id || null;
      syncViewsLayout();
      emitTabsState();
    } else {
      createTab({ url: 'day://newtab', activate: true });
    }
  } else {
    createTab({ url: s.startupUrl || 'day://newtab', activate: true });
  }

  // Optional auto-hibernation loop for dependable low RAM usage
  setInterval(() => {
    const mins = store.getSettings().autoHibernateMinutes;
    if (!mins || mins <= 0) return;
    const cutoff = Date.now() - mins * 60_000;
    for (const t of tabs) {
      if (t.id === activeTabId || t.id === splitPair.leftId || t.id === splitPair.rightId || t.pinned || t.hibernated || INTERNAL_PAGES.has(t.url)) continue;
      if ((t.lastActiveAt || 0) < cutoff && views.has(t.id)) {
        t.hibernated = true;
        const v = views.get(t.id);
        try { mainWindow?.contentView.removeChildView(v); } catch (_) {}
        try { v.webContents.close(); } catch (_) {}
        views.delete(t.id);
        emitTabsState();
      }
    }
  }, 60_000);
});

app.on('second-instance', () => {
  if (mainWindow) {
    if (mainWindow.isMinimized()) mainWindow.restore();
    mainWindow.focus();
  }
});

app.on('before-quit', () => {
  try { vpn?.disconnect(); } catch (_) {}
  try { lanShare?.stop(); } catch (_) {}
  try { syncEngine?.stopLanSyncHost(); } catch (_) {}
  if (store?.getSettings().clearDataOnExit) {
    try {
      session.fromPartition('persist:dayvbrowser').clearCache();
      session.fromPartition('persist:dayvbrowser').clearStorageData({ storages: ['cookies'] });
      store.clearHistory(0);
    } catch (_) {}
  }
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});
