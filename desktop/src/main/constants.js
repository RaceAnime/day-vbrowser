'use strict';

const APP_VERSION = '1.0.0';
const APP_NAME = 'Day VBrowser';
const GITHUB_REPO = 'RaceAnime/day-vbrowser';

const SEARCH_ENGINES = {
  duckduckgo: { id: 'duckduckgo', label: 'DuckDuckGo', url: 'https://duckduckgo.com/?q=%s', shortcut: 'd' },
  brave: { id: 'brave', label: 'Brave Search', url: 'https://search.brave.com/search?q=%s', shortcut: 'b' },
  startpage: { id: 'startpage', label: 'Startpage', url: 'https://www.startpage.com/do/search?query=%s', shortcut: 's' },
  google: { id: 'google', label: 'Google', url: 'https://www.google.com/search?q=%s', shortcut: 'g' },
  bing: { id: 'bing', label: 'Bing', url: 'https://www.bing.com/search?q=%s', shortcut: 'i' },
  wikipedia: { id: 'wikipedia', label: 'Wikipedia', url: 'https://en.wikipedia.org/wiki/Special:Search?search=%s', shortcut: 'w' },
  github: { id: 'github', label: 'GitHub', url: 'https://github.com/search?q=%s', shortcut: 'gh' },
  youtube: { id: 'youtube', label: 'YouTube', url: 'https://www.youtube.com/results?search_query=%s', shortcut: 'yt' }
};

const DOH_PROVIDERS = {
  cloudflare: { id: 'cloudflare', label: 'Cloudflare 1.1.1.1', mode: 'secure', uri: 'https://mozilla.cloudflare-dns.com/dns-query' },
  adguard: { id: 'adguard', label: 'AdGuard DNS (AdBlock)', mode: 'secure', uri: 'https://dns.adguard-dns.com/dns-query' },
  quad9: { id: 'quad9', label: 'Quad9 (Malware Shield)', mode: 'secure', uri: 'https://dns.quad9.net/dns-query' },
  mullvad: { id: 'mullvad', label: 'Mullvad DNS (No-Log)', mode: 'secure', uri: 'https://dns.mullvad.net/dns-query' },
  off: { id: 'off', label: 'System Default', mode: 'off', uri: '' }
};

const THEMES = {
  'cyber-cyan': {
    id: 'cyber-cyan', label: 'Obsidian Cyber Cyan', isDark: true,
    accent: '#22D3EE', accent2: '#10B981', bg: '#060D19', surface: '#0D192B', elevated: '#132238', ink: '#F1F5F9', muted: '#94A3B8'
  },
  'arctic-frost': {
    id: 'arctic-frost', label: 'Arctic Frost Cyan', isDark: false,
    accent: '#0284C7', accent2: '#059669', bg: '#F0F9FF', surface: '#FFFFFF', elevated: '#E2F1FC', ink: '#0F172A', muted: '#475569'
  },
  'royal-gold': {
    id: 'royal-gold', label: 'Sovereign Royal Gold', isDark: true,
    accent: '#F59E0B', accent2: '#FBBF24', bg: '#0B0906', surface: '#17120B', elevated: '#241C11', ink: '#FEF9EE', muted: '#B8A88A'
  },
  'midnight-emerald': {
    id: 'midnight-emerald', label: 'Midnight Emerald', isDark: true,
    accent: '#10B981', accent2: '#34D399', bg: '#05110E', surface: '#0B1F19', elevated: '#112E25', ink: '#ECFDF5', muted: '#86B3A4'
  },
  'crimson-noir': {
    id: 'crimson-noir', label: 'Crimson Noir', isDark: true,
    accent: '#FB7185', accent2: '#F43F5E', bg: '#120609', surface: '#1E0C11', elevated: '#2B131A', ink: '#FFF1F2', muted: '#B8919B'
  },
  'solar-light': {
    id: 'solar-light', label: 'Paper Light', isDark: false,
    accent: '#2563EB', accent2: '#0EA5E9', bg: '#F8FAFC', surface: '#FFFFFF', elevated: '#F1F5F9', ink: '#0F172A', muted: '#475569'
  }
};

