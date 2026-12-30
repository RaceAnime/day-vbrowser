'use strict';

const fs = require('fs');
const path = require('path');
const http = require('http');
const https = require('https');
const os = require('os');
const { uid } = require('./store');

function getDefaultDownloadDir() {
  return path.join(os.homedir(), 'Downloads', 'DayVBrowser');
}

function sanitizeFilename(name) {
  const clean = String(name || 'download.bin')
    .replace(/[<>:"/\\|?*\x00-\x1F]/g, '_')
    .replace(/\.+$/, '')
    .trim();
  return clean.slice(0, 180) || 'download.bin';
}

function uniqueFilePath(dir, fileName) {
  fs.mkdirSync(dir, { recursive: true });
  const safe = sanitizeFilename(fileName);
  const ext = path.extname(safe);
  const base = safe.slice(0, safe.length - ext.length);
  let candidate = path.join(dir, safe);
  let i = 1;
  while (fs.existsSync(candidate)) {
    candidate = path.join(dir, `${base} (${i})${ext}`);
    i++;
  }
  return candidate;
}

function inferFilenameFromUrl(rawUrl, contentDisp = '') {
  if (contentDisp) {
    const mStar = contentDisp.match(/filename\*\s*=\s*UTF-8''([^;]+)/i);
    if (mStar) return sanitizeFilename(decodeURIComponent(mStar[1]));
    const m = contentDisp.match(/filename\s*=\s*"?([^";]+)"?/i);
    if (m) return sanitizeFilename(m[1]);
  }
  try {
    const u = new URL(rawUrl);
    const last = decodeURIComponent(u.pathname.split('/').pop() || '');
    if (last && last.includes('.')) return sanitizeFilename(last);
  } catch (_) {}
  return `download_${Date.now().toString(36)}.bin`;
}

function probeUrl(rawUrl, headers = {}, redirects = 0) {
  return new Promise((resolve, reject) => {
    if (redirects > 6) return reject(new Error('Too many redirects'));
    const u = new URL(rawUrl);
    const mod = u.protocol === 'https:' ? https : http;
    const req = mod.request({
      hostname: u.hostname,
      port: u.port || (u.protocol === 'https:' ? 443 : 80),
      path: `${u.pathname}${u.search}`,
      method: 'HEAD',
      headers: { 'User-Agent': 'Mozilla/5.0 DayVBrowser/1.0', ...headers },
      timeout: 12000
    }, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
        const nextUrl = new URL(res.headers.location, rawUrl).toString();
        probeUrl(nextUrl, headers, redirects + 1).then(resolve, reject);
        return;
      }
      resolve({
        url: rawUrl,
        status: res.statusCode,
        totalBytes: Number(res.headers['content-length']) || 0,
        acceptRanges: String(res.headers['accept-ranges'] || '').toLowerCase().includes('bytes'),
        contentType: res.headers['content-type'] || '',
        contentDisposition: res.headers['content-disposition'] || ''
      });
    });
    req.on('error', reject);
    req.on('timeout', () => req.destroy(new Error('Probe timeout')));
    req.end();
  });
}

class DownloadEngine {
  constructor(store, shieldEngine, onEvent = () => {}) {
    this.store = store;
    this.shield = shieldEngine;
    this.onEvent = onEvent;
    this.downloads = this.store.getDownloads();
    this.activeControllers = new Map(); // id -> { pause, cancel, electronItem? }
    this._speedSamples = new Map();
    this._lastPersist = 0;

    // Mark any leftover in-progress items from a crash as paused so user can resume
    let changed = false;
    for (const d of this.downloads) {
      if (d.status === 'downloading') {
        d.status = 'paused';
        changed = true;
      }
    }
    if (changed) this.store.saveDownloads(this.downloads);
  }

  getDownloadDir() {
    const custom = (this.store.getSettings().downloadDir || '').trim();
    const dir = custom || getDefaultDownloadDir();
    fs.mkdirSync(dir, { recursive: true });
    return dir;
  }

  list() {
    return this.downloads;
  }

