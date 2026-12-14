// Percorsi aggiunti dalla PR #695: calendario degli appuntamenti, orari delle offerte, proposte e trattative.
// Sono tutte letture: i dati della fixture (scripts/db/demo-opt-mappa.sql) non cambiano.
import http from 'k6/http';
import { sleep } from 'k6';
import { richiesta, valuta, chiama, json } from './client.js';
import { T, violazioni, orariIncoerenti } from './metriche.js';
import { OPT_ORARI, TITOLARE_ORARI } from './dati.js';

const caso = (v) => v[Math.floor(Math.random() * v.length)];
const pensa = (min = 1, max = 3) => sleep(min + Math.random() * (max - min));
const giorno = (scarto) => new Date(Date.now() + scarto * 86400000).toISOString().slice(0, 10);

// Calendario: 60 giorni, come la sezione «Calendario» della dashboard (il limite del server è oltre).
export const FINESTRA = () => `dal=${giorno(-30)}&al=${giorno(30)}`;

/** Id dell'account di una sessione, ricavato dalla mappa costruita in preparazione (id -> chiave). */
export function idDi(data, s) {
  for (const [id, chiave] of Object.entries(data.erogatori || {})) if (chiave === s.chiave) return id;
  return undefined;
}

/** Più GET in parallelo come il browser; accetta 200 e, dove indicato, altri esiti attesi. */
function insieme(s, voci, trend) {
  const descrittori = voci.map(([percorso, nome, attesi]) => richiesta(s, 'GET', percorso, { nome, attesi }));
  return http.batch(descrittori).map((res, i) => {
    valuta(res, { trend, attesi: voci[i][2] || [200] });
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
  chiama(s, 'GET', `/richieste/${id}`, { nome: 'GET /richieste/{id}', trend: T.consultazione });
  trattativa(s, id);
  if (confermato) {
    chiama(s, 'GET', `/richieste/${id}/appuntamento.ics`,
      { nome: 'GET /richieste/{id}/appuntamento.ics', headers: { Accept: 'text/calendar' }, trend: T.consultazione });
  }
}

/** Calendario di un'OPT o di un operatore e apertura di qualche appuntamento (come il clic sulla riga). */
export function calendario(s, quanti = 3) {
  const esito = chiama(s, 'GET', `/api/richieste/appuntamenti?${FINESTRA()}`,
    { nome: 'GET /api/richieste/appuntamenti', trend: T.calendario });
  const righe = esito.ok ? (json(esito) || []) : [];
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
  if (!id) return [];
  const offerta = chiama(s, 'GET', `/api/catalogo/offerte-opt/${id}`,
    { nome: 'GET /api/catalogo/offerte-opt/{id}', trend: T.offerta });
  chiama(s, 'GET', '/api/opt/profilo', { nome: 'GET /api/opt/profilo', trend: T.offerta });
  return offerta.ok ? (json(offerta) || []) : [];
}

/** Giornata di un'OPT sugli appuntamenti: calendario, richieste in programmazione, offerta e orari. */
export function agendaOpt(data, s) {
  const righe = calendario(s);
  pensa();
  const mie = json(chiama(s, 'GET', '/api/richieste/mie?stato=in_programmazione&ordine=recenti',
    { nome: 'GET /api/richieste/mie?stato', trend: T.consultazione })) || {};
  const elenco = mie.elementi || [];
  if (elenco.length) {
    pensa();
    const id = caso(elenco).id;
    trattativa(s, id);
    if (Math.random() < 0.3) verificaIsolamentoTrattativa(data, s, id);
  }
  const offerta = offertaPropria(data, s);
  controllaFixture(s, offerta, righe);
}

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

/** Confronta ciò che la demo contiene con quanto dichiara la PR #695 (conteggi minimi, non esatti). */
function controllaFixture(s, offerta, righe) {
  const fasce = offerta.reduce((n, o) => n + ((o.fasce || []).length), 0);
  const attese = { [OPT_ORARI[0]]: 5, [OPT_ORARI[1]]: 2 }[s.email];
  if (attese !== undefined && fasce < attese) {
    orariIncoerenti.add(1, { account: s.email });
    if (__ENV.DEBUG === '1') console.warn(`${s.email}: ${fasce} fasce settimanali, ne servono almeno ${attese}.`);
  }
  if (s.email === OPT_ORARI[0] && righe.length < 3 && __ENV.DEBUG === '1') {
    console.warn(`${s.email}: ${righe.length} appuntamenti nel calendario (la PR ne prevede tre; sono datati dal primo caricamento).`);
  }
}

/**
 * Banco: pratiche in programmazione di Napoli, quindi trattative, orari e candidati; confronto del carico delle
 * tre OPT della fixture (offerte con le fasce, richieste e appuntamenti già fissati).
 */
export function bancoOrari(data, s) {
  const coda = json(chiama(s, 'GET', '/banco/richieste/coda?stato=in_programmazione&ordine=meno-recenti&dimensione=20',
    { nome: 'GET /banco/richieste/coda', trend: T.apertura_coda })) || {};
  const elementi = coda.elementi || [];
  const demo = elementi.filter((e) => /\[Demo\]/.test(JSON.stringify(e)));
  const scelte = (demo.length ? demo : elementi).slice().sort(() => Math.random() - 0.5).slice(0, 2);
  for (const e of scelte) {
    pensa();
    const id = e.richiesta.id;
    chiama(s, 'GET', `/richieste/${id}?da=coda`, { nome: 'GET /richieste/{id}', trend: T.consultazione });
    trattativa(s, id);
    chiama(s, 'GET', `/api/richieste/${id}/candidati`, { nome: 'GET /api/richieste/{id}/candidati', trend: T.consultazione });
  }
  pensa();
  for (const email of OPT_ORARI) {
    const id = Object.entries(data.erogatori || {}).find(([, chiave]) => data.emailDi && data.emailDi[chiave] === email);
    if (id) chiama(s, 'GET', `/api/catalogo/offerte-opt/${id[0]}`, { nome: 'GET /api/catalogo/offerte-opt/{id}', trend: T.offerta });
  }
  chiama(s, 'GET', '/api/erogatori/opt/posizioni', { nome: 'GET /api/erogatori/opt/posizioni', trend: T.ricerca });
}
