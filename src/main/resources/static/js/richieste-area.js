import { formattaDataOra } from './formato-data.js';
import { api } from './area-client.js';
import { renderList, listRow } from './list-view.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { preparaRitorno } from './ritorno-richiesta.js';
import { confermaPresaInCarico } from './conferma.js';
import { el as elemento } from './dom.js';
import { ETICHETTE_STATO, STATI_CODA, STATI_RICHIESTA } from './stati-richiesta.js';
import { messaggioErrore, mostraAttesa, mostraEsito } from './esiti-form.js';

export const etichette = Object.freeze({
    ...ETICHETTE_STATO,
    IN_ATTESA: 'In attesa di risposta', DISPONIBILE: 'Disponibile', NON_DISPONIBILE: 'Non disponibile',
    RITIRATO: 'Contatto ritirato',
    STESSO_COMUNE: 'Stesso comune', COMUNE_LIMITROFO: 'Comune limitrofo',
    CENTRO_PICUS_A_DISTANZA: 'Centro PICUS a distanza',
    OPT: 'OPT', INTERNO_BANCO: 'Operatore interno del Banco', ESTERNO_PAGATO_BANCO: 'Operatore esterno del Banco'
});
export const etichetta = valore => etichette[valore] || valore;

export function linkRichiesta(id, vista) {
    return '/richieste/' + encodeURIComponent(id) + '?da=' + vista;
}

/** Titolo che apre il dettaglio: il suo overlay copre l'intera riga, le altre azioni restano sopra. */
export function titoloApribile(testo, href) {
    const nodo = elemento('a', testo, 'riga-apri');
    nodo.href = href;
    return nodo;
}
export function link(testo, href) {
    const nodo = elemento('a', testo, 'btn btn-secondary btn-sm');
    nodo.href = href;
    return nodo;
}
export function pulsante(testo, azione, esito, conferma) {
    const nodo = elemento('button', testo, 'btn btn-primary btn-sm');
    nodo.type = 'button';
    nodo.addEventListener('click', async () => {
        nodo.disabled = true;
        let annullata = false;
        try {
            if (conferma && !await conferma()) { annullata = true; return; }
            mostraAttesa(esito, 'Operazione in corso');
            await azione();
            if (esito.getAttribute?.('aria-busy') === 'true') mostraEsito(esito, '');
        } catch (causa) {
            mostraEsito(esito, messaggioErrore(causa, { rete: 'Ricarica la pagina per verificare l’esito.' }),
                { errore: true });
        } finally {
            nodo.disabled = false;
            if (annullata) nodo.focus();
        }
    });
    return nodo;
}
export function riga(titolo, dettagli, azioni, filtri = {}) {
    const nodo = elemento('article', null, 'picus-list-row');
    const testo = elemento('div');
    testo.append(elemento('strong', titolo), elemento('p', dettagli, 'picus-meta'));
    const controlli = elemento('div', null, 'picus-actions');
    controlli.append(...azioni);
    nodo.append(testo, controlli);
    return listRow(nodo, { filters: filtri });
}
export async function caricaLista(id, carica, vuoto, filtri = [], opzioni = {}) {
    const box = document.getElementById(id);
    if (!box) return;
    box.setAttribute('aria-busy', 'true');
    const caricamento = elemento('p', null, 'picus-meta');
    caricamento.setAttribute('role', 'status');
    mostraAttesa(caricamento);
    box.prepend(caricamento);
    try {
        renderList(box, await carica(), opzioniLista(id, vuoto, filtri, opzioni));
    } catch (causa) {
        mostraErroreLista(box, causa, () => caricaLista(id, carica, vuoto, filtri, opzioni));
    } finally {
        caricamento.remove();
        box.setAttribute('aria-busy', 'false');
    }
}

export function opzioniLista(id, vuoto, filtri = [], opzioni = {}) {
    const utente = document.body?.dataset?.utente;
    return {
        empty: vuoto, searchLabel: 'Cerca nell’elenco',
        stateKey: utente && ['coda', 'richieste-mie', 'assegnazioni'].includes(id)
            ? 'picus.lista.' + utente + '.' + id : null,
        filters: filtri.map(key => ({ key, label: key === 'stato' ? 'Stato' : 'Area', labels: etichette })),
        ...opzioni
    };
}

