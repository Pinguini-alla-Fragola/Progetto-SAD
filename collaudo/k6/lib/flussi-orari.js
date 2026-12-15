// Percorsi aggiunti dalla PR #695: calendario degli appuntamenti, orari delle offerte, proposte e trattative.
// Sono tutte letture: i dati della fixture (scripts/db/demo-opt-mappa.sql) non cambiano.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { richiesta, valuta, chiama, json } from './client.js';
import { T, violazioni, orariIncoerenti, controlliFixtureOrari, fixtureOrariNonVerificata,
    segnalaErroreFlusso } from './metriche.js';
import { OPT_ORARI, TITOLARE_ORARI } from './dati.js';
import { FIXTURE_ORARI_ATTIVA } from './profili.js';

const caso = (v) => v[Math.floor(Math.random() * v.length)];
const pensa = (min = 1, max = 3) => sleep(min + Math.random() * (max - min));
const giorno = (scarto) => new Date(Date.now() + scarto * 86400000).toISOString().slice(0, 10);

// Calendario: 60 giorni, come la sezione «Calendario» della dashboard (il limite del server è oltre).
export const FINESTRA = () => `dal=${giorno(-30)}&al=${giorno(30)}`;

// Fixture orari (scripts/db/demo-opt-mappa.sql, #695, completata dalla #704 secondo il vincolo della #681: almeno una
// fascia per ogni misura dichiarata). Attese per OPT: misure obbligatorie (per codice) e minimo di fasce in totale.
// Le fasce si verificano PER MISURA: nessuna misura può restare senza fasce e il totale non compensa le singole misure.
//   265: M01 e M02, almeno 5 fasce;  255: M01, almeno 2 fasce;  256: M01 (giovedì 10:00-12:30 e venerdì 14:00-17:00).
// Dipendenza: il seed della #704 (fino al merge in main). Il caso storico «256 senza orari» è fuori dal collaudo k6.
export const ATTESE_FIXTURE = {
    [OPT_ORARI[0]]: { minimo: 5, misure: ['M01', 'M02'] },
    [OPT_ORARI[1]]: { minimo: 2, misure: ['M01'] },
    [OPT_ORARI[2]]: { minimo: 1, misure: ['M01'] },
};

/** Id dell'account di una sessione, ricavato dalla mappa costruita in preparazione (id -> chiave). */
export function idDi(data, s) {
    for (const [id, chiave] of Object.entries(data.erogatori || {})) {
        if (chiave === s.chiave || (data.emailDi && data.emailDi[chiave] === s.email)) return id;
    }
    return undefined;
}

/** Più GET in parallelo come il browser; accetta 200 e, dove indicato, altri esiti attesi. */
function insieme(s, voci, trend) {
    const descrittori = voci.map(([percorso, nome, attesi]) => richiesta(s, 'GET', percorso, { nome, attesi }));
    return http.batch(descrittori).map((res, i) => {
        valuta(res, { trend, attesi: voci[i][2] || [200] });
        if (!res || res.error || !(voci[i][2] || [200]).includes(res.status)) segnalaErroreFlusso();
        return res;
    });
}

/** Trattativa di una richiesta: scambio di proposte e orari su cui selezionare l'appuntamento. */
export function trattativa(s, id) {
    return insieme(s, [
        [`/api/richieste/${id}/proposte`, 'GET /api/richieste/{id}/proposte'],
        [`/api/richieste/${id}/proposte/orari`, 'GET /api/richieste/{id}/proposte/orari', [200, 204]],
    ], T.trattativa);
}

/** Pagina di una richiesta e, se c'è un appuntamento in vigore, il file .ics («Aggiungi al calendario»). */
function dettaglioConAppuntamento(s, id, confermato) {
    const dett = chiama(s, 'GET', `/richieste/${id}`, { nome: 'GET /richieste/{id}', trend: T.consultazione });
    if (!dett || !dett.ok) segnalaErroreFlusso();
    trattativa(s, id);
    if (confermato) {
        const ics = chiama(s, 'GET', `/richieste/${id}/appuntamento.ics`,
            { nome: 'GET /richieste/{id}/appuntamento.ics', headers: { Accept: 'text/calendar' }, trend: T.consultazione });
        if (!ics || !ics.ok) segnalaErroreFlusso();
    }
}

