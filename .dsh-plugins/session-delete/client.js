/**
 * Client half of the session-delete bundle.
 *
 * Adds "Delete from disk…" to the Session context menu in the sidebar. The
 * bundled archive only hides a Session; this removes its stored history, so the
 * dialog names the exact folder and warns that the action cannot be undone.
 *
 * DSH ships no Session-deletion API, and the browser page cannot write the file
 * system it did not spawn. The plugin therefore resolves and shows the folder
 * that backs the Session (computed from the Session's `cwd` exactly as the JSONL
 * persistence backend groups it), so the removal is one explicit, named action
 * on a known path instead of an unaudited write from the page.
 */
window.__ModuleLoader__.load({
  id: '@local/dsh-session-delete',
  factory(require) {
    const React = require('react');
    const h = React.createElement;

    /** Session persistence root used by the running Desktop profile. */
    const SESSIONS_ROOT = 'C:\\Users\\sobol\\.dsh\\sessions';

    /**
     * Mirror of the JSONL persistence project-directory key: separators
     * collapse to one dash, any character outside `[A-Za-z0-9._-]` becomes
     * `~XXXX` (upper-case UTF-16 code unit), wrapped in `--`, capped at 251.
     */
    function encodeProjectKey(cwd) {
      let readable = '';
      let separatorRun = false;
      for (let i = 0; i < cwd.length; i += 1) {
        const code = cwd.charCodeAt(i);
        const ch = String.fromCharCode(code);
        if (ch === '/' || ch === '\\' || ch === ':') {
          if (!separatorRun) readable += '-';
          separatorRun = true;
        } else if (ch !== '~' && /^[A-Za-z0-9._-]$/.test(ch)) {
          readable += ch;
          separatorRun = false;
        } else {
          readable += `~${code.toString(16).toUpperCase().padStart(4, '0')}`;
          separatorRun = false;
        }
      }
      return `--${(readable.replace(/^-+/, '') || 'root').slice(0, 251)}--`;
    }

    /** The folder that holds one Session, or null when it has no cwd. */
    function sessionFolder(sessionId, cwd) {
      if (typeof cwd !== 'string' || cwd.length === 0) return null;
      return `${SESSIONS_ROOT}\\${encodeProjectKey(cwd)}\\${sessionId}`;
    }

    const styles = {
      overlay: {
        position: 'fixed', inset: 0, background: 'rgba(0,0,0,0.45)',
        display: 'flex', alignItems: 'center', justifyContent: 'center', zIndex: 9999,
      },
      dialog: {
        width: 'min(620px, 92vw)', background: 'var(--dsw-surface, #fff)',
        color: 'var(--dsw-text, #111)', borderRadius: 12, padding: '20px 22px',
        boxShadow: '0 18px 48px rgba(0,0,0,0.28)', font: 'inherit',
      },
      title: { margin: '0 0 8px', fontSize: 16, fontWeight: 600 },
      body: { margin: '0 0 12px', fontSize: 13, lineHeight: 1.5, opacity: 0.85 },
      path: {
        display: 'block', margin: '0 0 14px', padding: '8px 10px', borderRadius: 8,
        background: 'rgba(127,127,127,0.12)', fontSize: 12,
        wordBreak: 'break-all', fontFamily: 'ui-monospace, Consolas, monospace',
        userSelect: 'all',
      },
      row: { display: 'flex', gap: 8, justifyContent: 'flex-end', marginTop: 6 },
      button: {
        padding: '7px 14px', borderRadius: 8, border: '1px solid rgba(127,127,127,0.4)',
        background: 'transparent', color: 'inherit', cursor: 'pointer', fontSize: 13,
      },
      note: { margin: '10px 0 0', fontSize: 12, opacity: 0.75 },
    };

    function DeleteDialog({ target, onClose, t }) {
      const [copied, setCopied] = React.useState(false);
      const path = target.path;

      React.useEffect(() => {
        const onKey = (event) => { if (event.key === 'Escape') onClose(); };
        window.addEventListener('keydown', onKey);
        return () => window.removeEventListener('keydown', onKey);
      }, [onClose]);

      const copy = () => {
        if (!path) return;
        const text = path;
        if (navigator.clipboard && navigator.clipboard.writeText) {
          navigator.clipboard.writeText(text).then(() => setCopied(true), () => setCopied(false));
          return;
        }
        const area = document.createElement('textarea');
        area.value = text;
        area.style.position = 'fixed';
        area.style.opacity = '0';
        document.body.appendChild(area);
        area.select();
        try { document.execCommand('copy'); setCopied(true); } catch { setCopied(false); }
        document.body.removeChild(area);
      };

      return h('div', { style: styles.overlay, onClick: onClose },
        h('div', {
          style: styles.dialog, role: 'dialog', 'aria-modal': 'true',
          'aria-label': t('dialog.title', { title: target.displayTitle || '' }),
          onClick: (event) => event.stopPropagation(),
        },
          h('h2', { style: styles.title }, t('dialog.title', { title: target.displayTitle || '' })),
          h('p', { style: styles.body }, t('dialog.intro')),
          h('code', { style: styles.path }, path ?? t('dialog.noPath')),
          h('p', { style: styles.body }, t('dialog.warning')),
          h('div', { style: styles.row },
            h('button', {
              type: 'button', style: styles.button, onClick: copy, disabled: !path,
            }, copied ? t('dialog.copied') : t('dialog.copy')),
            h('button', { type: 'button', style: styles.button, onClick: onClose }, t('dialog.close'))),
          copied ? h('p', { style: styles.note }, t('dialog.copiedNote')) : null));
    }

    return {
      inject: ['slots', 'contextMenus', 'sessions', 'locale'],
      apply(ctx) {
        const t = ctx.locale.bind('session-delete');

        // One pending dialog request, shared by the menu action and the host.
        let pending = null;
        const listeners = new Set();
        const publish = (value) => {
          pending = value;
          listeners.forEach((listener) => listener());
        };

        function DeleteDialogHost() {
          const [, force] = React.useState(0);
          React.useEffect(() => {
            const rerender = () => force((n) => n + 1);
            listeners.add(rerender);
            return () => { listeners.delete(rerender); };
          }, []);
          if (pending === null) return null;
          return h(DeleteDialog, { target: pending, t, onClose: () => publish(null) });
        }

        ctx.effect(() => ctx.slots.inject('shell.overlay', () => ctx.slots.register({
          name: 'shell.overlay',
          id: 'session-delete-dialog',
        }, DeleteDialogHost)), 'session-delete dialog');

        ctx.effect(() => ctx.contextMenus.register({
          id: 'session-delete.remove',
          target: 'session',
          order: 900,
          observe: () => [ctx.sessions.list, ctx.locale],
          resolve: ({ sessionId, displayTitle }) => {
            const row = ctx.sessions.list.getSnapshot().byId[sessionId];
            const path = sessionFolder(sessionId, row && row.cwd);
            return [{
              id: 'session-delete.remove',
              title: t('menu.delete'),
              disabled: path === null,
              run: () => publish({ sessionId, displayTitle, path }),
            }];
          },
        }), 'session-delete menu');
      },
    };
  },
});
