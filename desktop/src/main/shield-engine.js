'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const https = require('https');
const {
  BLOCKED_HOSTS,
  MALWARE_SEED_HOSTS,
  TRACKING_QUERY_PARAMS,
  DANGEROUS_EXTENSIONS
} = require('./constants');

const AD_PATH_RE = /(\/ads\/|\/adserver|\/pagead|\/popunder|\/doubleclick|\/track\?|\/pixel\?|\/beacon\?)/i;
const PHISHING_KEYWORD_RE = /(login|verify|secure|account|update|wallet|banking|signin|password|confirm|support|helpdesk)/i;
const KNOWN_BRANDS = ['paypal', 'google', 'microsoft', 'apple', 'amazon', 'github', 'netflix', 'binance', 'coinbase', 'metamask', 'facebook', 'instagram', 'whatsapp', 'chase', 'bankofamerica', 'hdfc', 'icici', 'sbi'];

function extractHostname(rawUrl) {
  try {
    return new URL(rawUrl).hostname.toLowerCase();
  } catch (_) {
    return '';
  }
}

function isDomainMatch(host, listSet) {
  if (!host) return false;
  if (listSet.has(host)) return true;
  const parts = host.split('.');
  for (let i = 1; i < parts.length - 1; i++) {
    const parent = parts.slice(i).join('.');
    if (listSet.has(parent)) return true;
  }
  return false;
}

/**
 * Detects punycode / mixed-script IDN homograph phishing attempts (e.g. xn--pple-43d.com)
 */
function checkHomographRisk(hostname) {
  if (!hostname) return null;
  if (hostname.includes('xn--')) {
    return {
      level: 'warning',
      reason: 'Punycode / Internationalized domain detected — verify spelling carefully to avoid lookalike phishing.'
    };
  }
  const labels = hostname.split('.');
  const domainCore = labels.length >= 2 ? labels[labels.length - 2] : hostname;
  const subPart = labels.length > 2 ? labels.slice(0, -2).join('.') : '';
  for (const brand of KNOWN_BRANDS) {
    // Allow genuine brand domains (e.g. paypal.com, accounts.google.com)
    if (domainCore === brand) continue;
    const coreImpersonation = domainCore.includes(brand) && (domainCore.includes('-') || PHISHING_KEYWORD_RE.test(hostname));
    const subImpersonation = subPart.includes(brand) && PHISHING_KEYWORD_RE.test(hostname);
    if (coreImpersonation || subImpersonation) {
      return {
        level: 'warning',
        reason: `Possible brand impersonation ("${brand}") in "${hostname}". Verify before entering credentials.`
      };
    }
  }
  return null;
}

function fetchTextHttps(url, timeoutMs = 12000) {
  return new Promise((resolve, reject) => {
    const req = https.get(url, { timeout: timeoutMs, headers: { 'User-Agent': 'DayVBrowser-Shield/1.0' } }, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
        fetchTextHttps(res.headers.location, timeoutMs).then(resolve, reject);
        return;
      }
      if (res.statusCode !== 200) {
        reject(new Error(`HTTP ${res.statusCode}`));
        return;
      }
      const chunks = [];
      let total = 0;
      res.on('data', (c) => {
        total += c.length;
        if (total > 8 * 1024 * 1024) {
          req.destroy(new Error('Threat feed too large'));
          return;
        }
        chunks.push(c);
      });
      res.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    });
    req.on('error', reject);
    req.on('timeout', () => req.destroy(new Error('Timeout')));
  });
}

function computeFileSha256(filePath) {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash('sha256');
    const stream = fs.createReadStream(filePath);
    stream.on('data', (chunk) => hash.update(chunk));
    stream.on('end', () => resolve(hash.digest('hex')));
    stream.on('error', reject);
  });
}

class ShieldEngine {
  constructor(store) {
    this.store = store;
    this.blockedSet = new Set(BLOCKED_HOSTS);
    this.malwareSet = new Set(MALWARE_SEED_HOSTS);
    this.tabBlockedCounts = new Map();
    this.threatCacheMeta = { updatedAt: 0, count: this.malwareSet.size, source: 'seed' };
    this._loadThreatCache();
  }

