'use strict';

const fs = require('fs');
const http = require('http');
const https = require('https');
const os = require('os');
const crypto = require('crypto');
const QRCode = require('qrcode');
const { deriveKey, encryptJson, decryptJson } = require('./password-manager');

const SYNC_FORMAT_VERSION = 1;

// Human-readable words for generating memorable 12-word sync passkeys
const PASSKEY_WORDS = [
  'cyan', 'shield', 'orbit', 'falcon', 'ember', 'quartz', 'river', 'nova',
  'apex', 'cobalt', 'prism', 'harbor', 'atlas', 'frost', 'spark', 'cedar',
  'ridge', 'comet', 'beacon', 'vortex', 'pulse', 'signal', 'cipher', 'vault',
  'anchor', 'horizon', 'zephyr', 'solar', 'matrix', 'aurora', 'vector', 'lantern',
  'glacier', 'phoenix', 'lotus', 'marble', 'canyon', 'timber', 'summit', 'mirror',
  'bridge', 'echo', 'flint', 'grain', 'haven', 'ivory', 'juniper', 'kestrel'
];

function generateSyncPasskey() {
  const words = [];
  for (let i = 0; i < 6; i++) {
    words.push(PASSKEY_WORDS[crypto.randomInt(0, PASSKEY_WORDS.length)]);
  }
  const code = crypto.randomInt(1000, 9999);
  return `${words.join('-')}-${code}`;
}

function getLocalIpv4() {
  const nets = os.networkInterfaces();
  for (const name of Object.keys(nets)) {
    for (const net of nets[name] || []) {
      if (net.family === 'IPv4' && !net.internal) return net.address;
    }
  }
  return '127.0.0.1';
}

/**
 * Encrypts a sync payload into a zero-knowledge envelope using the user's Sync Passkey.
 * Nobody (not even a cloud relay, WebDAV host, or GitHub Gist) can read the contents without the passkey.
 */
function sealSyncBundle(payload, passkey) {
  if (!passkey || String(passkey).trim().length < 6) {
    throw new Error('Sync passkey must be at least 6 characters');
  }
  const salt = crypto.randomBytes(16);
  const key = deriveKey(passkey.trim(), salt);
  const envelope = encryptJson(payload, key);
  const keyFingerprint = crypto.createHash('sha256').update(key).digest('hex').slice(0, 16);
  return {
    format: 'day-vbrowser-sync',
    version: SYNC_FORMAT_VERSION,
    salt: salt.toString('base64'),
    fingerprint: keyFingerprint,
    updatedAt: Date.now(),
    envelope
  };
}

function openSyncBundle(bundle, passkey) {
  if (!bundle || bundle.format !== 'day-vbrowser-sync' || !bundle.envelope || !bundle.salt) {
    throw new Error('Invalid Day VBrowser sync bundle format');
  }
  const key = deriveKey(String(passkey || '').trim(), Buffer.from(bundle.salt, 'base64'));
  try {
    return decryptJson(bundle.envelope, key);
  } catch (_) {
    throw new Error('Wrong sync passkey or corrupted sync bundle');
  }
}

/**
 * Deterministic LWW-element-set merge with tombstones so concurrent edits
 * across devices never accidentally resurrect deleted items or drop new ones.
 */
function mergeCollections(local = { items: [], tombstones: {} }, remote = { items: [], tombstones: {} }) {
  const tombstones = { ...(local.tombstones || {}) };
  for (const [id, ts] of Object.entries(remote.tombstones || {})) {
    if (!tombstones[id] || ts > tombstones[id]) tombstones[id] = ts;
  }

  const byId = new Map();
  for (const item of [...(local.items || []), ...(remote.items || [])]) {
    if (!item || !item.id) continue;
    const deletedAt = tombstones[item.id] || 0;
    const itemTs = item.updatedAt || item.createdAt || 0;
    if (deletedAt > itemTs) continue;
    const prev = byId.get(item.id);
    if (!prev || itemTs >= (prev.updatedAt || prev.createdAt || 0)) {
      byId.set(item.id, item);
    }
  }

  return {
    items: Array.from(byId.values()),
    tombstones
  };
}

