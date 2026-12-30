'use strict';

const { uid } = require('./store');

function escapeHtml(s) {
  return String(s ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function unescapeHtml(s) {
  return String(s ?? '')
    .replace(/&quot;/g, '"')
    .replace(/&gt;/g, '>')
    .replace(/&lt;/g, '<')
    .replace(/&amp;/g, '&')
    .replace(/&#39;/g, "'");
}

/**
 * Exports Day VBrowser bookmarks into standard Netscape Bookmark HTML format
 * compatible with Chrome, Brave, Firefox, Edge, and Vivaldi.
 */
function exportBookmarksHtml(items) {
  const byParent = new Map();
  for (const item of items) {
    const p = item.parentId || '__ROOT__';
    if (!byParent.has(p)) byParent.set(p, []);
    byParent.get(p).push(item);
  }
  for (const list of byParent.values()) {
    list.sort((a, b) => (a.order || 0) - (b.order || 0));
  }

  function renderFolder(parentId, indent) {
    const children = byParent.get(parentId) || [];
    const lines = [];
    for (const item of children) {
      const addDate = Math.floor((item.createdAt || Date.now()) / 1000);
      if (item.type === 'folder') {
        const barAttr = item.id === 'bm-folder-bar' ? ' PERSONAL_TOOLBAR_FOLDER="true"' : '';
        lines.push(`${indent}<DT><H3 ADD_DATE="${addDate}"${barAttr}>${escapeHtml(item.title)}</H3>`);
        lines.push(`${indent}<DL><p>`);
        lines.push(...renderFolder(item.id, `${indent}    `));
        lines.push(`${indent}</DL><p>`);
      } else {
        lines.push(`${indent}<DT><A HREF="${escapeHtml(item.url)}" ADD_DATE="${addDate}">${escapeHtml(item.title || item.url)}</A>`);
      }
    }
    return lines;
  }

  return [
    '<!DOCTYPE NETSCAPE-Bookmark-file-1>',
    '<!-- Exported by Day VBrowser Desktop -->',
    '<META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">',
    '<TITLE>Bookmarks</TITLE>',
    '<H1>Bookmarks</H1>',
    '<DL><p>',
    ...renderFolder('__ROOT__', '    '),
    '</DL><p>'
  ].join('\n');
}

/**
 * Parses Netscape Bookmark HTML exported from Chrome, Brave, Edge, Firefox, or Vivaldi.
 */
function importBookmarksHtml(html, existingItems = []) {
  const lines = String(html || '').split(/\r?\n/);
  const stack = ['bm-folder-bar'];
  const existingUrls = new Set(existingItems.filter((i) => i.type === 'bookmark').map((i) => (i.url || '').toLowerCase()));
  const imported = [];
  let pendingFolderName = null;
  let skipped = 0;

  for (const rawLine of lines) {
    const line = rawLine.trim();
    const h3 = line.match(/<H3[^>]*>(.*?)<\/H3>/i);
    if (h3) {
      const title = unescapeHtml(h3[1]).trim() || 'Imported Folder';
      if (/^(bookmarks bar|bookmarks toolbar|favorites bar|bookmarks)$/i.test(title)) {
        pendingFolderName = '__USE_BAR__';
      } else {
        pendingFolderName = title;
      }
      continue;
    }

    if (/<DL>/i.test(line)) {
      if (pendingFolderName === '__USE_BAR__') {
        stack.push('bm-folder-bar');
      } else if (pendingFolderName) {
        const folder = {
          id: uid('bmf'),
          type: 'folder',
          title: pendingFolderName,
          parentId: stack[stack.length - 1],
          tags: ['imported'],
          order: imported.length,
          createdAt: Date.now(),
          updatedAt: Date.now()
        };
        imported.push(folder);
        stack.push(folder.id);
      }
      pendingFolderName = null;
      continue;
    }

    if (/<\/DL>/i.test(line)) {
      if (stack.length > 1) stack.pop();
      continue;
    }

    const a = line.match(/<A[^>]*HREF="([^"]+)"[^>]*>(.*?)<\/A>/i);
    if (a) {
      const url = unescapeHtml(a[1]).trim();
      const title = unescapeHtml(a[2]).trim() || url;
      if (!/^https?:\/\//i.test(url)) { skipped++; continue; }
      if (existingUrls.has(url.toLowerCase())) { skipped++; continue; }
      existingUrls.add(url.toLowerCase());
      imported.push({
        id: uid('bm'),
        type: 'bookmark',
        title: title.slice(0, 200),
        url,
        parentId: stack[stack.length - 1],
        tags: ['imported'],
        order: imported.length,
        createdAt: Date.now(),
        updatedAt: Date.now()
      });
    }
  }

  return { imported, skipped };
}

function findDuplicateBookmarks(items) {
  const seen = new Map();
  const dupes = [];
  for (const item of items) {
    if (item.type !== 'bookmark' || !item.url) continue;
    const key = item.url.trim().toLowerCase().replace(/\/+$/, '');
    if (seen.has(key)) {
      dupes.push({ original: seen.get(key), duplicate: item });
    } else {
      seen.set(key, item);
    }
  }
  return dupes;
}

module.exports = {
  exportBookmarksHtml,
  importBookmarksHtml,
  findDuplicateBookmarks
};
