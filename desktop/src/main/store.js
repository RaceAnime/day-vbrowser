'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { DEFAULT_SETTINGS, DEFAULT_BOOKMARKS, DEFAULT_WORKSPACES } = require('./constants');

function uid(prefix = 'id') {
  return `${prefix}-${Date.now().toString(36)}-${crypto.randomBytes(4).toString('hex')}`;
}

/**
 * Atomic JSON store with .bak fallback so sudden power-off or crashes
 * can never corrupt bookmarks, history, settings, or session state.
 */
class BrowserStore {
  constructor(userDataDir) {
    this.dir = userDataDir;
    fs.mkdirSync(this.dir, { recursive: true });
    this.files = {
      settings: path.join(this.dir, 'settings.json'),
      bookmarks: path.join(this.dir, 'bookmarks.json'),
      history: path.join(this.dir, 'history.json'),
      downloads: path.join(this.dir, 'downloads.json'),
      session: path.join(this.dir, 'session.json'),
      workspaces: path.join(this.dir, 'workspaces.json'),
      notes: path.join(this.dir, 'notes.json'),
      readingList: path.join(this.dir, 'reading-list.json'),
      vpn: path.join(this.dir, 'vpn-config.json'),
      threatCache: path.join(this.dir, 'threat-feed.json')
    };
    this._cache = {};
  }

  _readJson(filePath, fallback) {
    const candidates = [filePath, `${filePath}.bak`];
    for (const candidate of candidates) {
      try {
        if (!fs.existsSync(candidate)) continue;
        const raw = fs.readFileSync(candidate, 'utf8');
        if (!raw.trim()) continue;
        return JSON.parse(raw);
      } catch (_) {
        // fall through to .bak
      }
    }
    return typeof fallback === 'function' ? fallback() : structuredClone(fallback);
  }

  _writeJson(filePath, data) {
    const payload = JSON.stringify(data, null, 2);
    const tmpPath = `${filePath}.tmp`;
    const bakPath = `${filePath}.bak`;
    fs.mkdirSync(path.dirname(filePath), { recursive: true });
    fs.writeFileSync(tmpPath, payload, 'utf8');
    try {
      if (fs.existsSync(filePath)) {
        fs.copyFileSync(filePath, bakPath);
      }
    } catch (_) {}
    fs.renameSync(tmpPath, filePath);
  }

  getSettings() {
    if (!this._cache.settings) {
      const saved = this._readJson(this.files.settings, {});
      this._cache.settings = { ...DEFAULT_SETTINGS, ...saved };
      if (!this._cache.settings.sitePermissions || typeof this._cache.settings.sitePermissions !== 'object') {
        this._cache.settings.sitePermissions = {};
      }
      if (!Array.isArray(this._cache.settings.customBlocklist)) this._cache.settings.customBlocklist = [];
      if (!Array.isArray(this._cache.settings.shieldAllowlist)) this._cache.settings.shieldAllowlist = [];
    }
    return this._cache.settings;
  }

  updateSettings(patch) {
    const current = this.getSettings();
    const next = { ...current, ...patch };
    this._cache.settings = next;
    this._writeJson(this.files.settings, next);
    return next;
  }

  // ---- Bookmarks (with folder tree & tombstones for reliable E2EE sync) ----
  getBookmarkState() {
    if (!this._cache.bookmarks) {
      const loaded = this._readJson(this.files.bookmarks, null);
      if (loaded && Array.isArray(loaded.items)) {
        this._cache.bookmarks = {
          items: loaded.items,
          tombstones: loaded.tombstones && typeof loaded.tombstones === 'object' ? loaded.tombstones : {}
        };
      } else {
        this._cache.bookmarks = { items: structuredClone(DEFAULT_BOOKMARKS), tombstones: {} };
        this._writeJson(this.files.bookmarks, this._cache.bookmarks);
      }
    }
    return this._cache.bookmarks;
  }

  getBookmarks() {
    return this.getBookmarkState().items;
  }

  saveBookmarkState(state) {
    this._cache.bookmarks = {
      items: Array.isArray(state.items) ? state.items : [],
      tombstones: state.tombstones && typeof state.tombstones === 'object' ? state.tombstones : {}
    };
    this._writeJson(this.files.bookmarks, this._cache.bookmarks);
    return this._cache.bookmarks;
  }