function mergeSettings(localSettings, remoteSettings) {
  const localTs = localSettings._syncUpdatedAt || 0;
  const remoteTs = remoteSettings._syncUpdatedAt || 0;
  if (remoteTs <= localTs) return { ...localSettings };
  // Never overwrite local secret API keys or sync credentials
  const protectedKeys = new Set([
    'virusTotalApiKey', 'totalBlocked', 'totalMalwareBlocked',
    'totalParamsStripped', 'totalHttpsUpgrades', 'downloadDir',
    'syncEnabled', 'syncMode', 'syncUrl', 'syncUsername', 'syncGistId'
  ]);
  const merged = { ...localSettings };
  for (const [k, v] of Object.entries(remoteSettings)) {
    if (!protectedKeys.has(k)) merged[k] = v;
  }
  return merged;
}

function httpRequestJson(urlStr, method = 'GET', body = null, headers = {}) {
  return new Promise((resolve, reject) => {
    const u = new URL(urlStr);
    const mod = u.protocol === 'https:' ? https : http;
    const payload = body ? (typeof body === 'string' ? body : JSON.stringify(body)) : null;
    const reqHeaders = {
      'User-Agent': 'DayVBrowser-Sync/1.0',
      ...headers
    };
    if (payload) reqHeaders['Content-Length'] = Buffer.byteLength(payload);
    const req = mod.request({
      hostname: u.hostname,
      port: u.port || (u.protocol === 'https:' ? 443 : 80),
      path: `${u.pathname}${u.search}`,
      method,
      headers: reqHeaders,
      timeout: 15000
    }, (res) => {
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => {
        const text = Buffer.concat(chunks).toString('utf8');
        resolve({ status: res.statusCode, text, headers: res.headers });
      });
    });
    req.on('error', reject);
    req.on('timeout', () => req.destroy(new Error('Sync request timed out')));
    if (payload) req.write(payload);
    req.end();
  });
}

class SyncEngine {
  constructor(store, passwordManager, safeStorage = null, onEvent = () => {}) {
    this.store = store;
    this.passwordManager = passwordManager;
    this.safeStorage = safeStorage;
    this.onEvent = onEvent;
    this.lanServer = null;
    this.lanPort = 0;
    this.lanPairCode = '';
    this.lastSyncAt = 0;
    this.lastStatus = 'Idle';
    this._cachedPasskey = '';
    this._cachedToken = '';
  }

  setPasskey(passkey) {
    this._cachedPasskey = String(passkey || '').trim();
    return { ok: true, hasPasskey: this._cachedPasskey.length >= 6 };
  }

  setAccountToken(token) {
    this._cachedToken = String(token || '').trim();
    return { ok: true, hasToken: this._cachedToken.length > 0 };
  }

  buildLocalPayload(openTabs = []) {
    const s = this.store.getSettings();
    const payload = {
      exportedAt: Date.now(),
      deviceName: os.hostname(),
      platform: process.platform
    };
    if (s.syncIncludeBookmarks) {
      payload.bookmarks = this.store.getBookmarkState();
    }
    if (s.syncIncludePasswords) {
      const snap = this.passwordManager.getSyncSnapshot();
      if (snap) payload.passwords = snap;
    }
    if (s.syncIncludeSettings) {
      payload.settings = { ...s, _syncUpdatedAt: Date.now() };
    }
    if (s.syncIncludeHistory) {
      payload.history = this.store.getHistory().slice(0, 500);
    }
    if (s.syncIncludeVpnConfigs) {
      const vpn = this.store.getVpnState();
      payload.vpn = {
        wgProfiles: vpn.wgProfiles || [],
        ovpnProfiles: vpn.ovpnProfiles || []
      };
    }
    if (s.syncIncludeTabs && Array.isArray(openTabs)) {
      payload.tabs = openTabs.filter((t) => t.url && !t.isPrivate).map((t) => ({ title: t.title, url: t.url }));
    }
    return payload;
  }

