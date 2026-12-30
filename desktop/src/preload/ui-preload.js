'use strict';

const { contextBridge, ipcRenderer } = require('electron');

const invoke = (ch, ...args) => ipcRenderer.invoke(ch, ...args);
const on = (ch, cb) => {
  const listener = (_e, data) => cb(data);
  ipcRenderer.on(ch, listener);
  return () => ipcRenderer.removeListener(ch, listener);
};

contextBridge.exposeInMainWorld('dayAPI', {
  // Window controls
  winMinimize: () => invoke('win:minimize'),
  winMaximize: () => invoke('win:maximize'),
  winClose: () => invoke('win:close'),
  winIsMaximized: () => invoke('win:isMaximized'),
  openNewPrivateWindow: () => invoke('win:newPrivate'),
  setOverlayActive: (active) => invoke('ui:setOverlayActive', active),
  captureActivePage: () => invoke('ui:captureActivePage'),
  setViewportBounds: (bounds) => invoke('ui:setViewportBounds', bounds),

  // Bootstrap & Settings
  bootstrap: () => invoke('app:bootstrap'),
  updateSettings: (patch) => invoke('settings:update', patch),
  checkUpdates: () => invoke('app:checkUpdates'),
  clearBrowsingData: (opts) => invoke('privacy:clearData', opts),
  openExternal: (url) => invoke('app:openExternal', url),
  pickFile: (opts) => invoke('dialog:pickFile', opts),
  pickFolder: () => invoke('dialog:pickFolder'),
  pickSaveFile: (opts) => invoke('dialog:pickSaveFile', opts),

  // Tabs, Stacks, Split View, Workspaces
  createTab: (opts) => invoke('tab:create', opts),
  closeTab: (tabId) => invoke('tab:close', tabId),
  activateTab: (tabId) => invoke('tab:activate', tabId),
  navigateTab: (tabId, input) => invoke('tab:navigate', tabId, input),
  tabAction: (tabId, action, arg) => invoke('tab:action', tabId, action, arg),
  reopenClosedTab: () => invoke('tab:reopenClosed'),
  setSplitView: (leftId, rightId) => invoke('tab:setSplit', leftId, rightId),
  hibernateTab: (tabId) => invoke('tab:hibernate', tabId),
  setTabGroup: (tabId, group) => invoke('tab:setGroup', tabId, group),
  reorderTabs: (orderedIds) => invoke('tab:reorder', orderedIds),
  findInPage: (text, opts) => invoke('tab:find', text, opts),
  stopFindInPage: () => invoke('tab:stopFind'),

  // Workspaces
  saveWorkspaces: (list) => invoke('workspace:save', list),
  switchWorkspace: (id) => invoke('workspace:switch', id),

  // Bookmarks & Import/Export
  getBookmarks: () => invoke('bookmarks:list'),
  addBookmark: (entry) => invoke('bookmarks:add', entry),
  updateBookmark: (id, patch) => invoke('bookmarks:update', id, patch),
  deleteBookmark: (id) => invoke('bookmarks:delete', id),
  exportBookmarksHtml: () => invoke('bookmarks:exportHtml'),
  importBookmarksHtml: () => invoke('bookmarks:importHtml'),
  findDuplicateBookmarks: () => invoke('bookmarks:findDupes'),

  // History
  getHistory: () => invoke('history:list'),
  deleteHistoryItem: (id) => invoke('history:delete', id),
  deleteHistoryBulk: (ids) => invoke('history:deleteBulk', ids),
  deleteHistoryDomain: (domain) => invoke('history:deleteDomain', domain),
  getTopHistorySites: (limit) => invoke('history:topSites', limit),
  clearHistory: (sinceMs) => invoke('history:clear', sinceMs),
  exportHistory: (format) => invoke('history:export', format),

  // Notes & Reading List
  getNotes: () => invoke('notes:list'),
  saveNotes: (list) => invoke('notes:save', list),
  getReadingList: () => invoke('reading:list'),
  saveReadingList: (list) => invoke('reading:save', list),

  // Password Manager
  pwStatus: () => invoke('pw:status'),
  pwUnlock: (pw) => invoke('pw:unlock', pw),
  pwLock: () => invoke('pw:lock'),
  pwSetMaster: (newPw, curPw) => invoke('pw:setMaster', newPw, curPw),
  pwList: () => invoke('pw:list'),
  pwReveal: (id) => invoke('pw:reveal', id),
  pwSave: (entry) => invoke('pw:save', entry),
  pwDelete: (id) => invoke('pw:delete', id),
  pwGenerate: (opts) => invoke('pw:generate', opts),
  pwAudit: () => invoke('pw:audit'),
  pwImportCsv: () => invoke('pw:importCsv'),
  pwExportCsv: () => invoke('pw:exportCsv'),
  pwAutofillActiveTab: (id) => invoke('pw:autofillActive', id),
  pwSavePromptDecision: (save, data) => invoke('pw:promptDecision', save, data),

  // Day Shield & Anti-Malware
  shieldStatus: () => invoke('shield:status'),
  shieldToggleSite: (url) => invoke('shield:toggleSite', url),
  shieldRefreshThreatFeed: () => invoke('shield:refreshThreatFeed'),
  shieldBypassWarning: (tabId, url) => invoke('shield:bypassWarning', tabId, url),
  shieldCheckVirusTotal: (sha256) => invoke('shield:checkVT', sha256),
  setSitePermission: (origin, perm, val) => invoke('shield:setPermission', origin, perm, val),

  // Downloads & Media Grabber
  dlList: () => invoke('dl:list'),
  dlStartParallel: (opts) => invoke('dl:startParallel', opts),
  dlPause: (id) => invoke('dl:pause', id),
  dlResume: (id) => invoke('dl:resume', id),
  dlCancel: (id) => invoke('dl:cancel', id),
  dlRemove: (id) => invoke('dl:remove', id),
  dlClearCompleted: () => invoke('dl:clearCompleted'),
  dlOpenFile: (filePath) => invoke('dl:openFile', filePath),
  dlShowInFolder: (filePath) => invoke('dl:showInFolder', filePath),
  grabberList: (tabId) => invoke('grabber:list', tabId),

  // VPN Hub
  vpnStatus: () => invoke('vpn:status'),
  vpnGetProfiles: () => invoke('vpn:profiles'),
  vpnLoadServers: () => invoke('vpn:servers'),
  vpnRefreshServers: (url) => invoke('vpn:refreshServers', url),
  vpnImportCsv: (csvText) => invoke('vpn:importCsv', csvText),
  vpnConnectServer: (server) => invoke('vpn:connectServer', server),
  vpnConnectOvpn: (payload) => invoke('vpn:connectOvpn', payload),
  vpnConnectWg: (profile) => invoke('vpn:connectWg', profile),
  vpnDisconnect: () => invoke('vpn:disconnect'),
  vpnCheckIp: () => invoke('vpn:checkIp'),
  vpnSaveWg: (profile) => invoke('vpn:saveWg', profile),
  vpnDeleteWg: (id) => invoke('vpn:deleteWg', id),
  vpnSaveOvpn: (profile) => invoke('vpn:saveOvpn', profile),
  vpnDeleteOvpn: (id) => invoke('vpn:deleteOvpn', id),
  vpnNewWgKey: (name) => invoke('vpn:newWgKey', name),
  vpnApplyProxy: (cfg) => invoke('vpn:applyProxy', cfg),

  // Cross-Device Sync (Passkey + Account Linking + LAN P2P)
  syncStatus: () => invoke('sync:status'),
  syncGeneratePasskey: () => invoke('sync:generatePasskey'),
  syncSetPasskey: (pk) => invoke('sync:setPasskey', pk),
  syncExportFile: (pk) => invoke('sync:exportFile', pk),
  syncImportFile: (pk) => invoke('sync:importFile', pk),
  syncStartLan: (pk) => invoke('sync:startLan', pk),
  syncStopLan: () => invoke('sync:stopLan'),
  syncWithLanPeer: (url, pk) => invoke('sync:withLanPeer', url, pk),
  syncWithGist: (opts) => invoke('sync:withGist', opts),
  syncWithWebDav: (opts) => invoke('sync:withWebDav', opts),

  // Power Tools
  ffmpegCaps: () => invoke('tools:ffmpegCaps'),
  ffmpegRun: (opts) => invoke('tools:ffmpegRun', opts),
  vaultStatus: () => invoke('tools:vaultStatus'),
  vaultSetPin: (pin) => invoke('tools:vaultSetPin', pin),
  vaultUnlock: (pin) => invoke('tools:vaultUnlock', pin),
  vaultLock: () => invoke('tools:vaultLock'),
  vaultList: () => invoke('tools:vaultList'),
  vaultImport: (filePath) => invoke('tools:vaultImport', filePath),
  vaultRestore: (id) => invoke('tools:vaultRestore', id),
  vaultDelete: (id) => invoke('tools:vaultDelete', id),
  lanShareStart: (filePath) => invoke('tools:lanShareStart', filePath),
  lanShareStop: () => invoke('tools:lanShareStop', ),
  lanShareStatus: () => invoke('tools:lanShareStatus'),
  archiveExtract: (filePath) => invoke('tools:archiveExtract', filePath),

  // Extensions
  extList: () => invoke('ext:list'),
  extLoadUnpacked: () => invoke('ext:loadUnpacked'),
  extRemove: (id) => invoke('ext:remove', id),

  // Events from main process
  onEvent: (channel, cb) => on(channel, cb)
});