/** Calendario di un'OPT o di un operatore e apertura di qualche appuntamento (come il clic sulla riga). */
export function calendario(s, quanti = 3) {
    const esito = chiama(s, 'GET', `/api/richieste/appuntamenti?${FINESTRA()}`,
        { nome: 'GET /api/richieste/appuntamenti', trend: T.calendario });
    if (!esito || !esito.ok) segnalaErroreFlusso();
    const righe = esito && esito.ok ? (json(esito) || []) : [];
    const scelte = righe.slice().sort(() => Math.random() - 0.5).slice(0, quanti);
    for (const r of scelte) {
        pensa();
        dettaglioConAppuntamento(s, r.richiestaId, r.stato === 'CONFERMATO');
    }
    return righe;
}

/** Offerta con gli orari settimanali dell'OPT (pagina «Offerta»), e profilo della sede. */
export function offertaPropria(data, s) {
    const id = idDi(data, s);
    if (!id) {
        segnalaErroreFlusso();
        return [];
    }
    const offerta = chiama(s, 'GET', `/api/catalogo/offerte-opt/${id}`,
        { nome: 'GET /api/catalogo/offerte-opt/{id}', trend: T.offerta });
    const profiloOpt = chiama(s, 'GET', '/api/opt/profilo', { nome: 'GET /api/opt/profilo', trend: T.offerta });
    if (!offerta || !offerta.ok || !profiloOpt || !profiloOpt.ok) segnalaErroreFlusso();
    return offerta && offerta.ok ? (json(offerta) || []) : [];
}

/** Giornata di un'OPT sugli appuntamenti: calendario, richieste in programmazione, offerta e orari. */
export function agendaOpt(data, s) {
    const righe = calendario(s);
    pensa();
    const resMie = chiama(s, 'GET', '/api/richieste/mie?stato=in_programmazione&ordine=recenti',
        { nome: 'GET /api/richieste/mie?stato', trend: T.consultazione });
    if (!resMie || !resMie.ok) segnalaErroreFlusso();
    const mie = (resMie && json(resMie)) || {};
    const elenco = mie.elementi || [];
    if (elenco.length) {
        pensa();
        const id = caso(elenco).id;
        trattativa(s, id);
        if (Math.random() < 0.3) verificaIsolamentoTrattativa(data, s, id);
    }
    const offerta = offertaPropria(data, s);
    controlloFixtureDa(data, s, offerta, righe);
}

const controlloFixtureDa = (data, s, offerta, righe) => controllaFixture(s, offerta, righe, data.m01Id);

/** Giornata di un operatore: il calendario è la sua vista principale degli appuntamenti. */
export function agendaOperatore(s) {
    calendario(s, 2);
}

/** QS-01A: una OPT estranea alla pratica non deve leggerne la trattativa. */
export function verificaIsolamentoTrattativa(data, proprietaria, id) {
    const esclusi = new Set([proprietaria.email, TITOLARE_ORARI, ...OPT_ORARI]);
    const altra = data.sessioni.opt.find((o) => !esclusi.has(o.email));
    if (!altra || !id) return;
    const res = chiama(altra, 'GET', `/api/richieste/${id}/proposte`,
        { nome: 'GET /api/richieste/{id}/proposte (altrui)', attesi: [403, 404] });
    if (res.status === 200) violazioni.add(1);
}

