'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const https = require('https');
const http = require('http');
const { spawn, execFileSync } = require('child_process');
const { VPNGATE_MIRROR_URL } = require('./constants');

function countryFlag(code) {
  const cc = String(code || '').trim().toUpperCase();
  if (!/^[A-Z]{2}$/.test(cc)) return '🌐';
  return String.fromCodePoint(0x1f1e6 + cc.charCodeAt(0) - 65, 0x1f1e6 + cc.charCodeAt(1) - 65);
}

/**
 * OpenVPN config sanitizer ported from Day VBrowser Android OpenVpnManager.kt:
 * ensures OpenSSL 3 / VPNGate compatibility (AES-128-CBC, compat-mode, auth-user-pass).
 */
function sanitizeOvpnConfig(rawConfig, { autoVpnCreds = false } = {}) {
  const lines = String(rawConfig || '').replace(/\r\n/g, '\n').replace(/\r/g, '\n').split('\n');
  const out = [];
  let hasDataCiphers = false;
  let hasAuthUserPass = false;
  let hasCompatMode = false;
  let hasTlsCertProfile = false;
  let inCertBlock = false;

  for (const line of lines) {
    const t = line.trim();
    if (/^<(ca|cert|key|tls-auth|tls-crypt)>/i.test(t)) inCertBlock = true;
    if (/^<\/(ca|cert|key|tls-auth|tls-crypt)>/i.test(t)) inCertBlock = false;
    if (!inCertBlock) {
      if (/^data-ciphers\b/i.test(t)) hasDataCiphers = true;
      if (/^auth-user-pass\b/i.test(t)) hasAuthUserPass = true;
      if (/^compat-mode\b/i.test(t)) hasCompatMode = true;
      if (/^tls-cert-profile\b/i.test(t)) hasTlsCertProfile = true;
      // Strip directives that fail on modern desktop OpenVPN without root helpers
      if (/^(block-outside-dns|register-dns|setenv\s+opt\s+block-outside-dns)\b/i.test(t)) continue;
    }
    out.push(line);
  }

  if (!hasDataCiphers) {
    out.push('data-ciphers AES-256-GCM:AES-128-GCM:CHACHA20-POLY1305:AES-128-CBC');
    out.push('data-ciphers-fallback AES-128-CBC');
  }
  if (!hasCompatMode) out.push('compat-mode 2.4.0');
  if (!hasTlsCertProfile) out.push('tls-cert-profile insecure');
  if (autoVpnCreds && !hasAuthUserPass) out.push('auth-user-pass');
  return out.join('\n').trim() + '\n';
}

/**
 * Parses VPNGate CSV format (bundled seed, GitHub mirror, or direct vpngate.net API).
 */
function parseVpnGateCsv(csvText) {
  const lines = String(csvText || '').replace(/\r\n/g, '\n').replace(/\r/g, '\n').split('\n');
  const servers = [];
  for (const line of lines) {
    if (!line || line.startsWith('*') || line.startsWith('#')) continue;
    const cols = line.split(',');
    if (cols.length < 15) continue;
    const ovpnBase64 = cols[14].trim();
    if (!ovpnBase64 || ovpnBase64.length < 40) continue;
    const pingRaw = parseInt(cols[3], 10);
    const countryShort = (cols[6] || '').trim().toUpperCase();
    servers.push({
      hostName: cols[0].trim(),
      ip: cols[1].trim(),
      score: Number(cols[2]) || 0,
      pingMs: Number.isFinite(pingRaw) && pingRaw >= 0 ? pingRaw : 9999,
      speedBps: Number(cols[4]) || 0,
      speedMbps: Number(((Number(cols[4]) || 0) / 1_000_000).toFixed(1)),
      countryLong: (cols[5] || 'Unknown').trim(),
      countryShort,
      flag: countryFlag(countryShort),
      numSessions: Number(cols[7]) || 0,
      uptimeMs: Number(cols[8]) || 0,
      totalUsers: Number(cols[9]) || 0,
      operator: (cols[12] || '').trim(),
      message: (cols[13] || '').trim(),
      ovpnBase64
    });
  }
  return servers;
}

/**
 * Generates a real RFC 7748 Curve25519 (X25519) WireGuard keypair using Node.js crypto.
 */
function generateWireGuardKeypair() {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('x25519');
  const privDer = privateKey.export({ type: 'pkcs8', format: 'der' });
  const pubDer = publicKey.export({ type: 'spki', format: 'der' });
  const rawPriv = privDer.subarray(privDer.length - 32);
  const rawPub = pubDer.subarray(pubDer.length - 32);
  return {
    privateKey: rawPriv.toString('base64'),
    publicKey: rawPub.toString('base64')
  };
}