export function mostraErroreLista(box, causa, riprova) {
    const messaggio = elemento('p', messaggioErrore(causa, { rete: 'Riprova a caricare l’elenco.' }), 'picus-esito picus-errore');
    messaggio.setAttribute('role', 'alert');
    const retry = elemento('button', 'Riprova', 'btn btn-secondary btn-sm');
    retry.type = 'button';
    retry.addEventListener('click', riprova);
    box.replaceChildren(messaggio, retry);
    if (causa.stato === 401) box.append(link('Accedi di nuovo', '/login'));
}

const elenchiRichieste = new WeakMap();

/**
 * Elenco delle richieste chiesto al server una pagina alla volta: ricerca, stato e ordine valgono su tutta la coda
 * del Banco o su tutte le richieste della OPT. Una nuova chiamata ricarica la pagina mostrata con gli stessi filtri.
 *
 * @param {'banco' | 'opt'} area area dell'account
 * @param {{primaDiMostrare?: (pagina: object, opzioni: {automatica: boolean}) => void, rilancia?: boolean}} [opzioni]
 *     {@code primaDiMostrare} si chiama a ogni pagina mostrata, con le opzioni della lettura, e vale solo alla prima
 *     chiamata, che crea l'elenco; con {@code rilancia} un errore, dopo essere stato mostrato, torna a chi chiama
 */
export async function caricaRichieste(area, { primaDiMostrare = null, rilancia = false } = {}) {
    const banco = area === 'banco';
    const box = document.getElementById(banco ? 'coda' : 'richieste-mie');
    if (!box) return;
    let elenco = elenchiRichieste.get(box);
    if (!elenco) {
        const utente = document.body?.dataset?.utente;
        const leggiInRete = letturaInRete();
        const chiaveStato = utente ? 'picus.lista.' + utente + '.' + box.id : null;
        const ritorno = preparaRitorno(box, chiaveStato);
        elenco = new ElencoPaginato(box, {
            primaDiMostrare(pagina, opzioni) {
                primaDiMostrare?.(pagina, opzioni);
                ritorno?.(pagina.righe);
            },
            leggi: async (parametri, opzioniLettura = {}) => {
                const dati = await leggiInRete((banco ? '/banco/richieste/coda?' : '/api/richieste/mie?') + parametri,
                    opzioniLettura);
                const richieste = banco
                    ? dati.elementi.map(r => ({
                        ...r.richiesta, optRichiedente: r.optRichiedente, comune: r.comune, azioni: r.azioni
                    }))
                    : dati.elementi;
                return { ...dati, righe: richieste.map(r => rigaElenco(r, area)) };
            },
            cercaEtichetta: banco ? 'Cerca misura o OPT' : 'Cerca una richiesta',
            segnaposto: banco ? 'Misura, organizzazione o comune' : 'Misura',
            filtri: [{ chiave: 'stato', etichetta: 'Stato',
                voci: (banco ? STATI_CODA : STATI_RICHIESTA).map(stato => [stato, etichetta(stato)]) }],
            ordine: {
                iniziale: banco ? 'meno-recenti' : 'recenti',
                voci: [['recenti', 'Più recenti'], ['meno-recenti', 'Meno recenti']]
            },
            colonne: banco ? ['Misura', 'OPT richiedente', 'Stato', 'Invio', 'Azioni'] : ['Misura', 'Stato', 'Invio'],
            nomi: ['richiesta', 'richieste'],
            vuoto: banco ? 'La coda è vuota. Le nuove richieste delle OPT compariranno qui.'
                : 'Non hai ancora inviato richieste. Seleziona «Nuova richiesta» per iniziare.',
            chiaveStato
        });
        elenchiRichieste.set(box, elenco);
    }
    return elenco.carica(false, { rilancia });
}

/**
 * Rilettura automatica dell'elenco delle richieste già mostrato (#441), con gli stessi filtri e senza spostare chi
 * legge; prima della prima lettura non fa nulla.
 *
 * @param {'banco' | 'opt'} area area dell'account
 * @param {{automatica?: boolean}} [occasione] quella degli aggiornamenti automatici
 */
export function aggiornaRichieste(area, occasione) {
    const box = document.getElementById(area === 'banco' ? 'coda' : 'richieste-mie');
    return box ? elenchiRichieste.get(box)?.aggiorna(occasione) : undefined;
}