  addBookmark({ title, url, parentId = 'bm-folder-bar', type = 'bookmark', tags = [] }) {
    const state = this.getBookmarkState();
    const now = Date.now();
    const siblings = state.items.filter((i) => i.parentId === parentId);
    const entry = {
      id: uid(type === 'folder' ? 'bmf' : 'bm'),
      type,
      title: String(title || url || 'Untitled').trim().slice(0, 200),
      url: type === 'bookmark' ? String(url || '').trim() : undefined,
      parentId: parentId === undefined ? 'bm-folder-bar' : parentId,
      tags: Array.isArray(tags) ? tags.map((t) => String(t).trim()).filter(Boolean) : [],
      order: siblings.length,
      createdAt: now,
      updatedAt: now
    };
    state.items.push(entry);
    delete state.tombstones[entry.id];
    this.saveBookmarkState(state);
    return entry;
  }

  updateBookmark(id, patch) {
    const state = this.getBookmarkState();
    const item = state.items.find((i) => i.id === id);
    if (!item) return null;
    if (patch.title !== undefined) item.title = String(patch.title).trim().slice(0, 200);
    if (patch.url !== undefined && item.type === 'bookmark') item.url = String(patch.url).trim();
    if (patch.parentId !== undefined && patch.parentId !== id) item.parentId = patch.parentId;
    if (patch.tags !== undefined) {
      item.tags = Array.isArray(patch.tags)
        ? patch.tags.map((t) => String(t).trim()).filter(Boolean)
        : String(patch.tags).split(',').map((t) => t.trim()).filter(Boolean);
    }
    if (typeof patch.order === 'number') item.order = patch.order;
    item.updatedAt = Date.now();
    this.saveBookmarkState(state);
    return item;
  }

  deleteBookmark(id) {
    const state = this.getBookmarkState();
    // Prevent deleting root Bookmarks Bar folder
    if (id === 'bm-folder-bar') return false;
    const toRemove = new Set([id]);
    let changed = true;
    while (changed) {
      changed = false;
      for (const item of state.items) {
        if (item.parentId && toRemove.has(item.parentId) && !toRemove.has(item.id)) {
          toRemove.add(item.id);
          changed = true;
        }
      }
    }
    const now = Date.now();
    const before = state.items.length;
    state.items = state.items.filter((item) => {
      if (toRemove.has(item.id)) {
        state.tombstones[item.id] = now;
        return false;
      }
      return true;
    });
    if (state.items.length !== before) {
      this.saveBookmarkState(state);
      return true;
    }
    return false;
  }

  // ---- History ----
  getHistory() {
    if (!this._cache.history) {
      this._cache.history = this._readJson(this.files.history, []);
      if (!Array.isArray(this._cache.history)) this._cache.history = [];
    }
    return this._cache.history;
  }

  addHistory({ title, url }) {
    if (!url || url.startsWith('day://') || url.startsWith('data:') || url.startsWith('about:')) return null;
    const list = this.getHistory();
    const now = Date.now();
    const existingIdx = list.findIndex((h) => h.url === url && (now - h.visitedAt) < 120000);
    if (existingIdx >= 0) {
      const existing = list.splice(existingIdx, 1)[0];
      existing.title = title || existing.title || url;
      existing.visitedAt = now;
      existing.visitCount = (existing.visitCount || 1) + 1;
      list.unshift(existing);
    } else {
      list.unshift({
        id: uid('hist'),
        title: String(title || url).slice(0, 220),
        url,
        visitedAt: now,
        visitCount: 1
      });
    }
    this._cache.history = list.slice(0, 5000);
    this._writeJson(this.files.history, this._cache.history);
    return this._cache.history[0];
  }

  deleteHistoryItem(id) {
    const list = this.getHistory().filter((h) => h.id !== id);
    this._cache.history = list;
    this._writeJson(this.files.history, list);
  }

  deleteHistoryBulk(ids) {
    const removeSet = new Set(Array.isArray(ids) ? ids : []);
    if (removeSet.size === 0) return this.getHistory();
    const list = this.getHistory().filter((h) => !removeSet.has(h.id));
    this._cache.history = list;
    this._writeJson(this.files.history, list);
    return list;
  }

  deleteHistoryByDomain(domain) {
    const target = String(domain || '').trim().toLowerCase().replace(/^www\./, '');
    if (!target) return { removed: 0, items: this.getHistory() };
    const before = this.getHistory();
    const list = before.filter((h) => {
      try {
        const host = new URL(h.url).hostname.toLowerCase().replace(/^www\./, '');
        return host !== target && !host.endsWith(`.${target}`);
      } catch (_) {
        return true;
      }
    });
    this._cache.history = list;
    this._writeJson(this.files.history, list);
    return { removed: before.length - list.length, items: list };
  }