function generateWireGuardTemplate(name = 'Day VPN WireGuard') {
  const kp = generateWireGuardKeypair();
  const config = `[Interface]
# ${name}
# PublicKey = ${kp.publicKey}
PrivateKey = ${kp.privateKey}
Address = 10.66.66.2/32
DNS = 1.1.1.1, 9.9.9.9

[Peer]
PublicKey = REPLACE_WITH_SERVER_PUBLIC_KEY
Endpoint = vpn.example.com:51820
AllowedIPs = 0.0.0.0/0, ::/0
PersistentKeepalive = 25
`;
  return { name, ...kp, config };
}

function whichBinary(name) {
  try {
    const cmd = process.platform === 'win32' ? 'where' : 'which';
    const out = execFileSync(cmd, [name], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] });
    return out.trim().split(/\r?\n/)[0] || null;
  } catch (_) {
    return null;
  }
}

function fetchUrlText(rawUrl, timeoutMs = 15000) {
  return new Promise((resolve, reject) => {
    const mod = rawUrl.startsWith('https:') ? https : http;
    const req = mod.get(rawUrl, { timeout: timeoutMs, headers: { 'User-Agent': 'DayVBrowser-VPN/1.0' } }, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
        fetchUrlText(res.headers.location, timeoutMs).then(resolve, reject);
        return;
      }
      if (res.statusCode !== 200) {
        reject(new Error(`HTTP ${res.statusCode}`));
        return;
      }
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    });
    req.on('error', reject);
    req.on('timeout', () => req.destroy(new Error('Timeout')));
  });
}

class VpnEngine {
  constructor(store, assetsDir, userDataDir, onEvent = () => {}) {
    this.store = store;
    this.assetsDir = assetsDir;
    this.runDir = path.join(userDataDir, 'vpn-runtime');
    fs.mkdirSync(this.runDir, { recursive: true });
    this.onEvent = onEvent;

    this.activeProc = null;
    this.state = {
      connected: false,
      connecting: false,
      protocol: 'none', // none | openvpn | wireguard | proxy
      serverLabel: '',
      serverIp: '',
      country: '',
      startedAt: 0,
      lastError: '',
      publicIp: '',
      isp: '',
      location: ''
    };
    this.logs = [];
    this.binaries = {
      openvpn: whichBinary('openvpn'),
      wgQuick: whichBinary('wg-quick'),
      wireguard: whichBinary('wireguard')
    };
  }

  _log(line) {
    const entry = `[${new Date().toLocaleTimeString()}] ${line}`;
    this.logs.push(entry);
    if (this.logs.length > 300) this.logs.shift();
    this.onEvent('vpn:log', entry);
  }

  _emitState() {
    this.onEvent('vpn:status', this.getStatus());
  }

  getStatus() {
    const s = this.store.getSettings();
    return {
      ...this.state,
      proxyEnabled: s.proxyEnabled,
      proxyType: s.proxyType,
      proxyHost: s.proxyHost,
      proxyPort: s.proxyPort,
      killSwitch: s.vpnKillSwitch,
      binaries: this.binaries,
      logTail: this.logs.slice(-80)
    };
  }

  getProfiles() {
    const vpnState = this.store.getVpnState();
    return {
      wgProfiles: vpnState.wgProfiles || [],
      ovpnProfiles: vpnState.ovpnProfiles || [],
      mirrorUrl: vpnState.mirrorUrl || VPNGATE_MIRROR_URL,
      cacheTime: vpnState.cacheTime || 0
    };
  }

  saveWgProfile({ id, name, config }) {
    const vpnState = this.store.getVpnState();
    const list = vpnState.wgProfiles || [];
    const entryId = id || `wg-${Date.now().toString(36)}`;
    const existing = list.find((x) => x.id === entryId);
    if (existing) {
      existing.name = String(name || existing.name).trim();
      existing.config = String(config || '');
      existing.updatedAt = Date.now();
    } else {
      list.push({ id: entryId, name: String(name || 'WireGuard Profile').trim(), config: String(config || ''), updatedAt: Date.now() });
    }
    vpnState.wgProfiles = list;
    this.store.saveVpnState(vpnState);
    return list;
  }

  deleteWgProfile(id) {
    const vpnState = this.store.getVpnState();
    vpnState.wgProfiles = (vpnState.wgProfiles || []).filter((x) => x.id !== id);
    this.store.saveVpnState(vpnState);
    return vpnState.wgProfiles;
  }