  _loadThreatCache() {
    const cache = this.store.getThreatCache();
    if (cache && Array.isArray(cache.hosts) && cache.hosts.length > 0) {
      for (const h of cache.hosts) {
        const clean = String(h || '').trim().toLowerCase();
        if (clean) this.malwareSet.add(clean);
      }
      this.threatCacheMeta = {
        updatedAt: cache.updatedAt || 0,
        count: this.malwareSet.size,
        source: cache.source || 'cached'
      };
    }
  }

  isAllowlisted(pageUrl) {
    const host = extractHostname(pageUrl);
    if (!host) return false;
    const allow = this.store.getSettings().shieldAllowlist || [];
    return allow.some((a) => host === a || host.endsWith(`.${a}`));
  }

  getCustomBlockSet() {
    const custom = this.store.getSettings().customBlocklist || [];
    return new Set(custom.map((h) => String(h).trim().toLowerCase()).filter(Boolean));
  }

  /**
   * Evaluates a URL for top-level navigation security (malware, phishing, homograph, HTTPS upgrade).
   */
  inspectNavigation(rawUrl) {
    const settings = this.store.getSettings();
    let parsed;
    try {
      parsed = new URL(rawUrl);
    } catch (_) {
      return { action: 'allow' };
    }
    if (!['http:', 'https:'].includes(parsed.protocol)) {
      return { action: 'allow' };
    }
    const host = parsed.hostname.toLowerCase();
    if (this.isAllowlisted(rawUrl)) return { action: 'allow' };

    if (settings.malwareShieldEnabled && isDomainMatch(host, this.malwareSet)) {
      return {
        action: 'block',
        category: 'malware',
        host,
        reason: 'This website is listed in the Day VBrowser Anti-Malware & Phishing threat database.'
      };
    }

    if (settings.homographProtectionEnabled) {
      const homo = checkHomographRisk(host);
      if (homo) {
        return {
          action: 'warn',
          category: 'phishing',
          host,
          reason: homo.reason
        };
      }
    }

    // Strip tracking query parameters on top-level navigations
    if (settings.queryParamStripEnabled) {
      const cleaned = this.stripTrackingParams(rawUrl);
      if (cleaned !== rawUrl) {
        return { action: 'redirect', url: cleaned, reason: 'tracking-params-stripped' };
      }
    }

    // HTTPS-First upgrade (skip localhost / private LAN IPs)
    if (settings.httpsFirstEnabled && parsed.protocol === 'http:') {
      const isLocal = host === 'localhost' || host === '127.0.0.1' || host === '::1' ||
        /^10\./.test(host) || /^192\.168\./.test(host) || /^172\.(1[6-9]|2\d|3[0-1])\./.test(host) ||
        host.endsWith('.local');
      if (!isLocal) {
        parsed.protocol = 'https:';
        return { action: 'upgrade-https', url: parsed.toString() };
      }
    }

    return { action: 'allow' };
  }

  /**
   * Evaluates a subresource request (ads, trackers, miners, malware).
   */
  shouldBlockSubresource(reqUrl, pageUrl = '', resourceType = '') {
    const settings = this.store.getSettings();
    if (pageUrl && this.isAllowlisted(pageUrl)) return null;
    if (resourceType === 'mainFrame') return null;

    const host = extractHostname(reqUrl);
    if (!host) return null;

    // Malware always checked if enabled
    if (settings.malwareShieldEnabled && isDomainMatch(host, this.malwareSet)) {
      return 'malware';
    }

    if (settings.adBlockEnabled || settings.trackerBlockEnabled) {
      const customSet = this.getCustomBlockSet();
      if (isDomainMatch(host, customSet)) return 'custom';
      if (isDomainMatch(host, this.blockedSet)) return 'tracker-ad';
      if (settings.adBlockEnabled && AD_PATH_RE.test(reqUrl) && (resourceType === 'script' || resourceType === 'image' || resourceType === 'xmlhttprequest')) {
        const pageHost = extractHostname(pageUrl);
        if (pageHost && host !== pageHost && !host.endsWith(`.${pageHost}`)) {
          return 'ad-path';
        }
      }
    }
    return null;
  }