  applyMergedPayload(remotePayload) {
    const stats = { bookmarks: 0, passwords: 0, history: 0, settings: false, vpn: 0 };
    const s = this.store.getSettings();

    if (s.syncIncludeBookmarks && remotePayload.bookmarks) {
      const merged = mergeCollections(this.store.getBookmarkState(), remotePayload.bookmarks);
      this.store.saveBookmarkState(merged);
      stats.bookmarks = merged.items.length;
    }

    if (s.syncIncludePasswords && remotePayload.passwords && !this.passwordManager.isLocked()) {
      const localSnap = this.passwordManager.getSyncSnapshot();
      const merged = mergeCollections(localSnap, remotePayload.passwords);
      this.passwordManager.applySyncSnapshot(merged);
      stats.passwords = merged.items.length;
    }

    if (s.syncIncludeSettings && remotePayload.settings) {
      const nextSettings = mergeSettings(this.store.getSettings(), remotePayload.settings);
      this.store.updateSettings(nextSettings);
      stats.settings = true;
    }

    if (s.syncIncludeHistory && Array.isArray(remotePayload.history)) {
      const local = this.store.getHistory();
      const byUrl = new Map();
      for (const h of [...local, ...remotePayload.history]) {
        const key = `${h.url}::${Math.floor((h.visitedAt || 0) / 60000)}`;
        if (!byUrl.has(key)) byUrl.set(key, h);
      }
      const mergedHist = Array.from(byUrl.values()).sort((a, b) => (b.visitedAt || 0) - (a.visitedAt || 0)).slice(0, 5000);
      this.store._cache.history = mergedHist;
      this.store._writeJson(this.store.files.history, mergedHist);
      stats.history = mergedHist.length;
    }

    if (s.syncIncludeVpnConfigs && remotePayload.vpn) {
      const vpnState = this.store.getVpnState();
      const mergeById = (a = [], b = []) => {
        const m = new Map();
        for (const item of [...a, ...b]) {
          const prev = m.get(item.id);
          if (!prev || (item.updatedAt || 0) >= (prev.updatedAt || 0)) m.set(item.id, item);
        }
        return Array.from(m.values());
      };
      vpnState.wgProfiles = mergeById(vpnState.wgProfiles, remotePayload.vpn.wgProfiles);
      vpnState.ovpnProfiles = mergeById(vpnState.ovpnProfiles, remotePayload.vpn.ovpnProfiles);
      this.store.saveVpnState(vpnState);
      stats.vpn = vpnState.wgProfiles.length + vpnState.ovpnProfiles.length;
    }

    this.lastSyncAt = Date.now();
    this.lastStatus = `Synced at ${new Date(this.lastSyncAt).toLocaleTimeString()}`;
    this.onEvent('sync:updated', { stats, lastSyncAt: this.lastSyncAt, status: this.lastStatus });
    return { ok: true, stats, lastSyncAt: this.lastSyncAt };
  }

  exportBundleToFile(filePath, passkey, openTabs = []) {
    const pk = passkey || this._cachedPasskey;
    const payload = this.buildLocalPayload(openTabs);
    const bundle = sealSyncBundle(payload, pk);
    fs.writeFileSync(filePath, JSON.stringify(bundle, null, 2), 'utf8');
    this.lastSyncAt = Date.now();
    this.lastStatus = `Exported encrypted sync bundle`;
    return { ok: true, filePath, fingerprint: bundle.fingerprint };
  }

  importBundleFromFile(filePath, passkey) {
    const pk = passkey || this._cachedPasskey;
    const bundle = JSON.parse(fs.readFileSync(filePath, 'utf8'));
    const remote = openSyncBundle(bundle, pk);
    return this.applyMergedPayload(remote);
  }