const POPULAR_ADDONS = [
  {
    name: 'uBlock Origin',
    desc: 'Best-in-class ad, tracker & malware filter',
    chromeUrl: 'https://chromewebstore.google.com/search/uBlock%20Origin',
    firefoxUrl: 'https://addons.mozilla.org/en-US/firefox/addon/ublock-origin/'
  },
  {
    name: 'Dark Reader',
    desc: 'Adaptive dark mode on every website',
    chromeUrl: 'https://chromewebstore.google.com/detail/dark-reader/eimadpbcbfnmbkopoojfekhnkhdbieeh',
    firefoxUrl: 'https://addons.mozilla.org/en-US/firefox/addon/darkreader/'
  },
  {
    name: 'Privacy Badger',
    desc: 'Automatically learns to block invisible trackers',
    chromeUrl: 'https://chromewebstore.google.com/detail/privacy-badger/pkehgijcmpdhfbdbbnkijodmdjhbjlgp',
    firefoxUrl: 'https://addons.mozilla.org/en-US/firefox/addon/privacy-badger17/'
  },
  {
    name: 'SponsorBlock',
    desc: 'Skip sponsored segments in YouTube videos',
    chromeUrl: 'https://chromewebstore.google.com/detail/sponsorblock-for-youtube/mnjggcdmjocbbbhaepdhchncahnbgone',
    firefoxUrl: 'https://addons.mozilla.org/en-US/firefox/addon/sponsorblock/'
  },
  {
    name: 'Violentmonkey',
    desc: 'Open-source custom userscript manager',
    chromeUrl: 'https://chromewebstore.google.com/detail/violentmonkey/jinjaccalgkegednnccohejagnlnfdag',
    firefoxUrl: 'https://addons.mozilla.org/en-US/firefox/addon/violentmonkey/'
  }
];

const BLOCKED_HOSTS = [
  'doubleclick.net', 'googlesyndication.com', 'googleadservices.com', 'google-analytics.com',
  'googletagmanager.com', 'googletagservices.com', 'adservice.google.com', 'pagead2.googlesyndication.com',
  'adnxs.com', 'adsrvr.org', 'advertising.com', 'admob.com', 'adsafeprotected.com',
  'amazon-adsystem.com', 'criteo.com', 'criteo.net', 'taboola.com', 'outbrain.com',
  'pubmatic.com', 'rubiconproject.com', 'openx.net', 'casalemedia.com', 'indexww.com',
  'smartadserver.com', 'sharethrough.com', 'triplelift.com', 'mgid.com', 'revcontent.com',
  'popads.net', 'popcash.net', 'propellerads.com', 'adcash.com', 'exoclick.com',
  'trafficjunky.com', 'juicyads.com', 'clickadu.com', 'hilltopads.com', 'adsterra.com',
  'effectivegatecpm.com', 'highperformanceformat.com', 'profitabledisplaynetwork.com',
  'scorecardresearch.com', 'quantserve.com', 'hotjar.com', 'mixpanel.com', 'amplitude.com',
  'segment.io', 'segment.com', 'branch.io', 'appsflyer.com', 'adjust.com',
  'newrelic.com', 'nr-data.net', 'sentry.io', 'bugsnag.com', 'clarity.ms',
  'facebook.net', 'connect.facebook.net', 'analytics.tiktok.com', 'ads.tiktok.com',
  'ads-twitter.com', 'analytics.twitter.com', 'ads.yahoo.com', 'gemini.yahoo.com',
  'moatads.com', 'serving-sys.com', 'zedo.com', 'unityads.unity3d.com', 'applovin.com',
  'vungle.com', 'chartboost.com', 'inmobi.com', 'ironsrc.com', 'supersonicads.com',
  'coinhive.com', 'coin-hive.com', 'crypto-loot.com', 'jsecoin.com', 'minero.cc',
  'webminepool.com', 'monerominer.rocks', 'authedmine.com', 'cryptonight.net', 'coinblind.com',
  '1rx.io', '33across.com', '3lift.com', 'bidswitch.net', 'bluekai.com',
  'demdex.net', 'krxd.net', 'liadm.com', 'mathtag.com', 'media.net',
  'omtrdc.net', 'rkdms.com', 'rlcdn.com', 'sitescout.com', 'tapad.com',
  'teads.tv', 'turn.com', 'yieldmo.com', 'bat.bing.com', 'pixel.advertising.com'
];

// Built-in baseline known-malicious / phishing / crypto-scam / exploit seed domains
// (augmented dynamically by live URLHaus / OpenPhish threat feeds when refreshed)
const MALWARE_SEED_HOSTS = [
  'testsafebrowsing.appspot.com',
  'malware.testing.google.test',
  'amtso.org',
  'coinhive.com',
  'coin-hive.com',
  'crypto-loot.com',
  'minero.cc',
  'webminepool.com',
  'monerominer.rocks',
  'eicar.org'
];

