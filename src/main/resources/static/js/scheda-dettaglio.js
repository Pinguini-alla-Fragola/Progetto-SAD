import { api } from './area-client.js';
import { formattaDataOra } from './formato-data.js';
import { interruttoreDettaglio } from './riga-espandibile.js';
import { el } from './dom.js';

/**
 * Nel dettaglio di sola lettura i numeri vanno mostrati con le cifre emesse dal server:
 * JSON.parse converte i token numerici in Number IEEE-754 a 64 bit prima di restituire l'oggetto,
 * arrotondando gli interi Long oltre Number.MAX_SAFE_INTEGER (es. 9223372036854775807).
 * L'espressione regolare riconosce per prime le stringhe JSON (così da non alterare eventuali cifre
 * dentro i valori testuali) e quota i soli token numerici prima del parsing.
 */
function decodificaDettaglio(testo) {
    const tokenNumericiOStringhe = /"(?:[^"\\]|\\[\s\S])*"|-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?/g;
    return JSON.parse(testo.replace(tokenNumericiOStringhe, token =>
        token.startsWith('"') ? token : '"' + token + '"'
    ));
}

/** Le voci arrivano come chiavi (PERSONE_RAGGIUNTE): in tabella si leggono come testo (Persone raggiunte). */
function etichettaVoce(voce) {
    if (!/^[A-Z0-9_]+$/.test(voce)) return voce;
    const testo = voce.toLowerCase().replaceAll('_', ' ');
    return testo.charAt(0).toUpperCase() + testo.slice(1);
}

/**
 * Versione in vigore di una scheda già rettificata; {@code null} per il primo invio. Il numero può arrivare come
 * testo: il dettaglio conserva le cifre emesse dal server.
 */
export function descriviVersione(versione) {
    const numero = Number(versione?.numero);
    if (!Number.isInteger(numero) || numero < 2) return null;
    return `Rettificata il ${formattaDataOra(versione.rettificataIl)} · versione ${numero}`;
}

/** Tabella a due colonne (voce, valore) con le intestazioni indicate. */
export function tabellaConteggi(intestazioni, righe) {
    const wrap = el('div', null, 'report-table-wrap');
    const table = el('table', null, 'report-table');
    const thead = el('thead');
    const trHead = el('tr');
    for (const titolo of intestazioni) {
        const th = el('th', titolo);
        th.scope = 'col';
        trHead.append(th);
    }
    thead.append(trHead);
    const tbody = el('tbody');
    for (const [voce, valore] of righe) {
        const tr = el('tr');
        tr.append(el('td', etichettaVoce(voce)), el('td', String(valore)));
        tbody.append(tr);
    }
    table.append(thead, tbody);
    wrap.append(table);
    return wrap;
}

/**
 * Mostra anagrafica e conteggi in vigore di una scheda, con la data dell'ultima rettifica se c'è. Con {@code azioni}
 * aggiunge in coda gli elementi che restituisce per la scheda, come il riquadro della rettifica (#416).
 */
function renderDettaglioScheda(contenitore, scheda, { azioni = null } = {}) {
    contenitore.replaceChildren();
    const dati = scheda?.dati || {};
    const versione = descriviVersione(scheda?.versione);
    if (versione) contenitore.append(el('p', versione, 'picus-meta'));
    const anagrafica = el('dl', null, 'picus-dati');
    const campi = [
        ['Nome', dati.nome],
        ['Cognome', dati.cognome],
        ['Codice fiscale', dati.codiceFiscale],
        ['Luogo di nascita', dati.luogoNascita],
        ['Data di nascita', dati.dataNascita],
        ['Qualifica', dati.qualifica],
        ['Tipologia contratto', dati.tipologiaContratto],
        ['Area e livello', dati.areaLivello],
        ['Ore lavorate', dati.ore != null ? String(dati.ore) : null],
        ['Costo orario lordo', dati.costoOrarioLordo != null ? `${dati.costoOrarioLordo} €` : null]
    ];
    for (const [etichetta, valore] of campi) {
        if (valore == null || valore === '') continue;
        anagrafica.append(el('dt', etichetta), el('dd', String(valore)));
    }
    if (anagrafica.children.length > 0) {
        contenitore.append(anagrafica);
    } else {
        contenitore.append(el('p', 'Nessun dato anagrafico o contrattuale aggiuntivo indicato.', 'picus-meta'));
    }

    const voci = Object.entries(dati.conteggi || {})
        .sort(([a], [b]) => a.localeCompare(b, 'it'));
    if (voci.length === 0) {
        contenitore.append(el('p', 'Nessuna voce di conteggio dichiarata in questa scheda.', 'picus-meta'));
    } else {
        contenitore.append(tabellaConteggi(['Voce dichiarata', 'Conteggio dichiarato'], voci));
    }
    if (azioni) contenitore.append(azioni(scheda));
}

