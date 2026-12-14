import { collegaBarraSchede } from './barra-schede.js';
import { collegaGestoIndietro } from './gesto-indietro.js';
import { chiudiPassandoAllaBarra, collegaGestoMenu } from './gesto-menu.js';

/** Menu delle pagine fuori dalla dashboard. Il dialog nativo gestisce tastiera, Escape e ritorno del focus. */
export function collegaMenuLaterale() {
    collegaBarraSchede();
    collegaGestoIndietro();
    const apri = document.getElementById('menu-apri');
    const menu = document.getElementById('menu-laterale');
    if (!apri || !menu) return;

    apri.addEventListener('click', () => menu.showModal());
    collegaGestoMenu(() => {
        if (!menu.open) menu.showModal();
    });
    chiudiPassandoAllaBarra(() => menu.close());
    menu.querySelector('[data-chiudi]').addEventListener('click', () => menu.close());
    menu.addEventListener('click', evento => {
        // Un clic sullo sfondo arriva al dialog, quello su una voce no.
        if (evento.target === menu) menu.close();
    });
    // Tornando indietro con il browser la pagina può riapparire com’era: il menu deve essere chiuso.
    window.addEventListener('pagehide', () => menu.close());
}
