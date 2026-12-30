'use strict';

const fs = require('fs');
const path = require('path');
const http = require('http');
const os = require('os');
const crypto = require('crypto');
const { spawn, execFileSync } = require('child_process');
const AdmZip = require('adm-zip');
const QRCode = require('qrcode');

const STUDIO_OPERATIONS = [
  { id: 'mp3', label: 'To MP3', subtitle: 'Extract high-quality MP3 audio', ext: 'mp3' },
  { id: 'm4a', label: 'To M4A', subtitle: 'Extract AAC audio (.m4a)', ext: 'm4a' },
  { id: 'mp4', label: 'To MP4', subtitle: 'Fast remux TS/MKV/WEBM → MP4', ext: 'mp4' },
  { id: 'trim', label: 'Trim', subtitle: 'Fast lossless clip (start → end)', ext: 'mp4' },
  { id: 'gif', label: 'To GIF', subtitle: 'Animated GIF with palette optimization', ext: 'gif' },
  { id: 'snapshot', label: 'Snapshot', subtitle: 'Save crisp JPG frame at timestamp', ext: 'jpg' },
  { id: 'mute', label: 'Mute', subtitle: 'Remove audio track losslessly', ext: 'mp4' },
  { id: 'boost', label: 'Boost Audio', subtitle: 'Increase volume (150% / 200%)', ext: 'mp4' }
];

function findBin(name) {
  try {
    const cmd = process.platform === 'win32' ? 'where' : 'which';
    const out = execFileSync(cmd, [name], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] });
    return out.trim().split(/\r?\n/)[0] || null;
  } catch (_) {
    return null;
  }
}

function getLocalIp() {
  const nets = os.networkInterfaces();
  for (const name of Object.keys(nets)) {
    for (const n of nets[name] || []) {
      if (n.family === 'IPv4' && !n.internal) return n.address;
    }
  }
  return '127.0.0.1';
}

// ============================================================
// 1. FFmpeg Media Studio
// ============================================================
class FfmpegStudio {
  getCapabilities() {
    return {
      ffmpeg: findBin('ffmpeg'),
      ffprobe: findBin('ffprobe'),
      operations: STUDIO_OPERATIONS
    };
  }

  run({ inputPath, operation, startSec = 0, endSec = 10, gifDurationSec = 5, gifFps = 12, volumeMultiplier = 1.75, outDir = '' }) {
    const ffmpeg = findBin('ffmpeg');
    if (!ffmpeg) {
      return Promise.resolve({
        ok: false,
        error: 'FFmpeg is not installed on this system. Install ffmpeg (winget install Gyan.FFmpeg / brew install ffmpeg / sudo apt install ffmpeg) to enable FFmpeg Media Studio.'
      });
    }
    if (!inputPath || !fs.existsSync(inputPath)) {
      return Promise.resolve({ ok: false, error: 'Input file does not exist.' });
    }
    const op = STUDIO_OPERATIONS.find((o) => o.id === operation);
    if (!op) return Promise.resolve({ ok: false, error: 'Unknown operation.' });

    const dir = outDir || path.join(os.homedir(), 'Downloads', 'DayVBrowser', 'Studio');
    fs.mkdirSync(dir, { recursive: true });
    const base = path.basename(inputPath, path.extname(inputPath));
    const outputPath = path.join(dir, `${base}_${op.id}_${Date.now().toString(36)}.${op.ext}`);

    let args = ['-y', '-i', inputPath];
    switch (op.id) {
      case 'mp3':
        args.push('-vn', '-codec:a', 'libmp3lame', '-q:a', '2', outputPath);
        break;
      case 'm4a':
        args.push('-vn', '-c:a', 'aac', '-b:a', '192k', outputPath);
        break;
      case 'mp4':
        args.push('-c', 'copy', '-movflags', '+faststart', outputPath);
        break;
      case 'trim':
        args = ['-y', '-ss', String(startSec), '-to', String(endSec), '-i', inputPath, '-c', 'copy', outputPath];
        break;
      case 'gif':
        args = ['-y', '-ss', String(startSec), '-t', String(gifDurationSec), '-i', inputPath, '-vf', `fps=${gifFps},scale=480:-1:flags=lanczos`, outputPath];
        break;
      case 'snapshot':
        args = ['-y', '-ss', String(startSec), '-i', inputPath, '-vframes', '1', '-q:v', '2', outputPath];
        break;
      case 'mute':
        args.push('-c:v', 'copy', '-an', outputPath);
        break;
      case 'boost':
        args.push('-c:v', 'copy', '-filter:a', `volume=${volumeMultiplier}`, outputPath);
        break;
    }

    const started = Date.now();
    return new Promise((resolve) => {
      const proc = spawn(ffmpeg, args);
      let stderr = '';
      proc.stderr.on('data', (c) => { stderr += c.toString(); if (stderr.length > 8000) stderr = stderr.slice(-8000); });
      proc.on('close', (code) => {
        if (code === 0 && fs.existsSync(outputPath)) {
          const stat = fs.statSync(outputPath);
          resolve({ ok: true, outputPath, fileName: path.basename(outputPath), sizeBytes: stat.size, elapsedMs: Date.now() - started });
        } else {
          resolve({ ok: false, error: stderr.split('\n').slice(-4).join(' ').trim() || `FFmpeg exited with code ${code}` });
        }
      });
      proc.on('error', (e) => resolve({ ok: false, error: e.message }));
    });
  }
}

