'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const os = require('os');
const path = require('path');

const { BrowserStore } = require('../src/main/store');
const { PasswordManager, generatePassword, scorePasswordStrength } = require('../src/main/password-manager');
const { exportBookmarksHtml, importBookmarksHtml, findDuplicateBookmarks } = require('../src/main/bookmark-io');
const { ShieldEngine, checkHomographRisk } = require('../src/main/shield-engine');
const { sanitizeOvpnConfig, parseVpnGateCsv, generateWireGuardKeypair, generateWireGuardTemplate } = require('../src/main/vpn-engine');
const { generateSyncPasskey, sealSyncBundle, openSyncBundle, mergeCollections } = require('../src/main/sync-engine');
const { parseHlsMaster, classify } = require('../src/main/media-grabber');
const { PrivateVault, extractArchiveSafe } = require('../src/main/power-tools');

function tmpDir(prefix = 'dvb-test-') {
  return fs.mkdtempSync(path.join(os.tmpdir(), prefix));
}

test('BrowserStore atomic writes and .bak crash recovery', () => {
  const dir = tmpDir();
  const store = new BrowserStore(dir);
  store.updateSettings({ tabBarPosition: 'left', uiDensity: 'compact' });
  store.updateSettings({ addressBarPosition: 'bottom' });

  // Corrupt primary file to simulate mid-write crash; .bak must recover!
  fs.writeFileSync(store.files.settings, '{broken-json', 'utf8');
  const recovered = new BrowserStore(dir).getSettings();
  assert.equal(recovered.tabBarPosition, 'left');
  assert.equal(recovered.uiDensity, 'compact');
  fs.rmSync(dir, { recursive: true, force: true });
});

test('PasswordManager encryption, master lock, generator, audit, and CSV I/O', () => {
  const dir = tmpDir();
  const pm = new PasswordManager(dir, null);
  const strong = generatePassword({ length: 24, upper: true, lower: true, digits: true, symbols: true });
  assert.equal(strong.length, 24);
  assert.ok(scorePasswordStrength(strong).score >= 80);

  pm.save({ title: 'GitHub', url: 'https://github.com/login', username: 'alice@example.com', password: strong });
  pm.save({ title: 'WeakSite', url: 'https://weak.example.com', username: 'bob', password: 'password123' });
  pm.save({ title: 'ReuseSite', url: 'https://reuse.example.com', username: 'bob', password: 'password123' });

  assert.equal(pm.findForUrl('https://github.com/settings').length, 1);
  const audit = pm.audit();
  assert.equal(audit.total, 3);
  assert.equal(audit.weak.length, 2);
  assert.equal(audit.reused.length, 1);

  const csv = pm.exportCsv();
  assert.ok(csv.includes('github.com'));

  // Enable master password & verify lock/unlock
  assert.equal(pm.setMasterPassword('SuperSecret#99').ok, true);
  assert.equal(pm.lock(), true);
  assert.equal(pm.isLocked(), true);
  assert.equal(pm.unlock('wrong').ok, false);
  assert.equal(pm.unlock('SuperSecret#99').ok, true);
  assert.equal(pm.list().length, 3);

  // Import CSV into a clean vault
  const dir2 = tmpDir();
  const pm2 = new PasswordManager(dir2, null);
  const imp = pm2.importCsv(csv);
  assert.equal(imp.imported, 3);

  fs.rmSync(dir, { recursive: true, force: true });
  fs.rmSync(dir2, { recursive: true, force: true });
});

test('Bookmark HTML export/import (Chrome/Brave compatible) and duplicate detection', () => {
  const dir = tmpDir();
  const store = new BrowserStore(dir);
  const items = store.getBookmarks();
  const html = exportBookmarksHtml(items);
  assert.ok(html.includes('NETSCAPE-Bookmark-file-1'));
  assert.ok(html.includes('uBlock Origin'));

  const res = importBookmarksHtml(html, []);
  assert.ok(res.imported.filter((i) => i.type === 'bookmark').length >= 9);

  const withDup = [...items, { ...items.find((i) => i.type === 'bookmark'), id: 'dup-1' }];
  assert.equal(findDuplicateBookmarks(withDup).length, 1);
  fs.rmSync(dir, { recursive: true, force: true });
});

