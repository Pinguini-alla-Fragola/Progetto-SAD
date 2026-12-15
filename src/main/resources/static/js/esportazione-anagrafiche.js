/**
 * «Esporta anagrafica» nella testata di Account: il pulsante apre due voci, OPT e Operatori, e la voce scelta scarica
 * il CSV dal server. Il download lo mostra il browser: qui resta solo un avviso se non parte.
 */

/** Rotta, nome atteso del file e messaggio di errore di ciascuna anagrafica. */
const ANAGRAFICHE = {
    opt: {
        rotta: '/api/opt/anagrafica.csv', nome: /^PICUS_OPT_\d{4}-\d{2}-\d{2}\.csv$/,
        errore: 'Esportazione delle OPT non riuscita. Riprova tra poco.'
    },
    operatori: {
        rotta: '/api/operatori/anagrafica.csv', nome: /^PICUS_operatori_\d{4}-\d{2}-\d{2}\.csv$/,
        errore: 'Esportazione degli operatori non riuscita. Riprova tra poco.'
    }
};
const IN_PREPARAZIONE = 'Preparazione del file…';

/**
 * {@return il nome del file se la risposta è il CSV datato dal server, mai una pagina di login o un errore JSON}
 *
 * @param {Response} risposta risposta del server
 * @param {RegExp} nomeAtteso forma del nome del file
 */
function nomeAllegato(risposta, nomeAtteso) {
    const tipo = risposta.headers.get('Content-Type')?.split(';')[0].trim().toLowerCase();
    const allegato = risposta.headers.get('Content-Disposition') ?? '';
    const nome = /^attachment;\s*filename="([^"]+)"$/i.exec(allegato)?.[1];
    const valida = risposta.status === 200 && !risposta.redirected && tipo === 'text/csv' && nomeAtteso.test(nome ?? '');
    return valida ? nome : null;
}

/** Scarica il CSV di un'anagrafica e lo salva con il nome del server. */
async function scarica({ rotta, nome: nomeAtteso }) {
    const risposta = await fetch(rotta, { headers: { Accept: 'text/csv' }, cache: 'no-store', signal: AbortSignal.timeout(30_000) });
    const nome = nomeAllegato(risposta, nomeAtteso);
    if (!nome) throw new Error('Anagrafica non disponibile.');
    const csv = await risposta.blob();
    if (!csv.size) throw new Error('File CSV vuoto.');
    const link = document.createElement('a');
    link.download = nome;
    const url = URL.createObjectURL(csv);
    try {
        link.href = url;
        link.click();
    } finally {
        // Il browser deve aver iniziato il download prima che si rilasci l'URL temporaneo.
        setTimeout(() => URL.revokeObjectURL(url), 1000);
    }
}

/** Apertura e chiusura del menu: clic sul pulsante, Esc, clic fuori, frecce tra le voci. */
class MenuEsportazione {
    constructor(radice, pulsante, elenco) {
        Object.assign(this, { radice, pulsante, elenco });
        this.voci = [...elenco.querySelectorAll('[data-anagrafica]')];
    }

    get aperto() {
        return !this.elenco.hidden;
    }

    apri() {
        this.elenco.hidden = false;
        this.pulsante.setAttribute('aria-expanded', 'true');
        this.voci[0]?.focus();
    }

    chiudi(riportaFuoco = false) {
        if (!this.aperto) return;
        this.elenco.hidden = true;
        this.pulsante.setAttribute('aria-expanded', 'false');
        if (riportaFuoco) this.pulsante.focus();
    }

    sposta(passo) {
        const corrente = this.voci.indexOf(document.activeElement);
        this.voci[(corrente + passo + this.voci.length) % this.voci.length]?.focus();
    }

    collega() {
        this.pulsante.addEventListener('click', () => (this.aperto ? this.chiudi(true) : this.apri()));
        this.radice.addEventListener('keydown', evento => {
            const tasti = { Escape: () => this.chiudi(true), ArrowDown: () => this.sposta(1), ArrowUp: () => this.sposta(-1) };
            if (!this.aperto || !tasti[evento.key]) return;
            evento.preventDefault();
            tasti[evento.key]();
        });
        document.addEventListener('pointerdown', evento => {
            if (!this.radice.contains(evento.target)) this.chiudi();
        });
        this.radice.addEventListener('focusout', evento => {
            if (evento.relatedTarget && !this.radice.contains(evento.relatedTarget)) this.chiudi();
        });
    }
}

/** Collega il menu, se la pagina lo contiene: il download riguarda l'intera anagrafica, non la pagina della lista. */
export function collegaEsportazioneAnagrafiche() {
    const radice = document.querySelector('[data-esporta-anagrafiche]');
    if (!radice) return;
    const pulsante = radice.querySelector('.esporta-pulsante');
    const testo = pulsante.querySelector('[data-testo]');
    const etichetta = testo.textContent;
    const avviso = document.getElementById('esporta-errore');
    const menu = new MenuEsportazione(radice, pulsante, radice.querySelector('.esporta-voci'));
    menu.collega();
    pulsante.disabled = false;

    const occupa = inCorso => {
        if (inCorso) pulsante.setAttribute('aria-busy', 'true');
        else pulsante.removeAttribute('aria-busy');
        testo.textContent = inCorso ? IN_PREPARAZIONE : etichetta;
    };
    for (const voce of menu.voci) {
        voce.addEventListener('click', async () => {
            if (pulsante.hasAttribute('aria-busy')) return;
            const anagrafica = ANAGRAFICHE[voce.dataset.anagrafica];
            menu.chiudi(true);
            avviso.hidden = true;
            occupa(true);
            try {
                await scarica(anagrafica);
            } catch {
                avviso.querySelector('span').textContent = anagrafica.errore;
                avviso.hidden = false;
            } finally {
                occupa(false);
            }
        });
    }
}
