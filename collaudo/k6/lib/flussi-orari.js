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

// Fixture orari (scripts/db/demo-opt-mappa.sql, #695, completata dalla #704, in main; vincolo della #681: almeno una
// fascia per ogni misura dichiarata). Attese per OPT: misure obbligatorie (per codice) e minimo di fasce contate SOLO sulle
// voci di quelle misure (il totale congiunto per la 265, M01 per la 255 e la 256). Le fasce di altre misure non compensano.
//   265: M01 + M02, almeno 5 fasce in totale;  255: M01, almeno 2 fasce;  256: M01 (giovedì 10:00-12:30, venerdì 14:00-17:00).
// Ogni voce dell'offerta, di qualunque misura, deve comunque avere almeno una fascia (vincolo generale).
// Il caso storico «256 senza orari» è fuori dal collaudo k6.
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

// Ruolo della sessione sull'appuntamento, come lo riporta il calendario (RICHIEDENTE o EROGATORE).
const ruoloRiga = (r) => String((r && (r.ruolo || r.ruoloUtente || r.ruoloOpt || r.ruoloCalendario)) || '').toUpperCase();

/**
 - Pagina di una richiesta e, se c'è un appuntamento in vigore, il file .ics («Aggiungi al calendario»).
 - La trattativa (proposte e orari) è riservata all'erogatore assegnato: per il richiedente risponde 403 per regola
 - di accesso, quindi si legge solo con ruolo EROGATORE (senza ruolo nel calendario non si indovina: si omette).
 */
function dettaglioConAppuntamento(s, id, confermato, ruolo) {
    const dett = chiama(s, 'GET', `/richieste/${id}`, { nome: 'GET /richieste/{id}', trend: T.consultazione });
    if (!dett || !dett.ok) segnalaErroreFlusso();
    if (ruolo === 'EROGATORE') trattativa(s, id);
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
        dettaglioConAppuntamento(s, r.richiestaId, r.stato === 'CONFERMATO', ruoloRiga(r));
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
    // /mie cerca per titolare: la sessione è la richiedente, non l'erogatore, quindi qui NON si legge la trattativa
    // (403 per regola). La trattativa positiva passa dal calendario (ruolo EROGATORE); qui resta il diniego verificato.
    if (elenco.length && Math.random() < 0.3) {
        pensa();
        verificaIsolamentoTrattativa(data, s, caso(elenco));
    }
    const offerta = offertaPropria(data, s);
    controlloFixtureDa(data, s, offerta, righe);
}

const controlloFixtureDa = (data, s, offerta, righe) => controllaFixture(s, offerta, righe, data.idMisure);

/** Giornata di un operatore: il calendario è la sua vista principale degli appuntamenti. */
export function agendaOperatore(s) {
    calendario(s, 2);
}

/** Email degli account OPT che compaiono nella pratica (id erogatore ovunque nel suo JSON): non sono estranei. */
function coinvoltiNella(data, pratica) {
    const testo = JSON.stringify(pratica || {});
    const email = new Set();
    for (const [id, chiave] of Object.entries(data.erogatori || {})) {
        if (testo.includes(id) && data.emailDi && data.emailDi[chiave]) email.add(data.emailDi[chiave]);
    }
    return email;
}

/** Risolve l'email di un account OPT a partire dal suo ID (mappa erogatori o sessioni caricate). */
function risolviEmailErogatore(data, idErogatore) {
    if (idErogatore === undefined || idErogatore === null || idErogatore === '') return undefined;
    const target = String(idErogatore);
    const chiave = data && data.erogatori && data.erogatori[target];
    if (chiave && data.emailDi && data.emailDi[chiave]) return data.emailDi[chiave];
    const sess = (data && data.sessioni && Array.isArray(data.sessioni.opt) ? data.sessioni.opt : [])
        .find((o) => String(idDi(data, o) || o.id || o.erogatoreId || '') === target);
    return sess && sess.email;
}