  stripTrackingParams(rawUrl) {
    try {
      const u = new URL(rawUrl);
      let changed = false;
      for (const key of Array.from(u.searchParams.keys())) {
        if (TRACKING_QUERY_PARAMS.has(key.toLowerCase())) {
          u.searchParams.delete(key);
          changed = true;
        }
      }
      return changed ? u.toString() : rawUrl;
    } catch (_) {
      return rawUrl;
    }
  }

  recordBlock(tabId, reason) {
    if (tabId) {
      this.tabBlockedCounts.set(tabId, (this.tabBlockedCounts.get(tabId) || 0) + 1);
    }
    const s = this.store.getSettings();
    const patch = { totalBlocked: (s.totalBlocked || 0) + 1 };
    if (reason === 'malware') patch.totalMalwareBlocked = (s.totalMalwareBlocked || 0) + 1;
    if (reason === 'tracking-params-stripped') patch.totalParamsStripped = (s.totalParamsStripped || 0) + 1;
    if (reason === 'upgrade-https') patch.totalHttpsUpgrades = (s.totalHttpsUpgrades || 0) + 1;
    this.store.updateSettings(patch);
  }

  getTabBlockCount(tabId) {
    return this.tabBlockedCounts.get(tabId) || 0;
  }

  resetTabBlockCount(tabId) {
    this.tabBlockedCounts.delete(tabId);
  }

  /**
   * Refreshes local anti-malware & phishing blocklist from public abuse.ch URLHaus & OpenPhish feeds.
   * Privacy-preserving: downloads feed locally; NEVER sends visited URLs to any server.
   */
  async refreshThreatFeed() {
    const hosts = new Set(MALWARE_SEED_HOSTS);
    const sources = [];
    const feeds = [
      { name: 'URLHaus', url: 'https://urlhaus.abuse.ch/downloads/text_online/' },
      { name: 'OpenPhish', url: 'https://openphish.com/feed.txt' }
    ];

    for (const feed of feeds) {
      try {
        const text = await fetchTextHttps(feed.url, 15000);
        let added = 0;
        for (const line of text.split(/\r?\n/)) {
          const trimmed = line.trim();
          if (!trimmed || trimmed.startsWith('#')) continue;
          const h = extractHostname(trimmed);
          if (h && !/^\d+\.\d+\.\d+\.\d+$/.test(h)) {
            hosts.add(h);
            added++;
          }
          if (added >= 15000) break;
        }
        if (added > 0) sources.push(`${feed.name} (${added})`);
      } catch (_) {}
    }

    if (sources.length === 0) {
      return { ok: false, error: 'Could not reach threat feeds (offline or blocked). Built-in seed database remains active.', count: this.malwareSet.size };
    }

    const hostList = Array.from(hosts);
    this.malwareSet = hosts;
    this.threatCacheMeta = {
      updatedAt: Date.now(),
      count: hostList.length,
      source: sources.join(' + ')
    };
    this.store.saveThreatCache({ hosts: hostList, ...this.threatCacheMeta });
    return { ok: true, ...this.threatCacheMeta };
  }

