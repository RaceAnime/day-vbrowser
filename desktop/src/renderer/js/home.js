'use strict';

window.DayHome = {
  render(container, state, helpers) {
    const { esc, navigate, openInternal, settings, bookmarks, vpnStatus, shieldStatus, syncStatus, assets } = helpers;
    const now = new Date();
    const timeStr = now.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
    const dateStr = now.toLocaleDateString([], { weekday: 'long', month: 'long', day: 'numeric' });
    const dialItems = (bookmarks || []).filter((b) => b.type === 'bookmark').slice(0, 12);
    const vpnText = vpnStatus?.connected
      ? `Connected · ${vpnStatus.protocol.toUpperCase()}`
      : (vpnStatus?.proxyEnabled ? `Proxy · ${(vpnStatus.proxyType || 'SOCKS5').toUpperCase()}` : 'Disconnected');

    container.innerHTML = `
      <div class="home-hero">
        ${settings.homeShowAvatar !== false ? `
          <div class="avatar-ring">
            <img src="${esc(assets.avatar || assets.icon || '')}" alt="Day VBrowser" />
          </div>
        ` : ''}
        ${settings.homeShowClock !== false ? `
          <div style="text-align:center">
            <div class="home-clock">${esc(timeStr)}</div>
            <div class="home-subtitle">${esc(dateStr)} · Day VBrowser Desktop</div>
          </div>
        ` : `<div class="home-subtitle">Day VBrowser Desktop · Sovereign, Private &amp; Customizable</div>`}

        <form id="home-search-form" class="home-search-wrap">
          <span>🔍</span>
          <input id="home-search-input" type="text" placeholder="Search securely with ${esc(settings.searchEngine || 'duckduckgo')} or enter URL…" autocomplete="off" />
          <button type="submit" class="btn primary sm">Go</button>
        </form>

        <div class="home-cards">
          ${settings.homeShowVpnCard !== false ? `
            <div class="stat-card" id="home-card-vpn">
              <div class="row-between">
                <span class="muted small">DAY VPN HUB</span>
                <span class="badge ${vpnStatus?.connected || vpnStatus?.proxyEnabled ? 'ok' : ''}">${vpnStatus?.connected || vpnStatus?.proxyEnabled ? 'ACTIVE' : 'READY'}</span>
              </div>
              <div class="stat-val" style="font-size:17px">${esc(vpnText)}</div>
              <div class="muted small mt-8">${esc(vpnStatus?.serverLabel || 'WireGuard · OpenVPN · VPNGate · Proxy')}</div>
            </div>
          ` : ''}
          ${settings.homeShowShieldStats !== false ? `
            <div class="stat-card" id="home-card-shield">
              <div class="row-between">
                <span class="muted small">DAY SHIELD &amp; SAFETY</span>
                <span class="badge ok">ON</span>
              </div>
              <div class="stat-val">${Number(shieldStatus?.totalBlocked || 0).toLocaleString()}</div>
              <div class="muted small mt-8">Ads, trackers &amp; malware blocked · ${Number(shieldStatus?.threatFeed?.count || 0).toLocaleString()} threat domains</div>
            </div>
          ` : ''}
          <div class="stat-card" id="home-card-sync">
            <div class="row-between">
              <span class="muted small">SYNC &amp; PASSWORDS</span>
              <span class="badge ${syncStatus?.hasPasskey ? 'ok' : ''}">${syncStatus?.hasPasskey ? 'E2EE READY' : 'LOCAL'}</span>
            </div>
            <div class="stat-val" style="font-size:17px">${esc(syncStatus?.lastStatus || 'Idle')}</div>
            <div class="muted small mt-8">Passkey E2EE · LAN QR · GitHub · WebDAV</div>
          </div>
        </div>

        <div style="width:100%">
          <div class="row-between mb-8">
            <span class="muted small" style="font-weight:700;letter-spacing:0.6px">SPEED DIAL &amp; QUICK BOOKMARKS</span>
            <div class="row">
              <button class="btn sm ghost" id="home-open-bm">Manage Bookmarks</button>
              <button class="btn sm ghost" id="home-open-pw">Passwords</button>
              <button class="btn sm ghost" id="home-open-tools">Power Tools</button>
              <button class="btn sm ghost" id="home-open-settings">Customize UI</button>
            </div>
          </div>
          <div class="speed-dial-grid">
            ${dialItems.map((b) => {
              let letter = '★';
              let host = b.url;
              try { const u = new URL(b.url); host = u.hostname.replace(/^www\./, ''); letter = host[0].toUpperCase(); } catch (_) {}
              return `
                <div class="dial-tile" data-url="${esc(b.url)}" title="${esc(b.title + ' — ' + b.url)}">
                  <div class="dial-icon">${esc(letter)}</div>
                  <div class="dial-title">${esc(b.title)}</div>
                  <div class="muted small" style="max-width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap">${esc(host)}</div>
                </div>
              `;
            }).join('')}
          </div>
        </div>
      </div>
    `;

    container.querySelector('#home-search-form')?.addEventListener('submit', (e) => {
      e.preventDefault();
      const val = container.querySelector('#home-search-input').value.trim();
      if (val) navigate(val);
    });
    container.querySelector('#home-card-vpn')?.addEventListener('click', () => openInternal('day://vpn'));
    container.querySelector('#home-card-shield')?.addEventListener('click', () => openInternal('day://shield'));
    container.querySelector('#home-card-sync')?.addEventListener('click', () => openInternal('day://sync'));
    container.querySelector('#home-open-bm')?.addEventListener('click', () => openInternal('day://bookmarks'));
    container.querySelector('#home-open-pw')?.addEventListener('click', () => openInternal('day://passwords'));
    container.querySelector('#home-open-tools')?.addEventListener('click', () => openInternal('day://powertools'));
    container.querySelector('#home-open-settings')?.addEventListener('click', () => openInternal('day://settings'));
    container.querySelectorAll('.dial-tile').forEach((tile) => {
      tile.addEventListener('click', () => navigate(tile.dataset.url));
    });
  }
};