  _persist(force = false) {
    const now = Date.now();
    if (!force && now - this._lastPersist < 700) return;
    this._lastPersist = now;
    this.store.saveDownloads(this.downloads);
  }

  _emit(item, forcePersist = false) {
    this._persist(forcePersist);
    this.onEvent('download:update', item);
  }

  _updateSpeed(item) {
    const now = Date.now();
    const prev = this._speedSamples.get(item.id) || { bytes: item.receivedBytes, ts: now };
    const dt = (now - prev.ts) / 1000;
    if (dt >= 0.4) {
      const db = Math.max(0, item.receivedBytes - prev.bytes);
      item.speedBps = Math.round(db / dt);
      item.etaSec = item.totalBytes > 0 && item.speedBps > 0
        ? Math.ceil((item.totalBytes - item.receivedBytes) / item.speedBps)
        : 0;
      this._speedSamples.set(item.id, { bytes: item.receivedBytes, ts: now });
    }
  }

  /**
   * Registers a Chromium native downloadItem while capturing the exact sourcePageUrl
   * so "Open Webpage" works immediately during and after the download.
   */
  trackElectronDownload(item, sourcePageUrl = '') {
    const id = uid('dl');
    const url = item.getURL();
    const fileName = sanitizeFilename(item.getFilename() || inferFilenameFromUrl(url));
    const saveDir = this.getDownloadDir();
    const ask = this.store.getSettings().askDownloadLocation;
    const targetPath = uniqueFilePath(saveDir, fileName);

    if (!ask) {
      item.setSavePath(targetPath);
    }

    const record = {
      id,
      engine: 'chromium',
      url,
      sourcePageUrl: sourcePageUrl || (item.getURLChain && item.getURLChain()[0]) || '',
      fileName: path.basename(targetPath),
      savePath: targetPath,
      mime: item.getMimeType() || '',
      totalBytes: item.getTotalBytes() || 0,
      receivedBytes: item.getReceivedBytes() || 0,
      speedBps: 0,
      etaSec: 0,
      threads: 1,
      status: 'downloading',
      error: '',
      security: null,
      createdAt: Date.now(),
      completedAt: 0
    };

    this.downloads.unshift(record);
    this.activeControllers.set(id, {
      pause: () => { try { item.pause(); record.status = 'paused'; record.speedBps = 0; this._emit(record, true); } catch (_) {} },
      resume: () => { try { item.resume(); record.status = 'downloading'; this._emit(record, true); } catch (_) {} },
      cancel: () => { try { item.cancel(); record.status = 'canceled'; record.speedBps = 0; this._emit(record, true); } catch (_) {} },
      electronItem: item
    });

    this._emit(record, true);
    this.onEvent('download:started', record);

    item.on('updated', (_ev, state) => {
      record.savePath = item.getSavePath() || record.savePath;
      record.fileName = path.basename(record.savePath);
      record.receivedBytes = item.getReceivedBytes();
      record.totalBytes = item.getTotalBytes();
      if (state === 'interrupted') {
        record.status = 'paused';
        record.speedBps = 0;
      } else if (item.isPaused()) {
        record.status = 'paused';
        record.speedBps = 0;
      } else {
        record.status = 'downloading';
        this._updateSpeed(record);
      }
      this._emit(record, false);
    });

    item.once('done', async (_ev, state) => {
      this.activeControllers.delete(id);
      this._speedSamples.delete(id);
      record.savePath = item.getSavePath() || record.savePath;
      record.fileName = path.basename(record.savePath);
      record.speedBps = 0;
      record.etaSec = 0;
      if (state === 'completed') {
        record.status = 'completed';
        record.receivedBytes = record.totalBytes || record.receivedBytes;
        record.completedAt = Date.now();
        if (this.shield) {
          record.security = await this.shield.scanDownload(record.savePath, record.fileName, record.url, record.sourcePageUrl);
        }
      } else if (state === 'cancelled') {
        record.status = 'canceled';
      } else {
        record.status = 'failed';
        record.error = `Download ${state}`;
      }
      this._emit(record, true);
      this.onEvent('download:done', record);
    });

    return record;
  }