/**
 * Letture dell'elenco in rete. L'elenco annulla la lettura superata subito prima di chiedere la nuova: se la nuova è
 * una lettura manuale dello stesso indirizzo, riusa quella ancora in corso, come fa {@link api} con le GET uguali,
 * invece di annullarla e ripeterla. La richiesta in rete si annulla solo quando nessuna lettura la aspetta più, e lo
 * si decide dopo i microtask già in coda, quando la lettura che subentra ha avuto modo di unirsi. Una lettura
 * automatica va sempre al server (#441) e si annulla con il suo segnale.
 *
 * @returns {(url: string, opzioni?: {automatica?: boolean, signal?: AbortSignal}) => Promise<any>}
 */
function letturaInRete() {
    let inCorso = null;
    function avvia(url) {
        const controllo = new AbortController();
        const lettura = { url, controllo, attese: 0, risposta: api(url, { signal: controllo.signal }) };
        lettura.risposta.catch(() => {}).finally(() => { if (inCorso === lettura) inCorso = null; });
        return lettura;
    }
    function rinuncia(lettura) {
        if (--lettura.attese > 0) return;
        queueMicrotask(() => { if (lettura.attese === 0) lettura.controllo.abort(); });
    }
    return (url, { automatica = false, signal } = {}) => {
        if (automatica || !signal) return api(url, { automatica, signal });
        if (inCorso?.url !== url || inCorso.controllo.signal.aborted) inCorso = avvia(url);
        return attendi(inCorso, signal, rinuncia);
    };
}

/** {@return la risposta della lettura condivisa, o l'annullamento di chi aspetta quando il suo segnale scatta} */
function attendi(lettura, signal, rinuncia) {
    signal.throwIfAborted();
    lettura.attese++;
    return new Promise((risolvi, rifiuta) => {
        const annulla = () => {
            rifiuta(signal.reason);
            rinuncia(lettura);
        };
        signal.addEventListener('abort', annulla, { once: true });
        lettura.risposta.then(risolvi, rifiuta).finally(() => {
            signal.removeEventListener('abort', annulla);
            if (!signal.aborted) lettura.attese--;
        });
    });
}

/** Le azioni della riga sono quelle che il server consente ora al Banco su quella richiesta. */
function rigaElenco(r, area) {
    const azioni = [];
    if (r.azioni?.includes('PRENDI_IN_CARICO')) {
        azioni.push(pulsante('Prendi in carico', async () => {
            await api('/api/richieste/' + r.id + '/presa-in-carico', { method: 'POST' });
            await caricaRichieste(area);
            mostraEsito(document.getElementById('area-esito'), 'Richiesta presa in carico.');
        }, document.getElementById('area-esito'), () => confermaPresaInCarico(r.optRichiedente)));
    }
    return rigaRichiesta(r, azioni, area === 'banco', linkRichiesta(r.id, area === 'banco' ? 'coda' : 'mie'));
}

function rigaRichiesta(r, azioni, banco, href) {
    const nodo = elemento('article', null, 'request-row' + (banco ? '' : ' request-row-own'));
    nodo.dataset.richiestaId = r.id;
    const campo = (label, valore, classe) => {
        const box = elemento('div', null, classe);
        box.append(elemento('span', label, 'request-field-label'), valore);
        return box;
    };
    const misura = elemento('div');
    misura.append(titoloApribile(r.nomeMisura || 'Nome della misura non disponibile', href));
    if (r.comune) misura.append(elemento('span', r.comune, 'picus-meta'));
    nodo.append(campo('Misura', misura, 'request-measure'));
    if (banco) nodo.append(campo('OPT richiedente', elemento('strong', r.optRichiedente || 'OPT non disponibile'), 'request-organization'));
    const stato = elemento('span', r.etichettaStato || etichetta(r.stato), 'badge-stato badge-' + r.stato.toLowerCase());
    nodo.append(campo('Stato', stato, 'request-status'));
    const orario = elemento('time');
    orario.dateTime = r.inviataIl;
    orario.textContent = formattaDataOra(r.inviataIl);
    nodo.append(campo('Data e ora', orario, 'request-date'));
    if (azioni.length || banco) {
        const controlli = elemento('div', null, 'picus-actions request-actions');
        controlli.append(...azioni);
        nodo.append(controlli);
    }
    return listRow(nodo, { filters: { stato: r.stato }, data: r });
}