  /**
   * Starts a local encrypted LAN P2P sync server with QR pairing so two devices on
   * the same Wi-Fi can exchange end-to-end encrypted data with zero cloud accounts.
   */
  async startLanSyncHost(passkey, openTabs = []) {
    await this.stopLanSyncHost();
    const pk = passkey || this._cachedPasskey;
    if (!pk || pk.length < 6) throw new Error('Enter a sync passkey (min 6 chars) before starting LAN sync.');
    this._cachedPasskey = pk;
    this.lanPairCode = crypto.randomInt(100000, 999999).toString();

    return new Promise((resolve, reject) => {
      const server = http.createServer((req, res) => {
        res.setHeader('Content-Type', 'application/json');
        const u = new URL(req.url, 'http://localhost');
        if (u.searchParams.get('pair') !== this.lanPairCode) {
          res.writeHead(403);
          res.end(JSON.stringify({ error: 'Invalid pairing code' }));
          return;
        }
        if (req.method === 'GET' && u.pathname === '/sync') {
          const bundle = sealSyncBundle(this.buildLocalPayload(openTabs), this._cachedPasskey);
          res.writeHead(200);
          res.end(JSON.stringify(bundle));
          return;
        }
        if (req.method === 'POST' && u.pathname === '/sync') {
          const chunks = [];
          req.on('data', (c) => chunks.push(c));
          req.on('end', () => {
            try {
              const incomingBundle = JSON.parse(Buffer.concat(chunks).toString('utf8'));
              const remotePayload = openSyncBundle(incomingBundle, this._cachedPasskey);
              const result = this.applyMergedPayload(remotePayload);
              const replyBundle = sealSyncBundle(this.buildLocalPayload(openTabs), this._cachedPasskey);
              res.writeHead(200);
              res.end(JSON.stringify({ ok: true, result, bundle: replyBundle }));
            } catch (e) {
              res.writeHead(400);
              res.end(JSON.stringify({ error: e.message }));
            }
          });
          return;
        }
        res.writeHead(404);
        res.end(JSON.stringify({ error: 'Not found' }));
      });
      server.on('error', reject);
      server.listen(0, '0.0.0.0', async () => {
        this.lanServer = server;
        this.lanPort = server.address().port;
        const url = `http://${getLocalIpv4()}:${this.lanPort}/sync?pair=${this.lanPairCode}`;
        const qrDataUrl = await QRCode.toDataURL(url, { width: 220, margin: 1, color: { dark: '#03151F', light: '#F0F9FF' } });
        resolve({ ok: true, url, pairCode: this.lanPairCode, qrDataUrl, port: this.lanPort });
      });
    });
  }

  stopLanSyncHost() {
    return new Promise((resolve) => {
      if (!this.lanServer) return resolve();
      this.lanServer.close(() => {
        this.lanServer = null;
        this.lanPort = 0;
        resolve();
      });
    });
  }

  async syncWithLanPeer(peerUrl, passkey, openTabs = []) {
    const pk = passkey || this._cachedPasskey;
    const localBundle = sealSyncBundle(this.buildLocalPayload(openTabs), pk);
    const resp = await httpRequestJson(peerUrl, 'POST', localBundle, { 'Content-Type': 'application/json' });
    if (resp.status !== 200) throw new Error(`LAN sync failed (HTTP ${resp.status}): ${resp.text}`);
    const data = JSON.parse(resp.text);
    const remotePayload = openSyncBundle(data.bundle, pk);
    return this.applyMergedPayload(remotePayload);
  }