/**
 - QS-01A: una OPT estranea alla pratica non deve leggerne la trattativa. Solo la sessione del Banco
 - recupera l'assegnatario per escluderlo dalla prova, perché la titolare non ne riceve l'ID (QS-02B).
 */
export function verificaIsolamentoTrattativa(data, proprietaria, pratica) {
    const id = pratica && pratica.id;
    if (!id) return { verificato: false, motivo: 'id_assente' };

    const banco = data.sessioni && data.sessioni.banco && data.sessioni.banco[0];
    if (!banco || banco.ruolo !== 'banco') {
        segnalaErroreFlusso();
        return { verificato: false, motivo: 'sessione_banco_assente' };
    }
    const resDettaglio = chiama(banco, 'GET', `/api/richieste/${id}`,
        { nome: 'GET /api/richieste/{id}', trend: T.consultazione });
    if (!resDettaglio || !resDettaglio.ok) {
        segnalaErroreFlusso();
        console.warn(`[verificaIsolamentoTrattativa] dettaglio non recuperabile per la pratica ${id}: verifica non eseguita.`);
        return { verificato: false, motivo: 'dettaglio_non_disponibile' };
    }

    const dettaglio = json(resDettaglio);
    if (!dettaglio || typeof dettaglio !== 'object') {
        console.warn(`[verificaIsolamentoTrattativa] dettaglio non valido per la pratica ${id}: verifica non eseguita.`);
        return { verificato: false, motivo: 'dettaglio_non_valido' };
    }

    const assegnatoId = dettaglio.erogatoreAssegnatoId
        ?? dettaglio.erogatoreId
        ?? (dettaglio.erogatore && dettaglio.erogatore.id)
        ?? dettaglio.assegnatarioId;
    const statoDettaglio = String(dettaglio.stato || (dettaglio.richiesta && dettaglio.richiesta.stato) || '').toUpperCase();

    const esclusiEmail = new Set([
        proprietaria.email,
        TITOLARE_ORARI,
        ...OPT_ORARI,
        ...coinvoltiNella(data, pratica),
        ...coinvoltiNella(data, dettaglio),
    ]);
    const esclusiId = new Set();

    if (assegnatoId !== undefined && assegnatoId !== null && assegnatoId !== '') {
        esclusiId.add(String(assegnatoId));
        const emailAssegnata = risolviEmailErogatore(data, assegnatoId);
        if (!emailAssegnata) {
            console.warn("[verificaIsolamentoTrattativa] manca la corrispondenza per l'erogatore assegnato: verifica non eseguita.");
            return { verificato: false, motivo: 'corrispondenza_assente' };
        }
        esclusiEmail.add(emailAssegnata);
    } else if (statoDettaglio !== 'CREATA' && statoDettaglio !== 'PRESA_IN_CARICO') {
        console.warn(`[verificaIsolamentoTrattativa] erogatore assegnato non indicato nel dettaglio della pratica ${id}: verifica non eseguita.`);
        return { verificato: false, motivo: 'assegnatario_assente' };
    }

    for (const campoId of [dettaglio.richiedenteId, dettaglio.titolareId, dettaglio.richiedente && dettaglio.richiedente.id]) {
        if (campoId !== undefined && campoId !== null && campoId !== '') {
            esclusiId.add(String(campoId));
            const emailCoinvolta = risolviEmailErogatore(data, campoId);
            if (emailCoinvolta) esclusiEmail.add(emailCoinvolta);
        }
    }

    const altra = (data.sessioni && Array.isArray(data.sessioni.opt) ? data.sessioni.opt : []).find((o) => {
        if (!o || !o.email || esclusiEmail.has(o.email)) return false;
        const idOpt = idDi(data, o) ?? o.id ?? o.erogatoreId;
        return idOpt === undefined || idOpt === null || !esclusiId.has(String(idOpt));
    });

    if (!altra) {
        console.warn(`[verificaIsolamentoTrattativa] nessuna sessione OPT sicuramente estranea disponibile per la pratica ${id}: verifica non eseguita.`);
        return { verificato: false, motivo: 'sessione_estranea_assente' };
    }

    const res = chiama(altra, 'GET', `/api/richieste/${id}/proposte`,
        { nome: 'GET /api/richieste/{id}/proposte (altrui)', attesi: [403, 404] });
    if (res && res.status === 200) violazioni.add(1);
    return { verificato: true, status: res && res.status };
}