let prossimoDettaglio = 0;

/**
 * Riga di una scheda inviata: intestazione con titolo, metadati e data di invio, dettaglio caricato
 * alla prima apertura e conservato in {@code cache}. Le risposte arrivate quando {@code attuale()}
 * è falso (l'elenco è stato ricaricato nel frattempo) vengono scartate. {@code azioni}, se c'è, aggiunge
 * elementi in coda al dettaglio della scheda.
 */
export function recordScheda({ sintesi, titolo, meta, etichetta, cache, attuale, azioni = null,
    messaggioErrore = 'Impossibile caricare la scheda.' }) {
    const articolo = el('article', null, 'report-record');
    const heading = el('div', null, 'report-heading');
    const identita = el('div', null, 'report-identity');
    identita.append(el('h3', titolo), el('p', meta, 'picus-meta'));

    const metriche = el('dl', null, 'report-metrics');
    const invio = el('div');
    const orario = el('time', formattaDataOra(sintesi.inviataIl));
    if (sintesi.inviataIl) orario.dateTime = sintesi.inviataIl;
    const dd = el('dd');
    dd.append(orario);
    invio.append(el('dt', 'Inviata il'), dd);
    metriche.append(invio);

    const dettaglio = el('div', null, 'record-details');
    dettaglio.id = `scheda-dettaglio-${++prossimoDettaglio}`;
    dettaglio.hidden = true;
    const mostra = scheda => renderDettaglioScheda(dettaglio, scheda, { azioni });

    let inCorso = false;
    const carica = async () => {
        if (inCorso) return;
        if (cache.has(sintesi.id)) {
            mostra(cache.get(sintesi.id));
            return;
        }
        inCorso = true;
        dettaglio.setAttribute('aria-busy', 'true');
        dettaglio.replaceChildren(el('p', 'Caricamento dettaglio scheda…', 'picus-meta'));
        try {
            const scheda = await api(
                `/api/monitoraggio/schede-operatore/${encodeURIComponent(sintesi.id)}`,
                { decodificaJson: decodificaDettaglio }
            );
            if (!attuale()) return;
            cache.set(sintesi.id, scheda);
            mostra(scheda);
        } catch (causa) {
            if (!attuale()) return;
            const errore = el('p', causa?.message || messaggioErrore, 'picus-errore');
            errore.setAttribute('role', 'alert');
            const riprova = el('button', 'Riprova', 'btn btn-secondary btn-sm');
            riprova.type = 'button';
            riprova.addEventListener('click', () => carica());
            dettaglio.replaceChildren(errore, riprova);
            if (causa?.stato === 401) {
                const login = el('a', 'Accedi di nuovo', 'btn btn-secondary btn-sm');
                login.href = '/login';
                dettaglio.append(' ', login);
            }
        } finally {
            inCorso = false;
            dettaglio.removeAttribute('aria-busy');
        }
    };

    const toggle = interruttoreDettaglio(dettaglio, etichetta, () => cache.has(sintesi.id) ? undefined : carica());
    heading.append(identita, metriche, toggle);
    articolo.append(heading, dettaglio);
    return articolo;
}