  /**
   * Account Linking via GitHub Gist (zero-knowledge encrypted private gist!)
   * OR WebDAV (Nextcloud / ownCloud / self-hosted endpoint).
   */
  async syncWithGitHubGist({ token, gistId, passkey, openTabs = [] }) {
    const tk = token || this._cachedToken;
    const pk = passkey || this._cachedPasskey;
    if (!tk) throw new Error('GitHub Personal Access Token (gist scope) required for account linking.');
    if (!pk || pk.length < 6) throw new Error('Enter your Sync Passkey (min 6 chars).');
    this._cachedToken = tk;
    this._cachedPasskey = pk;

    const headers = {
      Authorization: `Bearer ${tk}`,
      Accept: 'application/vnd.github+json',
      'Content-Type': 'application/json'
    };

    const effectiveGistId = (gistId || this.store.getSettings().syncGistId || '').trim();
    if (effectiveGistId) {
      const getResp = await httpRequestJson(`https://api.github.com/gists/${effectiveGistId}`, 'GET', null, headers);
      if (getResp.status === 200) {
        const gist = JSON.parse(getResp.text);
        const content = gist?.files?.['day-vbrowser-sync.dvbsync']?.content;
        if (content) {
          const remote = openSyncBundle(JSON.parse(content), pk);
          this.applyMergedPayload(remote);
        }
      } else if (getResp.status !== 404) {
        throw new Error(`GitHub Gist fetch failed (HTTP ${getResp.status})`);
      }
    }

    const sealed = sealSyncBundle(this.buildLocalPayload(openTabs), pk);
    const body = {
      description: 'Day VBrowser Zero-Knowledge Encrypted Sync Vault',
      public: false,
      files: {
        'day-vbrowser-sync.dvbsync': { content: JSON.stringify(sealed) }
      }
    };

    const saveResp = effectiveGistId
      ? await httpRequestJson(`https://api.github.com/gists/${effectiveGistId}`, 'PATCH', body, headers)
      : await httpRequestJson('https://api.github.com/gists', 'POST', body, headers);

    if (saveResp.status < 200 || saveResp.status >= 300) {
      throw new Error(`GitHub Gist sync write failed (HTTP ${saveResp.status})`);
    }
    const savedGist = JSON.parse(saveResp.text);
    this.store.updateSettings({ syncGistId: savedGist.id, syncMode: 'gist', syncEnabled: true });
    this.lastSyncAt = Date.now();
    this.lastStatus = `Synced via GitHub (${savedGist.id.slice(0, 8)})`;
    return { ok: true, gistId: savedGist.id, fingerprint: sealed.fingerprint, lastSyncAt: this.lastSyncAt };
  }

  async syncWithWebDav({ url, username, password, passkey, openTabs = [] }) {
    const pk = passkey || this._cachedPasskey;
    const targetUrl = String(url || this.store.getSettings().syncUrl || '').trim();
    if (!targetUrl) throw new Error('WebDAV URL required (e.g. https://cloud.example.com/remote.php/dav/files/user/dayvbrowser.dvbsync)');
    const headers = { 'Content-Type': 'application/json' };
    if (username || password) {
      headers.Authorization = 'Basic ' + Buffer.from(`${username || ''}:${password || ''}`).toString('base64');
    }

    // Pull existing remote bundle if present
    try {
      const getResp = await httpRequestJson(targetUrl, 'GET', null, headers);
      if (getResp.status === 200 && getResp.text.trim()) {
        const remote = openSyncBundle(JSON.parse(getResp.text), pk);
        this.applyMergedPayload(remote);
      }
    } catch (_) {}

    // Push merged encrypted bundle
    const sealed = sealSyncBundle(this.buildLocalPayload(openTabs), pk);
    const putResp = await httpRequestJson(targetUrl, 'PUT', JSON.stringify(sealed), headers);
    if (putResp.status < 200 || putResp.status >= 300) {
      throw new Error(`WebDAV upload failed (HTTP ${putResp.status})`);
    }
    this.store.updateSettings({ syncUrl: targetUrl, syncUsername: username || '', syncMode: 'webdav', syncEnabled: true });
    this.lastSyncAt = Date.now();
    this.lastStatus = 'Synced via WebDAV';
    return { ok: true, fingerprint: sealed.fingerprint, lastSyncAt: this.lastSyncAt };
  }

  getStatus() {
    const s = this.store.getSettings();
    return {
      enabled: s.syncEnabled,
      mode: s.syncMode,
      url: s.syncUrl,
      username: s.syncUsername,
      gistId: s.syncGistId,
      hasPasskey: this._cachedPasskey.length >= 6,
      hasToken: this._cachedToken.length > 0,
      lanRunning: Boolean(this.lanServer),
      lanPort: this.lanPort,
      lastSyncAt: this.lastSyncAt,
      lastStatus: this.lastStatus,
      includeBookmarks: s.syncIncludeBookmarks,
      includePasswords: s.syncIncludePasswords,
      includeSettings: s.syncIncludeSettings,
      includeHistory: s.syncIncludeHistory,
      includeVpnConfigs: s.syncIncludeVpnConfigs,
      includeTabs: s.syncIncludeTabs
    };
  }
}

module.exports = {
  SyncEngine,
  generateSyncPasskey,
  sealSyncBundle,
  openSyncBundle,
  mergeCollections,
  mergeSettings
};
