import { api } from './area-client.js';
import { el } from './dom.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { ascolta, EVENTI } from './eventi-area.js';
import { formattaDataOra } from './formato-data.js';
import { listRow } from './list-view.js';
import { etichetta, linkRichiesta, titoloApribile } from './richieste-area.js';

const ESITI = ['CONFERMATA', 'RIFIUTATA', 'ANNULLATA'];

function campo(nome, valore, classe) {
    const box = el('div', null, classe);
    box.append(el('span', nome, 'request-field-label'), valore);
    return box;
}

/** Badge dell'esito; un annullamento arrivato dopo la conferma lo dice accanto, senza un colore in più. */
function esito(voce) {
    const stato = voce.richiesta.stato;
    const box = el('div');
    box.append(el('span', etichetta(stato), 'badge-stato badge-' + stato.toLowerCase()));
    if (stato === 'ANNULLATA' && voce.statoPrimaAnnullamento === 'CONFERMATA') {
        box.append(el('span', 'Dopo la conferma', 'picus-meta'));
    }
    return box;
}

function dataEsito(istante) {
    if (!istante) return el('span', 'Data non registrata', 'picus-meta');
    const orario = el('time', formattaDataOra(istante));
    orario.dateTime = istante;
    return orario;
}

/**
 * Riga dell'archivio: misura (apre il dettaglio e il ritorno riporta all'archivio con gli stessi filtri), OPT
 * richiedente, esito e data dell'esito. Nessun dato delle persone assistite.
 */
export function rigaArchivio(voce) {
    const { richiesta } = voce;
    const nodo = el('article', null, 'request-row request-row-archive');
    nodo.dataset.richiestaId = richiesta.id;
    const misura = el('div');
    misura.append(titoloApribile(richiesta.nomeMisura || 'Nome della misura non disponibile',
        linkRichiesta(richiesta.id, 'archivio')));
    if (voce.comune) misura.append(el('span', voce.comune, 'picus-meta'));
    nodo.append(
        campo('Misura', misura, 'request-measure'),
        campo('OPT richiedente', el('strong', voce.optRichiedente || 'OPT non disponibile'), 'request-organization'),
        campo('Esito', esito(voce), 'request-status'),
        campo('Data dell’esito', dataEsito(voce.esitoIl), 'request-date'));
    return listRow(nodo, { filters: { esito: richiesta.stato }, data: voce });
}

export async function leggiArchivio(parametri, leggi = api) {
    const dati = await leggi('/api/richieste/archivio?' + parametri);
    return { ...dati, righe: dati.elementi.map(rigaArchivio) };
}

/**
 * Collega la scheda «Archivio» del Banco: la prima lettura parte quando la scheda diventa visibile, le successive
 * con il pulsante di aggiornamento. Ricerca, esito, periodo, ordine e pagina restano nella sessione, così il ritorno
 * dal dettaglio ritrova la stessa vista.
 *
 * @param {{documento?: Document, leggi?: (url: string) => Promise<any>}} [opzioni] documento e lettura delle pagine
 * @returns {Promise<void> | undefined} la prima lettura, se la scheda è già visibile
 */
export function initArchivioEsiti({ documento = document, leggi = api } = {}) {
    const box = documento.getElementById('archivio-esiti');
    const pannello = documento.getElementById('richieste-view-archivio');
    const sezione = documento.getElementById('richieste');
    if (!box || !pannello) return undefined;
    const utente = documento.body?.dataset?.utente;
    const elenco = new ElencoPaginato(box, {
        leggi: parametri => leggiArchivio(parametri, leggi),
        cercaEtichetta: 'Cerca misura o organizzazione',
        segnaposto: 'Misura o organizzazione',
        filtri: [{ chiave: 'esito', etichetta: 'Esito', voci: ESITI.map(stato => [stato.toLowerCase(), etichetta(stato)]) }],
        ordine: { iniziale: 'recenti', voci: [['recenti', 'Più recenti'], ['meno-recenti', 'Meno recenti']] },
        periodo: true,
        colonne: ['Misura', 'OPT richiedente', 'Esito', 'Data dell’esito'],
        nomi: ['esito', 'esiti'],
        vuoto: 'Nessuna richiesta ha ancora un esito. Le richieste confermate, rifiutate o annullate compariranno qui.',
        chiaveStato: utente ? 'picus.lista.' + utente + '.archivio-esiti' : null
    });
    let letto = false;
    const caricaSeVisibile = () => {
        if (letto || pannello.hidden || sezione?.hidden) return undefined;
        letto = true;
        return elenco.carica();
    };
    const aggiorna = documento.getElementById('archivio-aggiorna');
    aggiorna?.addEventListener('click', async () => {
        aggiorna.disabled = true;
        letto = true;
        try { await elenco.carica(); }
        finally { aggiorna.disabled = false; }
    });
    for (const nome of [EVENTI.SEZIONE_MOSTRATA, EVENTI.SCHEDA_MOSTRATA]) ascolta(nome, caricaSeVisibile, { documento });
    return caricaSeVisibile();
}
