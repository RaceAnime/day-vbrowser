'use strict';

window.DayPanels = {
  async render(name, container, ctx, isFullPage = false) {
    const wrap = (title, icon, actionsHtml, bodyHtml) => isFullPage
      ? `<div class="page-header"><h1>${icon} ${title}</h1><div class="row">${actionsHtml}</div></div><div class="page-body">${bodyHtml}</div>`
      : `<div class="row mb-8" style="justify-content:flex-end">${actionsHtml}</div>${bodyHtml}`;

    const api = window.dayAPI;
    const { esc, fmtBytes, fmtSpeed, toast, openUrl, openInternal, refreshState, openMediaPlayer } = ctx;

    // =========================================================================
    // 1. BOOKMARKS MANAGER (tree, folders, search, tags, HTML I/O, dupes)
    // =========================================================================
    if (name === 'bookmarks') {
      const items = await api.getBookmarks();
      const folders = items.filter((i) => i.type === 'folder');
      const state = { query: '', folderId: 'all' };

      const draw = () => {
        const q = state.query.toLowerCase();
        const visible = items.filter((i) => {
          if (i.type !== 'bookmark') return false;
          if (state.folderId !== 'all' && i.parentId !== state.folderId) return false;
          if (!q) return true;
          return `${i.title} ${i.url} ${(i.tags || []).join(' ')}`.toLowerCase().includes(q);
        });

        container.innerHTML = wrap(
          'Bookmarks Manager', '★',
          `<button class="btn sm" id="bm-import-html">Import HTML (Chrome/Brave)</button>
           <button class="btn sm" id="bm-export-html">Export HTML</button>
           <button class="btn sm" id="bm-find-dupes">Find Dupes</button>
           <button class="btn sm primary" id="bm-new-folder">+ Folder</button>`,
          `<div class="card">
            <div class="row mb-8">
              <input class="field" id="bm-search" placeholder="Search bookmarks by title, URL, or tag…" value="${esc(state.query)}" style="flex:1;min-width:160px" />
              <select class="field" id="bm-folder-filter" style="width:auto;min-width:150px">
                <option value="all" ${state.folderId === 'all' ? 'selected' : ''}>All Folders</option>
                ${folders.map((f) => `<option value="${esc(f.id)}" ${state.folderId === f.id ? 'selected' : ''}>📁 ${esc(f.title)}</option>`).join('')}
              </select>
            </div>
            <div class="row">
              <input class="field" id="bm-add-title" placeholder="Title" style="flex:1;min-width:120px" />
              <input class="field" id="bm-add-url" placeholder="https://example.com" style="flex:2;min-width:160px" />
              <select class="field" id="bm-add-parent" style="width:auto">
                ${folders.map((f) => `<option value="${esc(f.id)}">${esc(f.title)}</option>`).join('')}
              </select>
              <button class="btn primary sm" id="bm-add-btn">+ Add</button>
            </div>
          </div>
          <div id="bm-list">
            ${visible.length === 0 ? '<div class="muted" style="padding:18px;text-align:center">No bookmarks match.</div>' : visible.map((b) => {
              const folder = folders.find((f) => f.id === b.parentId);
              return `
                <div class="list-row">
                  <div class="list-row-main" style="cursor:pointer" data-open="${esc(b.url)}">
                    <div class="list-row-title">${esc(b.title)} ${folder ? `<span class="badge">${esc(folder.title)}</span>` : ''}</div>
                    <div class="list-row-sub">${esc(b.url)}</div>
                  </div>
                  <div class="row">
                    <button class="btn sm ghost" data-edit="${esc(b.id)}">Edit</button>
                    <button class="btn sm danger" data-del="${esc(b.id)}">✕</button>
                  </div>
                </div>
              `;
            }).join('')}
          </div>`
        );

        container.querySelector('#bm-search')?.addEventListener('input', (e) => { state.query = e.target.value; draw(); });
        container.querySelector('#bm-folder-filter')?.addEventListener('change', (e) => { state.folderId = e.target.value; draw(); });
        container.querySelector('#bm-add-btn')?.addEventListener('click', async () => {
          const title = container.querySelector('#bm-add-title').value.trim();
          const url = container.querySelector('#bm-add-url').value.trim();
          const parentId = container.querySelector('#bm-add-parent').value;
          if (!url) return toast('Enter a bookmark URL', 'err');
          await api.addBookmark({ title: title || url, url: /^https?:/i.test(url) ? url : `https://${url}`, parentId });
          toast('Bookmark saved!', 'ok');
          this.render('bookmarks', container, ctx, isFullPage);
        });
        container.querySelector('#bm-new-folder')?.addEventListener('click', async () => {
          const title = prompt('New folder name:');
          if (!title) return;
          await api.addBookmark({ type: 'folder', title, parentId: 'bm-folder-bar' });
          toast('Folder created!', 'ok');
          this.render('bookmarks', container, ctx, isFullPage);
        });
        container.querySelector('#bm-import-html')?.addEventListener('click', async () => {
          const res = await api.importBookmarksHtml();
          if (res.ok) { toast(`Imported ${res.imported} bookmarks (${res.skipped} skipped)`, 'ok'); this.render('bookmarks', container, ctx, isFullPage); }
        });
        container.querySelector('#bm-export-html')?.addEventListener('click', async () => {
          const res = await api.exportBookmarksHtml();
          if (res.ok) toast(`Exported bookmarks to ${res.filePath}`, 'ok');
        });
        container.querySelector('#bm-find-dupes')?.addEventListener('click', async () => {
          const dupes = await api.findDuplicateBookmarks();
          if (!dupes.length) return toast('No duplicate bookmarks found! ✨', 'ok');
          if (confirm(`Found ${dupes.length} duplicate bookmark(s). Remove duplicates?`)) {
            for (const d of dupes) await api.deleteBookmark(d.duplicate.id);
            toast(`Cleaned ${dupes.length} duplicates`, 'ok');
            this.render('bookmarks', container, ctx, isFullPage);
          }
        });
        container.querySelectorAll('[data-open]').forEach((el) => el.addEventListener('click', () => openUrl(el.dataset.open)));
        container.querySelectorAll('[data-edit]').forEach((el) => el.addEventListener('click', async () => {
          const bm = items.find((i) => i.id === el.dataset.edit);
          if (!bm) return;
          const nextTitle = prompt('Bookmark title:', bm.title);
          if (nextTitle === null) return;
          const nextUrl = prompt('Bookmark URL:', bm.url);
          if (nextUrl === null) return;
          await api.updateBookmark(bm.id, { title: nextTitle, url: nextUrl });
          this.render('bookmarks', container, ctx, isFullPage);
        }));
        container.querySelectorAll('[data-del]').forEach((el) => el.addEventListener('click', async () => {
          await api.deleteBookmark(el.dataset.del);
          this.render('bookmarks', container, ctx, isFullPage);
        }));
      };
      draw();
      return;
    }

    // =========================================================================
    // 2. PASSWORD MANAGER (Vault, Master Lock, Generator, Audit, CSV I/O)
    // =========================================================================
    if (name === 'passwords') {
      const status = await api.pwStatus();
      if (status.locked) {
        container.innerHTML = wrap('Password Manager', '🔐', '', `
          <div class="card" style="max-width:420px;margin:20px auto;text-align:center">
            <div style="font-size:38px;margin-bottom:8px">🔒</div>
            <div class="card-title" style="justify-content:center">Vault Locked</div>
            <p class="muted small mb-12">Enter your Master Password to unlock saved logins and autofill.</p>
            <input class="field mb-8" id="pw-unlock-input" type="password" placeholder="Master Password" />
            <button class="btn primary" id="pw-unlock-btn" style="width:100%">Unlock Vault</button>
          </div>
        `);
        container.querySelector('#pw-unlock-btn')?.addEventListener('click', async () => {
          const res = await api.pwUnlock(container.querySelector('#pw-unlock-input').value);
          if (!res.ok) return toast(res.error || 'Incorrect password', 'err');
          this.render('passwords', container, ctx, isFullPage);
        });
        return;
      }

      const [entries, audit] = await Promise.all([api.pwList(), api.pwAudit()]);
      let query = '';
      const draw = () => {
        const list = entries.filter((e) => !query || `${e.title} ${e.url} ${e.username}`.toLowerCase().includes(query.toLowerCase()));
        container.innerHTML = wrap(
          'Password Manager', '🔐',
          `<button class="btn sm" id="pw-gen-btn">🎲 Generator</button>
           <button class="btn sm" id="pw-import-csv">Import CSV</button>
           <button class="btn sm" id="pw-export-csv">Export CSV</button>
           <button class="btn sm" id="pw-master-btn">${status.hasMasterPassword ? 'Lock / Master PW' : 'Set Master PW'}</button>`,
          `<div class="grid-3 mb-12">
            <div class="card" style="margin:0"><div class="muted small">SAVED LOGINS</div><div class="stat-val">${audit.total}</div></div>
            <div class="card" style="margin:0"><div class="muted small">SECURITY SCORE</div><div class="stat-val" style="color:${audit.score >= 80 ? 'var(--success)' : 'var(--warn)'}">${audit.score}%</div></div>
            <div class="card" style="margin:0"><div class="muted small">WEAK / REUSED</div><div class="stat-val" style="color:${audit.weak.length + audit.reused.length ? 'var(--danger)' : 'var(--success)'}">${audit.weak.length} / ${audit.reused.length}</div></div>
          </div>
          <div class="card">
            <div class="card-title">Add Login</div>
            <div class="grid-2">
              <input class="field" id="pw-new-url" placeholder="Website URL (https://…)" />
              <input class="field" id="pw-new-user" placeholder="Username / Email" />
              <input class="field" id="pw-new-pass" type="text" placeholder="Password" />
              <div class="row">
                <button class="btn sm" id="pw-fill-gen">Generate Strong</button>
                <button class="btn primary sm" id="pw-save-new">Save Login</button>
              </div>
            </div>
          </div>
          <input class="field mb-8" id="pw-search" placeholder="Search saved passwords…" value="${esc(query)}" />
          <div>
            ${list.length === 0 ? '<div class="muted" style="padding:18px;text-align:center">No passwords saved yet. Submit any login form or add one above!</div>' : list.map((e) => `
              <div class="list-row">
                <div class="list-row-main">
                  <div class="list-row-title">${esc(e.title)} <span class="badge ${e.strength.weak ? 'warn' : 'ok'}">${esc(e.strength.label)}</span></div>
                  <div class="list-row-sub">${esc(e.username || '(no user)')} · ${esc(e.url)}</div>
                </div>
                <div class="row">
                  <button class="btn sm primary" data-fill="${esc(e.id)}" title="Autofill into active tab">Autofill</button>
                  <button class="btn sm" data-copy-user="${esc(e.username)}">User</button>
                  <button class="btn sm" data-copy-pw="${esc(e.id)}">Copy PW</button>
                  <button class="btn sm danger" data-del-pw="${esc(e.id)}">✕</button>
                </div>
              </div>
            `).join('')}
          </div>`
        );

        container.querySelector('#pw-search')?.addEventListener('input', (e) => { query = e.target.value; draw(); });
        container.querySelector('#pw-fill-gen')?.addEventListener('click', async () => {
          container.querySelector('#pw-new-pass').value = await api.pwGenerate({ length: 20, upper: true, lower: true, digits: true, symbols: true });
        });
        container.querySelector('#pw-gen-btn')?.addEventListener('click', async () => {
          const pw = await api.pwGenerate({ length: 22, upper: true, lower: true, digits: true, symbols: true });
          await navigator.clipboard.writeText(pw);
          toast(`Generated & copied: ${pw}`, 'ok');
        });
        container.querySelector('#pw-save-new')?.addEventListener('click', async () => {
          const url = container.querySelector('#pw-new-url').value.trim();
          const username = container.querySelector('#pw-new-user').value.trim();
          const password = container.querySelector('#pw-new-pass').value;
          if (!url || !password) return toast('Website URL and password required', 'err');
          await api.pwSave({ url: /^https?:/i.test(url) ? url : `https://${url}`, username, password });
          toast('Login encrypted & saved!', 'ok');
          this.render('passwords', container, ctx, isFullPage);
        });
        container.querySelector('#pw-import-csv')?.addEventListener('click', async () => {
          const r = await api.pwImportCsv();
          if (r.ok) { toast(`Imported ${r.imported} logins (${r.skipped} skipped)`, 'ok'); this.render('passwords', container, ctx, isFullPage); }
        });
        container.querySelector('#pw-export-csv')?.addEventListener('click', async () => {
          const r = await api.pwExportCsv();
          if (r.ok) toast(`Exported CSV to ${r.filePath}`, 'ok');
        });
        container.querySelector('#pw-master-btn')?.addEventListener('click', async () => {
          if (status.hasMasterPassword) {
            await api.pwLock();
            this.render('passwords', container, ctx, isFullPage);
          } else {
            const np = prompt('Set a Master Password (min 6 characters) to lock your vault:');
            if (!np) return;
            const r = await api.pwSetMaster(np);
            if (!r.ok) return toast(r.error, 'err');
            toast('Master password enabled!', 'ok');
            this.render('passwords', container, ctx, isFullPage);
          }
        });
        container.querySelectorAll('[data-fill]').forEach((b) => b.addEventListener('click', async () => {
          const r = await api.pwAutofillActiveTab(b.dataset.fill);
          toast(r.ok ? 'Credentials filled in active tab!' : 'Open the login page in active tab first', r.ok ? 'ok' : 'err');
        }));
        container.querySelectorAll('[data-copy-user]').forEach((b) => b.addEventListener('click', () => {
          navigator.clipboard.writeText(b.dataset.copyUser);
          toast('Username copied', 'ok');
        }));
        container.querySelectorAll('[data-copy-pw]').forEach((b) => b.addEventListener('click', async () => {
          const pw = await api.pwReveal(b.dataset.copyPw);
          if (pw) { await navigator.clipboard.writeText(pw); toast('Password copied to clipboard', 'ok'); }
        }));
        container.querySelectorAll('[data-del-pw]').forEach((b) => b.addEventListener('click', async () => {
          if (!confirm('Delete this saved login?')) return;
          await api.pwDelete(b.dataset.delPw);
          this.render('passwords', container, ctx, isFullPage);
        }));
      };
      draw();
      return;
    }

    // =========================================================================
    // 3. DOWNLOADS MANAGER (With "Open Webpage" on every active & finished item!)
    // =========================================================================
    if (name === 'downloads') {
      const list = await api.dlList();
      container.innerHTML = wrap(
        'Downloads Manager (16x Parallel)', '📥',
        `<button class="btn sm ghost" id="dl-clear-done">Clear Completed</button>`,
        `<div class="card">
          <div class="row">
            <input class="field" id="dl-manual-url" placeholder="Paste direct download URL for 16x parallel download…" style="flex:1;min-width:180px" />
            <button class="btn primary sm" id="dl-manual-start">⬇ Download</button>
          </div>
        </div>
        <div id="dl-items">
          ${list.length === 0 ? '<div class="muted" style="padding:18px;text-align:center">No downloads yet.</div>' : list.map((d) => {
            const pct = d.totalBytes > 0 ? Math.min(100, Math.round((d.receivedBytes / d.totalBytes) * 100)) : (d.status === 'completed' ? 100 : 0);
            const secRisk = d.security?.risk || 'safe';
            return `
              <div class="card" style="padding:11px;margin-bottom:8px">
                <div class="row-between">
                  <div class="list-row-title" style="max-width:70%">${esc(d.fileName)}</div>
                  <div class="row">
                    ${d.threads > 1 ? `<span class="badge">${d.threads}x</span>` : ''}
                    ${d.status === 'completed' ? `<span class="badge ${secRisk === 'high' ? 'bad' : (secRisk === 'medium' ? 'warn' : 'ok')}">${secRisk === 'high' ? '⚠ Risk' : (secRisk === 'medium' ? '⚠ Exec' : '✓ Safe')}</span>` : `<span class="badge">${esc(d.status)}</span>`}
                  </div>
                </div>
                <div class="dl-chip-progress mt-8"><div style="width:${pct}%"></div></div>
                <div class="muted small mt-8">${fmtBytes(d.receivedBytes)}${d.totalBytes ? ` / ${fmtBytes(d.totalBytes)} (${pct}%)` : ''}${d.status === 'downloading' ? ` · ${fmtSpeed(d.speedBps)}` : ''}</div>
                ${d.security?.warnings?.length ? `<div class="small mt-8" style="color:var(--warn)">⚠ ${esc(d.security.warnings.join(' '))}</div>` : ''}
                ${d.sourcePageUrl ? `<div class="muted small mt-8" style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap">From: ${esc(d.sourcePageUrl)}</div>` : ''}
                <div class="row mt-8">
                  ${d.sourcePageUrl ? `<button class="btn sm primary" data-open-page="${esc(d.sourcePageUrl)}">🌐 Open Webpage</button>` : ''}
                  ${d.status === 'downloading' ? `<button class="btn sm" data-pause="${esc(d.id)}">Pause</button>` : ''}
                  ${d.status === 'paused' || d.status === 'failed' ? `<button class="btn sm" data-resume="${esc(d.id)}">Resume</button>` : ''}
                  ${d.status === 'downloading' || d.status === 'paused' ? `<button class="btn sm danger" data-cancel="${esc(d.id)}">Cancel</button>` : ''}
                  ${d.status === 'completed' ? `<button class="btn sm" data-open-file="${esc(d.savePath)}">Open File</button><button class="btn sm" data-show-folder="${esc(d.savePath)}">Folder</button>` : ''}
                  ${d.security?.sha256 ? `<button class="btn sm ghost" data-vt="${esc(d.security.sha256)}">VirusTotal</button>` : ''}
                  <button class="btn sm ghost" data-rm="${esc(d.id)}">✕</button>
                </div>
              </div>
            `;
          }).join('')}
        </div>`
      );

      container.querySelector('#dl-manual-start')?.addEventListener('click', async () => {
        const url = container.querySelector('#dl-manual-url').value.trim();
        if (!url) return;
        await api.dlStartParallel({ url, sourcePageUrl: url });
        toast('Parallel download started!', 'ok');
        this.render('downloads', container, ctx, isFullPage);
      });
      container.querySelector('#dl-clear-done')?.addEventListener('click', async () => {
        await api.dlClearCompleted();
        this.render('downloads', container, ctx, isFullPage);
      });
      container.querySelectorAll('[data-open-page]').forEach((b) => b.addEventListener('click', () => openUrl(b.dataset.openPage)));
      container.querySelectorAll('[data-pause]').forEach((b) => b.addEventListener('click', async () => { await api.dlPause(b.dataset.pause); this.render('downloads', container, ctx, isFullPage); }));
      container.querySelectorAll('[data-resume]').forEach((b) => b.addEventListener('click', async () => { await api.dlResume(b.dataset.resume); this.render('downloads', container, ctx, isFullPage); }));
      container.querySelectorAll('[data-cancel]').forEach((b) => b.addEventListener('click', async () => { await api.dlCancel(b.dataset.cancel); this.render('downloads', container, ctx, isFullPage); }));
      container.querySelectorAll('[data-open-file]').forEach((b) => b.addEventListener('click', () => api.dlOpenFile(b.dataset.openFile)));
      container.querySelectorAll('[data-show-folder]').forEach((b) => b.addEventListener('click', () => api.dlShowInFolder(b.dataset.showFolder)));
      container.querySelectorAll('[data-rm]').forEach((b) => b.addEventListener('click', async () => { await api.dlRemove(b.dataset.rm); this.render('downloads', container, ctx, isFullPage); }));
      container.querySelectorAll('[data-vt]').forEach((b) => b.addEventListener('click', async () => {
        const res = await api.shieldCheckVirusTotal(b.dataset.vt);
        if (!res.ok) return toast(res.error, 'err');
        if (!res.found) return toast(res.message, 'ok');
        toast(`VirusTotal: ${res.malicious} malicious / ${res.suspicious} suspicious / ${res.harmless} clean`, res.malicious > 0 ? 'err' : 'ok');
      }));
      return;
    }

    // =========================================================================
    // 4. MEDIA & FILE GRABBER (per-tab streams, HLS expansion, Play/Download)
    // =========================================================================
    if (name === 'grabber') {
      const items = await api.grabberList(ctx.activeTabId);
      container.innerHTML = wrap(
        'Universal Media & File Grabber', '🎬',
        `<button class="btn sm" id="gr-refresh">Refresh</button>`,
        items.length === 0
          ? `<div class="card muted" style="text-align:center;padding:24px">No streams, audio, files, or large images detected on the active tab yet.<br/><span class="small">Play a video or open a page with media/PDF/archive links to grab them automatically.</span></div>`
          : items.map((m) => `
            <div class="list-row">
              <div class="list-row-main">
                <div class="list-row-title">${esc(m.displayName)} ${m.qualityLabel ? `<span class="badge">${esc(m.qualityLabel)}</span>` : ''} <span class="badge">${esc(m.category)}</span></div>
                <div class="list-row-sub">${m.sizeBytes ? fmtBytes(m.sizeBytes) + ' · ' : ''}${esc(m.mime || m.url)}</div>
              </div>
              <div class="row">
                ${(m.category === 'video' || m.category === 'audio') ? `<button class="btn sm" data-play="${esc(m.url)}" data-ptitle="${esc(m.displayName)}">▶ Play</button>` : ''}
                <button class="btn sm primary" data-dl="${esc(m.url)}" data-name="${esc(m.displayName)}" data-page="${esc(m.pageUrl || '')}" data-ref="${esc(m.referer || '')}">⬇</button>
              </div>
            </div>
          `).join('')
      );
      container.querySelector('#gr-refresh')?.addEventListener('click', () => this.render('grabber', container, ctx, isFullPage));
      container.querySelectorAll('[data-play]').forEach((b) => b.addEventListener('click', () => openMediaPlayer(b.dataset.ptitle, b.dataset.play)));
      container.querySelectorAll('[data-dl]').forEach((b) => b.addEventListener('click', async () => {
        await api.dlStartParallel({ url: b.dataset.dl, fileName: b.dataset.name, sourcePageUrl: b.dataset.page, referer: b.dataset.ref });
        toast('Download started!', 'ok');
      }));
      return;
    }

    // =========================================================================
    // 5. DAY VPN HUB (VPNGate, OpenVPN, WireGuard X25519, Browser Proxy)
    // =========================================================================
    if (name === 'vpn') {
      const [status, profiles, servers] = await Promise.all([api.vpnStatus(), api.vpnGetProfiles(), api.vpnLoadServers()]);
      let tab = 'vpngate';
      let search = '';
      let sortBy = 'speed';

      const draw = () => {
        const filtered = servers
          .filter((s) => !search || `${s.countryLong} ${s.countryShort} ${s.hostName} ${s.ip}`.toLowerCase().includes(search.toLowerCase()))
          .sort((a, b) => sortBy === 'ping' ? a.pingMs - b.pingMs : sortBy === 'country' ? a.countryLong.localeCompare(b.countryLong) : b.speedBps - a.speedBps);

        container.innerHTML = wrap(
          'Day VPN Hub', '🌐',
          `<button class="btn sm" id="vpn-check-ip">Check IP</button>
           ${status.connected || status.connecting ? `<button class="btn sm danger" id="vpn-stop">Stop VPN</button>` : ''}`,
          `<div class="card">
            <div class="row-between">
              <div>
                <div class="card-title"><span class="vpn-dot ${status.connected ? 'connected' : (status.connecting ? 'connecting' : '')}"></span> ${status.connected ? 'VPN Connected' : (status.proxyEnabled ? 'Browser Proxy Active' : 'Disconnected')}</div>
                <div class="muted small">${esc(status.serverLabel || 'Choose VPNGate relay, WireGuard, OpenVPN, or instant Browser Proxy')}</div>
                ${status.publicIp ? `<div class="small mt-8">IP: <strong>${esc(status.publicIp)}</strong> · ${esc(status.location)} · ${esc(status.isp)}</div>` : ''}
                ${status.lastError ? `<div class="small mt-8" style="color:var(--warn)">${esc(status.lastError)}</div>` : ''}
              </div>
              <span class="badge ${status.connected || status.proxyEnabled ? 'ok' : ''}">${esc(status.protocol.toUpperCase())}</span>
            </div>
          </div>

          <div class="sub-tabs">
            <button class="sub-tab ${tab === 'vpngate' ? 'active' : ''}" data-vt="vpngate">VPNGate (${servers.length})</button>
            <button class="sub-tab ${tab === 'proxy' ? 'active' : ''}" data-vt="proxy">Instant Proxy</button>
            <button class="sub-tab ${tab === 'wg' ? 'active' : ''}" data-vt="wg">WireGuard (${profiles.wgProfiles.length})</button>
            <button class="sub-tab ${tab === 'ovpn' ? 'active' : ''}" data-vt="ovpn">OpenVPN (${profiles.ovpnProfiles.length})</button>
            <button class="sub-tab ${tab === 'logs' ? 'active' : ''}" data-vt="logs">Logs</button>
          </div>

          ${tab === 'vpngate' ? `
            <div class="card">
              <div class="row mb-8">
                <input class="field" id="vg-search" placeholder="Search country, IP…" value="${esc(search)}" style="flex:1;min-width:140px" />
                <select class="field" id="vg-sort" style="width:auto">
                  <option value="speed" ${sortBy === 'speed' ? 'selected' : ''}>Sort: Speed</option>
                  <option value="ping" ${sortBy === 'ping' ? 'selected' : ''}>Sort: Ping</option>
                  <option value="country" ${sortBy === 'country' ? 'selected' : ''}>Sort: Country</option>
                </select>
                <button class="btn primary sm" id="vg-refresh">Refresh Mirror</button>
              </div>
              ${!status.binaries.openvpn ? `<div class="muted small mb-8">💡 Tip: System <code>openvpn</code> binary not detected. You can still browse privately via <b>Instant Proxy</b> tab with zero external setup, or install OpenVPN to activate 1-tap VPNGate tunnels.</div>` : ''}
            </div>
            ${filtered.slice(0, 35).map((s, i) => `
              <div class="list-row">
                <div class="list-row-main">
                  <div class="list-row-title">${esc(s.flag)} ${esc(s.countryLong)} <span class="badge">${s.speedMbps} Mbps</span> <span class="badge">${s.pingMs < 9999 ? s.pingMs + 'ms' : '—'}</span></div>
                  <div class="list-row-sub">${esc(s.ip)} · ${esc(s.hostName)} · ${s.numSessions} sessions</div>
                </div>
                <button class="btn sm primary" data-vg-connect="${i}">Connect</button>
              </div>
            `).join('')}
          ` : ''}

          ${tab === 'proxy' ? `
            <div class="card">
              <div class="card-title">Instant Browser-Level Proxy (Tor / Orbot / SOCKS5 / HTTP)</div>
              <p class="muted small mb-12">Routes all browser traffic inside Day VBrowser immediately — no admin privileges or external VPN daemon needed.</p>
              <div class="grid-2">
                <select class="field" id="px-type">
                  <option value="socks5" ${status.proxyType === 'socks5' ? 'selected' : ''}>SOCKS5 (Tor / Orbot / SSH Tunnel)</option>
                  <option value="http" ${status.proxyType === 'http' ? 'selected' : ''}>HTTP / HTTPS Proxy</option>
                </select>
                <input class="field" id="px-host" value="${esc(status.proxyHost || '127.0.0.1')}" placeholder="Host (e.g. 127.0.0.1)" />
                <input class="field" id="px-port" type="number" value="${esc(status.proxyPort || 9050)}" placeholder="Port (9050 Tor)" />
                <label class="row"><input type="checkbox" id="px-kill" ${status.killSwitch ? 'checked' : ''} /> Fail-closed Kill Switch</label>
              </div>
              <div class="row mt-12">
                <button class="btn primary sm" id="px-enable">Enable Proxy</button>
                <button class="btn sm" id="px-disable">Disable Proxy</button>
              </div>
            </div>
          ` : ''}

          ${tab === 'wg' ? `
            <div class="card">
              <div class="row-between mb-8">
                <div class="card-title" style="margin:0">WireGuard Configs</div>
                <button class="btn primary sm" id="wg-new-key">🔑 New Curve25519 Key</button>
              </div>
              <input class="field mb-8" id="wg-name" placeholder="Profile name" />
              <textarea class="field mono mb-8" id="wg-conf" placeholder="[Interface]&#10;PrivateKey = ..."></textarea>
              <button class="btn sm" id="wg-save">Save Profile</button>
            </div>
            ${profiles.wgProfiles.map((p) => `
              <div class="list-row">
                <div class="list-row-main"><div class="list-row-title">${esc(p.name)}</div><div class="list-row-sub">WireGuard (.conf)</div></div>
                <div class="row">
                  <button class="btn sm primary" data-wg-conn="${esc(p.id)}">Connect</button>
                  <button class="btn sm danger" data-wg-del="${esc(p.id)}">✕</button>
                </div>
              </div>
            `).join('')}
          ` : ''}

          ${tab === 'ovpn' ? `
            <div class="card">
              <div class="card-title">Custom OpenVPN (.ovpn) Profile</div>
              <input class="field mb-8" id="ov-name" placeholder="Profile name (e.g. Proton Free US)" />
              <textarea class="field mono mb-8" id="ov-conf" placeholder="Paste .ovpn configuration…"></textarea>
              <button class="btn sm primary" id="ov-save">Sanitize &amp; Save</button>
            </div>
            ${profiles.ovpnProfiles.map((p) => `
              <div class="list-row">
                <div class="list-row-main"><div class="list-row-title">${esc(p.name)}</div><div class="list-row-sub">OpenVPN (.ovpn)</div></div>
                <div class="row">
                  <button class="btn sm primary" data-ov-conn="${esc(p.id)}">Connect</button>
                  <button class="btn sm danger" data-ov-del="${esc(p.id)}">✕</button>
                </div>
              </div>
            `).join('')}
          ` : ''}

          ${tab === 'logs' ? `<div class="log-box">${esc((status.logTail || []).join('\n') || 'No VPN logs yet.')}</div>` : ''}
        `);

        container.querySelectorAll('[data-vt]').forEach((b) => b.addEventListener('click', () => { tab = b.dataset.vt; draw(); }));
        container.querySelector('#vpn-check-ip')?.addEventListener('click', async () => {
          toast('Checking public IP…');
          const r = await api.vpnCheckIp();
          if (r.ok) toast(`IP: ${r.ip} (${r.country})`, 'ok');
          else toast(r.error, 'err');
          this.render('vpn', container, ctx, isFullPage);
        });
        container.querySelector('#vpn-stop')?.addEventListener('click', async () => { await api.vpnDisconnect(); this.render('vpn', container, ctx, isFullPage); });
        container.querySelector('#vg-search')?.addEventListener('input', (e) => { search = e.target.value; draw(); });
        container.querySelector('#vg-sort')?.addEventListener('change', (e) => { sortBy = e.target.value; draw(); });
        container.querySelector('#vg-refresh')?.addEventListener('click', async () => {
          toast('Refreshing VPNGate hourly mirror…');
          const r = await api.vpnRefreshServers();
          toast(r.ok ? `Updated ${r.servers.length} relays!` : `Using cached list (${r.error})`, r.ok ? 'ok' : 'err');
          this.render('vpn', container, ctx, isFullPage);
        });
        container.querySelectorAll('[data-vg-connect]').forEach((b) => b.addEventListener('click', async () => {
          const srv = filtered[Number(b.dataset.vgConnect)];
          const r = await api.vpnConnectServer(srv);
          toast(r.ok ? `Connecting to ${srv.countryLong}…` : r.error, r.ok ? 'ok' : 'err');
          this.render('vpn', container, ctx, isFullPage);
        }));
        container.querySelector('#px-enable')?.addEventListener('click', async () => {
          await api.vpnApplyProxy({
            enabled: true,
            type: container.querySelector('#px-type').value,
            host: container.querySelector('#px-host').value.trim(),
            port: Number(container.querySelector('#px-port').value) || 9050,
            killSwitch: container.querySelector('#px-kill').checked
          });
          toast('Browser Proxy routing enabled!', 'ok');
          this.render('vpn', container, ctx, isFullPage);
        });
        container.querySelector('#px-disable')?.addEventListener('click', async () => {
          await api.vpnApplyProxy({ enabled: false, killSwitch: false });
          toast('Proxy disabled (System default)', 'ok');
          this.render('vpn', container, ctx, isFullPage);
        });
        container.querySelector('#wg-new-key')?.addEventListener('click', async () => {
          const tpl = await api.vpnNewWgKey('Day VBrowser WG');
          container.querySelector('#wg-name').value = tpl.name;
          container.querySelector('#wg-conf').value = tpl.config;
          toast('Generated real Curve25519 keypair!', 'ok');
        });
        container.querySelector('#wg-save')?.addEventListener('click', async () => {
          const name = container.querySelector('#wg-name').value.trim() || 'WireGuard Profile';
          const config = container.querySelector('#wg-conf').value.trim();
          if (!config) return toast('Paste a WireGuard config first', 'err');
          await api.vpnSaveWg({ name, config });
          toast('WireGuard profile saved!', 'ok');
          this.render('vpn', container, ctx, isFullPage);
        });
        container.querySelectorAll('[data-wg-conn]').forEach((b) => b.addEventListener('click', async () => {
          const p = profiles.wgProfiles.find((x) => x.id === b.dataset.wgConn);
          if (!p) return;
          const r = await api.vpnConnectWg(p);
          toast(r.ok ? 'WireGuard starting…' : r.error, r.ok ? 'ok' : 'err');
          this.render('vpn', container, ctx, isFullPage);
        }));
        container.querySelectorAll('[data-wg-del]').forEach((b) => b.addEventListener('click', async () => {
          await api.vpnDeleteWg(b.dataset.wgDel);
          this.render('vpn', container, ctx, isFullPage);
        }));
        container.querySelector('#ov-save')?.addEventListener('click', async () => {
          const name = container.querySelector('#ov-name').value.trim() || 'OpenVPN Profile';
          const config = container.querySelector('#ov-conf').value.trim();
          if (!config) return toast('Paste an .ovpn config first', 'err');
          await api.vpnSaveOvpn({ name, config });
          toast('OpenVPN profile sanitized & saved!', 'ok');
          this.render('vpn', container, ctx, isFullPage);
        });
        container.querySelectorAll('[data-ov-conn]').forEach((b) => b.addEventListener('click', async () => {
          const p = profiles.ovpnProfiles.find((x) => x.id === b.dataset.ovConn);
          if (!p) return;
          const r = await api.vpnConnectOvpn({ ovpnText: p.config, label: p.name });
          toast(r.ok ? 'OpenVPN starting…' : r.error, r.ok ? 'ok' : 'err');
          this.render('vpn', container, ctx, isFullPage);
        }));
        container.querySelectorAll('[data-ov-del]').forEach((b) => b.addEventListener('click', async () => {
          await api.vpnDeleteOvpn(b.dataset.ovDel);
          this.render('vpn', container, ctx, isFullPage);
        }));
      };
      draw();
      return;
    }

    // =========================================================================
    // 6. CROSS-DEVICE SYNC (Passkey E2EE + LAN QR + GitHub Gist + WebDAV)
    // =========================================================================
    if (name === 'sync') {
      const status = await api.syncStatus();
      container.innerHTML = wrap(
        'Zero-Knowledge Device Sync', '🔄',
        `<span class="badge ${status.hasPasskey ? 'ok' : ''}">${status.hasPasskey ? 'E2EE Passkey Active' : 'Enter Passkey'}</span>`,
        `<div class="card">
          <div class="card-title">1. Sync Passkey (End-to-End Encryption)</div>
          <p class="muted small mb-8">Your bookmarks, passwords, settings, and VPN profiles are encrypted with <b>PBKDF2-SHA256 (180k) + AES-256-GCM</b> before leaving your device. Enter the same passkey on all your devices.</p>
          <div class="row">
            <input class="field mono" id="sy-passkey" type="password" placeholder="Enter sync passkey (min 6 chars)…" style="flex:1;min-width:180px" />
            <button class="btn sm" id="sy-gen-pk">Generate Passkey</button>
            <button class="btn primary sm" id="sy-set-pk">Unlock / Set</button>
          </div>
          <div class="muted small mt-8">Status: <strong>${esc(status.lastStatus)}</strong></div>
        </div>

        <div class="grid-2">
          <div class="card">
            <div class="card-title">2. LAN P2P Wi-Fi Sync (QR Code)</div>
            <p class="muted small mb-8">Sync two devices on the same Wi-Fi with zero cloud accounts.</p>
            <div class="row mb-8">
              <button class="btn primary sm" id="sy-lan-start">Host Sync + QR</button>
              <button class="btn sm ghost" id="sy-lan-stop">Stop</button>
            </div>
            <div id="sy-lan-qr"></div>
            <input class="field mt-8 mb-8" id="sy-lan-peer" placeholder="Paste peer URL from other device…" />
            <button class="btn sm" id="sy-lan-connect">Sync With Peer</button>
          </div>

          <div class="card">
            <div class="card-title">3. Account Linking (GitHub Gist E2EE)</div>
            <p class="muted small mb-8">Links your devices via a private encrypted GitHub Gist. Nobody—not even GitHub—can read your vault without your Sync Passkey.</p>
            <input class="field mb-8" id="sy-gh-token" type="password" placeholder="GitHub Personal Access Token (gist scope)" />
            <input class="field mb-8" id="sy-gh-id" value="${esc(status.gistId || '')}" placeholder="Existing Gist ID (leave blank to create new)" />
            <button class="btn primary sm" id="sy-gh-sync">Link &amp; Sync via GitHub</button>
          </div>
        </div>

        <div class="grid-2">
          <div class="card">
            <div class="card-title">4. WebDAV / Nextcloud Sync</div>
            <input class="field mb-8" id="sy-wd-url" value="${esc(status.url || '')}" placeholder="https://cloud.example.com/.../dayvbrowser.dvbsync" />
            <div class="row mb-8">
              <input class="field" id="sy-wd-user" value="${esc(status.username || '')}" placeholder="Username" style="flex:1" />
              <input class="field" id="sy-wd-pass" type="password" placeholder="App Password" style="flex:1" />
            </div>
            <button class="btn sm primary" id="sy-wd-sync">Sync via WebDAV</button>
          </div>

          <div class="card">
            <div class="card-title">5. Portable Encrypted Bundle (.dvbsync)</div>
            <p class="muted small mb-8">Export or import a passkey-encrypted sync file via USB, Google Drive, Dropbox, or Syncthing.</p>
            <div class="row">
              <button class="btn primary sm" id="sy-export">Export .dvbsync</button>
              <button class="btn sm" id="sy-import">Import &amp; Merge</button>
            </div>
          </div>
        </div>

        <div class="card">
          <div class="card-title">What to Sync</div>
          ${[
            ['syncIncludeBookmarks', 'Bookmarks & Folders'],
            ['syncIncludePasswords', 'Encrypted Passwords'],
            ['syncIncludeSettings', 'Settings, Themes & Vivaldi Layout'],
            ['syncIncludeHistory', 'Browsing History'],
            ['syncIncludeVpnConfigs', 'VPN Profiles (WireGuard & OpenVPN)'],
            ['syncIncludeTabs', 'Open Non-Private Tabs']
          ].map(([k, label]) => `
            <div class="toggle-row">
              <span>${label}</span>
              <label class="switch"><input type="checkbox" data-sy-opt="${k}" ${ctx.settings[k] ? 'checked' : ''} /><span class="slider"></span></label>
            </div>
          `).join('')}
        </div>`
      );

      const getPk = () => container.querySelector('#sy-passkey').value.trim();
      container.querySelector('#sy-gen-pk')?.addEventListener('click', async () => {
        const pk = await api.syncGeneratePasskey();
        const el = container.querySelector('#sy-passkey');
        el.type = 'text';
        el.value = pk;
        await navigator.clipboard.writeText(pk);
        toast('Generated & copied sync passkey! Save it safely.', 'ok');
      });
      container.querySelector('#sy-set-pk')?.addEventListener('click', async () => {
        const pk = getPk();
        if (pk.length < 6) return toast('Passkey must be at least 6 characters', 'err');
        await api.syncSetPasskey(pk);
        toast('Sync passkey set for this session!', 'ok');
      });
      container.querySelector('#sy-lan-start')?.addEventListener('click', async () => {
        try {
          const r = await api.syncStartLan(getPk());
          container.querySelector('#sy-lan-qr').innerHTML = `<div class="qr-box"><img src="${r.qrDataUrl}" /></div><div class="mono small" style="word-break:break-all">${esc(r.url)}</div>`;
          toast(`LAN Sync server ready! Pair code: ${r.pairCode}`, 'ok');
        } catch (e) { toast(e.message, 'err'); }
      });
      container.querySelector('#sy-lan-stop')?.addEventListener('click', async () => {
        await api.syncStopLan();
        container.querySelector('#sy-lan-qr').innerHTML = '';
        toast('LAN Sync stopped');
      });
      container.querySelector('#sy-lan-connect')?.addEventListener('click', async () => {
        try {
          const r = await api.syncWithLanPeer(container.querySelector('#sy-lan-peer').value.trim(), getPk());
          toast(`Synced! ${r.stats.bookmarks} bookmarks, ${r.stats.passwords} logins`, 'ok');
          refreshState();
        } catch (e) { toast(e.message, 'err'); }
      });
      container.querySelector('#sy-gh-sync')?.addEventListener('click', async () => {
        try {
          const r = await api.syncWithGist({
            token: container.querySelector('#sy-gh-token').value.trim(),
            gistId: container.querySelector('#sy-gh-id').value.trim(),
            passkey: getPk()
          });
          container.querySelector('#sy-gh-id').value = r.gistId;
          toast(`Synced to encrypted GitHub Gist (${r.gistId.slice(0, 8)})!`, 'ok');
          refreshState();
        } catch (e) { toast(e.message, 'err'); }
      });
      container.querySelector('#sy-wd-sync')?.addEventListener('click', async () => {
        try {
          await api.syncWithWebDav({
            url: container.querySelector('#sy-wd-url').value.trim(),
            username: container.querySelector('#sy-wd-user').value.trim(),
            password: container.querySelector('#sy-wd-pass').value,
            passkey: getPk()
          });
          toast('WebDAV sync completed!', 'ok');
          refreshState();
        } catch (e) { toast(e.message, 'err'); }
      });
      container.querySelector('#sy-export')?.addEventListener('click', async () => {
        try {
          const r = await api.syncExportFile(getPk());
          if (r.ok) toast(`Exported encrypted bundle to ${r.filePath}`, 'ok');
        } catch (e) { toast(e.message, 'err'); }
      });
      container.querySelector('#sy-import')?.addEventListener('click', async () => {
        try {
          const r = await api.syncImportFile(getPk());
          if (r.ok) { toast(`Merged ${r.stats.bookmarks} bookmarks & ${r.stats.passwords} logins!`, 'ok'); refreshState(); }
        } catch (e) { toast(e.message, 'err'); }
      });
      container.querySelectorAll('[data-sy-opt]').forEach((chk) => chk.addEventListener('change', async () => {
        await api.updateSettings({ [chk.dataset.syOpt]: chk.checked });
      }));
      return;
    }

    // =========================================================================
    // 7. DAY SHIELD & ANTI-MALWARE DASHBOARD
    // =========================================================================
    if (name === 'shield') {
      const st = await api.shieldStatus();
      const s = ctx.settings;
      container.innerHTML = wrap(
        'Day Shield & Anti-Malware', '🛡',
        `<button class="btn primary sm" id="sh-refresh-feed">Update Threat Feed</button>`,
        `<div class="grid-3 mb-12">
          <div class="card" style="margin:0"><div class="muted small">TOTAL BLOCKED</div><div class="stat-val">${Number(st.totalBlocked).toLocaleString()}</div></div>
          <div class="card" style="margin:0"><div class="muted small">MALWARE STOPPED</div><div class="stat-val" style="color:var(--success)">${Number(st.totalMalwareBlocked).toLocaleString()}</div></div>
          <div class="card" style="margin:0"><div class="muted small">THREAT DOMAINS</div><div class="stat-val">${Number(st.threatFeed.count).toLocaleString()}</div></div>
        </div>
        <div class="card">
          <div class="card-title">Brave-Level Protections</div>
          ${[
            ['adBlockEnabled', 'Block Ads & Popunders', 'Stops intrusive ads and cosmetic ad containers'],
            ['trackerBlockEnabled', 'Block Trackers & Cryptominers', 'Blocks analytics beacons, fingerprinting scripts, and coin miners'],
            ['cookieBlockerEnabled', 'Suppress Cookie Banners', 'Automatically hides annoying GDPR/cookie popups'],
            ['queryParamStripEnabled', 'Strip Tracking URL Params', 'Removes utm_*, fbclid, gclid, mc_eid, yclid automatically'],
            ['httpsFirstEnabled', 'HTTPS-First Upgrades', 'Automatically upgrades HTTP sites to encrypted HTTPS'],
            ['malwareShieldEnabled', 'Anti-Malware & Phishing Guard', 'Checks URLs locally against URLHaus + OpenPhish threat feeds'],
            ['homographProtectionEnabled', 'IDN Homograph Phishing Warning', 'Flags punycode & lookalike brand domains'],
            ['blockThirdPartyCookies', 'Block Third-Party Cookies', 'Strips cross-site cookies from subresource requests'],
            ['sendGpcAndDnt', 'Send Global Privacy Control (GPC)', 'Signals websites not to sell or share your data'],
            ['blockPopups', 'Block Rogue Popups', 'Routes legitimate links cleanly into tabs'],
            ['blockNotifications', 'Block Notification Spam', 'Silently blocks unsolicited notification prompts'],
            ['quarantineDangerousDownloads', 'Scan Downloads (SHA-256)', 'Flags dangerous executables & double extensions']
          ].map(([k, title, sub]) => `
            <div class="toggle-row">
              <div><div style="font-weight:600">${title}</div><div class="muted small">${sub}</div></div>
              <label class="switch"><input type="checkbox" data-sh-opt="${k}" ${s[k] ? 'checked' : ''} /><span class="slider"></span></label>
            </div>
          `).join('')}
        </div>
        <div class="card">
          <div class="card-title">DNS-over-HTTPS, WebRTC &amp; VirusTotal</div>
          <div class="grid-2">
            <div>
              <label class="muted small">Encrypted DNS (DoH)</label>
              <select class="field mt-8" id="sh-doh">
                ${Object.values(ctx.dohProviders).map((p) => `<option value="${esc(p.id)}" ${s.dohProvider === p.id ? 'selected' : ''}>${esc(p.label)}</option>`).join('')}
              </select>
            </div>
            <div>
              <label class="muted small">WebRTC IP Leak Protection</label>
              <select class="field mt-8" id="sh-webrtc">
                <option value="disable_non_proxied_udp" ${s.webRtcPolicy === 'disable_non_proxied_udp' ? 'selected' : ''}>Strict (No Non-Proxied UDP)</option>
                <option value="default_public_interface_only" ${s.webRtcPolicy === 'default_public_interface_only' ? 'selected' : ''}>Balanced (Public Interface Only)</option>
                <option value="default" ${s.webRtcPolicy === 'default' ? 'selected' : ''}>Default</option>
              </select>
            </div>
          </div>
          <div class="mt-12">
            <label class="muted small">Optional VirusTotal API Key (hash-only download checks — files never uploaded)</label>
            <div class="row mt-8">
              <input class="field" id="sh-vt-key" type="password" value="${esc(s.virusTotalApiKey || '')}" placeholder="Enter VirusTotal v3 API key…" style="flex:1" />
              <button class="btn sm primary" id="sh-save-vt">Save</button>
            </div>
          </div>
        </div>
        <div class="card">
          <div class="card-title">Clear Browsing Data</div>
          <div class="row">
            <button class="btn sm" id="sh-clr-cache">Clear Cache</button>
            <button class="btn sm" id="sh-clr-cookies">Clear Cookies</button>
            <button class="btn sm danger" id="sh-clr-all">Clear All Data</button>
          </div>
        </div>`
      );
      container.querySelector('#sh-refresh-feed')?.addEventListener('click', async () => {
        toast('Downloading latest URLHaus + OpenPhish feeds locally…');
        const r = await api.shieldRefreshThreatFeed();
        toast(r.ok ? `Threat feed updated: ${r.count.toLocaleString()} domains!` : r.error, r.ok ? 'ok' : 'err');
        this.render('shield', container, ctx, isFullPage);
      });
      container.querySelectorAll('[data-sh-opt]').forEach((c) => c.addEventListener('change', async () => {
        ctx.settings = await api.updateSettings({ [c.dataset.shOpt]: c.checked });
      }));
      container.querySelector('#sh-doh')?.addEventListener('change', async (e) => {
        ctx.settings = await api.updateSettings({ dohProvider: e.target.value });
        toast('DNS-over-HTTPS updated!', 'ok');
      });
      container.querySelector('#sh-webrtc')?.addEventListener('change', async (e) => {
        ctx.settings = await api.updateSettings({ webRtcPolicy: e.target.value });
        toast('WebRTC leak policy updated!', 'ok');
      });
      container.querySelector('#sh-save-vt')?.addEventListener('click', async () => {
        ctx.settings = await api.updateSettings({ virusTotalApiKey: container.querySelector('#sh-vt-key').value.trim() });
        toast('VirusTotal API key saved locally!', 'ok');
      });
      container.querySelector('#sh-clr-cache')?.addEventListener('click', async () => { await api.clearBrowsingData({ cache: true }); toast('Cache cleared', 'ok'); });
      container.querySelector('#sh-clr-cookies')?.addEventListener('click', async () => { await api.clearBrowsingData({ cookies: true }); toast('Cookies cleared', 'ok'); });
      container.querySelector('#sh-clr-all')?.addEventListener('click', async () => {
        if (!confirm('Clear cache, cookies, site storage, and history?')) return;
        await api.clearBrowsingData({ cache: true, cookies: true, storage: true, history: true });
        toast('All browsing data cleared', 'ok');
      });
      return;
    }

    // =========================================================================
    // 8. POWER TOOLS (FFmpeg Studio, Private Vault, LAN QR Share, Archive)
    // =========================================================================
    if (name === 'powertools') {
      let tab = 'ffmpeg';
      const [ffCaps, vStatus, lStatus] = await Promise.all([api.ffmpegCaps(), api.vaultStatus(), api.lanShareStatus()]);
      const vItems = vStatus.unlocked ? await api.vaultList() : [];
      let pickedMedia = '';

      const draw = () => {
        container.innerHTML = wrap(
          'Power Tools Suite', '🧰', '',
          `<div class="sub-tabs">
            <button class="sub-tab ${tab === 'ffmpeg' ? 'active' : ''}" data-pt="ffmpeg">FFmpeg Studio</button>
            <button class="sub-tab ${tab === 'vault' ? 'active' : ''}" data-pt="vault">Private Vault</button>
            <button class="sub-tab ${tab === 'share' ? 'active' : ''}" data-pt="share">Wi-Fi QR Share</button>
            <button class="sub-tab ${tab === 'archive' ? 'active' : ''}" data-pt="archive">Archive Extractor</button>
          </div>
          ${tab === 'ffmpeg' ? `
            <div class="card">
              <div class="card-title">FFmpeg Media Studio ${ffCaps.ffmpeg ? '<span class="badge ok">Ready</span>' : '<span class="badge warn">ffmpeg missing</span>'}</div>
              ${!ffCaps.ffmpeg ? '<p class="muted small mb-8">Install <code>ffmpeg</code> on your system to run media conversions.</p>' : ''}
              <div class="row mb-8">
                <button class="btn sm" id="ff-pick">Pick Video/Audio File</button>
                <span class="muted small" id="ff-picked-name">${esc(pickedMedia || 'No file selected')}</span>
              </div>
              <div class="grid-2 mb-8">
                <select class="field" id="ff-op">
                  ${ffCaps.operations.map((o) => `<option value="${o.id}">${esc(o.label)} — ${esc(o.subtitle)}</option>`).join('')}
                </select>
                <div class="row">
                  <input class="field" id="ff-start" type="number" value="0" placeholder="Start sec" style="width:90px" />
                  <input class="field" id="ff-end" type="number" value="10" placeholder="End sec" style="width:90px" />
                </div>
              </div>
              <button class="btn primary sm" id="ff-run">Run Studio Job</button>
              <div id="ff-out" class="muted small mt-8"></div>
            </div>
          ` : ''}
          ${tab === 'vault' ? `
            <div class="card">
              <div class="card-title">AES-256-GCM Private File Vault</div>
              ${!vStatus.hasPin ? `
                <p class="muted small mb-8">Set a vault PIN to encrypt sensitive files with AES-256-GCM.</p>
                <div class="row"><input class="field" id="vt-pin" type="password" placeholder="New PIN (min 4 chars)" style="flex:1" /><button class="btn primary sm" id="vt-set">Create Vault</button></div>
              ` : (!vStatus.unlocked ? `
                <div class="row"><input class="field" id="vt-pin" type="password" placeholder="Enter Vault PIN" style="flex:1" /><button class="btn primary sm" id="vt-unlock">Unlock</button></div>
              ` : `
                <div class="row mb-12">
                  <button class="btn primary sm" id="vt-import">+ Encrypt &amp; Import File</button>
                  <button class="btn sm ghost" id="vt-lock">Lock Vault</button>
                </div>
                ${vItems.length === 0 ? '<div class="muted small">Vault is empty.</div>' : vItems.map((it) => `
                  <div class="list-row">
                    <div class="list-row-main"><div class="list-row-title">🔒 ${esc(it.name)}</div><div class="list-row-sub">${fmtBytes(it.sizeBytes)}</div></div>
                    <div class="row">
                      <button class="btn sm" data-vt-restore="${esc(it.id)}">Restore</button>
                      <button class="btn sm danger" data-vt-del="${esc(it.id)}">✕</button>
                    </div>
                  </div>
                `).join('')}
              `)}
            </div>
          ` : ''}
          ${tab === 'share' ? `
            <div class="card">
              <div class="card-title">LAN Wi-Fi Share (QR Code)</div>
              <p class="muted small mb-8">Share any file directly to your phone or laptop over local Wi-Fi with zero internet upload.</p>
              <div class="row mb-8">
                <button class="btn primary sm" id="ls-pick">Pick File &amp; Start Server</button>
                ${lStatus.running ? `<button class="btn sm danger" id="ls-stop">Stop</button>` : ''}
              </div>
              ${lStatus.running ? `<div class="qr-box"><img src="${lStatus.qrDataUrl}" /></div><div class="mono small" style="word-break:break-all;text-align:center">${esc(lStatus.url)}</div>` : ''}
            </div>
          ` : ''}
          ${tab === 'archive' ? `
            <div class="card">
              <div class="card-title">Safe Archive Extractor (Zip-Slip Protected)</div>
              <p class="muted small mb-8">Extracts <code>.zip</code> natively (plus <code>.tar/.gz/.xz</code> via system tar) with strict path traversal protection.</p>
              <button class="btn primary sm" id="ar-pick">Select Archive &amp; Extract</button>
              <div id="ar-out" class="muted small mt-8"></div>
            </div>
          ` : ''}`
        );

        container.querySelectorAll('[data-pt]').forEach((b) => b.addEventListener('click', () => { tab = b.dataset.pt; draw(); }));
        container.querySelector('#ff-pick')?.addEventListener('click', async () => {
          const fp = await api.pickFile({ title: 'Select Video or Audio File' });
          if (fp) { pickedMedia = fp; container.querySelector('#ff-picked-name').textContent = fp; }
        });
        container.querySelector('#ff-run')?.addEventListener('click', async () => {
          if (!pickedMedia) return toast('Pick a file first', 'err');
          const r = await api.ffmpegRun({
            inputPath: pickedMedia,
            operation: container.querySelector('#ff-op').value,
            startSec: Number(container.querySelector('#ff-start').value) || 0,
            endSec: Number(container.querySelector('#ff-end').value) || 10
          });
          container.querySelector('#ff-out').textContent = r.ok ? `✅ Saved: ${r.outputPath} (${fmtBytes(r.sizeBytes)})` : `❌ ${r.error}`;
          toast(r.ok ? 'Studio job complete!' : r.error, r.ok ? 'ok' : 'err');
        });
        container.querySelector('#vt-set')?.addEventListener('click', async () => {
          const r = await api.vaultSetPin(container.querySelector('#vt-pin').value);
          if (!r.ok) return toast(r.error, 'err');
          this.render('powertools', container, ctx, isFullPage);
        });
        container.querySelector('#vt-unlock')?.addEventListener('click', async () => {
          const r = await api.vaultUnlock(container.querySelector('#vt-pin').value);
          if (!r.ok) return toast(r.error, 'err');
          this.render('powertools', container, ctx, isFullPage);
        });
        container.querySelector('#vt-lock')?.addEventListener('click', async () => { await api.vaultLock(); this.render('powertools', container, ctx, isFullPage); });
        container.querySelector('#vt-import')?.addEventListener('click', async () => {
          const fp = await api.pickFile({ title: 'Encrypt & Import File into Vault' });
          if (!fp) return;
          const r = await api.vaultImport(fp);
          toast(r.ok ? 'File encrypted & vaulted!' : r.error, r.ok ? 'ok' : 'err');
          this.render('powertools', container, ctx, isFullPage);
        });
        container.querySelectorAll('[data-vt-restore]').forEach((b) => b.addEventListener('click', async () => {
          const r = await api.vaultRestore(b.dataset.vtRestore);
          toast(r.ok ? `Restored to ${r.outputPath}` : r.error, r.ok ? 'ok' : 'err');
        }));
        container.querySelectorAll('[data-vt-del]').forEach((b) => b.addEventListener('click', async () => {
          await api.vaultDelete(b.dataset.vtDel);
          this.render('powertools', container, ctx, isFullPage);
        }));
        container.querySelector('#ls-pick')?.addEventListener('click', async () => {
          const fp = await api.pickFile({ title: 'Select File to Share on LAN' });
          if (!fp) return;
          const r = await api.lanShareStart(fp);
          if (!r.ok) return toast(r.error, 'err');
          this.render('powertools', container, ctx, isFullPage);
        });
        container.querySelector('#ls-stop')?.addEventListener('click', async () => { await api.lanShareStop(); this.render('powertools', container, ctx, isFullPage); });
        container.querySelector('#ar-pick')?.addEventListener('click', async () => {
          const fp = await api.pickFile({ title: 'Select Archive (.zip, .tar, .gz)' });
          if (!fp) return;
          const r = await api.archiveExtract(fp);
          container.querySelector('#ar-out').textContent = r.ok ? `✅ Extracted to: ${r.outputDir}` : `❌ ${r.error}`;
          toast(r.ok ? 'Archive extracted safely!' : r.error, r.ok ? 'ok' : 'err');
        });
      };
      draw();
      return;
    }

    // =========================================================================
    // 9. HISTORY / NOTES & READING LIST / EXTENSIONS / VIVALDI SETTINGS
    // =========================================================================
    if (name === 'history') {
      const [hist, topSites] = await Promise.all([api.getHistory(), api.getTopHistorySites(6)]);
      const state = { query: '', range: 'all', selected: new Set(), domain: '' };

      const getCutoff = (range) => {
        const now = Date.now();
        if (range === '1h') return now - 3600_000;
        if (range === '24h') return now - 86400_000;
        if (range === '7d') return now - 7 * 86400_000;
        if (range === '30d') return now - 30 * 86400_000;
        return 0;
      };

      const groupLabel = (ts) => {
        const d = new Date(ts);
        const now = new Date();
        const startToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
        const startYest = startToday - 86400_000;
        const startWeek = startToday - 6 * 86400_000;
        if (ts >= startToday) return 'Today';
        if (ts >= startYest) return 'Yesterday';
        if (ts >= startWeek) return 'Earlier This Week';
        return d.toLocaleDateString([], { year: 'numeric', month: 'long', day: 'numeric' });
      };

      const hostOf = (rawUrl) => {
        try { return new URL(rawUrl).hostname.toLowerCase().replace(/^www\./, ''); } catch (_) { return ''; }
      };

      const draw = () => {
        const q = state.query.trim().toLowerCase();
        const cutoff = getCutoff(state.range);
        const filtered = hist.filter((h) => {
          if (cutoff > 0 && (h.visitedAt || 0) < cutoff) return false;
          if (state.domain && hostOf(h.url) !== state.domain) return false;
          if (!q) return true;
          return `${h.title || ''} ${h.url || ''}`.toLowerCase().includes(q);
        });

        const groups = new Map();
        for (const h of filtered.slice(0, 300)) {
          const g = groupLabel(h.visitedAt || 0);
          if (!groups.has(g)) groups.set(g, []);
          groups.get(g).push(h);
        }

        const totalVisits = hist.reduce((acc, h) => acc + (h.visitCount || 1), 0);

        container.innerHTML = wrap(
          'History Manager', '🕘',
          `<button class="btn sm" id="hi-exp-json">Export JSON</button>
           <button class="btn sm" id="hi-exp-csv">Export CSV</button>
           <select class="field" id="hi-clear-range" style="width:auto;padding:4px 8px;font-size:11px">
             <option value="">Clear Range…</option>
             <option value="1h">Last Hour</option>
             <option value="24h">Last 24 Hours</option>
             <option value="7d">Last 7 Days</option>
             <option value="all">All Time</option>
           </select>
           <button class="btn sm danger" id="hi-clear-btn">Clear</button>`,
          `<div class="grid-3 mb-12">
            <div class="card" style="margin:0"><div class="muted small">ENTRIES</div><div class="stat-val">${hist.length.toLocaleString()}</div></div>
            <div class="card" style="margin:0"><div class="muted small">TOTAL VISITS</div><div class="stat-val">${totalVisits.toLocaleString()}</div></div>
            <div class="card" style="margin:0"><div class="muted small">UNIQUE SITES</div><div class="stat-val">${new Set(hist.map((h) => hostOf(h.url)).filter(Boolean)).size}</div></div>
          </div>

          ${topSites.length > 0 ? `
            <div class="card">
              <div class="card-title">Most Visited Sites</div>
              <div class="row">
                ${topSites.map((s) => `
                  <button class="btn sm ${state.domain === s.host ? 'primary' : ''}" data-hi-domain="${esc(s.host)}" title="Filter by ${esc(s.host)}">
                    ${esc(s.host)} <span class="badge">${s.visits}</span>
                  </button>
                `).join('')}
                ${state.domain ? `<button class="btn sm ghost" id="hi-clear-domain-filter">Clear filter</button>` : ''}
              </div>
            </div>
          ` : ''}

          <div class="card">
            <div class="row">
              <input class="field" id="hi-search" placeholder="Search history by title or URL…" value="${esc(state.query)}" style="flex:1;min-width:160px" />
              <select class="field" id="hi-range" style="width:auto">
                <option value="all" ${state.range === 'all' ? 'selected' : ''}>All Time</option>
                <option value="1h" ${state.range === '1h' ? 'selected' : ''}>Last Hour</option>
                <option value="24h" ${state.range === '24h' ? 'selected' : ''}>Last 24h</option>
                <option value="7d" ${state.range === '7d' ? 'selected' : ''}>Last 7 Days</option>
                <option value="30d" ${state.range === '30d' ? 'selected' : ''}>Last 30 Days</option>
              </select>
              ${state.selected.size > 0 ? `<button class="btn sm danger" id="hi-del-selected">Delete Selected (${state.selected.size})</button>` : ''}
              ${filtered.length > 0 ? `<button class="btn sm ghost" id="hi-select-all">${state.selected.size === filtered.slice(0, 300).length ? 'Unselect All' : 'Select Visible'}</button>` : ''}
            </div>
          </div>

          <div id="hi-list">
            ${filtered.length === 0 ? '<div class="muted" style="text-align:center;padding:22px">No history entries match your filters.</div>' :
              Array.from(groups.entries()).map(([label, entries]) => `
                <div class="muted small mt-12 mb-8" style="font-weight:700;letter-spacing:0.5px">${esc(label.toUpperCase())} (${entries.length})</div>
                ${entries.map((h) => {
                  const host = hostOf(h.url);
                  const checked = state.selected.has(h.id) ? 'checked' : '';
                  return `
                    <div class="list-row">
                      <input type="checkbox" data-hi-chk="${esc(h.id)}" ${checked} style="flex-shrink:0;cursor:pointer" />
                      <div class="list-row-main" style="cursor:pointer" data-open="${esc(h.url)}">
                        <div class="list-row-title">${esc(h.title || h.url)} ${(h.visitCount || 1) > 1 ? `<span class="badge">${h.visitCount}×</span>` : ''}</div>
                        <div class="list-row-sub">${esc(h.url)} · ${new Date(h.visitedAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}</div>
                      </div>
                      <div class="row">
                        <button class="btn sm ghost" data-hi-bm="${esc(h.id)}" title="Bookmark this page">☆</button>
                        ${host ? `<button class="btn sm ghost" data-hi-forget="${esc(host)}" title="Delete all history for ${esc(host)}">Forget</button>` : ''}
                        <button class="btn sm ghost" data-del="${esc(h.id)}" title="Remove entry">✕</button>
                      </div>
                    </div>
                  `;
                }).join('')}
              `).join('')}
          </div>`
        );

        const searchEl = container.querySelector('#hi-search');
        searchEl?.addEventListener('input', (e) => {
          const pos = e.target.selectionStart;
          state.query = e.target.value;
          draw();
          const next = container.querySelector('#hi-search');
          if (next) { next.focus(); try { next.setSelectionRange(pos, pos); } catch (_) {} }
        });
        container.querySelector('#hi-range')?.addEventListener('change', (e) => { state.range = e.target.value; draw(); });
        container.querySelector('#hi-clear-domain-filter')?.addEventListener('click', () => { state.domain = ''; draw(); });
        container.querySelectorAll('[data-hi-domain]').forEach((b) => b.addEventListener('click', () => {
          state.domain = state.domain === b.dataset.hiDomain ? '' : b.dataset.hiDomain;
          draw();
        }));
        container.querySelectorAll('[data-hi-chk]').forEach((chk) => chk.addEventListener('change', () => {
          if (chk.checked) state.selected.add(chk.dataset.hiChk);
          else state.selected.delete(chk.dataset.hiChk);
          draw();
        }));
        container.querySelector('#hi-select-all')?.addEventListener('click', () => {
          const visibleIds = filtered.slice(0, 300).map((h) => h.id);
          if (state.selected.size === visibleIds.length) state.selected.clear();
          else visibleIds.forEach((id) => state.selected.add(id));
          draw();
        });
        container.querySelector('#hi-del-selected')?.addEventListener('click', async () => {
          await api.deleteHistoryBulk(Array.from(state.selected));
          toast(`Deleted ${state.selected.size} history item(s)`, 'ok');
          this.render('history', container, ctx, isFullPage);
        });
        container.querySelector('#hi-clear-btn')?.addEventListener('click', async () => {
          const sel = container.querySelector('#hi-clear-range')?.value || 'all';
          const label = sel === 'all' ? 'ALL browsing history' : `history from the last ${sel}`;
          if (!confirm(`Clear ${label}?`)) return;
          const cutoffMs = sel === 'all' ? 0 : getCutoff(sel);
          await api.clearHistory(cutoffMs);
          toast('History cleared', 'ok');
          this.render('history', container, ctx, isFullPage);
        });
        container.querySelector('#hi-exp-json')?.addEventListener('click', async () => {
          const r = await api.exportHistory('json');
          if (r.ok) toast(`Exported ${r.count} entries to ${r.filePath}`, 'ok');
        });
        container.querySelector('#hi-exp-csv')?.addEventListener('click', async () => {
          const r = await api.exportHistory('csv');
          if (r.ok) toast(`Exported ${r.count} entries to ${r.filePath}`, 'ok');
        });
        container.querySelectorAll('[data-open]').forEach((el) => el.addEventListener('click', () => openUrl(el.dataset.open)));
        container.querySelectorAll('[data-hi-bm]').forEach((b) => b.addEventListener('click', async () => {
          const item = hist.find((h) => h.id === b.dataset.hiBm);
          if (!item) return;
          await api.addBookmark({ title: item.title || item.url, url: item.url });
          toast('Bookmarked from history! ★', 'ok');
        }));
        container.querySelectorAll('[data-hi-forget]').forEach((b) => b.addEventListener('click', async () => {
          const host = b.dataset.hiForget;
          if (!confirm(`Delete all history entries for "${host}"?`)) return;
          const r = await api.deleteHistoryDomain(host);
          toast(`Removed ${r.removed} entries for ${host}`, 'ok');
          this.render('history', container, ctx, isFullPage);
        }));
        container.querySelectorAll('[data-del]').forEach((el) => el.addEventListener('click', async () => {
          await api.deleteHistoryItem(el.dataset.del);
          this.render('history', container, ctx, isFullPage);
        }));
      };
      draw();
      return;
    }

    if (name === 'notes') {
      const [notes, rl] = await Promise.all([api.getNotes(), api.getReadingList()]);
      container.innerHTML = wrap(
        'Notes & Reading List', '📝', '',
        `<div class="card">
          <div class="card-title">Quick Note</div>
          <input class="field mb-8" id="nt-title" placeholder="Note title" />
          <textarea class="field mb-8" id="nt-body" placeholder="Write research notes, snippets, or links…"></textarea>
          <button class="btn primary sm" id="nt-add">Save Note</button>
        </div>
        ${notes.map((n, i) => `
          <div class="card" style="padding:10px;margin-bottom:8px">
            <div class="row-between"><strong>${esc(n.title)}</strong><button class="btn sm ghost" data-nt-del="${i}">✕</button></div>
            <div class="muted small mt-8" style="white-space:pre-wrap">${esc(n.content)}</div>
          </div>
        `).join('')}
        <div class="card mt-12">
          <div class="card-title">Reading List (${rl.length})</div>
          ${rl.map((r, i) => `
            <div class="list-row">
              <div class="list-row-main" style="cursor:pointer" data-rl-open="${esc(r.url)}"><div class="list-row-title">${esc(r.title)}</div><div class="list-row-sub">${esc(r.url)}</div></div>
              <button class="btn sm ghost" data-rl-del="${i}">✕</button>
            </div>
          `).join('') || '<div class="muted small">Right-click any webpage to save it to your Reading List.</div>'}
        </div>`
      );
      container.querySelector('#nt-add')?.addEventListener('click', async () => {
        const title = container.querySelector('#nt-title').value.trim() || 'Untitled Note';
        const content = container.querySelector('#nt-body').value.trim();
        if (!content) return;
        notes.unshift({ id: 'n-' + Date.now(), title, content, updatedAt: Date.now() });
        await api.saveNotes(notes);
        this.render('notes', container, ctx, isFullPage);
      });
      container.querySelectorAll('[data-nt-del]').forEach((b) => b.addEventListener('click', async () => { notes.splice(Number(b.dataset.ntDel), 1); await api.saveNotes(notes); this.render('notes', container, ctx, isFullPage); }));
      container.querySelectorAll('[data-rl-open]').forEach((b) => b.addEventListener('click', () => openUrl(b.dataset.rlOpen)));
      container.querySelectorAll('[data-rl-del]').forEach((b) => b.addEventListener('click', async () => { rl.splice(Number(b.dataset.rlDel), 1); await api.saveReadingList(rl); this.render('notes', container, ctx, isFullPage); }));
      return;
    }

    if (name === 'extensions') {
      const exts = await api.extList();
      container.innerHTML = wrap(
        'Extensions & Add-ons', '🧩',
        `<button class="btn primary sm" id="ex-load">+ Load Unpacked Extension</button>`,
        `<div class="card">
          <div class="card-title">Installed Chromium Extensions (${exts.length})</div>
          ${exts.length === 0 ? '<div class="muted small">No external unpacked extensions loaded yet. Day Shield &amp; Media Grabber are built in and always active!</div>' : exts.map((e) => `
            <div class="list-row">
              <div class="list-row-main"><div class="list-row-title">${esc(e.name)} <span class="badge">v${esc(e.version)}</span></div><div class="list-row-sub">${esc(e.path)}</div></div>
              <button class="btn sm danger" data-ex-rm="${esc(e.id)}">Remove</button>
            </div>
          `).join('')}
        </div>
        <div class="card">
          <div class="card-title">Popular Privacy &amp; Power Add-ons</div>
          ${(ctx.popularAddons || []).map((a) => `
            <div class="list-row">
              <div class="list-row-main"><div class="list-row-title">${esc(a.name)}</div><div class="list-row-sub">${esc(a.desc)}</div></div>
              <div class="row">
                <button class="btn sm" data-ext-open="${esc(a.chromeUrl)}">Chrome Store</button>
                <button class="btn sm ghost" data-ext-open="${esc(a.firefoxUrl)}">AMO</button>
              </div>
            </div>
          `).join('')}
        </div>`
      );
      container.querySelector('#ex-load')?.addEventListener('click', async () => {
        const r = await api.extLoadUnpacked();
        if (r.ok) { toast(`Loaded ${r.name}!`, 'ok'); this.render('extensions', container, ctx, isFullPage); }
        else if (r.error) toast(r.error, 'err');
      });
      container.querySelectorAll('[data-ex-rm]').forEach((b) => b.addEventListener('click', async () => { await api.extRemove(b.dataset.exRm); this.render('extensions', container, ctx, isFullPage); }));
      container.querySelectorAll('[data-ext-open]').forEach((b) => b.addEventListener('click', () => openUrl(b.dataset.extOpen)));
      return;
    }

    if (name === 'settings') {
      const s = ctx.settings;
      const themes = Object.values(ctx.themes || {});
      container.innerHTML = wrap(
        'Customize & Settings (Vivaldi Mode)', '⚙',
        `<button class="btn sm" id="st-check-upd">Check Updates</button>`,
        `<div class="card">
          <div class="card-title">Theme &amp; Accent Color</div>
          <div class="grid-3 mb-12">
            ${themes.map((t) => `
              <button class="theme-swatch ${s.theme === t.id ? 'active' : ''}" data-theme-id="${esc(t.id)}">
                <span class="swatch-dot" style="background:linear-gradient(135deg,${t.accent},${t.accent2})"></span>
                <span><strong>${esc(t.label)}</strong><br/><span class="muted small">${t.isDark ? 'Dark' : 'Light'}</span></span>
              </button>
            `).join('')}
          </div>
          <div class="row">
            <label class="muted small">Custom Accent Color:</label>
            <input type="color" id="st-accent" value="${esc(s.accentColor || '#22D3EE')}" />
            <button class="btn sm ghost" id="st-accent-reset">Reset</button>
            <label class="muted small" style="margin-left:12px">Corner Radius: <span id="st-rad-val">${s.cornerRadius}px</span></label>
            <input type="range" id="st-radius" min="0" max="18" value="${s.cornerRadius}" />
          </div>
        </div>

        <div class="card">
          <div class="card-title">Vivaldi Layout Customization</div>
          <div class="grid-2">
            <div>
              <label class="muted small">Tab Bar Position</label>
              <select class="field mt-8" data-st-sel="tabBarPosition">
                <option value="top" ${s.tabBarPosition === 'top' ? 'selected' : ''}>Top (Classic)</option>
                <option value="bottom" ${s.tabBarPosition === 'bottom' ? 'selected' : ''}>Bottom</option>
                <option value="left" ${s.tabBarPosition === 'left' ? 'selected' : ''}>Left (Vertical Tabs)</option>
                <option value="right" ${s.tabBarPosition === 'right' ? 'selected' : ''}>Right (Vertical Tabs)</option>
              </select>
            </div>
            <div>
              <label class="muted small">Address Bar Position</label>
              <select class="field mt-8" data-st-sel="addressBarPosition">
                <option value="top" ${s.addressBarPosition === 'top' ? 'selected' : ''}>Top</option>
                <option value="bottom" ${s.addressBarPosition === 'bottom' ? 'selected' : ''}>Bottom (Thumb/Wide Reach)</option>
              </select>
            </div>
            <div>
              <label class="muted small">UI Density</label>
              <select class="field mt-8" data-st-sel="uiDensity">
                <option value="compact" ${s.uiDensity === 'compact' ? 'selected' : ''}>Compact (More Web Space)</option>
                <option value="normal" ${s.uiDensity === 'normal' ? 'selected' : ''}>Normal</option>
                <option value="spacious" ${s.uiDensity === 'spacious' ? 'selected' : ''}>Spacious</option>
              </select>
            </div>
            <div>
              <label class="muted small">Side Panel Dock Position</label>
              <select class="field mt-8" data-st-sel="sidePanelPosition">
                <option value="left" ${s.sidePanelPosition === 'left' ? 'selected' : ''}>Left</option>
                <option value="right" ${s.sidePanelPosition === 'right' ? 'selected' : ''}>Right</option>
              </select>
            </div>
            <div>
              <label class="muted small">Default Search Engine</label>
              <select class="field mt-8" data-st-sel="searchEngine">
                ${Object.values(ctx.searchEngines).map((e) => `<option value="${esc(e.id)}" ${s.searchEngine === e.id ? 'selected' : ''}>${esc(e.label)} (prefix "${e.shortcut} ")</option>`).join('')}
              </select>
            </div>
            <div>
              <label class="muted small">Startup Behavior</label>
              <select class="field mt-8" data-st-sel="startupBehavior">
                <option value="restore" ${s.startupBehavior === 'restore' ? 'selected' : ''}>Restore Previous Tabs (Session)</option>
                <option value="home" ${s.startupBehavior === 'home' ? 'selected' : ''}>Open Home / Speed Dial</option>
              </select>
            </div>
          </div>
          <div class="mt-12">
            ${[
              ['showBookmarksBar', 'Show Bookmarks Bar'],
              ['showStatusBar', 'Show Status Bar'],
              ['showSidePanel', 'Show Vivaldi Side Panel Dock'],
              ['mouseGesturesEnabled', 'Enable Right-Drag Mouse Gestures'],
              ['promptSavePasswords', 'Prompt to Save Passwords'],
              ['autoOpenDownloadsBar', 'Show Active Download Bar (with Open Webpage button)'],
              ['clearDataOnExit', 'Auto-Clear Cache, Cookies &amp; History on Exit']
            ].map(([k, label]) => `
              <div class="toggle-row"><span>${label}</span><label class="switch"><input type="checkbox" data-st-chk="${k}" ${s[k] ? 'checked' : ''} /><span class="slider"></span></label></div>
            `).join('')}
          </div>
        </div>

        <div class="card">
          <div class="card-title">Downloads &amp; Performance</div>
          <div class="grid-2">
            <div>
              <label class="muted small">Parallel Download Threads (1–16)</label>
              <input class="field mt-8" type="number" min="1" max="16" id="st-dl-threads" value="${s.downloadThreads}" />
            </div>
            <div>
              <label class="muted small">Auto-Hibernate Inactive Tabs (minutes, 0=off)</label>
              <input class="field mt-8" type="number" min="0" max="240" id="st-hib" value="${s.autoHibernateMinutes}" />
            </div>
          </div>
          <div class="row mt-12">
            <button class="btn sm" id="st-pick-dl">Choose Download Folder</button>
            <button class="btn sm primary" id="st-save-perf">Save Performance</button>
          </div>
        </div>`
      );

      container.querySelectorAll('[data-theme-id]').forEach((b) => b.addEventListener('click', async () => {
        ctx.settings = await api.updateSettings({ theme: b.dataset.themeId, accentColor: '' });
        ctx.applyTheme();
        this.render('settings', container, ctx, isFullPage);
      }));
      container.querySelector('#st-accent')?.addEventListener('input', async (e) => {
        ctx.settings = await api.updateSettings({ accentColor: e.target.value });
        ctx.applyTheme();
      });
      container.querySelector('#st-accent-reset')?.addEventListener('click', async () => {
        ctx.settings = await api.updateSettings({ accentColor: '' });
        ctx.applyTheme();
      });
      container.querySelector('#st-radius')?.addEventListener('input', async (e) => {
        container.querySelector('#st-rad-val').textContent = e.target.value + 'px';
        ctx.settings = await api.updateSettings({ cornerRadius: Number(e.target.value) });
        ctx.applyTheme();
      });
      container.querySelectorAll('[data-st-sel]').forEach((sel) => sel.addEventListener('change', async () => {
        ctx.settings = await api.updateSettings({ [sel.dataset.stSel]: sel.value });
        ctx.applyTheme();
        toast('Layout updated!', 'ok');
      }));
      container.querySelectorAll('[data-st-chk]').forEach((chk) => chk.addEventListener('change', async () => {
        ctx.settings = await api.updateSettings({ [chk.dataset.stChk]: chk.checked });
        ctx.applyTheme();
      }));
      container.querySelector('#st-pick-dl')?.addEventListener('click', async () => {
        const dir = await api.pickFolder();
        if (dir) { ctx.settings = await api.updateSettings({ downloadDir: dir }); toast(`Downloads folder: ${dir}`, 'ok'); }
      });
      container.querySelector('#st-save-perf')?.addEventListener('click', async () => {
        ctx.settings = await api.updateSettings({
          downloadThreads: Math.max(1, Math.min(16, Number(container.querySelector('#st-dl-threads').value) || 8)),
          autoHibernateMinutes: Math.max(0, Number(container.querySelector('#st-hib').value) || 0)
        });
        toast('Performance settings saved!', 'ok');
      });
      container.querySelector('#st-check-upd')?.addEventListener('click', async () => {
        const r = await api.checkUpdates();
        toast(r.ok ? `Current: v${r.current} · Latest release: ${r.latest}` : r.error, r.ok ? 'ok' : 'err');
      });
      return;
    }
  }
};