test('ShieldEngine anti-malware, homograph warning, param stripping, HTTPS upgrade, and download scan', async () => {
  const dir = tmpDir();
  const store = new BrowserStore(dir);
  const shield = new ShieldEngine(store);

  assert.equal(shield.inspectNavigation('https://malware.testing.google.test/').action, 'block');
  assert.equal(shield.inspectNavigation('https://xn--pple-43d.com/').action, 'warn');
  assert.ok(checkHomographRisk('paypal-verify-login.example.com'));

  const stripped = shield.inspectNavigation('https://example.com/page?id=42&utm_source=twitter&fbclid=abc123');
  assert.equal(stripped.action, 'redirect');
  assert.equal(stripped.url, 'https://example.com/page?id=42');

  const upgraded = shield.inspectNavigation('http://example.org/hello');
  assert.equal(upgraded.action, 'upgrade-https');
  assert.equal(upgraded.url, 'https://example.org/hello');

  assert.equal(shield.shouldBlockSubresource('https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js', 'https://news.example.com', 'script'), 'tracker-ad');
  assert.equal(shield.shouldBlockSubresource('https://coinhive.com/lib/coinhive.min.js', 'https://site.example.com', 'script'), 'malware');

  const testFile = path.join(dir, 'invoice.pdf.exe');
  fs.writeFileSync(testFile, 'fake-binary');
  const scan = await shield.scanDownload(testFile, 'invoice.pdf.exe', 'http://example.com/invoice.pdf.exe', 'http://example.com');
  assert.equal(scan.risk, 'high');
  assert.equal(scan.sha256.length, 64);

  fs.rmSync(dir, { recursive: true, force: true });
});

test('VPN Engine parses bundled vpngate_seed.csv, sanitizes OpenVPN, and generates real X25519 WireGuard keys', () => {
  const seedPath = path.join(__dirname, '..', 'assets', 'vpngate_seed.csv');
  const csv = fs.readFileSync(seedPath, 'utf8');
  const servers = parseVpnGateCsv(csv);
  assert.ok(servers.length >= 10, `Expected >=10 seed servers, got ${servers.length}`);
  assert.ok(servers[0].ip && servers[0].ovpnBase64);

  const sanitized = sanitizeOvpnConfig('client\ndev tun\nblock-outside-dns\n', { autoVpnCreds: true });
  assert.ok(sanitized.includes('data-ciphers'));
  assert.ok(sanitized.includes('compat-mode 2.4.0'));
  assert.ok(sanitized.includes('auth-user-pass'));
  assert.ok(!sanitized.includes('block-outside-dns'));

  const kp = generateWireGuardKeypair();
  assert.equal(Buffer.from(kp.privateKey, 'base64').length, 32);
  assert.equal(Buffer.from(kp.publicKey, 'base64').length, 32);
  const tpl = generateWireGuardTemplate('MyWG');
  assert.ok(tpl.config.includes('[Interface]') && tpl.config.includes(tpl.privateKey));
});

test('SyncEngine E2EE seal/open, wrong passkey rejection, and LWW tombstone merge', () => {
  const pk = generateSyncPasskey();
  assert.ok(pk.length >= 12);

  const payload = { bookmarks: { items: [{ id: 'a', title: 'Test', updatedAt: 100 }], tombstones: {} } };
  const bundle = sealSyncBundle(payload, pk);
  assert.equal(bundle.format, 'day-vbrowser-sync');
  assert.ok(!JSON.stringify(bundle).includes('Test')); // encrypted!

  const opened = openSyncBundle(bundle, pk);
  assert.deepEqual(opened, payload);
  assert.throws(() => openSyncBundle(bundle, 'wrong-passkey-123'), /Wrong sync passkey/);

  const merged = mergeCollections(
    { items: [{ id: '1', v: 'old', updatedAt: 10 }, { id: '2', v: 'deleted', updatedAt: 5 }], tombstones: {} },
    { items: [{ id: '1', v: 'new', updatedAt: 20 }, { id: '3', v: 'added', updatedAt: 15 }], tombstones: { '2': 12 } }
  );
  assert.equal(merged.items.length, 2);
  assert.equal(merged.items.find((x) => x.id === '1').v, 'new');
  assert.equal(merged.items.find((x) => x.id === '2'), undefined);
  assert.equal(merged.items.find((x) => x.id === '3').v, 'added');
});

test('MediaGrabber classifies streams and expands HLS master playlists', () => {
  assert.equal(classify('https://cdn.example.com/movie.mp4', 'video/mp4'), 'video');
  assert.equal(classify('https://cdn.example.com/song.mp3', 'audio/mpeg'), 'audio');
  assert.equal(classify('https://cdn.example.com/doc.pdf', 'application/pdf'), 'file');
  const m3u8 = '#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080\n1080/index.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720\n720/index.m3u8\n';
  const vars = parseHlsMaster(m3u8, 'https://example.com/video/master.m3u8');
  assert.equal(vars.length, 2);
  assert.equal(vars[0].qualityLabel, '1080p HLS');
  assert.equal(vars[0].url, 'https://example.com/video/1080/index.m3u8');
});