const codiciMisura = (o) => [o && o.misuraCodice, o && o.codiceMisura, o && o.codice, o && o.misura && o.misura.codice];
// OffertaOpt espone misuraId (CatalogoApi); si accetta anche misura.id.
const idMisura = (o) => [o && o.misuraId, o && o.misura && o.misura.id].filter((v) => v !== undefined && v !== null);
const contaFasce = (o) => (Array.isArray(o && o.fasce) ? o.fasce.length : 0);
// Una voce è di una misura se ne porta il codice oppure l'id che il catalogo attivo assegna a quel codice (nessun id fisso).
const eMisura = (o, codice, idMisure) => codiciMisura(o).includes(codice)
    || (idMisure[codice] !== undefined && idMisura(o).some((id) => String(id) === String(idMisure[codice])));

/**
 - Valuta in modo puro la risposta di GET /api/catalogo/offerte-opt/{id} rispetto alla fixture orari.
 - idMisure: mappa codice -> id ricavata da /api/catalogo/misure per le misure attese (nessun id fisso).
 - Le fasce si controllano per misura, senza compensazioni: ogni voce dell'offerta deve avere almeno una fascia, ogni
 - misura attesa deve essere nel catalogo e nell'offerta, e il minimo si conta solo sulle voci delle misure attese.
 - Motivi: offerta_vuota, m01_assente_catalogo, misura_assente_catalogo, misura_non_identificabile (nessuna voce indica la
 - misura per codice o id: non si valida contando le voci), misura_assente, misura_senza_fasce, fasce_mancanti.
 */
export function valutaOffertaFixture(email, offerta, righe = [], idMisure = {}) {
    const attesa = ATTESE_FIXTURE[email];
    if (!attesa) {
        return { applicabile: false, valido: true, fasce: 0, attese: 0, motivo: null };
    }
    const attese = attesa.minimo;
    const esito = (valido, fasce, motivo, extra = {}) => ({ applicabile: true, valido, fasce, attese, motivo, ...extra });
    const mappa = idMisure || {};
    for (const codice of attesa.misure) {
        if (mappa[codice] === undefined) {
            return esito(false, 0, codice === 'M01' ? 'm01_assente_catalogo' : 'misura_assente_catalogo', { misura: codice });
        }
    }
    if (!Array.isArray(offerta) || offerta.length === 0) return esito(false, 0, 'offerta_vuota');

    const fasceTotali = offerta.reduce((n, o) => n + contaFasce(o), 0);
    if (!offerta.some((o) => codiciMisura(o).some(Boolean) || idMisura(o).length > 0)) {
        return esito(false, fasceTotali, 'misura_non_identificabile');
    }
    let fasceAttese = 0;
    for (const codice of attesa.misure) {
        const voci = offerta.filter((o) => eMisura(o, codice, mappa));
        if (!voci.length) return esito(false, fasceTotali, 'misura_assente', { misura: codice });
        if (voci.some((o) => contaFasce(o) === 0)) return esito(false, fasceTotali, 'misura_senza_fasce', { misura: codice });
        fasceAttese += voci.reduce((n, o) => n + contaFasce(o), 0);
    }
    if (offerta.some((o) => contaFasce(o) === 0)) return esito(false, fasceTotali, 'misura_senza_fasce');
    if (fasceAttese < attesa.minimo) return esito(false, fasceAttese, 'fasce_mancanti');
    return esito(true, fasceAttese, null, { appuntamenti: Array.isArray(righe) ? righe.length : 0 });
}