const codiciMisura = (o) => [o && o.misuraCodice, o && o.codiceMisura, o && o.codice, o && o.misura && o.misura.codice];
const idMisura = (o) => [o && o.misuraId, o && o.misura && o.misura.id].filter((v) => v !== undefined && v !== null);
const identificabile = (o) => codiciMisura(o).some(Boolean) || idMisura(o).length > 0;
const eM01 = (o, m01Id) => codiciMisura(o).includes('M01') || (m01Id !== undefined && idMisura(o).includes(m01Id));
const eMisura = (o, codice, m01Id) => (codice === 'M01' ? eM01(o, m01Id) : codiciMisura(o).includes(codice));
const contaFasce = (o) => (Array.isArray(o && o.fasce) ? o.fasce.length : 0);

/**
 * Valuta in modo puro la risposta di GET /api/catalogo/offerte-opt/{id} rispetto alla fixture orari.
 * Le fasce si controllano per misura, senza compensazioni: ogni voce dell'offerta deve avere almeno una fascia, ogni
 * misura attesa deve esserci con le sue fasce e il totale deve raggiungere il minimo.
 * Motivi: offerta_vuota, m01_assente_catalogo (M01 non è nel catalogo attivo: non si ripiega su un'altra misura),
 * misura_assente, misura_senza_fasce, fasce_mancanti.
 * Se nessuna voce indica la misura (né codice né id) non si può attribuire nulla a M01/M02: si controlla che ogni voce
 * abbia fasce e che le voci siano almeno quanto le misure attese.
 */
export function valutaOffertaFixture(email, offerta, righe = [], m01Id) {
    const attesa = ATTESE_FIXTURE[email];
    if (!attesa) {
        return { applicabile: false, valido: true, fasce: 0, attese: 0, motivo: null };
    }
    const attese = attesa.minimo;
    const esito = (valido, fasce, motivo, extra = {}) => ({ applicabile: true, valido, fasce, attese, motivo, ...extra });
    if (attesa.misure.includes('M01') && m01Id === undefined) return esito(false, 0, 'm01_assente_catalogo');
    if (!Array.isArray(offerta) || offerta.length === 0) return esito(false, 0, 'offerta_vuota');

    const fasce = offerta.reduce((n, o) => n + contaFasce(o), 0);
    const senzaFasce = offerta.filter((o) => contaFasce(o) === 0);
    if (offerta.some(identificabile)) {
        for (const codice of attesa.misure) {
            const voci = offerta.filter((o) => eMisura(o, codice, m01Id));
            if (!voci.length) return esito(false, fasce, 'misura_assente', { misura: codice });
            if (voci.some((o) => contaFasce(o) === 0)) return esito(false, fasce, 'misura_senza_fasce', { misura: codice });
        }
    } else if (offerta.length < attesa.misure.length) {
        return esito(false, fasce, 'misura_assente');
    }
    if (senzaFasce.length) return esito(false, fasce, 'misura_senza_fasce');
    if (fasce < attesa.minimo) return esito(false, fasce, 'fasce_mancanti');
    return esito(true, fasce, null, { appuntamenti: Array.isArray(righe) ? righe.length : 0 });
}

/** Confronta ciò che la demo contiene con quanto dichiara la PR #695, rendendo l'esito vincolante. */
export function controllaFixture(s, offerta, righe = [], m01Id) {
    if (!ATTESE_FIXTURE[s.email]) {
        return { verificato: false, motivo: 'account_non_fixture' };
    }

    if (!FIXTURE_ORARI_ATTIVA) {
        fixtureOrariNonVerificata.add(1, { account: s.email });
        console.warn(`[fixture #695] scenario non verificato per ${s.email}: fixture orari esclusa.`);
        return { verificato: false, motivo: 'scenario_non_verificato' };
    }

    controlliFixtureOrari.add(1, { account: s.email });
    const esito = valutaOffertaFixture(s.email, offerta, righe, m01Id);

    check(esito, {
        'fixture #695: offerta coerente con il caso atteso': (r) => r.valido,
    }, { account: s.email });

    if (!esito.valido) {
        orariIncoerenti.add(1, { account: s.email, motivo: esito.motivo });
        segnalaErroreFlusso();
        console.warn(`[fixture #695] ${s.email}: esito non valido (${esito.motivo}), `
            + `rilevate ${esito.fasce} fasce, attese almeno ${esito.attese}${esito.misura ? ` (misura ${esito.misura})` : ''}.`);
    }
    if (s.email === OPT_ORARI[0] && righe.length < 3 && __ENV.DEBUG === '1') {
        console.warn(`${s.email}: ${righe.length} appuntamenti nel calendario (la PR ne prevede tre; sono datati dal primo caricamento).`);
    }
    return { verificato: true, ...esito };
}