  /**
   * 16x multi-threaded parallel HTTP Range downloader with automatic fallback to single-stream.
   */
  async startParallelDownload({ url, fileName = '', sourcePageUrl = '', referer = '', origin = '', cookie = '', threads = 0 }) {
    const requestedThreads = Math.max(1, Math.min(16, Number(threads) || this.store.getSettings().downloadThreads || 8));
    const headers = { 'User-Agent': 'Mozilla/5.0 DayVBrowser/1.0' };
    if (referer) headers.Referer = referer;
    if (origin) headers.Origin = origin;
    if (cookie) headers.Cookie = cookie;

    let meta = { url, totalBytes: 0, acceptRanges: false, contentType: '', contentDisposition: '' };
    try {
      meta = await probeUrl(url, headers);
    } catch (_) {}

    const inferredName = sanitizeFilename(fileName || inferFilenameFromUrl(meta.url, meta.contentDisposition));
    const savePath = uniqueFilePath(this.getDownloadDir(), inferredName);
    const id = uid('dl');
    const useThreads = (meta.acceptRanges && meta.totalBytes > 512 * 1024) ? requestedThreads : 1;

    const record = {
      id,
      engine: 'parallel',
      url: meta.url,
      sourcePageUrl: sourcePageUrl || referer || '',
      fileName: path.basename(savePath),
      savePath,
      mime: meta.contentType || '',
      totalBytes: meta.totalBytes || 0,
      receivedBytes: 0,
      speedBps: 0,
      etaSec: 0,
      threads: useThreads,
      status: 'downloading',
      error: '',
      security: null,
      createdAt: Date.now(),
      completedAt: 0
    };

    this.downloads.unshift(record);
    this._emit(record, true);
    this.onEvent('download:started', record);

    const ctrl = { aborted: false, reqs: [] };
    this.activeControllers.set(id, {
      pause: () => {
        ctrl.aborted = true;
        ctrl.reqs.forEach((r) => { try { r.destroy(); } catch (_) {} });
        record.status = 'paused';
        record.speedBps = 0;
        this._emit(record, true);
      },
      resume: () => {
        this.startParallelDownload({ url: record.url, fileName: record.fileName, sourcePageUrl: record.sourcePageUrl, referer, origin, cookie, threads: record.threads });
      },
      cancel: () => {
        ctrl.aborted = true;
        ctrl.reqs.forEach((r) => { try { r.destroy(); } catch (_) {} });
        record.status = 'canceled';
        record.speedBps = 0;
        this._emit(record, true);
      }
    });

    try {
      if (useThreads > 1) {
        const partDir = `${savePath}.parts`;
        fs.mkdirSync(partDir, { recursive: true });
        const chunkSize = Math.ceil(meta.totalBytes / useThreads);
        const progress = new Array(useThreads).fill(0);

        const downloadChunk = (idx) => new Promise((resolve, reject) => {
          const start = idx * chunkSize;
          const end = Math.min(meta.totalBytes - 1, (idx + 1) * chunkSize - 1);
          const partFile = path.join(partDir, `part-${idx}`);
          const u = new URL(meta.url);
          const mod = u.protocol === 'https:' ? https : http;
          const req = mod.get({
            hostname: u.hostname,
            port: u.port || (u.protocol === 'https:' ? 443 : 80),
            path: `${u.pathname}${u.search}`,
            headers: { ...headers, Range: `bytes=${start}-${end}` },
            timeout: 30000
          }, (res) => {
            if (res.statusCode !== 206 && res.statusCode !== 200) {
              reject(new Error(`Chunk HTTP ${res.statusCode}`));
              return;
            }
            const ws = fs.createWriteStream(partFile);
            res.on('data', (buf) => {
              if (ctrl.aborted) { req.destroy(); ws.destroy(); return; }
              progress[idx] += buf.length;
              record.receivedBytes = progress.reduce((a, b) => a + b, 0);
              this._updateSpeed(record);
              this._emit(record, false);
            });
            res.pipe(ws);
            ws.on('finish', () => ws.close(resolve));
            ws.on('error', reject);
          });
          ctrl.reqs.push(req);
          req.on('error', (err) => { if (!ctrl.aborted) reject(err); else resolve(); });
        });

        await Promise.all(Array.from({ length: useThreads }, (_, i) => downloadChunk(i)));
        if (ctrl.aborted) return record;

        // Merge parts sequentially into final file
        const out = fs.createWriteStream(savePath);
        for (let i = 0; i < useThreads; i++) {
          const pf = path.join(partDir, `part-${i}`);
          await new Promise((resolve, reject) => {
            const rs = fs.createReadStream(pf);
            rs.pipe(out, { end: false });
            rs.on('end', resolve);
            rs.on('error', reject);
          });
        }
        await new Promise((resolve) => out.end(resolve));
        fs.rmSync(partDir, { recursive: true, force: true });
      } else {
        await new Promise((resolve, reject) => {
          const follow = (curUrl, hops = 0) => {
            if (hops > 6) return reject(new Error('Too many redirects'));
            const u = new URL(curUrl);
            const mod = u.protocol === 'https:' ? https : http;
            const req = mod.get({
              hostname: u.hostname,
              port: u.port || (u.protocol === 'https:' ? 443 : 80),
              path: `${u.pathname}${u.search}`,
              headers,
              timeout: 30000
            }, (res) => {
              if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
                follow(new URL(res.headers.location, curUrl).toString(), hops + 1);
                return;
              }
              if (res.statusCode < 200 || res.statusCode >= 300) {
                reject(new Error(`HTTP ${res.statusCode}`));
                return;
              }
              record.totalBytes = Number(res.headers['content-length']) || record.totalBytes;
              const ws = fs.createWriteStream(savePath);
              res.on('data', (buf) => {
                if (ctrl.aborted) { req.destroy(); ws.destroy(); return; }
                record.receivedBytes += buf.length;
                this._updateSpeed(record);
                this._emit(record, false);
              });
              res.pipe(ws);
              ws.on('finish', () => ws.close(resolve));
              ws.on('error', reject);
            });
            ctrl.reqs.push(req);
            req.on('error', (err) => { if (!ctrl.aborted) reject(err); else resolve(); });
          };
          follow(meta.url);
        });
      }

      if (ctrl.aborted) return record;
      record.status = 'completed';
      record.completedAt = Date.now();
      record.speedBps = 0;
      record.etaSec = 0;
      if (this.shield) {
        record.security = await this.shield.scanDownload(record.savePath, record.fileName, record.url, record.sourcePageUrl);
      }
      this._emit(record, true);
      this.onEvent('download:done', record);
    } catch (e) {
      if (!ctrl.aborted) {
        record.status = 'failed';
        record.error = e.message;
        record.speedBps = 0;
        this._emit(record, true);
      }
    } finally {
      this.activeControllers.delete(id);
      this._speedSamples.delete(id);
    }
    return record;
  }

  pause(id) {
    const c = this.activeControllers.get(id);
    if (c && c.pause) c.pause();
    return this.downloads.find((d) => d.id === id) || null;
  }

  resume(id) {
    const c = this.activeControllers.get(id);
    if (c && c.resume) { c.resume(); return true; }
    const item = this.downloads.find((d) => d.id === id);
    if (item && item.url && item.status !== 'completed') {
      this.startParallelDownload({ url: item.url, fileName: item.fileName, sourcePageUrl: item.sourcePageUrl, threads: item.threads });
      return true;
    }
    return false;
  }

  cancel(id) {
    const c = this.activeControllers.get(id);
    if (c && c.cancel) c.cancel();
    return this.downloads.find((d) => d.id === id) || null;
  }

  remove(id) {
    this.cancel(id);
    this.downloads = this.downloads.filter((d) => d.id !== id);
    this.store.saveDownloads(this.downloads);
    this.onEvent('download:list', this.downloads);
    return this.downloads;
  }

  clearCompleted() {
    this.downloads = this.downloads.filter((d) => d.status === 'downloading' || d.status === 'paused');
    this.store.saveDownloads(this.downloads);
    this.onEvent('download:list', this.downloads);
    return this.downloads;
  }
}

module.exports = { DownloadEngine, getDefaultDownloadDir, sanitizeFilename, inferFilenameFromUrl };