  /**
   * Inspects a downloaded file for malware risk (extension, double-extension, insecure source, SHA-256).
   */
  async scanDownload(filePath, fileName, sourceUrl = '', sourcePageUrl = '') {
    const warnings = [];
    const lower = String(fileName || path.basename(filePath || '')).toLowerCase();
    const ext = path.extname(lower);
    let risk = 'safe';

    // Double extension trap (e.g. report.pdf.exe)
    if (/\.(pdf|docx?|xlsx?|jpg|png|txt|mp4|zip)\.(exe|scr|bat|cmd|ps1|vbs|js|msi|hta|jar|com|pif)$/i.test(lower)) {
      risk = 'high';
      warnings.push('Suspicious double extension detected (possible disguised executable).');
    } else if (DANGEROUS_EXTENSIONS.has(ext)) {
      risk = 'medium';
      warnings.push(`Executable or script file (${ext}). Only open if you trust the source.`);
    }

    if (/^http:\/\//i.test(sourceUrl) && (risk === 'medium' || risk === 'high')) {
      risk = 'high';
      warnings.push('Downloaded over unencrypted HTTP — file may have been tampered with in transit.');
    }

    const srcHost = extractHostname(sourceUrl) || extractHostname(sourcePageUrl);
    if (srcHost && isDomainMatch(srcHost, this.malwareSet)) {
      risk = 'high';
      warnings.push(`Download originated from flagged malicious host: ${srcHost}`);
    }

    let sha256 = '';
    if (filePath && fs.existsSync(filePath)) {
      try {
        sha256 = await computeFileSha256(filePath);
      } catch (_) {}
    }

    return {
      risk, // safe | medium | high
      warnings,
      sha256,
      scannedAt: Date.now()
    };
  }

  /**
   * Optional hash-only VirusTotal v3 lookup (user supplies their own API key).
   */
  async checkVirusTotalHash(sha256) {
    const apiKey = (this.store.getSettings().virusTotalApiKey || '').trim();
    if (!apiKey) return { ok: false, error: 'Add a free VirusTotal API key in Security settings to enable cloud hash scanning.' };
    if (!sha256 || !/^[a-f0-9]{64}$/i.test(sha256)) return { ok: false, error: 'Invalid SHA-256 hash' };
    return new Promise((resolve) => {
      const req = https.get({
        hostname: 'www.virustotal.com',
        path: `/api/v3/files/${sha256}`,
        headers: { 'x-apikey': apiKey, 'User-Agent': 'DayVBrowser-Shield/1.0' },
        timeout: 12000
      }, (res) => {
        const chunks = [];
        res.on('data', (c) => chunks.push(c));
        res.on('end', () => {
          try {
            if (res.statusCode === 404) {
              resolve({ ok: true, found: false, message: 'Unknown file hash (not yet seen by VirusTotal).' });
              return;
            }
            const json = JSON.parse(Buffer.concat(chunks).toString('utf8'));
            const stats = json?.data?.attributes?.last_analysis_stats;
            if (!stats) {
              resolve({ ok: false, error: json?.error?.message || `HTTP ${res.statusCode}` });
              return;
            }
            resolve({
              ok: true,
              found: true,
              malicious: stats.malicious || 0,
              suspicious: stats.suspicious || 0,
              harmless: stats.harmless || 0,
              undetected: stats.undetected || 0,
              link: `https://www.virustotal.com/gui/file/${sha256}`
            });
          } catch (e) {
            resolve({ ok: false, error: e.message });
          }
        });
      });
      req.on('error', (e) => resolve({ ok: false, error: e.message }));
      req.on('timeout', () => { req.destroy(); resolve({ ok: false, error: 'Request timed out' }); });
    });
  }

  getStatus() {
    const s = this.store.getSettings();
    return {
      adBlockEnabled: s.adBlockEnabled,
      trackerBlockEnabled: s.trackerBlockEnabled,
      cookieBlockerEnabled: s.cookieBlockerEnabled,
      queryParamStripEnabled: s.queryParamStripEnabled,
      httpsFirstEnabled: s.httpsFirstEnabled,
      malwareShieldEnabled: s.malwareShieldEnabled,
      homographProtectionEnabled: s.homographProtectionEnabled,
      fingerprintProtection: s.fingerprintProtection,
      webRtcPolicy: s.webRtcPolicy,
      totalBlocked: s.totalBlocked || 0,
      totalMalwareBlocked: s.totalMalwareBlocked || 0,
      totalParamsStripped: s.totalParamsStripped || 0,
      totalHttpsUpgrades: s.totalHttpsUpgrades || 0,
      blockedHostRules: this.blockedSet.size + (s.customBlocklist || []).length,
      threatFeed: this.threatCacheMeta
    };
  }
}

module.exports = { ShieldEngine, extractHostname, checkHomographRisk, computeFileSha256 };