const TRACKING_QUERY_PARAMS = new Set([
  'utm_source', 'utm_medium', 'utm_campaign', 'utm_term', 'utm_content', 'utm_id', 'utm_name',
  'fbclid', 'gclid', 'gclsrc', 'dclid', 'msclkid', 'yclid', 'twclid', 'ttclid', 'wbraid', 'gbraid',
  'mc_cid', 'mc_eid', 'mkt_tok', 'igshid', 'si', 'spm', 'ref_src', 'ref_url', '_hsenc', '_hsmi',
  'hsCtaTracking', 'oly_anon_id', 'oly_enc_id', 'vero_id', 'wickedid', 'srsltid'
]);

const DANGEROUS_EXTENSIONS = new Set([
  '.exe', '.msi', '.msp', '.scr', '.bat', '.cmd', '.com', '.pif', '.vbs', '.vbe',
  '.js', '.jse', '.wsf', '.wsh', '.ps1', '.psm1', '.hta', '.cpl', '.msc', '.jar',
  '.reg', '.lnk', '.iso', '.img', '.vhd', '.vhdx', '.dll', '.sys', '.drv',
  '.apk', '.xapk', '.dmg', '.pkg', '.sh', '.run', '.appimage', '.deb', '.rpm'
]);

const DEFAULT_SETTINGS = {
  // Appearance & Vivaldi customization
  theme: 'cyber-cyan',
  accentColor: '', // empty = theme default
  tabBarPosition: 'top', // top | bottom | left | right
  addressBarPosition: 'top', // top | bottom
  uiDensity: 'normal', // compact | normal | spacious
  cornerRadius: 10, // 0..18
  fontFamily: 'system', // system | inter | jetbrains | georgia
  showBookmarksBar: true,
  bookmarksBarAutoHide: false,
  showStatusBar: true,
  showSidePanel: true,
  sidePanelPosition: 'left', // left | right
  showHomeButton: true,
  showVpnButton: true,
  showShieldButton: true,
  showGrabberButton: true,
  showPowerToolsButton: true,
  showPasswordsButton: true,
  customBackgroundUrl: '',
  homeShowAvatar: true,
  homeShowVpnCard: true,
  homeShowShieldStats: true,
  homeShowClock: true,
  compactTabs: false,
  verticalTabWidth: 220,

  // Search & Navigation
  searchEngine: 'duckduckgo',
  startupBehavior: 'restore', // restore | home | custom
  startupUrl: 'day://newtab',
  newTabUrl: 'day://newtab',
  mouseGesturesEnabled: true,
  hardwareAcceleration: true,
  autoHibernateMinutes: 30, // 0 = off

  // Privacy & Brave-level Security / Anti-Malware
  adBlockEnabled: true,
  trackerBlockEnabled: true,
  cookieBlockerEnabled: true,
  queryParamStripEnabled: true,
  httpsFirstEnabled: true,
  malwareShieldEnabled: true,
  homographProtectionEnabled: true,
  blockThirdPartyCookies: true,
  fingerprintProtection: 'standard', // off | standard | strict
  webRtcPolicy: 'disable_non_proxied_udp', // default | disable_non_proxied_udp | default_public_interface_only
  sendGpcAndDnt: true,
  blockPopups: true,
  blockNotifications: true,
  clearDataOnExit: false,
  dohProvider: 'cloudflare',
  customDohUrl: '',
  virusTotalApiKey: '',
  threatFeedAutoUpdate: true,

  // Passwords
  promptSavePasswords: true,
  autoFillPasswords: true,

  // Downloads & Media Grabber
  mediaGrabberEnabled: true,
  downloadDir: '', // empty = OS Downloads/DayVBrowser
  downloadThreads: 8,
  askDownloadLocation: false,
  autoOpenDownloadsBar: true,
  quarantineDangerousDownloads: true,
  autoRemuxHls: true,

  // VPN & Proxy
  proxyEnabled: false,
  proxyType: 'socks5', // http | socks5
  proxyHost: '127.0.0.1',
  proxyPort: 9050,
  vpnKillSwitch: false,
  vpnAutoConnect: false,

  // Sync
  syncEnabled: false,
  syncMode: 'file', // lan | webdav | gist | file
  syncUrl: '',
  syncUsername: '',
  syncGistId: '',
  syncIncludeHistory: false,
  syncIncludeVpnConfigs: false,
  syncIncludePasswords: true,
  syncIncludeSettings: true,
  syncIncludeBookmarks: true,
  syncIncludeTabs: false,
  syncAutoIntervalMin: 15,

  // Stats
  totalBlocked: 0,
  totalMalwareBlocked: 0,
  totalParamsStripped: 0,
  totalHttpsUpgrades: 0,
  customBlocklist: [],
  shieldAllowlist: [],
  sitePermissions: {}
};

