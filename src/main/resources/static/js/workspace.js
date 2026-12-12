import { CHIAVE_MENU, SCHERMO_STRETTO } from './navigazione.js';
import { EVENTI, pubblica } from './eventi-area.js';
import { collegaGestoIndietro } from './gesto-indietro.js';
import { chiudiPassandoAllaBarra, collegaGestoMenu } from './gesto-menu.js';

/** Menu laterale e schede delle viste; il titolo della sezione lo aggiorna la navigazione. */
export function setupWorkspace() {
    const toggle = document.getElementById('sidebar-toggle');
    const sidebar = document.getElementById('workspace-sidebar');
    const backdrop = document.querySelector('.sidebar-backdrop');
    const narrow = window.matchMedia(SCHERMO_STRETTO);
    let desktopOpen = true;
    try { desktopOpen = localStorage.getItem(CHIAVE_MENU) !== 'closed'; } catch { /* Storage may be disabled. */ }

    function setSidebar(open, restoreFocus = false) {
        if (!toggle || !sidebar) return;
        if (!open && (restoreFocus || sidebar.contains(document.activeElement))) toggle.focus();
        sidebar.hidden = !open;
        document.body.classList.toggle('sidebar-open', open);
        toggle.setAttribute('aria-expanded', String(open));
        toggle.setAttribute('aria-label', open ? 'Chiudi menu di navigazione' : 'Apri menu di navigazione');
        backdrop.hidden = !(open && narrow.matches);
    }

    toggle?.addEventListener('click', () => {
        const open = toggle.getAttribute('aria-expanded') !== 'true';
        if (!narrow.matches) {
            desktopOpen = open;
            try { localStorage.setItem(CHIAVE_MENU, open ? 'open' : 'closed'); } catch { /* Optional preference. */ }
        }
        setSidebar(open);
        if (open && narrow.matches) sidebar.querySelector('[aria-current]')?.focus();
    });
    backdrop?.addEventListener('click', () => setSidebar(false, true));
    collegaGestoMenu(() => {
        if (toggle?.getAttribute('aria-expanded') === 'false') toggle.click();
    });
    collegaGestoIndietro();
    document.addEventListener('keydown', event => {
        if (!narrow.matches || toggle?.getAttribute('aria-expanded') !== 'true') return;
        if (event.key === 'Escape') {
            event.preventDefault();
            setSidebar(false, true);
        } else if (event.key === 'Tab') {
            const links = [...sidebar.querySelectorAll('a')];
            const controls = [toggle, ...links];
            const index = controls.indexOf(document.activeElement);
            const next = index < 0 ? (event.shiftKey ? controls.length - 1 : 0)
                : (index + (event.shiftKey ? -1 : 1) + controls.length) % controls.length;
            event.preventDefault();
            controls[next].focus();
        }
    });
    narrow.addEventListener('change', () => setSidebar(!narrow.matches && desktopOpen));
    chiudiPassandoAllaBarra(() => setSidebar(false));
    setSidebar(!narrow.matches && desktopOpen);

    for (const group of document.querySelectorAll('[data-tabs]')) {
        const tabs = [...group.querySelectorAll(':scope > [role=tablist] > [role=tab]')];
        if (!tabs.length) continue;
        function activate(tab, focus = false, remember = false) {
            for (const item of tabs) {
                const selected = item === tab;
                item.setAttribute('aria-selected', String(selected));
                item.tabIndex = selected ? 0 : -1;
                document.getElementById(item.getAttribute('aria-controls')).hidden = !selected;
            }
            pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello: document.getElementById(tab.getAttribute('aria-controls')) });
            if (focus) tab.focus();
            if (remember && tab.dataset.vista) {
                const url = new URL(location.href);
                url.searchParams.set('vista', tab.dataset.vista);
                history.replaceState(history.state, '', url);
            }
        }
        for (const [index, tab] of tabs.entries()) {
            tab.addEventListener('click', () => activate(tab, false, true));
            tab.addEventListener('keydown', event => {
                let next;
                if (event.key === 'ArrowRight') next = tabs[(index + 1) % tabs.length];
                if (event.key === 'ArrowLeft') next = tabs[(index - 1 + tabs.length) % tabs.length];
                if (event.key === 'Home') next = tabs[0];
                if (event.key === 'End') next = tabs.at(-1);
                if (next) { event.preventDefault(); activate(next, true, true); }
            });
        }
        function restore() {
            const view = new URLSearchParams(location.search).get('vista');
            activate(tabs.find(tab => tab.dataset.vista === view) ?? tabs[0]);
        }
        if (tabs.some(tab => tab.dataset.vista)) {
            window.addEventListener('popstate', restore);
            restore();
        } else {
            activate(tabs[0]);
        }
    }

    for (const link of sidebar?.querySelectorAll('a') || []) {
        link.addEventListener('click', event => {
            if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
            if (narrow.matches) setSidebar(false);
        });
    }
}