test('PrivateVault AES-256-GCM round-trip and safe archive extraction blocks zip-slip', () => {
  const dir = tmpDir();
  const vault = new PrivateVault(dir);
  assert.equal(vault.setPin('4321').ok, true);

  const src = path.join(dir, 'secret.txt');
  fs.writeFileSync(src, 'top-secret-data', 'utf8');
  const imp = vault.importFile(src);
  assert.equal(imp.ok, true);
  vault.lock();
  assert.equal(vault.unlock('0000').ok, false);
  assert.equal(vault.unlock('4321').ok, true);
  const res = vault.restoreItem(imp.item.id, path.join(dir, 'out'));
  assert.equal(res.ok, true);
  assert.equal(fs.readFileSync(res.outputPath, 'utf8'), 'top-secret-data');

  // Safe zip test
  const AdmZip = require('adm-zip');
  const goodZip = path.join(dir, 'good.zip');
  const z = new AdmZip();
  z.addFile('hello.txt', Buffer.from('world'));
  z.writeZip(goodZip);
  const extOk = extractArchiveSafe(goodZip, path.join(dir, 'unzipped'));
  assert.equal(extOk.ok, true);
  assert.equal(fs.readFileSync(path.join(dir, 'unzipped', 'hello.txt'), 'utf8'), 'world');

  // Zip-slip attack test (patch raw ZIP headers because adm-zip sanitizes ../ on write)
  const badZip = path.join(dir, 'evil.zip');
  const bz = new AdmZip();
  bz.addFile('aa/bb/evil.txt', Buffer.from('pwned'));
  const rawBuf = bz.toBuffer();
  const target = Buffer.from('aa/bb/evil.txt');
  const evil = Buffer.from('../../evil.txt');
  let idx = rawBuf.indexOf(target);
  assert.ok(idx >= 0);
  while (idx >= 0) {
    evil.copy(rawBuf, idx);
    idx = rawBuf.indexOf(target, idx + target.length);
  }
  fs.writeFileSync(badZip, rawBuf);
  const extBad = extractArchiveSafe(badZip, path.join(dir, 'evil_out'));
  assert.equal(extBad.ok, false);
  assert.ok(/unsafe path traversal/i.test(extBad.error));

  fs.rmSync(dir, { recursive: true, force: true });
});

test('BrowserStore history management: top sites, bulk delete, delete by domain, and clear by range', () => {
  const dir = tmpDir();
  const store = new BrowserStore(dir);
  const now = Date.now();

  const a = store.addHistory({ title: 'GitHub Home', url: 'https://github.com/' });
  store.addHistory({ title: 'GitHub Home', url: 'https://github.com/' }); // increments visitCount
  const b = store.addHistory({ title: 'Docs', url: 'https://docs.github.com/en' });
  const c = store.addHistory({ title: 'Wiki', url: 'https://www.wikipedia.org/' });
  const d = store.addHistory({ title: 'News', url: 'https://news.ycombinator.com/' });

  // Simulate older timestamp on Wikipedia entry
  const rawHist = store.getHistory();
  const wikiItem = rawHist.find((h) => h.id === c.id);
  wikiItem.visitedAt = now - 3 * 86400_000;
  store._writeJson(store.files.history, rawHist);

  // Top sites should rank github.com first (2 visits)
  const top = store.getTopHistorySites(5);
  assert.equal(top[0].host, 'github.com');
  assert.equal(top[0].visits, 2);

  // Clear last 24h keeps only older Wikipedia entry? Actually test deleteByDomain first
  const domRes = store.deleteHistoryByDomain('github.com');
  assert.equal(domRes.removed, 2); // removes github.com and docs.github.com
  assert.equal(store.getHistory().length, 2);

  // Bulk delete single remaining ID
  store.deleteHistoryBulk([d.id]);
  assert.equal(store.getHistory().length, 1);
  assert.equal(store.getHistory()[0].id, c.id);

  // Clear since 24h ago preserves 3-day-old entry
  store.addHistory({ title: 'Fresh', url: 'https://example.com/fresh' });
  store.clearHistory(now - 86400_000);
  assert.equal(store.getHistory().length, 1);
  assert.equal(store.getHistory()[0].id, c.id);

  // Ignore unused lint references
  assert.ok(a && b);
  fs.rmSync(dir, { recursive: true, force: true });
});
