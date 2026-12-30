'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const ALGO = 'aes-256-gcm';
const PBKDF2_ITERS = 180000;

function deriveKey(passphrase, salt) {
  return crypto.pbkdf2Sync(String(passphrase), salt, PBKDF2_ITERS, 32, 'sha256');
}

function encryptJson(obj, key) {
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv(ALGO, key, iv);
  const plaintext = Buffer.from(JSON.stringify(obj), 'utf8');
  const encrypted = Buffer.concat([cipher.update(plaintext), cipher.final()]);
  const tag = cipher.getAuthTag();
  return {
    iv: iv.toString('base64'),
    tag: tag.toString('base64'),
    data: encrypted.toString('base64')
  };
}

function decryptJson(envelope, key) {
  const iv = Buffer.from(envelope.iv, 'base64');
  const tag = Buffer.from(envelope.tag, 'base64');
  const data = Buffer.from(envelope.data, 'base64');
  const decipher = crypto.createDecipheriv(ALGO, key, iv);
  decipher.setAuthTag(tag);
  const decrypted = Buffer.concat([decipher.update(data), decipher.final()]);
  return JSON.parse(decrypted.toString('utf8'));
}

function normalizeOrigin(rawUrl) {
  try {
    const u = new URL(rawUrl);
    return `${u.protocol}//${u.host}`.toLowerCase();
  } catch (_) {
    return String(rawUrl || '').trim().toLowerCase().replace(/\/+$/, '');
  }
}

function extractHost(rawUrl) {
  try {
    return new URL(rawUrl).hostname.toLowerCase().replace(/^www\./, '');
  } catch (_) {
    return String(rawUrl || '').trim().toLowerCase().replace(/^www\./, '');
  }
}

function scorePasswordStrength(password) {
  const pw = String(password || '');
  if (!pw) return { score: 0, label: 'Empty', weak: true };
  let score = 0;
  if (pw.length >= 8) score += 20;
  if (pw.length >= 12) score += 20;
  if (pw.length >= 16) score += 15;
  if (/[a-z]/.test(pw)) score += 10;
  if (/[A-Z]/.test(pw)) score += 10;
  if (/[0-9]/.test(pw)) score += 10;
  if (/[^a-zA-Z0-9]/.test(pw)) score += 15;
  if (/(.)\1{2,}/.test(pw)) score -= 10;
  if (/^(password|123456|qwerty|admin|letmein|welcome)/i.test(pw)) score -= 35;
  score = Math.max(0, Math.min(100, score));
  const label = score >= 80 ? 'Strong' : score >= 55 ? 'Good' : score >= 35 ? 'Fair' : 'Weak';
  return { score, label, weak: score < 55 };
}

function generatePassword({ length = 20, upper = true, lower = true, digits = true, symbols = true } = {}) {
  const safeLen = Math.max(8, Math.min(64, Number(length) || 20));
  let charset = '';
  const pools = [];
  if (lower) { pools.push('abcdefghijkmnopqrstuvwxyz'); charset += 'abcdefghijkmnopqrstuvwxyz'; }
  if (upper) { pools.push('ABCDEFGHJKLMNPQRSTUVWXYZ'); charset += 'ABCDEFGHJKLMNPQRSTUVWXYZ'; }
  if (digits) { pools.push('23456789'); charset += '23456789'; }
  if (symbols) { pools.push('!@#$%^&*()-_=+[]{}'); charset += '!@#$%^&*()-_=+[]{}'; }
  if (!charset) {
    pools.push('abcdefghijklmnopqrstuvwxyz0123456789');
    charset = 'abcdefghijklmnopqrstuvwxyz0123456789';
  }
  const chars = pools.map((p) => p[crypto.randomInt(0, p.length)]);
  while (chars.length < safeLen) {
    chars.push(charset[crypto.randomInt(0, charset.length)]);
  }
  // Fisher-Yates shuffle with CSPRNG
  for (let i = chars.length - 1; i > 0; i--) {
    const j = crypto.randomInt(0, i + 1);
    [chars[i], chars[j]] = [chars[j], chars[i]];
  }
  return chars.join('');
}