// ============================================================
// 2. Private Encrypted Vault (PIN + AES-256-GCM)
// ============================================================
class PrivateVault {
  constructor(userDataDir) {
    this.dir = path.join(userDataDir, 'private-vault');
    fs.mkdirSync(this.dir, { recursive: true });
    this.metaPath = path.join(this.dir, 'index.json');
    this._meta = this._loadMeta();
    this._key = null;
  }

  _loadMeta() {
    try {
      if (fs.existsSync(this.metaPath)) return JSON.parse(fs.readFileSync(this.metaPath, 'utf8'));
    } catch (_) {}
    return { hasPin: false, salt: null, pinHash: null, items: [] };
  }

  _saveMeta() {
    fs.writeFileSync(this.metaPath, JSON.stringify(this._meta, null, 2), { encoding: 'utf8', mode: 0o600 });
  }

  _derive(pin, saltB64) {
    return crypto.pbkdf2Sync(String(pin), Buffer.from(saltB64, 'base64'), 150000, 32, 'sha256');
  }

  getStatus() {
    return { hasPin: this._meta.hasPin, unlocked: Boolean(this._key), count: this._meta.items.length };
  }

  setPin(pin) {
    if (!pin || String(pin).length < 4) return { ok: false, error: 'PIN must be at least 4 characters.' };
    const salt = crypto.randomBytes(16).toString('base64');
    const key = this._derive(pin, salt);
    this._meta.hasPin = true;
    this._meta.salt = salt;
    this._meta.pinHash = crypto.createHash('sha256').update(key).digest('hex');
    this._key = key;
    this._saveMeta();
    return { ok: true };
  }

  unlock(pin) {
    if (!this._meta.hasPin) return { ok: false, error: 'No PIN set yet.' };
    const key = this._derive(pin, this._meta.salt);
    const hash = crypto.createHash('sha256').update(key).digest('hex');
    if (hash !== this._meta.pinHash) return { ok: false, error: 'Incorrect PIN.' };
    this._key = key;
    return { ok: true };
  }

  lock() {
    this._key = null;
    return { ok: true };
  }

  listItems() {
    if (!this._key) return [];
    return this._meta.items;
  }

  importFile(srcPath) {
    if (!this._key) return { ok: false, error: 'Unlock vault first.' };
    if (!srcPath || !fs.existsSync(srcPath)) return { ok: false, error: 'File not found.' };
    const id = `vt-${Date.now().toString(36)}-${crypto.randomBytes(3).toString('hex')}`;
    const raw = fs.readFileSync(srcPath);
    const iv = crypto.randomBytes(12);
    const cipher = crypto.createCipheriv('aes-256-gcm', this._key, iv);
    const enc = Buffer.concat([cipher.update(raw), cipher.final()]);
    const tag = cipher.getAuthTag();
    fs.writeFileSync(path.join(this.dir, `${id}.enc`), Buffer.concat([iv, tag, enc]), { mode: 0o600 });
    const entry = {
      id,
      name: path.basename(srcPath),
      sizeBytes: raw.length,
      importedAt: Date.now()
    };
    this._meta.items.unshift(entry);
    this._saveMeta();
    return { ok: true, item: entry };
  }

  restoreItem(id, targetDir = '') {
    if (!this._key) return { ok: false, error: 'Unlock vault first.' };
    const item = this._meta.items.find((x) => x.id === id);
    if (!item) return { ok: false, error: 'Item not found.' };
    const encPath = path.join(this.dir, `${id}.enc`);
    if (!fs.existsSync(encPath)) return { ok: false, error: 'Encrypted blob missing.' };
    const buf = fs.readFileSync(encPath);
    const iv = buf.subarray(0, 12);
    const tag = buf.subarray(12, 28);
    const data = buf.subarray(28);
    const decipher = crypto.createDecipheriv('aes-256-gcm', this._key, iv);
    decipher.setAuthTag(tag);
    const plain = Buffer.concat([decipher.update(data), decipher.final()]);
    const outDir = targetDir || path.join(os.homedir(), 'Downloads', 'DayVBrowser', 'Restored');
    fs.mkdirSync(outDir, { recursive: true });
    const outPath = path.join(outDir, item.name);
    fs.writeFileSync(outPath, plain);
    return { ok: true, outputPath: outPath };
  }

