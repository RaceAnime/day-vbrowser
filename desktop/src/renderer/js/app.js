'use strict';

(async () => {
  const api = window.dayAPI;
  const $ = (id) => document.getElementById(id);

  function esc(str) {
    return String(str ?? '')
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  }

  function fmtBytes(bytes) {
    const n = Number(bytes) || 0;
    if (n < 1024) return `${n} B`;
    if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
    if (n < 1024 * 1024 * 1024) return `${(n / 1048576).toFixed(1)} MB`;
    return `${(n / 1073741824).toFixed(2)} GB`;
  }

  function fmtSpeed(bps) {
    if (!bps || bps <= 0) return '';
    return `${fmtBytes(bps)}/s`;
  }

  function toast(msg, kind = '') {
    const el = document.createElement('div');
    el.className = `toast ${kind}`;
    el.textContent = msg;
    $('toast-container').appendChild(el);
    setTimeout(() => el.remove(), 3400);
  }

  const state = {
    settings: {},
    themes: {},
    searchEngines: {},
    dohProviders: {},
    popularAddons: [],
    bookmarks: [],
    workspaces: [],
    activeWorkspaceId: 'ws-default',
    tabs: [],
    activeTabId: null,
    splitPair: { leftId: null, rightId: null },
    downloads: [],
    vpnStatus: {},
    shieldStatus: {},
    syncStatus: {},
    assets: {},
    activeSidePanel: null,
    zoom: 1,
    activePromptId: null
  };

  const panelMeta = {
    bookmarks: { title: 'Bookmarks', url: 'day://bookmarks' },
    passwords: { title: 'Passwords', url: 'day://passwords' },
    downloads: { title: 'Downloads', url: 'day://downloads' },
    grabber: { title: 'Media Grabber', url: 'day://grabber' },
    vpn: { title: 'Day VPN Hub', url: 'day://vpn' },
    shield: { title: 'Day Shield & Safety', url: 'day://shield' },
    sync: { title: 'Zero-Knowledge Sync', url: 'day://sync' },
    powertools: { title: 'Power Tools', url: 'day://powertools' },
    history: { title: 'History', url: 'day://history' },
    notes: { title: 'Notes & Reading List', url: 'day://notes' },
    extensions: { title: 'Extensions', url: 'day://extensions' },
    settings: { title: 'Customize & Settings', url: 'day://settings' }
  };

  function getActiveTab() {
    return state.tabs.find((t) => t.id === state.activeTabId) || null;
  }

  function isInternalUrl(u) {
    return String(u || '').startsWith('day://');
  }

  function syncViewportBounds() {
    const vp = $('viewport');
    if (!vp) return;
    const r = vp.getBoundingClientRect();
    api.setViewportBounds({ x: r.left, y: r.top, width: r.width, height: r.height });
  }

  const ro = new ResizeObserver(() => syncViewportBounds());
  ro.observe($('viewport'));

  async function setOverlayModal(open, html = '') {
    const overlay = $('modal-overlay');
    const card = $('modal-card');
    const backdrop = $('captured-backdrop');
    if (open) {
      const snap = await api.captureActivePage();
      if (snap) {
        backdrop.style.backgroundImage = `url(${snap})`;
        backdrop.classList.remove('hidden');
      }
      card.innerHTML = html;
      overlay.classList.remove('hidden');
      await api.setOverlayActive(true);
    } else {
      overlay.classList.add('hidden');
      backdrop.classList.add('hidden');
      backdrop.style.backgroundImage = '';
      card.innerHTML = '';
      await api.setOverlayActive(false);
    }
  }

  $('modal-overlay').addEventListener('click', (e) => {
    if (e.target === $('modal-overlay')) setOverlayModal(false);
  });

  function applyTheme() {
    const s = state.settings;
    const theme = state.themes[s.theme] || state.themes['cyber-cyan'] || Object.values(state.themes)[0];
    if (theme) {
      const root = document.documentElement.style;
      root.setProperty('--bg', theme.bg);
      root.setProperty('--surface', theme.surface);
      root.setProperty('--elevated', theme.elevated);
      root.setProperty('--ink', theme.ink);
      root.setProperty('--muted', theme.muted);
      root.setProperty('--accent', s.accentColor || theme.accent);
      root.setProperty('--accent-2', theme.accent2);
      root.setProperty('--accent-soft', `${s.accentColor || theme.accent}24`);
      root.setProperty('--border', `${s.accentColor || theme.accent}38`);
      root.setProperty('--radius', `${Number(s.cornerRadius ?? 10)}px`);
      root.setProperty('--on-accent', theme.isDark ? '#03151F' : '#FFFFFF');
      document.body.dataset.theme = theme.id;
    }

    document.body.className = [
      `tab-pos-${s.tabBarPosition || 'top'}`,
      `addr-pos-${s.addressBarPosition || 'top'}`,
      `side-pos-${s.sidePanelPosition || 'left'}`,
      `density-${s.uiDensity || 'normal'}`
    ].join(' ');

    // Move address bar between top and bottom chrome dynamically (Vivaldi style!)
    const nav = $('navbar-top');
    const bottomSlot = $('navbar-bottom-slot');
    const topChrome = $('top-chrome');
    const bmBar = $('bookmarks-bar');
    if (s.addressBarPosition === 'bottom') {
      if (nav.parentElement !== bottomSlot) bottomSlot.appendChild(nav);
    } else {
      if (nav.parentElement !== topChrome) topChrome.insertBefore(nav, bmBar);
    }

    bmBar.classList.toggle('hidden', s.showBookmarksBar === false);
    $('status-bar').classList.toggle('hidden', s.showStatusBar === false);
    $('side-dock').classList.toggle('hidden', s.showSidePanel === false);

    // Tab strip visibility
    const pos = s.tabBarPosition || 'top';
    $('tab-strip-top').classList.toggle('hidden', pos !== 'top');
    $('tab-strip-bottom').classList.toggle('hidden', pos !== 'bottom');
    $('tab-strip-vertical').classList.toggle('hidden', pos !== 'left' && pos !== 'right');

    renderTabs();
    setTimeout(syncViewportBounds, 20);
  }

  function renderWorkspaces() {
    const el = $('workspaces-bar');
    el.innerHTML = (state.workspaces || []).map((ws) => `
      <button class="ws-pill ${ws.id === state.activeWorkspaceId ? 'active' : ''}" data-ws="${esc(ws.id)}" title="Workspace: ${esc(ws.name)}">
        ${esc(ws.icon)} ${esc(ws.name)}
      </button>
    `).join('');
    el.querySelectorAll('[data-ws]').forEach((b) => b.addEventListener('click', () => api.switchWorkspace(b.dataset.ws)));
  }

  function renderTabs() {
    const pos = state.settings.tabBarPosition || 'top';
    const host = pos === 'bottom' ? $('tab-strip-bottom') : (pos === 'left' || pos === 'right' ? $('tab-strip-vertical') : $('tab-strip-top'));
    const wsTabs = state.tabs.filter((t) => (t.workspaceId || 'ws-default') === state.activeWorkspaceId);

    host.innerHTML = wsTabs.map((t) => {
      const classes = ['tab-item'];
      if (t.id === state.activeTabId) classes.push('active');
      if (t.isPrivate) classes.push('private');
      if (t.pinned) classes.push('pinned');
      if (t.hibernated) classes.push('hibernated');
      if (state.splitPair.leftId === t.id || state.splitPair.rightId === t.id) classes.push('in-split');
      const favHtml = t.favicon
        ? `<img class="tab-fav" src="${esc(t.favicon)}" onerror="this.style.display='none'" />`
        : `<span class="tab-fav" style="display:flex;align-items:center;justify-content:center;font-size:11px">${t.isLoading ? '◌' : (t.isPrivate ? '🕶' : (isInternalUrl(t.url) ? '◆' : '🌐'))}</span>`;
      const groupHtml = t.group ? `<span class="tab-group-dot" style="background:${esc(t.group.color || '#22D3EE')}" title="${esc(t.group.name || 'Group')}"></span>` : '';
      return `
        <div class="${classes.join(' ')}" data-tab-id="${esc(t.id)}" draggable="true" title="${esc(t.title + (t.hibernated ? ' (Hibernated — click to wake)' : ''))}">
          ${groupHtml}${favHtml}
          ${t.pinned ? '' : `<span class="tab-title">${esc(t.title || 'New Tab')}</span>`}
          ${t.muted ? '<span class="small">🔇</span>' : ''}
          ${t.pinned ? '' : `<button class="tab-close" data-close-tab="${esc(t.id)}" title="Close tab">✕</button>`}
        </div>
      `;
    }).join('') + `<button class="tab-add-btn" id="btn-tab-add" title="New Tab (Ctrl+T)">+${pos === 'left' || pos === 'right' ? ' New Tab' : ''}</button>`;

    host.querySelectorAll('.tab-item').forEach((el) => {
      const id = el.dataset.tabId;
      el.addEventListener('click', (e) => {
        if (e.target.closest('.tab-close')) return;
        api.activateTab(id);
      });
      el.addEventListener('auxclick', (e) => {
        if (e.button === 1) api.closeTab(id);
      });
      el.addEventListener('contextmenu', (e) => {
        e.preventDefault();
        openTabContextModal(id);
      });
      // Drag-to-reorder
      el.addEventListener('dragstart', (e) => e.dataTransfer.setData('text/plain', id));
      el.addEventListener('dragover', (e) => e.preventDefault());
      el.addEventListener('drop', (e) => {
        e.preventDefault();
        const srcId = e.dataTransfer.getData('text/plain');
        if (!srcId || srcId === id) return;
        const ids = state.tabs.map((t) => t.id);
        const sIdx = ids.indexOf(srcId);
        const tIdx = ids.indexOf(id);
        if (sIdx < 0 || tIdx < 0) return;
        ids.splice(sIdx, 1);
        ids.splice(tIdx, 0, srcId);
        api.reorderTabs(ids);
      });
    });

    host.querySelectorAll('[data-close-tab]').forEach((b) => b.addEventListener('click', (e) => {
      e.stopPropagation();
      api.closeTab(b.dataset.closeTab);
    }));
    host.querySelector('#btn-tab-add')?.addEventListener('click', () => api.createTab({ url: 'day://newtab', activate: true }));
  }

  function openTabContextModal(tabId) {
    const t = state.tabs.find((x) => x.id === tabId);
    if (!t) return;
    setOverlayModal(true, `
      <div class="row-between mb-12"><strong>Tab Actions — ${esc(t.title).slice(0, 42)}</strong><button class="mini-btn" id="mc-x">✕</button></div>
      <div class="stack">
        <button class="cmd-item" data-ta="pin">${t.pinned ? 'Unpin Tab' : 'Pin Tab'}</button>
        <button class="cmd-item" data-ta="mute">${t.muted ? 'Unmute Tab' : 'Mute Tab'}</button>
        <button class="cmd-item" data-ta="duplicate">Duplicate Tab</button>
        <button class="cmd-item" data-ta="hibernate">Hibernate Tab (Free RAM)</button>
        <button class="cmd-item" data-ta="group">Assign to Tab Stack / Group…</button>
        <button class="cmd-item" data-ta="split">Open in Split View with Active Tab</button>
        <button class="cmd-item" data-ta="devtools">Open DevTools</button>
        <button class="cmd-item" data-ta="closeOthers">Close Other Tabs in Workspace</button>
        <button class="cmd-item" data-ta="close" style="color:var(--danger)">Close Tab</button>
      </div>
    `);
    $('mc-x')?.addEventListener('click', () => setOverlayModal(false));
    $('modal-card').querySelectorAll('[data-ta]').forEach((b) => b.addEventListener('click', async () => {
      const a = b.dataset.ta;
      await setOverlayModal(false);
      if (a === 'hibernate') return api.hibernateTab(tabId);
      if (a === 'split') {
        const other = state.tabs.find((x) => x.id !== tabId);
        if (other) api.setSplitView(tabId, other.id);
        return;
      }
      if (a === 'group') {
        const name = prompt('Tab stack / group name (leave blank to clear):', t.group?.name || '');
        if (name === null) return;
        const colors = ['#22D3EE', '#10B981', '#F59E0B', '#A78BFA', '#FB7185'];
        const color = colors[Math.floor(Math.random() * colors.length)];
        return api.setTabGroup(tabId, name.trim() ? { name: name.trim(), color } : null);
      }
      if (a === 'close') return api.closeTab(tabId);
      api.tabAction(tabId, a);
    }));
  }

  function renderBookmarksBar() {
    const bar = $('bookmarks-bar');
    const barItems = state.bookmarks
      .filter((b) => b.parentId === 'bm-folder-bar')
      .sort((a, b) => (a.order || 0) - (b.order || 0));

    bar.innerHTML = barItems.map((b) => {
      if (b.type === 'folder') {
        return `<button class="bm-bar-item folder" data-bm-folder="${esc(b.id)}">📁 ${esc(b.title)} ▾</button>`;
      }
      return `<button class="bm-bar-item" data-bm-url="${esc(b.url)}" title="${esc(b.url)}">${esc(b.title)}</button>`;
    }).join('') + `<div style="flex:1"></div><button class="bm-bar-item" id="bm-bar-manage" title="Open Full Bookmarks Manager">★ All Bookmarks</button>`;

    bar.querySelectorAll('[data-bm-url]').forEach((el) => {
      el.addEventListener('click', () => navigate(el.dataset.bmUrl));
    });
    bar.querySelectorAll('[data-bm-folder]').forEach((el) => {
      el.addEventListener('click', () => openFolderPopup(el.dataset.bmFolder));
    });
    bar.querySelector('#bm-bar-manage')?.addEventListener('click', () => openInternal('day://bookmarks'));
  }

  function openFolderPopup(folderId) {
    const folder = state.bookmarks.find((b) => b.id === folderId);
    const children = state.bookmarks.filter((b) => b.parentId === folderId);
    setOverlayModal(true, `
      <div class="row-between mb-12"><strong>📁 ${esc(folder?.title || 'Folder')}</strong><button class="mini-btn" id="bm-pop-x">✕</button></div>
      <div class="stack">
        ${children.length === 0 ? '<div class="muted small">Empty folder.</div>' : children.map((c) => `
          <div class="cmd-item" data-pop-item="${esc(c.type === 'folder' ? 'f:' + c.id : 'u:' + c.url)}">
            <span>${c.type === 'folder' ? '📁' : '🌐'} ${esc(c.title)}</span>
            <span class="muted small" style="max-width:220px;overflow:hidden;text-overflow:ellipsis">${esc(c.url || 'Folder')}</span>
          </div>
        `).join('')}
      </div>
    `);
    $('bm-pop-x')?.addEventListener('click', () => setOverlayModal(false));
    $('modal-card').querySelectorAll('[data-pop-item]').forEach((el) => {
      el.addEventListener('click', async () => {
        const val = el.dataset.popItem;
        if (val.startsWith('f:')) return openFolderPopup(val.slice(2));
        await setOverlayModal(false);
        navigate(val.slice(2));
      });
    });
  }

  function renderDownloadBar() {
    const bar = $('download-bar');
    const activeOrRecent = (state.downloads || []).filter((d) =>
      d.status === 'downloading' || d.status === 'paused' || (d.status === 'completed' && (Date.now() - (d.completedAt || 0)) < 120_000)
    ).slice(0, 4);

    const hasDownloading = state.downloads.some((d) => d.status === 'downloading');
    $('dl-active-dot').classList.toggle('hidden', !hasDownloading);

    if (!state.settings.autoOpenDownloadsBar || activeOrRecent.length === 0) {
      bar.classList.add('hidden');
      return;
    }

    bar.classList.remove('hidden');
    bar.innerHTML = activeOrRecent.map((d) => {
      const pct = d.totalBytes > 0 ? Math.min(100, Math.round((d.receivedBytes / d.totalBytes) * 100)) : (d.status === 'completed' ? 100 : 25);
      return `
        <div class="dl-chip">
          <div class="dl-chip-top">
            <span class="dl-chip-name" title="${esc(d.fileName)}">${esc(d.fileName)}</span>
            <span class="muted small">${d.status === 'downloading' ? (fmtSpeed(d.speedBps) || `${pct}%`) : esc(d.status)}</span>
          </div>
          <div class="dl-chip-progress"><div style="width:${pct}%"></div></div>
          <div class="dl-chip-actions">
            ${d.sourcePageUrl ? `<button class="btn sm primary" data-db-page="${esc(d.sourcePageUrl)}" title="Open source webpage">🌐 Open Webpage</button>` : ''}
            ${d.status === 'downloading' ? `<button class="btn sm" data-db-pause="${esc(d.id)}">Pause</button>` : ''}
            ${d.status === 'paused' ? `<button class="btn sm" data-db-resume="${esc(d.id)}">Resume</button>` : ''}
            ${d.status === 'completed' ? `<button class="btn sm" data-db-open="${esc(d.savePath)}">Open</button>` : ''}
          </div>
        </div>
      `;
    }).join('') + `<button class="btn sm ghost" id="db-all" style="flex-shrink:0">All Downloads</button>`;

    bar.querySelectorAll('[data-db-page]').forEach((b) => b.addEventListener('click', () => api.createTab({ url: b.dataset.dbPage, activate: true })));
    bar.querySelectorAll('[data-db-pause]').forEach((b) => b.addEventListener('click', () => api.dlPause(b.dataset.dbPause)));
    bar.querySelectorAll('[data-db-resume]').forEach((b) => b.addEventListener('click', () => api.dlResume(b.dataset.dbResume)));
    bar.querySelectorAll('[data-db-open]').forEach((b) => b.addEventListener('click', () => api.dlOpenFile(b.dataset.dbOpen)));
    bar.querySelector('#db-all')?.addEventListener('click', () => openInternal('day://downloads'));
  }

  function updateToolbarAndViewport() {
    const tab = getActiveTab();
    if (!tab) return;

    const omni = $('omnibox');
    if (document.activeElement !== omni) {
      omni.value = tab.url === 'day://newtab' ? '' : tab.url;
    }
    $('btn-back').disabled = !tab.canGoBack;
    $('btn-forward').disabled = !tab.canGoForward;
    $('btn-reload').textContent = tab.isLoading ? '✕' : '↻';

    // Security pill
    const secPill = $('btn-security-pill');
    secPill.className = 'security-pill';
    if (tab.securityState === 'secure') { secPill.textContent = '🔒'; secPill.title = 'Encrypted HTTPS connection'; }
    else if (tab.securityState === 'danger') { secPill.textContent = '⛔'; secPill.classList.add('danger'); secPill.title = 'Security Threat Blocked'; }
    else if (tab.securityState === 'warning' || tab.securityState === 'insecure') { secPill.textContent = '⚠️'; secPill.classList.add('warn'); secPill.title = 'Not fully secure'; }
    else { secPill.textContent = '◆'; secPill.title = 'Day VBrowser Internal Page'; }

    // Bookmark star
    const isStarred = state.bookmarks.some((b) => b.type === 'bookmark' && b.url === tab.url);
    $('btn-bookmark-star').textContent = isStarred ? '★' : '☆';
    $('btn-bookmark-star').classList.toggle('starred', isStarred);

    // Password autofill badge
    const pwChip = $('btn-pw-fill');
    if (tab.savedLoginsCount > 0) {
      pwChip.classList.remove('hidden');
      $('pw-fill-count').textContent = tab.savedLoginsCount;
    } else {
      pwChip.classList.add('hidden');
    }

    // Shield & Grabber badges
    $('shield-badge').textContent = tab.blockedCount || 0;
    $('grabber-badge').textContent = tab.grabbedCount || 0;

    // VPN pill & status bar
    const vpnActive = state.vpnStatus?.connected || state.vpnStatus?.proxyEnabled;
    $('vpn-dot').className = `vpn-dot ${vpnActive ? 'connected' : (state.vpnStatus?.connecting ? 'connecting' : '')}`;
    $('vpn-label').textContent = state.vpnStatus?.connected ? (state.vpnStatus.country || 'ON') : (state.vpnStatus?.proxyEnabled ? 'PX' : 'VPN');
    $('status-vpn').textContent = vpnActive ? `VPN: ${state.vpnStatus.protocol.toUpperCase()}` : 'VPN: Off';
    $('status-shield').textContent = `🛡 ${Number(state.shieldStatus?.totalBlocked || 0).toLocaleString()} blocked`;
    $('status-sync').textContent = `Sync: ${state.syncStatus?.hasPasskey ? 'E2EE' : 'Local'}`;
    $('status-url').textContent = tab.url || 'Ready';

    // Internal page vs warning view vs live native WebContentsView
    const intView = $('internal-view');
    const warnView = $('warning-view');

    if (tab.warning) {
      intView.classList.add('hidden');
      warnView.classList.remove('hidden');
      warnView.innerHTML = `
        <div class="warning-card">
          <h2>${tab.warning.category === 'malware' ? '🛡 Anti-Malware Shield Blocked This Site' : (tab.warning.category === 'crash' ? '💥 Tab Crashed' : '⚠️ Security Warning')}</h2>
          <p class="mb-8"><strong>${esc(tab.warning.host || tab.url)}</strong></p>
          <p class="muted mb-12">${esc(tab.warning.reason || 'Suspicious or unsafe page.')}</p>
          <div class="row">
            <button class="btn primary" id="warn-back">Go Back Safely</button>
            <button class="btn ghost" id="warn-reload">Retry</button>
            ${tab.warning.category !== 'crash' ? `<button class="btn danger sm" id="warn-bypass">Proceed Anyway (Risky)</button>` : ''}
          </div>
        </div>
      `;
      $('warn-back')?.addEventListener('click', () => navigate('day://newtab'));
      $('warn-reload')?.addEventListener('click', () => api.tabAction(tab.id, 'reload'));
      $('warn-bypass')?.addEventListener('click', () => api.shieldBypassWarning(tab.id, tab.warning.url));
      return;
    }

    warnView.classList.add('hidden');
    if (isInternalUrl(tab.url)) {
      intView.classList.remove('hidden');
      const key = tab.url.replace('day://', '');
      if (key === 'newtab') {
        window.DayHome.render(intView, state, {
          esc, navigate, openInternal,
          settings: state.settings, bookmarks: state.bookmarks,
          vpnStatus: state.vpnStatus, shieldStatus: state.shieldStatus,
          syncStatus: state.syncStatus, assets: state.assets
        });
      } else if (panelMeta[key]) {
        window.DayPanels.render(key, intView, buildPanelCtx(), true);
      }
    } else {
      intView.classList.add('hidden');
    }
  }

  function buildPanelCtx() {
    return {
      esc, fmtBytes, fmtSpeed, toast,
      settings: state.settings,
      themes: state.themes,
      searchEngines: state.searchEngines,
      dohProviders: state.dohProviders,
      popularAddons: state.popularAddons,
      activeTabId: state.activeTabId,
      openUrl: (u) => api.createTab({ url: u, activate: true }),
      openInternal,
      applyTheme,
      refreshState: async () => {
        const boot = await api.bootstrap();
        Object.assign(state, boot);
        renderBookmarksBar();
        renderWorkspaces();
        renderTabs();
        updateToolbarAndViewport();
      },
      openMediaPlayer: (title, url) => {
        setOverlayModal(true, `
          <div class="row-between mb-8"><strong>▶ ${esc(title)}</strong><button class="mini-btn" id="mp-x">✕</button></div>
          <video controls autoplay style="width:100%;max-height:60vh;border-radius:10px;background:#000" src="${esc(url)}"></video>
        `);
        $('mp-x')?.addEventListener('click', () => setOverlayModal(false));
      }
    };
  }

  function navigate(input) {
    if (!state.activeTabId) return;
    api.navigateTab(state.activeTabId, input);
  }

  function openInternal(url) {
    const existing = state.tabs.find((t) => t.url === url && (t.workspaceId || 'ws-default') === state.activeWorkspaceId);
    if (existing) api.activateTab(existing.id);
    else api.createTab({ url, activate: true });
  }

  async function toggleSidePanel(panelName) {
    const panel = $('side-panel');
    document.querySelectorAll('.dock-btn').forEach((b) => b.classList.toggle('active', b.dataset.panel === panelName && state.activeSidePanel !== panelName));
    if (!panelName || state.activeSidePanel === panelName) {
      state.activeSidePanel = null;
      panel.classList.add('hidden');
      syncViewportBounds();
      return;
    }
    state.activeSidePanel = panelName;
    $('side-panel-title').textContent = panelMeta[panelName]?.title || panelName;
    panel.classList.remove('hidden');
    syncViewportBounds();
    await window.DayPanels.render(panelName, $('side-panel-body'), buildPanelCtx(), false);
  }

  // Vivaldi Quick Commands Palette (Ctrl+K)
  function openCommandPalette() {
    const commands = [
      { label: 'New Tab', key: 'Ctrl+T', run: () => api.createTab({ url: 'day://newtab', activate: true }) },
      { label: 'New Private Tab', key: 'Ctrl+Shift+N', run: () => api.openNewPrivateWindow() },
      { label: 'Reopen Closed Tab', key: 'Ctrl+Shift+T', run: () => api.reopenClosedTab() },
      { label: 'Open Day VPN Hub', key: '', run: () => openInternal('day://vpn') },
      { label: 'Open Password Manager', key: '', run: () => openInternal('day://passwords') },
      { label: 'Open Bookmarks Manager', key: '', run: () => openInternal('day://bookmarks') },
      { label: 'Open History Manager', key: 'Ctrl+H', run: () => openInternal('day://history') },
      { label: 'Open Downloads (16x)', key: 'Ctrl+J', run: () => openInternal('day://downloads') },
      { label: 'Open Cross-Device Sync', key: '', run: () => openInternal('day://sync') },
      { label: 'Open Day Shield & Anti-Malware', key: '', run: () => openInternal('day://shield') },
      { label: 'Open Power Tools (FFmpeg / Vault / QR / Archive)', key: '', run: () => openInternal('day://powertools') },
      { label: 'Toggle Vertical Tabs (Left)', key: '', run: async () => { state.settings = await api.updateSettings({ tabBarPosition: state.settings.tabBarPosition === 'left' ? 'top' : 'left' }); applyTheme(); } },
      { label: 'Toggle Address Bar Top/Bottom', key: '', run: async () => { state.settings = await api.updateSettings({ addressBarPosition: state.settings.addressBarPosition === 'bottom' ? 'top' : 'bottom' }); applyTheme(); } },
      { label: 'Toggle Split View', key: '', run: () => toggleSplitView() },
      { label: 'Customize & Settings', key: '', run: () => openInternal('day://settings') },
      ...state.tabs.map((t) => ({ label: `Tab: ${t.title}`, key: 'Switch', run: () => api.activateTab(t.id) })),
      ...state.bookmarks.filter((b) => b.type === 'bookmark').map((b) => ({ label: `★ ${b.title}`, key: 'Bookmark', run: () => navigate(b.url) }))
    ];

    setOverlayModal(true, `
      <input class="field mb-8" id="cmd-input" placeholder="Quick Commands — search actions, tabs, bookmarks…" autocomplete="off" />
      <div id="cmd-list" style="max-height:55vh;overflow-y:auto"></div>
    `);
    const input = $('cmd-input');
    const listEl = $('cmd-list');
    const renderList = () => {
      const q = input.value.trim().toLowerCase();
      const filtered = commands.filter((c) => !q || c.label.toLowerCase().includes(q)).slice(0, 18);
      listEl.innerHTML = filtered.map((c, i) => `
        <div class="cmd-item ${i === 0 ? 'selected' : ''}" data-ci="${i}">
          <span>${esc(c.label)}</span>
          <span class="muted small">${esc(c.key)}</span>
        </div>
      `).join('');
      listEl.querySelectorAll('[data-ci]').forEach((el) => el.addEventListener('click', async () => {
        const cmd = filtered[Number(el.dataset.ci)];
        await setOverlayModal(false);
        cmd?.run();
      }));
    };
    input.addEventListener('input', renderList);
    input.addEventListener('keydown', async (e) => {
      if (e.key === 'Escape') setOverlayModal(false);
      if (e.key === 'Enter') {
        const first = listEl.querySelector('[data-ci]');
        if (first) first.click();
        else if (input.value.trim()) { await setOverlayModal(false); navigate(input.value.trim()); }
      }
    });
    renderList();
    setTimeout(() => input.focus(), 20);
  }

  function toggleSplitView() {
    if (state.splitPair.leftId) {
      api.setSplitView(null, null);
      toast('Split View closed');
      return;
    }
    const others = state.tabs.filter((t) => t.id !== state.activeTabId);
    if (!others.length) {
      api.createTab({ url: 'day://newtab', activate: false }).then((nt) => {
        api.setSplitView(state.activeTabId, nt.id);
      });
    } else {
      api.setSplitView(state.activeTabId, others[0].id);
    }
    toast('Split View active! Click ◧ again to exit.', 'ok');
  }

  // Wire toolbar & window controls
  $('btn-win-min').addEventListener('click', () => api.winMinimize());
  $('btn-win-max').addEventListener('click', () => api.winMaximize());
  $('btn-win-close').addEventListener('click', () => api.winClose());
  $('btn-new-private').addEventListener('click', () => api.openNewPrivateWindow());
  $('btn-home-menu').addEventListener('click', () => openCommandPalette());
  $('btn-back').addEventListener('click', () => api.tabAction(state.activeTabId, 'back'));
  $('btn-forward').addEventListener('click', () => api.tabAction(state.activeTabId, 'forward'));
  $('btn-reload').addEventListener('click', () => api.tabAction(state.activeTabId, getActiveTab()?.isLoading ? 'stop' : 'reload'));
  $('btn-home').addEventListener('click', () => navigate('day://newtab'));
  $('btn-cmd').addEventListener('click', () => openCommandPalette());
  $('btn-split-toggle').addEventListener('click', () => toggleSplitView());
  $('btn-shield').addEventListener('click', () => toggleSidePanel('shield'));
  $('btn-security-pill').addEventListener('click', () => toggleSidePanel('shield'));
  $('btn-vpn').addEventListener('click', () => toggleSidePanel('vpn'));
  $('btn-grabber').addEventListener('click', () => toggleSidePanel('grabber'));
  $('btn-downloads').addEventListener('click', () => toggleSidePanel('downloads'));
  $('btn-passwords').addEventListener('click', () => toggleSidePanel('passwords'));
  $('btn-sync').addEventListener('click', () => toggleSidePanel('sync'));
  $('btn-powertools').addEventListener('click', () => toggleSidePanel('powertools'));
  $('btn-settings').addEventListener('click', () => openInternal('day://settings'));
  $('btn-side-close').addEventListener('click', () => toggleSidePanel(null));
  $('btn-side-expand').addEventListener('click', () => {
    if (state.activeSidePanel && panelMeta[state.activeSidePanel]) {
      openInternal(panelMeta[state.activeSidePanel].url);
      toggleSidePanel(null);
    }
  });
  $('status-shield').addEventListener('click', () => openInternal('day://shield'));
  $('status-vpn').addEventListener('click', () => openInternal('day://vpn'));
  $('status-sync').addEventListener('click', () => openInternal('day://sync'));

  $('omnibox').addEventListener('keydown', (e) => {
    if (e.key === 'Enter') {
      navigate($('omnibox').value);
      $('omnibox').blur();
    }
  });
  $('omnibox').addEventListener('focus', () => $('omnibox').select());

  // Bookmark Star with instant folder picker
  $('btn-bookmark-star').addEventListener('click', async () => {
    const tab = getActiveTab();
    if (!tab || isInternalUrl(tab.url)) return toast('Open a webpage to bookmark it');
    const existing = state.bookmarks.find((b) => b.type === 'bookmark' && b.url === tab.url);
    if (existing) {
      await api.deleteBookmark(existing.id);
      toast('Bookmark removed');
      return;
    }
    const folders = state.bookmarks.filter((b) => b.type === 'folder');
    setOverlayModal(true, `
      <div class="row-between mb-12"><strong>★ Add Bookmark</strong><button class="mini-btn" id="bm-x">✕</button></div>
      <div class="stack">
        <input class="field" id="bm-s-title" value="${esc(tab.title)}" placeholder="Title" />
        <input class="field" id="bm-s-url" value="${esc(tab.url)}" placeholder="URL" />
        <select class="field" id="bm-s-folder">
          ${folders.map((f) => `<option value="${esc(f.id)}">📁 ${esc(f.title)}</option>`).join('')}
        </select>
        <button class="btn primary" id="bm-s-save">Save Bookmark</button>
      </div>
    `);
    $('bm-x')?.addEventListener('click', () => setOverlayModal(false));
    $('bm-s-save')?.addEventListener('click', async () => {
      await api.addBookmark({
        title: $('bm-s-title').value.trim(),
        url: $('bm-s-url').value.trim(),
        parentId: $('bm-s-folder').value
      });
      await setOverlayModal(false);
      toast('Bookmark saved! ★', 'ok');
    });
  });

  // Autofill chip on address bar
  $('btn-pw-fill').addEventListener('click', () => toggleSidePanel('passwords'));

  // Password save prompt banner
  $('btn-pw-save-yes').addEventListener('click', async () => {
    if (state.activePromptId) await api.pwSavePromptDecision(true, state.activePromptId);
    state.activePromptId = null;
    $('pw-prompt-banner').classList.add('hidden');
    toast('Password encrypted & saved!', 'ok');
  });
  $('btn-pw-save-no').addEventListener('click', async () => {
    if (state.activePromptId) await api.pwSavePromptDecision(false, state.activePromptId);
    state.activePromptId = null;
    $('pw-prompt-banner').classList.add('hidden');
  });

  // Side dock buttons
  document.querySelectorAll('.dock-btn').forEach((b) => {
    b.addEventListener('click', () => toggleSidePanel(b.dataset.panel));
  });

  // Find in page
  const openFind = () => { $('find-bar').classList.remove('hidden'); $('find-input').focus(); $('find-input').select(); };
  $('find-input').addEventListener('input', () => api.findInPage($('find-input').value));
  $('btn-find-next').addEventListener('click', () => api.findInPage($('find-input').value, { findNext: true, forward: true }));
  $('btn-find-prev').addEventListener('click', () => api.findInPage($('find-input').value, { findNext: true, forward: false }));
  $('btn-find-close').addEventListener('click', () => { $('find-bar').classList.add('hidden'); api.stopFindInPage(); });

  // Keyboard shortcuts
  window.addEventListener('keydown', (e) => {
    const mod = e.ctrlKey || e.metaKey;
    if (mod && e.key.toLowerCase() === 'k') { e.preventDefault(); openCommandPalette(); }
    else if (mod && e.key.toLowerCase() === 'l') { e.preventDefault(); $('omnibox').focus(); }
    else if (mod && e.key.toLowerCase() === 't' && !e.shiftKey) { e.preventDefault(); api.createTab({ url: 'day://newtab', activate: true }); }
    else if (mod && e.key.toLowerCase() === 't' && e.shiftKey) { e.preventDefault(); api.reopenClosedTab(); }
    else if (mod && e.key.toLowerCase() === 'n' && e.shiftKey) { e.preventDefault(); api.openNewPrivateWindow(); }
    else if (mod && e.key.toLowerCase() === 'w') { e.preventDefault(); if (state.activeTabId) api.closeTab(state.activeTabId); }
    else if (mod && e.key.toLowerCase() === 'r') { e.preventDefault(); api.tabAction(state.activeTabId, 'reload'); }
    else if (mod && e.key.toLowerCase() === 'j') { e.preventDefault(); openInternal('day://downloads'); }
    else if (mod && e.key.toLowerCase() === 'h') { e.preventDefault(); openInternal('day://history'); }
    else if (mod && e.key.toLowerCase() === 'd') { e.preventDefault(); $('btn-bookmark-star').click(); }
    else if (mod && e.key.toLowerCase() === 'f') { e.preventDefault(); openFind(); }
    else if (e.key === 'Escape') { setOverlayModal(false); $('find-bar').classList.add('hidden'); }
    else if (e.altKey && e.key === 'ArrowLeft') { e.preventDefault(); api.tabAction(state.activeTabId, 'back'); }
    else if (e.altKey && e.key === 'ArrowRight') { e.preventDefault(); api.tabAction(state.activeTabId, 'forward'); }
  });

  // Main process event subscriptions
  api.onEvent('tabs:state', (payload) => {
    state.tabs = payload.tabs || [];
    state.activeTabId = payload.activeTabId;
    state.splitPair = payload.splitPair || { leftId: null, rightId: null };
    state.activeWorkspaceId = payload.activeWorkspaceId || state.activeWorkspaceId;
    renderWorkspaces();
    renderTabs();
    updateToolbarAndViewport();
  });
  api.onEvent('bookmarks:updated', (list) => {
    state.bookmarks = list || [];
    renderBookmarksBar();
    updateToolbarAndViewport();
  });
  api.onEvent('settings:updated', (s) => {
    state.settings = s || state.settings;
    applyTheme();
  });
  api.onEvent('vpn:status', (st) => {
    state.vpnStatus = st;
    updateToolbarAndViewport();
  });
  api.onEvent('download:update', (item) => {
    const idx = state.downloads.findIndex((d) => d.id === item.id);
    if (idx >= 0) state.downloads[idx] = item;
    else state.downloads.unshift(item);
    renderDownloadBar();
  });
  api.onEvent('download:started', (item) => {
    toast(`Downloading: ${item.fileName}`, 'ok');
    renderDownloadBar();
  });
  api.onEvent('download:done', (item) => {
    const warn = item.security?.risk === 'high';
    toast(warn ? `⚠ Security warning on ${item.fileName}` : `Downloaded: ${item.fileName}`, warn ? 'err' : 'ok');
    renderDownloadBar();
  });
  api.onEvent('grabber:update', ({ tabId, items }) => {
    const t = state.tabs.find((x) => x.id === tabId);
    if (t) {
      t.grabbedCount = items.length;
      if (tabId === state.activeTabId) $('grabber-badge').textContent = items.length;
    }
  });
  api.onEvent('pw:savePrompt', ({ promptId, title, username }) => {
    state.activePromptId = promptId;
    $('pw-prompt-site').textContent = title || 'this site';
    $('pw-prompt-user').textContent = username ? `Account: ${username}` : '';
    $('pw-prompt-banner').classList.remove('hidden');
  });
  api.onEvent('sync:updated', ({ lastSyncAt, status }) => {
    state.syncStatus = { ...state.syncStatus, lastSyncAt, lastStatus: status };
    updateToolbarAndViewport();
  });
  api.onEvent('find:result', (res) => {
    $('find-count').textContent = `${res.activeMatchOrdinal || 0}/${res.matches || 0}`;
  });
  api.onEvent('win:maximized', (isMax) => {
    $('btn-win-max').textContent = isMax ? '❐' : '□';
  });

  // Initial bootstrap
  const boot = await api.bootstrap();
  Object.assign(state, boot);
  $('brand-icon').src = boot.assets?.icon || '';
  applyTheme();
  renderWorkspaces();
  renderBookmarksBar();
  renderTabs();
  renderDownloadBar();
  updateToolbarAndViewport();
  syncViewportBounds();
})();
