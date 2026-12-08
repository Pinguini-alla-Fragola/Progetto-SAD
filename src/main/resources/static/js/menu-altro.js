/**
 * Menu «Altre azioni» della testata della pratica: apertura, chiusura, tastiera e «Copia l’identificativo». Le altre
 * voci le collega il modulo della pagina, ascoltando il click sulla voce: una voce con aria-disabled resta nel menu,
 * raggiungibile con la tastiera, ma non chiude il menu e la pagina non la esegue.
 */

const TEMPO_ESITO = 4000;

/**
 * Collega il menu della pagina, se c'è.
 *
 * @param {Document} documento pagina con la testata della pratica
 * @param {{appunti?: {writeText: (testo: string) => Promise<void>}}} [dipendenze] appunti, sostituibili nei test
 * @returns {{apri: (ultima?: boolean) => void, chiudi: (riportaFuoco?: boolean) => void} | null} il menu, o null
 */
export function collegaMenuAltro(documento = document, { appunti = documento.defaultView?.navigator?.clipboard } = {}) {
    const radice = documento.querySelector('[data-menu-altro]');
    if (!radice) return null;
    const pulsante = radice.querySelector('[aria-haspopup="menu"]');
    const elenco = radice.querySelector('[role="menu"]');
    const esito = radice.querySelector('.menu-altro-esito');
    const voci = () => [...elenco.querySelectorAll('[role="menuitem"]')].filter(voce => !voce.hidden);
    let timer = 0;

    function apri(ultima = false) {
        elenco.hidden = false;
        pulsante.setAttribute('aria-expanded', 'true');
        const tutte = voci();
        tutte[ultima ? tutte.length - 1 : 0]?.focus();
    }

    function chiudi(riportaFuoco = false) {
        if (elenco.hidden) return;
        elenco.hidden = true;
        pulsante.setAttribute('aria-expanded', 'false');
        if (riportaFuoco) pulsante.focus();
    }

    function sposta(passo) {
        const tutte = voci();
        const corrente = tutte.indexOf(documento.activeElement);
        tutte[(corrente + passo + tutte.length) % tutte.length]?.focus();
    }

    function mostraEsito(testo) {
        esito.textContent = testo;
        esito.hidden = false;
        documento.defaultView?.clearTimeout(timer);
        timer = documento.defaultView?.setTimeout(() => { esito.hidden = true; }, TEMPO_ESITO) ?? 0;
    }

    pulsante.addEventListener('click', () => (elenco.hidden ? apri() : chiudi(true)));
    pulsante.addEventListener('keydown', evento => {
        if (evento.key !== 'ArrowDown' && evento.key !== 'ArrowUp') return;
        evento.preventDefault();
        apri(evento.key === 'ArrowUp');
    });
    elenco.addEventListener('keydown', evento => {
        const tasti = {
            ArrowDown: () => sposta(1), ArrowUp: () => sposta(-1),
            Home: () => voci()[0]?.focus(), End: () => voci().at(-1)?.focus(),
            Escape: () => chiudi(true), Tab: () => chiudi(false)
        };
        if (!tasti[evento.key]) return;
        if (evento.key !== 'Tab') evento.preventDefault();
        tasti[evento.key]();
    });
    // La voce scelta chiude il menu dopo il proprio gestore: il fuoco torna al pulsante solo se è rimasto nel menu,
    // così non lo si toglie al dialog o al pannello che la voce ha appena aperto.
    elenco.addEventListener('click', evento => {
        const voce = evento.target.closest?.('[role="menuitem"]');
        if (!voce || voce.getAttribute('aria-disabled') === 'true') return;
        chiudi(elenco.contains(documento.activeElement));
    });
    documento.addEventListener('pointerdown', evento => {
        if (!radice.contains(evento.target)) chiudi(false);
    });

    const copia = documento.getElementById('menu-copia-id');
    copia?.addEventListener('click', async () => {
        const identificativo = copia.dataset.copia;
        try {
            await appunti.writeText(identificativo);
            mostraEsito('Identificativo copiato');
        } catch {
            mostraEsito('Copia non riuscita. Identificativo: ' + identificativo);
        }
    });
    return { apri, chiudi };
}