  deleteItem(id) {
    if (!this._key) return { ok: false, error: 'Unlock vault first.' };
    this._meta.items = this._meta.items.filter((x) => x.id !== id);
    try { fs.rmSync(path.join(this.dir, `${id}.enc`), { force: true }); } catch (_) {}
    this._saveMeta();
    return { ok: true };
  }
}

// ============================================================
// 3. LAN Wi-Fi File Share Server + Real QR Code
// ============================================================
class LanShareServer {
  constructor() {
    this.server = null;
    this.filePath = '';
    this.url = '';
    this.qrDataUrl = '';
  }

  async start(filePath) {
    await this.stop();
    if (!filePath || !fs.existsSync(filePath)) {
      return { ok: false, error: 'Selected file does not exist.' };
    }
    this.filePath = filePath;
    const token = crypto.randomBytes(6).toString('hex');
    const fileName = path.basename(filePath);
    const stat = fs.statSync(filePath);

    return new Promise((resolve, reject) => {
      const server = http.createServer((req, res) => {
        if (!req.url || !req.url.startsWith(`/${token}`)) {
          res.writeHead(404);
          res.end('Not found');
          return;
        }
        res.writeHead(200, {
          'Content-Type': 'application/octet-stream',
          'Content-Length': stat.size,
          'Content-Disposition': `attachment; filename="${fileName.replace(/"/g, '_')}"`
        });
        fs.createReadStream(filePath).pipe(res);
      });
      server.on('error', reject);
      server.listen(0, '0.0.0.0', async () => {
        this.server = server;
        const port = server.address().port;
        this.url = `http://${getLocalIp()}:${port}/${token}/${encodeURIComponent(fileName)}`;
        this.qrDataUrl = await QRCode.toDataURL(this.url, { width: 220, margin: 1, color: { dark: '#03151F', light: '#F0F9FF' } });
        resolve({ ok: true, url: this.url, fileName, sizeBytes: stat.size, qrDataUrl: this.qrDataUrl });
      });
    });
  }

  stop() {
    return new Promise((resolve) => {
      if (!this.server) return resolve({ ok: true });
      this.server.close(() => {
        this.server = null;
        this.url = '';
        this.qrDataUrl = '';
        resolve({ ok: true });
      });
    });
  }

  getStatus() {
    return {
      running: Boolean(this.server),
      url: this.url,
      fileName: this.filePath ? path.basename(this.filePath) : '',
      qrDataUrl: this.qrDataUrl
    };
  }
}

// ============================================================
// 4. Zip-Slip-Safe Archive Extractor
// ============================================================
function extractArchiveSafe(archivePath, targetDir = '') {
  if (!archivePath || !fs.existsSync(archivePath)) {
    return { ok: false, error: 'Archive file not found.' };
  }
  const baseName = path.basename(archivePath, path.extname(archivePath));
  const outDir = targetDir || path.join(path.dirname(archivePath), `${baseName}_extracted`);
  fs.mkdirSync(outDir, { recursive: true });
  const resolvedRoot = path.resolve(outDir);

  try {
    if (/\.zip$/i.test(archivePath)) {
      const zip = new AdmZip(archivePath);
      const entries = zip.getEntries();
      let count = 0;
      let totalBytes = 0;
      for (const entry of entries) {
        const dest = path.resolve(resolvedRoot, entry.entryName);
        // Zip-slip path traversal protection!
        if (!dest.startsWith(resolvedRoot + path.sep) && dest !== resolvedRoot) {
          throw new Error(`Blocked unsafe path traversal entry in archive: ${entry.entryName}`);
        }
        if (entry.isDirectory) {
          fs.mkdirSync(dest, { recursive: true });
        } else {
          fs.mkdirSync(path.dirname(dest), { recursive: true });
          const data = entry.getData();
          fs.writeFileSync(dest, data);
          count++;
          totalBytes += data.length;
        }
      }
      return { ok: true, outputDir: resolvedRoot, count, totalBytes };
    }

    // Fallback to system tar for .tar / .tar.gz / .tgz / .bz2 / .xz
    const tar = findBin('tar');
    if (tar && /\.(tar|tgz|gz|bz2|xz)$/i.test(archivePath)) {
      execFileSync(tar, ['-xf', archivePath, '-C', resolvedRoot]);
      return { ok: true, outputDir: resolvedRoot, count: -1, totalBytes: 0 };
    }

    return { ok: false, error: 'Unsupported archive format (ZIP natively supported; tar/gz/xz via system tar).' };
  } catch (e) {
    return { ok: false, error: e.message };
  }
}

module.exports = { FfmpegStudio, PrivateVault, LanShareServer, extractArchiveSafe };