/** Confronta ciò che la demo contiene con quanto dichiara la PR #695, rendendo l'esito vincolante. */
export function controllaFixture(s, offerta, righe, idMisure) {
    if (!ATTESE_FIXTURE[s.email]) {
        return { verificato: false, motivo: 'account_non_fixture' };
    }

    if (!FIXTURE_ORARI_ATTIVA) {
        fixtureOrariNonVerificata.add(1, { account: s.email });
        console.warn(`[fixture #695] scenario non verificato per ${s.email}: fixture orari esclusa.`);
        return { verificato: false, motivo: 'scenario_non_verificato' };
    }

    controlliFixtureOrari.add(1, { account: s.email });
    const esito = valutaOffertaFixture(s.email, offerta, righe, idMisure);

    check(esito, {
        'fixture #695: offerta coerente con il caso atteso': (r) => r.valido,
    }, { account: s.email });

    if (!esito.valido) {
        orariIncoerenti.add(1, { account: s.email, motivo: esito.motivo });
        segnalaErroreFlusso();
        console.warn(`[fixture orari] ${s.email}: esito non valido (${esito.motivo}), `
            + `rilevate ${esito.fasce} fasce, attese almeno ${esito.attese}${esito.misura ? ` (misura ${esito.misura})` : ''}.`);
    }
    // Solo se il calendario è stato davvero letto: verificaFixtureOrari non lo legge e non passa righe.
    if (Array.isArray(righe) && s.email === OPT_ORARI[0] && righe.length < 3 && __ENV.DEBUG === '1') {
        console.warn(`${s.email}: ${righe.length} appuntamenti nel calendario (la PR ne prevede tre; sono datati dal primo caricamento).`);
    }
    return { verificato: true, ...esito };
}

/**
 - Verifica esplicitamente le tre OPT della fixture #695, anche quando una manca dalle sessioni
 - (in quel caso è un'incoerenza), oppure segnala lo scenario come non verificato se la fixture è esclusa.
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
        risultati.push({ email, ...controllaFixture(s, offerta, undefined, data.idMisure) });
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
    }
    // I candidati si elencano solo per pratiche create o prese in carico (su quelle in programmazione il servizio dà 409).
    // Filtro lato server per stato (prima creata, poi presa_in_carico): si avvisa solo se entrambi i gruppi sono vuoti.
    let perCandidati = [];
    for (const statoCoda of ['creata', 'presa_in_carico']) {
        const codaStato = json(controlla(chiama(s, 'GET',
            `/banco/richieste/coda?stato=${statoCoda}&ordine=meno-recenti&dimensione=5`,
            { nome: 'GET /banco/richieste/coda', trend: T.apertura_coda }))) || {};
        const trovati = (codaStato.elementi || []).filter((e) => {
            const id = (e && e.richiesta && e.richiesta.id) || (e && e.id);
            if (!id) return false;
            const stato = String((e.richiesta && e.richiesta.stato) || e.stato || '').toUpperCase();
            return !stato || stato === statoCoda.toUpperCase();
        });
        if (trovati.length) {
            perCandidati = trovati;
            break;
        }
    }
    if (perCandidati.length) {
        pensa();
        const scelta = caso(perCandidati);
        const id = (scelta.richiesta && scelta.richiesta.id) || scelta.id;
        controlla(chiama(s, 'GET', `/api/richieste/${id}/candidati`, { nome: 'GET /api/richieste/{id}/candidati', trend: T.consultazione }));
    } else {
        console.warn('[bancoOrari] nessuna pratica CREATA o PRESA_IN_CARICO nella coda: lettura dei candidati non eseguita.');
    }
    pensa();
    for (const email of OPT_ORARI) {
        const id = Object.entries(data.erogatori || {}).find(([, chiave]) => data.emailDi && data.emailDi[chiave] === email);
        if (id) controlla(chiama(s, 'GET', `/api/catalogo/offerte-opt/${id[0]}`, { nome: 'GET /api/catalogo/offerte-opt/{id}', trend: T.offerta }));
    }
    controlla(chiama(s, 'GET', '/api/erogatori/opt/posizioni', { nome: 'GET /api/erogatori/opt/posizioni', trend: T.ricerca }));
}