const DEFAULT_BOOKMARKS = [
  { id: 'bm-folder-bar', type: 'folder', title: 'Bookmarks Bar', parentId: null, createdAt: 1700000000000, updatedAt: 1700000000000, order: 0 },
  { id: 'bm-folder-addons', type: 'folder', title: 'Extensions & Privacy', parentId: 'bm-folder-bar', createdAt: 1700000000001, updatedAt: 1700000000001, order: 0 },
  { id: 'bm-1', type: 'bookmark', title: 'uBlock Origin', url: 'https://addons.mozilla.org/en-US/firefox/addon/ublock-origin/', parentId: 'bm-folder-addons', tags: ['privacy', 'addon'], createdAt: 1700000000002, updatedAt: 1700000000002, order: 0 },
  { id: 'bm-2', type: 'bookmark', title: 'Dark Reader', url: 'https://darkreader.org/', parentId: 'bm-folder-addons', tags: ['addon', 'theme'], createdAt: 1700000000003, updatedAt: 1700000000003, order: 1 },
  { id: 'bm-3', type: 'bookmark', title: 'Privacy Badger', url: 'https://privacybadger.org/', parentId: 'bm-folder-addons', tags: ['privacy'], createdAt: 1700000000004, updatedAt: 1700000000004, order: 2 },
  { id: 'bm-4', type: 'bookmark', title: 'Day VBrowser', url: 'https://github.com/RaceAnime/day-vbrowser', parentId: 'bm-folder-bar', tags: ['dev', 'github'], createdAt: 1700000000005, updatedAt: 1700000000005, order: 1 },
  { id: 'bm-5', type: 'bookmark', title: 'DuckDuckGo', url: 'https://duckduckgo.com/', parentId: 'bm-folder-bar', tags: ['search'], createdAt: 1700000000006, updatedAt: 1700000000006, order: 2 },
  { id: 'bm-6', type: 'bookmark', title: 'Wikipedia', url: 'https://www.wikipedia.org/', parentId: 'bm-folder-bar', tags: ['reference'], createdAt: 1700000000007, updatedAt: 1700000000007, order: 3 },
  { id: 'bm-7', type: 'bookmark', title: 'GitHub', url: 'https://github.com/', parentId: 'bm-folder-bar', tags: ['dev'], createdAt: 1700000000008, updatedAt: 1700000000008, order: 4 },
  { id: 'bm-8', type: 'bookmark', title: 'YouTube', url: 'https://www.youtube.com/', parentId: 'bm-folder-bar', tags: ['media'], createdAt: 1700000000009, updatedAt: 1700000000009, order: 5 },
  { id: 'bm-9', type: 'bookmark', title: 'EFF Cover Your Tracks', url: 'https://coveryourtracks.eff.org/', parentId: 'bm-folder-bar', tags: ['security'], createdAt: 1700000000010, updatedAt: 1700000000010, order: 6 }
];

const DEFAULT_WORKSPACES = [
  { id: 'ws-default', name: 'Personal', icon: '🌐', color: '#22D3EE' },
  { id: 'ws-work', name: 'Work', icon: '💼', color: '#10B981' },
  { id: 'ws-dev', name: 'Dev', icon: '⚡', color: '#A78BFA' }
];

const INTERNAL_PAGES = new Set([
  'day://newtab',
  'day://bookmarks',
  'day://passwords',
  'day://downloads',
  'day://history',
  'day://settings',
  'day://vpn',
  'day://sync',
  'day://powertools',
  'day://shield',
  'day://extensions',
  'day://notes',
  'day://grabber'
]);

const VPNGATE_MIRROR_URL = 'https://raw.githubusercontent.com/GeorgeXie2333/vpngate-list-mirror/main/data/vpngate.csv';

module.exports = {
  APP_VERSION,
  APP_NAME,
  GITHUB_REPO,
  SEARCH_ENGINES,
  DOH_PROVIDERS,
  THEMES,
  POPULAR_ADDONS,
  BLOCKED_HOSTS,
  MALWARE_SEED_HOSTS,
  TRACKING_QUERY_PARAMS,
  DANGEROUS_EXTENSIONS,
  DEFAULT_SETTINGS,
  DEFAULT_BOOKMARKS,
  DEFAULT_WORKSPACES,
  INTERNAL_PAGES,
  VPNGATE_MIRROR_URL
};