/**
 * Verifica esplicitamente le tre OPT della fixture #695, anche quando una manca dalle sessioni
 * (in quel caso è un'incoerenza), oppure segnala lo scenario come non verificato se la fixture è esclusa.
 */
export function verificaFixtureOrari(data) {
    if (!FIXTURE_ORARI_ATTIVA) {
        fixtureOrariNonVerificata.add(1);
        console.warn('[fixture #695] scenario non verificato: fixture orari esclusa.');
        return { verificato: false, motivo: 'scenario_non_verificato' };
    }

    const risultati = [];
    for (const email of Object.keys(ATTESE_FIXTURE)) {
        const s = (data.sessioni.opt || []).find((o) => o.email === email);
        if (!s) {
            controlliFixtureOrari.add(1, { account: email });
            orariIncoerenti.add(1, { account: email, motivo: 'account_fixture_assente' });
            segnalaErroreFlusso();
            check(false, { 'fixture #695: account fixture disponibile nella sessione': () => false }, { account: email });
            risultati.push({ email, verificato: true, valido: false, motivo: 'account_fixture_assente' });
            continue;
        }
        const offerta = offertaPropria(data, s);
        risultati.push({ email, ...controllaFixture(s, offerta, [], data.m01Id) });
    }
    return { verificato: true, risultati };
}

/**
 - Banco: pratiche in programmazione di Napoli, quindi trattative, orari e candidati; confronto del carico delle
 - tre OPT della fixture (offerte con le fasce, richieste e appuntamenti già fissati).
 */
export function bancoOrari(data, s) {
    // Ogni chiamata diretta che fallisce segna il flusso come non riuscito: altrimenti la copertura sarebbe completa a torto.
    const controlla = (esito) => {
        if (!esito || !esito.ok) segnalaErroreFlusso();
        return esito;
    };
    const coda = json(controlla(chiama(s, 'GET', '/banco/richieste/coda?stato=in_programmazione&ordine=meno-recenti&dimensione=20',
        { nome: 'GET /banco/richieste/coda', trend: T.apertura_coda }))) || {};
    const elementi = coda.elementi || [];
    const demo = elementi.filter((e) => /\[Demo\]/.test(JSON.stringify(e)));
    const scelte = (demo.length ? demo : elementi).slice().sort(() => Math.random() - 0.5).slice(0, 2);
    for (const e of scelte) {
        pensa();
        const id = e.richiesta.id;
        controlla(chiama(s, 'GET', `/richieste/${id}?da=coda`, { nome: 'GET /richieste/{id}', trend: T.consultazione }));
        trattativa(s, id);
        controlla(chiama(s, 'GET', `/api/richieste/${id}/candidati`, { nome: 'GET /api/richieste/{id}/candidati', trend: T.consultazione }));
    }
    pensa();
    for (const email of OPT_ORARI) {
        const id = Object.entries(data.erogatori || {}).find(([, chiave]) => data.emailDi && data.emailDi[chiave] === email);
        if (id) controlla(chiama(s, 'GET', `/api/catalogo/offerte-opt/${id[0]}`, { nome: 'GET /api/catalogo/offerte-opt/{id}', trend: T.offerta }));
    }
    controlla(chiama(s, 'GET', '/api/erogatori/opt/posizioni', { nome: 'GET /api/erogatori/opt/posizioni', trend: T.ricerca }));
}