  getTopHistorySites(limit = 8) {
    const byHost = new Map();
    for (const h of this.getHistory()) {
      let host = '';
      try { host = new URL(h.url).hostname.toLowerCase().replace(/^www\./, ''); } catch (_) { continue; }
      if (!host) continue;
      const cur = byHost.get(host) || { host, visits: 0, lastVisited: 0, sampleUrl: h.url };
      cur.visits += h.visitCount || 1;
      if ((h.visitedAt || 0) > cur.lastVisited) {
        cur.lastVisited = h.visitedAt || 0;
        cur.sampleUrl = h.url;
      }
      byHost.set(host, cur);
    }
    return Array.from(byHost.values())
      .sort((a, b) => b.visits - a.visits || b.lastVisited - a.lastVisited)
      .slice(0, limit);
  }

  clearHistory(sinceMs = 0) {
    const list = sinceMs > 0 ? this.getHistory().filter((h) => h.visitedAt < sinceMs) : [];
    this._cache.history = list;
    this._writeJson(this.files.history, list);
  }

  // ---- Downloads history ----
  getDownloads() {
    if (!this._cache.downloads) {
      this._cache.downloads = this._readJson(this.files.downloads, []);
      if (!Array.isArray(this._cache.downloads)) this._cache.downloads = [];
    }
    return this._cache.downloads;
  }

  saveDownloads(list) {
    this._cache.downloads = (Array.isArray(list) ? list : []).slice(0, 500);
    this._writeJson(this.files.downloads, this._cache.downloads);
  }

  // ---- Workspaces ----
  getWorkspaces() {
    if (!this._cache.workspaces) {
      const loaded = this._readJson(this.files.workspaces, null);
      this._cache.workspaces = Array.isArray(loaded) && loaded.length ? loaded : structuredClone(DEFAULT_WORKSPACES);
    }
    return this._cache.workspaces;
  }

  saveWorkspaces(list) {
    this._cache.workspaces = Array.isArray(list) && list.length ? list : structuredClone(DEFAULT_WORKSPACES);
    this._writeJson(this.files.workspaces, this._cache.workspaces);
    return this._cache.workspaces;
  }

  // ---- Session Restore ----
  getSession() {
    return this._readJson(this.files.session, { tabs: [], activeTabId: null, activeWorkspaceId: 'ws-default', closedTabs: [] });
  }

  saveSession(session) {
    this._writeJson(this.files.session, session);
  }

  // ---- Notes (Vivaldi-style side notes) ----
  getNotes() {
    if (!this._cache.notes) {
      this._cache.notes = this._readJson(this.files.notes, [
        { id: 'note-welcome', title: 'Welcome to Day VBrowser Desktop', content: 'Tip: Press Ctrl+K for Quick Commands, drag tabs to stack them, or use Split View to browse two sites side by side!', url: '', createdAt: Date.now(), updatedAt: Date.now() }
      ]);
    }
    return this._cache.notes;
  }

  saveNotes(list) {
    this._cache.notes = Array.isArray(list) ? list : [];
    this._writeJson(this.files.notes, this._cache.notes);
    return this._cache.notes;
  }

  // ---- Reading List ----
  getReadingList() {
    if (!this._cache.readingList) {
      this._cache.readingList = this._readJson(this.files.readingList, []);
    }
    return this._cache.readingList;
  }

  saveReadingList(list) {
    this._cache.readingList = Array.isArray(list) ? list : [];
    this._writeJson(this.files.readingList, this._cache.readingList);
    return this._cache.readingList;
  }

  // ---- VPN Configs ----
  getVpnState() {
    if (!this._cache.vpn) {
      this._cache.vpn = this._readJson(this.files.vpn, {
        wgProfiles: [],
        ovpnProfiles: [],
        mirrorUrl: '',
        cachedServers: [],
        cacheTime: 0,
        lastActiveProfile: null
      });
    }
    return this._cache.vpn;
  }

  saveVpnState(state) {
    this._cache.vpn = state;
    this._writeJson(this.files.vpn, state);
    return state;
  }

  // ---- Threat Feed Cache ----
  getThreatCache() {
    return this._readJson(this.files.threatCache, { hosts: [], updatedAt: 0, source: 'seed' });
  }

  saveThreatCache(cache) {
    this._writeJson(this.files.threatCache, cache);
  }
}

module.exports = { BrowserStore, uid };