  saveOvpnProfile({ id, name, config }) {
    const vpnState = this.store.getVpnState();
    const list = vpnState.ovpnProfiles || [];
    const entryId = id || `ovpn-${Date.now().toString(36)}`;
    const clean = sanitizeOvpnConfig(config);
    const existing = list.find((x) => x.id === entryId);
    if (existing) {
      existing.name = String(name || existing.name).trim();
      existing.config = clean;
      existing.updatedAt = Date.now();
    } else {
      list.push({ id: entryId, name: String(name || 'OpenVPN Profile').trim(), config: clean, updatedAt: Date.now() });
    }
    vpnState.ovpnProfiles = list;
    this.store.saveVpnState(vpnState);
    return list;
  }

  deleteOvpnProfile(id) {
    const vpnState = this.store.getVpnState();
    vpnState.ovpnProfiles = (vpnState.ovpnProfiles || []).filter((x) => x.id !== id);
    this.store.saveVpnState(vpnState);
    return vpnState.ovpnProfiles;
  }

  loadServersOrSeed() {
    const vpnState = this.store.getVpnState();
    if (Array.isArray(vpnState.cachedServers) && vpnState.cachedServers.length > 0) {
      return vpnState.cachedServers;
    }
    const seedPath = path.join(this.assetsDir, 'vpngate_seed.csv');
    if (fs.existsSync(seedPath)) {
      const parsed = parseVpnGateCsv(fs.readFileSync(seedPath, 'utf8'));
      if (parsed.length > 0) {
        vpnState.cachedServers = parsed;
        vpnState.cacheTime = 0; // mark as seed so user knows live refresh is available
        this.store.saveVpnState(vpnState);
        return parsed;
      }
    }
    return [];
  }

  async refreshVpnGateServers(customUrl = '') {
    const vpnState = this.store.getVpnState();
    if (customUrl) {
      vpnState.mirrorUrl = customUrl.trim();
      this.store.saveVpnState(vpnState);
    }
    const urls = [
      customUrl || vpnState.mirrorUrl || VPNGATE_MIRROR_URL,
      VPNGATE_MIRROR_URL,
      'https://www.vpngate.net/api/iphone/',
      'https://vpngate.net/api/iphone/'
    ];
    let lastErr = null;
    for (const url of [...new Set(urls.filter(Boolean))]) {
      try {
        this._log(`Refreshing VPNGate relays from ${url}...`);
        const csv = await fetchUrlText(url, 15000);
        const servers = parseVpnGateCsv(csv);
        if (servers.length > 0) {
          vpnState.cachedServers = servers;
          vpnState.cacheTime = Date.now();
          this.store.saveVpnState(vpnState);
          this._log(`Loaded ${servers.length} live VPNGate relays.`);
          return { ok: true, servers, cacheTime: vpnState.cacheTime, source: url };
        }
      } catch (e) {
        lastErr = e;
        this._log(`Mirror failed (${url}): ${e.message}`);
      }
    }
    return {
      ok: false,
      error: lastErr ? lastErr.message : 'Unable to fetch relays',
      servers: this.loadServersOrSeed()
    };
  }

  importVpnGateCsv(csvText) {
    const servers = parseVpnGateCsv(csvText);
    if (!servers.length) return { ok: false, error: 'No valid VPNGate server entries found in CSV.' };
    const vpnState = this.store.getVpnState();
    vpnState.cachedServers = servers;
    vpnState.cacheTime = Date.now();
    this.store.saveVpnState(vpnState);
    return { ok: true, servers, count: servers.length };
  }

  async checkPublicIp() {
    try {
      const raw = await fetchUrlText('https://ipinfo.io/json', 10000);
      const data = JSON.parse(raw);
      this.state.publicIp = data.ip || '';
      this.state.isp = data.org || '';
      this.state.location = [data.city, data.region, data.country].filter(Boolean).join(', ');
      this._emitState();
      return { ok: true, ...data };
    } catch (e) {
      return { ok: false, error: e.message };
    }
  }