function parseCsvLine(line) {
  const out = [];
  let cur = '';
  let inQuotes = false;
  for (let i = 0; i < line.length; i++) {
    const ch = line[i];
    if (inQuotes) {
      if (ch === '"' && line[i + 1] === '"') {
        cur += '"';
        i++;
      } else if (ch === '"') {
        inQuotes = false;
      } else {
        cur += ch;
      }
    } else if (ch === '"') {
      inQuotes = true;
    } else if (ch === ',') {
      out.push(cur);
      cur = '';
    } else {
      cur += ch;
    }
  }
  out.push(cur);
  return out;
}

function escapeCsvCell(val) {
  const s = String(val ?? '');
  if (/[",\n\r]/.test(s)) return `"${s.replace(/"/g, '""')}"`;
  return s;
}

/**
 * Encrypted Password Manager supporting:
 * - OS-level safeStorage encryption (DPAPI / Keychain / libsecret) when available
 * - Optional user Master Password (PBKDF2-SHA256 180k + AES-256-GCM)
 * - Fallback local device key when running headless/tests
 * - Tombstones for reliable E2EE cross-device sync
 * - Chrome/Brave CSV import & export
 * - Strength & duplicate/reused password audit
 */
class PasswordManager {
  constructor(userDataDir, safeStorage = null) {
    this.dir = userDataDir;
    fs.mkdirSync(this.dir, { recursive: true });
    this.vaultPath = path.join(this.dir, 'passwords.vault.json');
    this.deviceKeyPath = path.join(this.dir, '.vault.key');
    this.safeStorage = safeStorage;
    this._sessionKey = null;
    this._meta = this._loadMeta();
    this._state = null;

    // Auto-unlock only when NO master password is configured
    if (!this._meta.hasMasterPassword) {
      this._sessionKey = this._getOrCreateDeviceKey();
      this._loadState();
    }
  }

  _loadMeta() {
    try {
      if (fs.existsSync(this.vaultPath)) {
        const raw = JSON.parse(fs.readFileSync(this.vaultPath, 'utf8'));
        return {
          version: raw.version || 1,
          hasMasterPassword: Boolean(raw.hasMasterPassword),
          salt: raw.salt || null,
          verifier: raw.verifier || null,
          envelope: raw.envelope || null
        };
      }
    } catch (_) {}
    return { version: 1, hasMasterPassword: false, salt: null, verifier: null, envelope: null };
  }

  _getOrCreateDeviceKey() {
    try {
      const canUseOs = this.safeStorage && typeof this.safeStorage.isEncryptionAvailable === 'function' && this.safeStorage.isEncryptionAvailable();
      if (fs.existsSync(this.deviceKeyPath)) {
        const stored = fs.readFileSync(this.deviceKeyPath);
        if (canUseOs && stored.subarray(0, 4).toString() === 'OSS1') {
          const hex = this.safeStorage.decryptString(stored.subarray(4));
          return Buffer.from(hex, 'hex');
        }
        if (stored.subarray(0, 4).toString() === 'RAW1') {
          return Buffer.from(stored.subarray(4).toString('utf8'), 'hex');
        }
      }
      const key = crypto.randomBytes(32);
      if (canUseOs) {
        const enc = this.safeStorage.encryptString(key.toString('hex'));
        fs.writeFileSync(this.deviceKeyPath, Buffer.concat([Buffer.from('OSS1'), enc]), { mode: 0o600 });
      } else {
        fs.writeFileSync(this.deviceKeyPath, Buffer.concat([Buffer.from('RAW1'), Buffer.from(key.toString('hex'))]), { mode: 0o600 });
      }
      return key;
    } catch (_) {
      return crypto.createHash('sha256').update(`${this.dir}:day-vbrowser-vault`).digest();
    }
  }

  _loadState() {
    if (!this._sessionKey) return null;
    if (this._meta.envelope) {
      this._state = decryptJson(this._meta.envelope, this._sessionKey);
    } else {
      this._state = { items: [], tombstones: {} };
    }
    if (!Array.isArray(this._state.items)) this._state.items = [];
    if (!this._state.tombstones || typeof this._state.tombstones !== 'object') this._state.tombstones = {};
    return this._state;
  }

  _persist() {
    if (!this._sessionKey || !this._state) throw new Error('Password vault is locked');
    this._meta.envelope = encryptJson(this._state, this._sessionKey);
    const tmp = `${this.vaultPath}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify(this._meta, null, 2), { encoding: 'utf8', mode: 0o600 });
    if (fs.existsSync(this.vaultPath)) {
      try { fs.copyFileSync(this.vaultPath, `${this.vaultPath}.bak`); } catch (_) {}
    }
    fs.renameSync(tmp, this.vaultPath);
  }

  isLocked() {
    return this._meta.hasMasterPassword && !this._sessionKey;
  }

  hasMasterPassword() {
    return this._meta.hasMasterPassword;
  }

  getStatus() {
    return {
      hasMasterPassword: this._meta.hasMasterPassword,
      locked: this.isLocked(),
      count: this._state ? this._state.items.length : null
    };
  }

  unlock(masterPassword) {
    if (!this._meta.hasMasterPassword) return { ok: true };
    try {
      const salt = Buffer.from(this._meta.salt, 'base64');
      const key = deriveKey(masterPassword, salt);
      const check = decryptJson(this._meta.verifier, key);
      if (check.magic !== 'DAY_VBROWSER_VAULT_OK') throw new Error('Invalid master password');
      this._sessionKey = key;
      this._loadState();
      return { ok: true };
    } catch (_) {
      return { ok: false, error: 'Incorrect master password' };
    }
  }

  lock() {
    if (!this._meta.hasMasterPassword) return false;
    this._sessionKey = null;
    this._state = null;
    return true;
  }

  setMasterPassword(newPassword, currentPassword = '') {
    if (this._meta.hasMasterPassword) {
      const res = this.unlock(currentPassword);
      if (!res.ok) return res;
    } else if (!this._state) {
      this._sessionKey = this._getOrCreateDeviceKey();
      this._loadState();
    }
    if (!newPassword) {
      // Remove master password, fall back to device key
      this._meta.hasMasterPassword = false;
      this._meta.salt = null;
      this._meta.verifier = null;
      this._sessionKey = this._getOrCreateDeviceKey();
      this._persist();
      return { ok: true };
    }
    if (String(newPassword).length < 6) {
      return { ok: false, error: 'Master password must be at least 6 characters' };
    }
    const salt = crypto.randomBytes(16);
    const key = deriveKey(newPassword, salt);
    this._meta.hasMasterPassword = true;
    this._meta.salt = salt.toString('base64');
    this._meta.verifier = encryptJson({ magic: 'DAY_VBROWSER_VAULT_OK' }, key);
    this._sessionKey = key;
    this._persist();
    return { ok: true };
  }

  list({ includePasswords = false } = {}) {
    if (this.isLocked()) return [];
    return this._state.items
      .slice()
      .sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0))
      .map((item) => ({
        id: item.id,
        title: item.title,
        url: item.url,
        origin: item.origin,
        username: item.username,
        password: includePasswords ? item.password : '••••••••••••',
        notes: item.notes || '',
        createdAt: item.createdAt,
        updatedAt: item.updatedAt,
        strength: scorePasswordStrength(item.password)
      }));
  }

  reveal(id) {
    if (this.isLocked()) return null;
    const item = this._state.items.find((x) => x.id === id);
    return item ? item.password : null;
  }

  findForUrl(rawUrl) {
    if (this.isLocked()) return [];
    const targetHost = extractHost(rawUrl);
    if (!targetHost) return [];
    return this._state.items
      .filter((item) => {
        const h = extractHost(item.url || item.origin);
        return h && (h === targetHost || targetHost.endsWith(`.${h}`) || h.endsWith(`.${targetHost}`));
      })
      .map((item) => ({
        id: item.id,
        title: item.title,
        url: item.url,
        origin: item.origin,
        username: item.username,
        password: item.password
      }));
  }

  save({ id, title, url, username, password, notes = '' }) {
    if (this.isLocked()) throw new Error('Vault is locked');
    const now = Date.now();
    const origin = normalizeOrigin(url);
    const host = extractHost(url);
    const cleanUser = String(username || '').trim();
    const cleanPass = String(password || '');
    if (!cleanPass && !cleanUser) throw new Error('Username or password required');

    let target = id ? this._state.items.find((x) => x.id === id) : null;
    if (!target && origin && cleanUser) {
      target = this._state.items.find((x) => normalizeOrigin(x.origin || x.url) === origin && x.username === cleanUser);
    }

    if (target) {
      target.title = String(title || target.title || host || origin).trim();
      target.url = String(url || target.url || origin).trim();
      target.origin = origin || target.origin;
      target.username = cleanUser;
      target.password = cleanPass;
      target.notes = String(notes ?? target.notes ?? '');
      target.updatedAt = now;
      delete this._state.tombstones[target.id];
    } else {
      target = {
        id: `pw-${now.toString(36)}-${crypto.randomBytes(4).toString('hex')}`,
        title: String(title || host || origin || 'Saved Login').trim(),
        url: String(url || origin).trim(),
        origin,
        username: cleanUser,
        password: cleanPass,
        notes: String(notes || ''),
        createdAt: now,
        updatedAt: now
      };
      this._state.items.push(target);
    }
    this._persist();
    return { ...target, strength: scorePasswordStrength(target.password) };
  }

  delete(id) {
    if (this.isLocked()) throw new Error('Vault is locked');
    const before = this._state.items.length;
    this._state.items = this._state.items.filter((x) => x.id !== id);
    if (this._state.items.length !== before) {
      this._state.tombstones[id] = Date.now();
      this._persist();
      return true;
    }
    return false;
  }

  audit() {
    if (this.isLocked()) return { total: 0, weak: [], reused: [], score: 100 };
    const weak = [];
    const byPassword = new Map();
    for (const item of this._state.items) {
      const s = scorePasswordStrength(item.password);
      if (s.weak) weak.push({ id: item.id, title: item.title, url: item.url, username: item.username, strength: s });
      const list = byPassword.get(item.password) || [];
      list.push({ id: item.id, title: item.title, url: item.url, username: item.username });
      byPassword.set(item.password, list);
    }
    const reused = [];
    for (const [, entries] of byPassword) {
      if (entries.length > 1) reused.push(entries);
    }
    const total = this._state.items.length;
    const penalty = total === 0 ? 0 : Math.min(80, Math.round(((weak.length * 12) + (reused.length * 15)) / Math.max(1, total) * 3));
    return { total, weak, reused, score: Math.max(10, 100 - penalty) };
  }

  exportCsv() {
    if (this.isLocked()) throw new Error('Vault is locked');
    const lines = ['name,url,username,password,note'];
    for (const item of this._state.items) {
      lines.push([item.title, item.url, item.username, item.password, item.notes || ''].map(escapeCsvCell).join(','));
    }
    return lines.join('\n');
  }

  importCsv(csvText) {
    if (this.isLocked()) throw new Error('Vault is locked');
    const lines = String(csvText || '').split(/\r?\n/).filter((l) => l.trim());
    if (lines.length < 2) return { imported: 0, skipped: 0 };
    const header = parseCsvLine(lines[0]).map((h) => h.trim().toLowerCase());
    const idx = (names) => header.findIndex((h) => names.includes(h));
    const nameI = idx(['name', 'title']);
    const urlI = idx(['url', 'website', 'origin', 'login_uri']);
    const userI = idx(['username', 'user', 'email', 'login_username']);
    const passI = idx(['password', 'pass', 'login_password']);
    const noteI = idx(['note', 'notes', 'extra']);
    let imported = 0;
    let skipped = 0;
    for (let i = 1; i < lines.length; i++) {
      const cols = parseCsvLine(lines[i]);
      const url = urlI >= 0 ? cols[urlI] : '';
      const username = userI >= 0 ? cols[userI] : '';
      const password = passI >= 0 ? cols[passI] : '';
      if (!url && !password) { skipped++; continue; }
      try {
        this.save({
          title: (nameI >= 0 ? cols[nameI] : '') || extractHost(url),
          url,
          username,
          password,
          notes: noteI >= 0 ? cols[noteI] : ''
        });
        imported++;
      } catch (_) {
        skipped++;
      }
    }
    return { imported, skipped };
  }

  getSyncSnapshot() {
    if (this.isLocked()) return null;
    return {
      items: structuredClone(this._state.items),
      tombstones: structuredClone(this._state.tombstones)
    };
  }

  applySyncSnapshot(mergedState) {
    if (this.isLocked()) throw new Error('Unlock password vault before syncing passwords');
    this._state = {
      items: Array.isArray(mergedState.items) ? mergedState.items : [],
      tombstones: mergedState.tombstones && typeof mergedState.tombstones === 'object' ? mergedState.tombstones : {}
    };
    this._persist();
  }
}

module.exports = {
  PasswordManager,
  generatePassword,
  scorePasswordStrength,
  deriveKey,
  encryptJson,
  decryptJson,
  normalizeOrigin,
  extractHost
};
