import { formattaDataOra } from './formato-data.js';
import { api } from './area-client.js';
import { renderList, listRow } from './list-view.js';
import { confermaPresaInCarico } from './conferma.js';
import { el as elemento } from './dom.js';

export const etichette = Object.freeze({
    CREATA: 'Creata', PRESA_IN_CARICO: 'Presa in carico', IN_PROGRAMMAZIONE: 'In programmazione',
    CONFERMATA: 'Confermata', RIFIUTATA: 'Rifiutata', ANNULLATA: 'Annullata',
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

export { el as elemento } from './dom.js';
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
            esito.textContent = 'Operazione in corso…';
            esito.classList.remove('picus-errore');
            await azione();
        } catch (causa) {
            esito.textContent = causa.stato ? causa.message : 'Connessione interrotta. Aggiorna la vista per verificare l’esito.';
            esito.classList.add('picus-errore');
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
    const caricamento = elemento('p', 'Caricamento in corso…', 'picus-meta');
    caricamento.setAttribute('role', 'status');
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
        stateKey: utente && ['coda', 'richieste-mie', 'assegnazioni', 'avvisi-annullamento'].includes(id)
            ? 'picus.lista.' + utente + '.' + id : null,
        filters: filtri.map(key => ({ key, label: key === 'stato' ? 'Stato' : 'Area', labels: etichette })),
        ...opzioni
    };
}

export function mostraErroreLista(box, causa, riprova) {
    const messaggio = elemento('p', causa.stato ? causa.message : 'Connessione interrotta. Riprova a caricare l’elenco.', 'picus-errore');
    messaggio.setAttribute('role', 'alert');
    const retry = elemento('button', 'Riprova', 'btn btn-secondary btn-sm');
    retry.type = 'button';
    retry.addEventListener('click', riprova);
    box.replaceChildren(messaggio, retry);
    if (causa.stato === 401) box.append(link('Accedi di nuovo', '/login'));
}

export async function caricaRichieste(area) {
    const id = area === 'banco' ? 'coda' : 'richieste-mie';
    return caricaLista(id, async () => {
        const dati = await api(area === 'banco' ? '/banco/richieste/coda' : '/api/richieste/mie');
        const richieste = area === 'banco' ? dati.map(r => ({ ...r.richiesta, optRichiedente: r.optRichiedente, comune: r.comune })) : dati;
        return richieste.map(r => {
            const azioni = [];
            if (area === 'banco') {
                if (r.stato === 'CREATA') azioni.unshift(pulsante('Prendi in carico', async () => {
                    await api('/api/richieste/' + r.id + '/presa-in-carico', { method: 'POST' });
                    await caricaRichieste(area);
                    document.getElementById('area-esito').textContent = 'Richiesta presa in carico.';
                }, document.getElementById('area-esito'), () => confermaPresaInCarico(r.nomeMisura, r.optRichiedente)));
            }
            return rigaRichiesta(r, azioni, area === 'banco', linkRichiesta(r.id, area === 'banco' ? 'coda' : 'mie'));
        });
    }, area === 'banco' ? 'La coda è vuota. Le nuove richieste delle OPT compariranno qui.'
        : 'Non hai ancora inviato richieste. Seleziona «Nuova richiesta» per iniziare.', ['stato'], {
            searchLabel: area === 'banco' ? 'Cerca misura o OPT' : 'Cerca una richiesta',
            placeholder: area === 'banco' ? 'Misura, organizzazione o comune' : 'Misura o stato',
            columns: area === 'banco' ? ['Misura', 'OPT richiedente', 'Stato', 'Invio', 'Azioni'] : ['Misura', 'Stato', 'Invio'],
            sort: {
                initial: area === 'banco' ? 'meno-recenti' : 'recenti',
                options: [{ value: 'meno-recenti', label: 'Ordine di arrivo' }, { value: 'recenti', label: 'Più recenti' }],
                compare: (a, b, ordine) => (new Date(a.inviataIl) - new Date(b.inviataIl)) * (ordine === 'recenti' ? -1 : 1)
            }
        });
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
    const stato = elemento('span', etichetta(r.stato), 'badge-stato badge-' + r.stato.toLowerCase());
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