  async connectOpenVpn({ ovpnText, label = 'OpenVPN', serverIp = '', country = '', isVpnGate = false }) {
    await this.disconnect();
    const bin = whichBinary('openvpn');
    this.binaries.openvpn = bin;
    const clean = sanitizeOvpnConfig(ovpnText, { autoVpnCreds: isVpnGate });
    const confPath = path.join(this.runDir, 'active.ovpn');
    const authPath = path.join(this.runDir, 'auth.txt');
    fs.writeFileSync(confPath, clean, { encoding: 'utf8', mode: 0o600 });

    if (isVpnGate) {
      fs.writeFileSync(authPath, 'vpn\nvpn\n', { encoding: 'utf8', mode: 0o600 });
    }

    if (!bin) {
      const msg = 'System OpenVPN binary not installed. Profile saved cleanly — install OpenVPN (or use built-in Proxy / Orbot mode for instant browser-level routing).';
      this.state = { ...this.state, connected: false, connecting: false, protocol: 'none', lastError: msg };
      this._log(msg);
      this._emitState();
      return { ok: false, error: msg, configPath: confPath };
    }

    const args = ['--config', confPath];
    if (isVpnGate) args.push('--auth-user-pass', authPath);

    this.state = {
      ...this.state,
      connecting: true,
      connected: false,
      protocol: 'openvpn',
      serverLabel: label,
      serverIp,
      country,
      lastError: '',
      startedAt: Date.now()
    };
    this._log(`Starting OpenVPN: ${label} (${serverIp || 'custom'})`);
    this._emitState();

    const proc = spawn(bin, args, { stdio: ['ignore', 'pipe', 'pipe'] });
    this.activeProc = proc;

    const handleLine = (chunk) => {
      for (const line of chunk.toString('utf8').split(/\r?\n/)) {
        if (!line.trim()) continue;
        this._log(line.trim());
        if (/Initialization Sequence Completed/i.test(line)) {
          this.state.connected = true;
          this.state.connecting = false;
          this._emitState();
        }
        if (/AUTH_FAILED|FATAL:|Cannot open TUN|Access is denied|Operation not permitted/i.test(line)) {
          this.state.lastError = line.trim();
          this._emitState();
        }
      }
    };

    proc.stdout.on('data', handleLine);
    proc.stderr.on('data', handleLine);
    proc.on('close', (code) => {
      this._log(`OpenVPN exited (code ${code})`);
      if (this.activeProc === proc) {
        this.activeProc = null;
        this.state.connected = false;
        this.state.connecting = false;
        if (code !== 0 && !this.state.lastError) {
          this.state.lastError = `OpenVPN exited with code ${code}. Note: TUN routing usually requires Administrator/root privileges.`;
        }
        this._emitState();
      }
    });

    return { ok: true, configPath: confPath, message: 'OpenVPN tunnel starting...' };
  }

  async connectVpnGateServer(server) {
    const ovpnText = Buffer.from(server.ovpnBase64, 'base64').toString('utf8');
    return this.connectOpenVpn({
      ovpnText,
      label: `${server.countryLong} (${server.hostName})`,
      serverIp: server.ip,
      country: server.countryShort,
      isVpnGate: true
    });
  }

  async connectWireGuard(profile) {
    await this.disconnect();
    const confPath = path.join(this.runDir, 'daywg0.conf');
    fs.writeFileSync(confPath, String(profile.config || '').trim() + '\n', { encoding: 'utf8', mode: 0o600 });
    const bin = whichBinary(process.platform === 'win32' ? 'wireguard' : 'wg-quick');
    this.binaries.wgQuick = whichBinary('wg-quick');
    this.binaries.wireguard = whichBinary('wireguard');

    if (!bin) {
      const msg = 'System WireGuard CLI not found. Profile saved cleanly — install WireGuard (or import daywg0.conf), or use built-in Browser Proxy mode.';
      this.state.lastError = msg;
      this._log(msg);
      this._emitState();
      return { ok: false, error: msg, configPath: confPath };
    }

    const args = process.platform === 'win32' ? ['/installtunnelservice', confPath] : ['up', confPath];
    this._log(`Starting WireGuard: ${profile.name}`);
    this.state = {
      ...this.state,
      connecting: true,
      connected: false,
      protocol: 'wireguard',
      serverLabel: profile.name,
      serverIp: '',
      country: '',
      lastError: '',
      startedAt: Date.now()
    };
    this._emitState();

    const proc = spawn(bin, args, { stdio: ['ignore', 'pipe', 'pipe'] });
    this.activeProc = proc;
    proc.stdout.on('data', (d) => this._log(d.toString().trim()));
    proc.stderr.on('data', (d) => this._log(d.toString().trim()));
    proc.on('close', (code) => {
      if (this.activeProc === proc) this.activeProc = null;
      if (code === 0) {
        this.state.connected = true;
        this.state.connecting = false;
        this._log('WireGuard tunnel active.');
      } else {
        this.state.connected = false;
        this.state.connecting = false;
        this.state.lastError = `WireGuard exited with code ${code}. Elevated permissions are required for OS-wide TUN.`;
      }
      this._emitState();
    });
    return { ok: true, configPath: confPath };
  }

  async disconnect() {
    if (this.activeProc) {
      try { this.activeProc.kill('SIGTERM'); } catch (_) {}
      this.activeProc = null;
    }
    this.state.connected = false;
    this.state.connecting = false;
    if (this.state.protocol !== 'proxy') {
      this.state.protocol = 'none';
      this.state.serverLabel = '';
    }
    this._log('VPN tunnel disconnected.');
    this._emitState();
  }
}

module.exports = {
  VpnEngine,
  sanitizeOvpnConfig,
  parseVpnGateCsv,
  generateWireGuardKeypair,
  generateWireGuardTemplate,
  countryFlag
};
