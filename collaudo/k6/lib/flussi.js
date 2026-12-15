// Percorsi utente ricostruiti dalle chiamate che fanno le pagine di PICUS.
import http from 'k6/http';
import { sleep, group } from 'k6';
import exec from 'k6/execution';
import { BASE, SCRITTURE, QUOTA_RITENTATIVI, QUOTA_INVII, MARCATORE,
    PAUSA_MIN, PAUSA_MAX, MIX, RISORSE, QUOTA_ORARI,
    TOTALE_ACCOUNT, BANCO_EXTRA, GIRI_COPERTURA } from './config.js';
import { richiesta, valuta, chiama, json, jarDi, nuovoJar } from './client.js';
import { T, confermate, duplicati, perse, saltati, violazioni, cicli, cicliInterrotti, sseTenuto,
    sseRifiutati, utentiCoperti, accountMancanti, sessioniBancoExtra, consultazioniFallite,
    azzeraErroreFlusso, segnalaErroreFlusso, haErroreFlusso } from './metriche.js';
import { sessioneDi } from './preparazione.js';
import { agendaOpt, agendaOperatore, bancoOrari } from './flussi-orari.js';

const caso = (v) => v[Math.floor(Math.random() * v.length)];
const intero = (min, max) => min + Math.floor(Math.random() * (max - min + 1));
const pensa = (min = 2, max = 6) => sleep(min + Math.random() * (max - min));
const uuid = () => 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16);
});
const giorno = (scarto) => new Date(Date.now() + scarto * 86400000).toISOString().slice(0, 10);

const esitoValido = (res, attesi = [200]) => Boolean(res) && !res.error && res.status !== 0 && attesi.includes(res.status);

function ultimoTrimestre() {
    const oggi = new Date();
    const q = Math.floor(oggi.getUTCMonth() / 3); // 0..3 = trimestre in corso
    return q === 0 ? { anno: oggi.getUTCFullYear() - 1, trimestre: 4 } : { anno: oggi.getUTCFullYear(), trimestre: q };
}

/** Più GET in parallelo, come fa il browser all'apertura di una pagina. */
function insieme(s, percorsi, trend = T.consultazione) {
    const richieste = percorsi.map((p) => {
        const [percorso, nome] = Array.isArray(p) ? p : [p, `GET ${p.split('?')[0]}`];
        return richiesta(s, 'GET', percorso, { nome });
    });
    return http.batch(richieste).map((res) => {
        valuta(res, { trend });
        if (!esitoValido(res)) segnalaErroreFlusso();
        return res;
    });
}

// ---------------------------------------------------------------- Banco

const CODA = '/banco/richieste/coda?stato=in_programmazione&ordine=meno-recenti';

export function apriCoda(s, trend = T.apertura_coda) {
    const res = chiama(s, 'GET', CODA, { nome: 'GET /banco/richieste/coda', trend });
    if (!esitoValido(res)) segnalaErroreFlusso();
    return res;
}

export function giornataBanco(s) {
    const inizio = Date.now();
    group('banco', () => {
        const dash = chiama(s, 'GET', '/banco/dashboard');
        if (!esitoValido(dash)) segnalaErroreFlusso();
        insieme(s, ['/banco/richieste/coda?ordine=meno-recenti&dimensione=5', '/api/utenze/account?pagina=0&dimensione=1',
            '/api/richieste/coda/nuove', '/api/notifiche/non-lette']);
        T.percorso.add(Date.now() - inizio);
        pensa();

        // L'apertura della coda è una scrittura (registra l'apertura): solo con SCRITTURE=1.
        if (SCRITTURE) {
            const apertura = chiama(s, 'POST', '/api/richieste/coda/apertura', { attesi: [200, 204], trend: T.consultazione });
            if (!esitoValido(apertura, [200, 204])) segnalaErroreFlusso();
        }
        const elementi = json(apriCoda(s), 'elementi') || [];
        pensa();

        if (elementi.length) {
            const id = caso(elementi).richiesta.id;
            const dett = chiama(s, 'GET', `/richieste/${id}?da=coda`, { nome: 'GET /richieste/{id}', trend: T.consultazione });
            if (!esitoValido(dett)) segnalaErroreFlusso();
            insieme(s, [[`/api/richieste/${id}`, 'GET /api/richieste/{id}'],
                [`/api/richieste/${id}/azioni`, 'GET /api/richieste/{id}/azioni'],
                [`/api/richieste/${id}/contatti`, 'GET /api/richieste/{id}/contatti']]);
            pensa();
        }

        const t = ultimoTrimestre();
        const altro = Math.random();
        if (altro < 0.4) insieme(s, ['/api/richieste/archivio?pagina=0']);
        else if (altro < 0.6) insieme(s, ['/api/utenze/account?pagina=0', '/api/utenze/rubrica?ruolo=OPT']);
        else if (altro < 0.8) insieme(s, ['/api/comunicazioni/inviate?pagina=0']);
        else insieme(s, [[`/api/monitoraggio/trimestri/${t.anno}/${t.trimestre}`, 'GET /api/monitoraggio/trimestri/{a}/{t}']]);
    });
}

// ---------------------------------------------------------------- OPT e operatori

export function consultaOpt(s) {
    const dash = chiama(s, 'GET', '/opt/dashboard', { trend: T.consultazione });
    if (!esitoValido(dash)) segnalaErroreFlusso();
    const [mie] = insieme(s, ['/api/richieste/mie?ordine=recenti', '/api/notifiche/non-lette',
        '/api/comunicazioni/da-confermare', '/api/comunicazioni/ricevute?pagina=0',
        [`/api/richieste/appuntamenti?dal=${giorno(-30)}&al=${giorno(30)}`, 'GET /api/richieste/appuntamenti']]);
    const elementi = json(mie, 'elementi') || [];
    if (elementi.length && Math.random() < 0.5) {
        pensa(1, 3);
        const id = caso(elementi).id;
        const dett = chiama(s, 'GET', `/api/richieste/${id}`, { nome: 'GET /api/richieste/{id}', trend: T.consultazione });
        if (!esitoValido(dett)) segnalaErroreFlusso();
    }
}

export function consultaOperatore(s) {
    const dash = chiama(s, 'GET', '/operatore/dashboard', { trend: T.consultazione });
    if (!esitoValido(dash)) segnalaErroreFlusso();
    insieme(s, [[`/api/richieste/appuntamenti?dal=${giorno(-30)}&al=${giorno(30)}`, 'GET /api/richieste/appuntamenti'],
        '/api/notifiche/non-lette', '/api/comunicazioni/ricevute?pagina=0', '/api/avvisi',
        '/api/monitoraggio/schede/mie?pagina=0']);
}

// ---------------------------------------------------------------- invii

export function preparaInvio(data, s) {
    const chiave = uuid();
    const corpo = {
        misuraId: caso(data.misure),
        tipoDestinatario: 'NUCLEO',
        personeNucleo: intero(1, 6),
        comuneCodice: caso(data.comuni),
        description: `${MARCATORE}: esigenza sintetica di accompagnamento, orario preferito al mattino.`,
    };
    const o = { nome: 'POST /api/richieste', corpo, headers: { 'Idempotency-Key': chiave }, attesi: [201], trend: T.invio_richiesta };
    return { s, chiave, o, r: richiesta(s, 'POST', '/api/richieste', o) };
}

/** Conta la conferma, ritenta una quota degli invii (QS-07) e verifica che la richiesta esista. */
export function verificaInvio(invio, res, sempre = false) {
    const id = res.status === 201 ? json(res, 'id') : null;
    if (!id) {
        segnalaErroreFlusso();
        return null;
    }
    confermate.add(1);
    if (sempre || Math.random() < QUOTA_RITENTATIVI) {
        const ripetuto = chiama(invio.s, 'POST', '/api/richieste', { ...invio.o, trend: undefined, nome: 'POST /api/richieste (ritentativo)' });
        if (ripetuto.status === 201 && json(ripetuto, 'id') !== id) duplicati.add(1);
        const letta = chiama(invio.s, 'GET', `/api/richieste/${id}`, { nome: 'GET /api/richieste/{id}', attesi: [200, 404] });
        if (letta.status === 404) perse.add(1);
    }
    return id;
}

function inviaRichiesta(data, s, sempre) {
    const invio = preparaInvio(data, s);
    const res = http.request(invio.r.method, invio.r.url, invio.r.body, invio.r.params);
    valuta(res, invio.o);
    return verificaInvio(invio, res, sempre);
}

/** QS-01A sotto carico: un'altra OPT non interpellata non deve leggere la richiesta. */
export function verificaIsolamento(data, proprietaria, id) {
    const altra = data.sessioni.opt.find((o) => o.email !== proprietaria.email);
    if (!altra || !id) return;
    const res = chiama(altra, 'GET', `/api/richieste/${id}`, { nome: 'GET /api/richieste/{id} (altrui)', attesi: [403, 404] });
    if (res.status === 200) violazioni.add(1);
}

// ---------------------------------------------------------------- schede trimestrali e conteggi

const intestazioneAttivita = () => {
    const donne = intero(0, 20);
    const uomini = intero(0, 20);
    const totale = donne + uomini;
    const minori = intero(0, totale);
    const incontrati = intero(5, 40);
    return {
        nuclei: { incontrati, serviziPubblici: intero(0, incontrati), serviziPrivati: intero(0, incontrati) },
        destinatari: { donne, uomini },
        eta: { minori, da18a29: 0, da30a64: totale - minori, da65: 0 },
        diCui: { disabilita: 0, paesiTerzi: 0, stranieriMinoranze: 0, senzaDimora: 0 },
    };
};

function datiScheda(s, modulo) {
    const attivita = intestazioneAttivita();
    if (s.ruolo !== 'operatore') return { attivita };
    const figura = (modulo.figure || []).find((f) => f.attiva);
    return {
        attivita,
        figure: figura ? [{ figura: figura.id, ore: intero(10, 300) }] : [],
        inquadramento: modulo.inquadramento
            || { luogoNascita: 'Napoli', dataNascita: '1985-03-14', contratto: 'PRESTAZIONE_OCCASIONALE', livello: null, costoOrario: 18.5 },
    };
}

/** Legge il modulo (come fa la pagina) e restituisce la richiesta di primo invio o di rettifica. */
export function preparaScheda(s) {
    const trend = s.ruolo === 'operatore' ? T.invio_scheda : T.invio_conteggi;
    const resModulo = chiama(s, 'GET', '/api/monitoraggio/schede/modulo', { trend: T.consultazione });
    if (!esitoValido(resModulo)) segnalaErroreFlusso();
    const modulo = json(resModulo);
    if (!modulo) return null;
    const q = modulo.trimestre;
    const trimestre = q.numero || q.trimestre;
    let metodo = 'POST';
    let percorso = `/api/monitoraggio/schede?anno=${q.anno}&trimestre=${trimestre}`;
    let nome = `POST /api/monitoraggio/schede (${s.ruolo})`;
    if (modulo.inviata) {
        if (!modulo.rettifica || !modulo.rettifica.aperta) {
            saltati.add(1);
            return null;
        }
        metodo = 'PUT';
        percorso = `/api/monitoraggio/schede/${modulo.inviata.id}?versione=${modulo.inviata.versione}`;
        nome = `PUT /api/monitoraggio/schede/{id} (${s.ruolo})`;
    }
    // 409: due VU con lo stesso account rettificano la stessa versione; è il blocco ottimistico, non un guasto.
    const o = { nome, corpo: datiScheda(s, modulo), attesi: [200, 201, 409], trend };
    return { o, r: richiesta(s, metodo, percorso, o) };
}

export function inviaScheda(s) {
    const p = preparaScheda(s);
    if (p) {
        const res = http.request(p.r.method, p.r.url, p.r.body, p.r.params);
        valuta(res, p.o);
        if (!esitoValido(res, p.o.attesi)) segnalaErroreFlusso();
    }
}

// ---------------------------------------------------------------- QS-03

/** Ogni 15 s un'apertura della coda; una su tre parte insieme a quattro invii. */
export function picco(data) {
    const i = exec.scenario.iterationInTest;
    if (i >= 60) return;
    const banco = sessioneDi(data, 'banco', i);
    if (i % 3 !== 0) {
        apriCoda(banco);
        return;
    }
    const k = i / 3;
    const invii = [preparaInvio(data, sessioneDi(data, 'opt', k * 2)), preparaInvio(data, sessioneDi(data, 'opt', k * 2 + 1))];
    const schede = [preparaScheda(sessioneDi(data, 'operatore', k)), preparaScheda(sessioneDi(data, 'opt', k))];
    const coda = richiesta(banco, 'GET', CODA, { nome: 'GET /banco/richieste/coda' });
    const tutte = [coda, ...invii.map((x) => x.r), ...schede.filter(Boolean).map((x) => x.r)];
    const esiti = http.batch(tutte);

    valuta(esiti[0], { trend: T.apertura_coda });
    if (esiti[0].status === 200) T.apertura_coda_con_invii.add(esiti[0].timings.duration);
    invii.forEach((invio, n) => {
        const res = esiti[1 + n];
        valuta(res, invio.o);
        const id = verificaInvio(invio, res);
        if (n === 0 && k % 5 === 0) verificaIsolamento(data, invio.s, id);
    });
    schede.filter(Boolean).forEach((p, n) => valuta(esiti[3 + n], p.o));
}

/** Le 60 "altre consultazioni" di OPT e operatori, in ordine fisso e ripetibile. */
export function consultazione(data) {
    const i = exec.scenario.iterationInTest;
    if (i >= 60) return;
    if (i % 2 === 0) consultaOpt(sessioneDi(data, 'opt', i / 2));
    else consultaOperatore(sessioneDi(data, 'operatore', (i - 1) / 2));
}

// ---------------------------------------------------------------- traffico misto

export function giornata(data) {
    const r = Math.random();
    const ruolo = r < MIX.banco ? 'banco' : r < MIX.banco + MIX.opt ? 'opt' : 'operatore';
    // Utente nuovo (prima iterazione) o cache scaduta: scarica anche le risorse statiche.
    if (RISORSE && (exec.vu.iterationInScenario === 0 || Math.random() < 0.02)) scaricaRisorse(data, ruolo);
    if (ruolo === 'banco') {
        const banco = sessioneDi(data, 'banco');
        giornataBanco(banco);
        if (Math.random() < QUOTA_ORARI) bancoOrari(data, banco);
    } else if (ruolo === 'opt') {
        const s = sessioneDi(data, 'opt');
        const inizio = Date.now();
        consultaOpt(s);
        T.percorso.add(Date.now() - inizio);
        if (Math.random() < QUOTA_ORARI) agendaOpt(data, s);
        if (SCRITTURE && Math.random() < QUOTA_INVII) {
            pensa();
            insieme(s, ['/richieste/nuova', '/api/catalogo/misure', '/api/catalogo/comuni']);
            pensa(5, 10);
            inviaRichiesta(data, s);
        }
        if (SCRITTURE && Math.random() < 0.05) inviaScheda(s);
    } else {
        const s = sessioneDi(data, 'operatore');
        const inizio = Date.now();
        consultaOperatore(s);
        T.percorso.add(Date.now() - inizio);
        if (Math.random() < QUOTA_ORARI) agendaOperatore(s);
        if (SCRITTURE && Math.random() < 0.1) inviaScheda(s);
    }
    pensa(PAUSA_MIN, PAUSA_MAX);
}

// ---------------------------------------------------------------- profilo "tutti"

const identitaAccount = (s) => String(s.email || s.chiave).trim().toLowerCase();

/**
 * Separa le sessioni uniche (una per identità distinta: banco, OPT, operatori)
 * dalle sessioni extra del Banco (ulteriori jar sulla stessa identità Banco).
 */
export function partizionaSessioni(data) {
    const uniche = [];
    const sessionePerEmail = new Map();
    const bancoExtra = [];

    for (const s of [...(data.sessioni.banco || []), ...(data.sessioni.opt || []), ...(data.sessioni.operatore || [])]) {
        const id = identitaAccount(s);
        if (!sessionePerEmail.has(id)) {
            sessionePerEmail.set(id, s);
            uniche.push(s);
        } else if (s.ruolo === 'banco') {
            bancoExtra.push(s);
        }
    }
    return { uniche, sessionePerEmail, bancoExtra };
}

/**
 * Confronta l'insieme degli account previsti con quelli presenti nelle sessioni preparate,
 * mantenendo separate le sessioni extra del Banco.
 */
export function verificaInsiemeAccount(data) {
    const { uniche, sessionePerEmail, bancoExtra } = partizionaSessioni(data);
    const hasPrevisti = Array.isArray(data.accountPrevisti) && data.accountPrevisti.length > 0;
    const previsti = hasPrevisti
        ? Array.from(new Set(data.accountPrevisti.map((e) => String(e).trim().toLowerCase())))
        : null;

    const attesiDistinti = previsti ? previsti.length : TOTALE_ACCOUNT;
    const mancanti = previsti
        ? previsti.filter((email) => !sessionePerEmail.has(email))
        : [];
    const numeroMancanti = previsti
        ? mancanti.length
        : Math.max(0, TOTALE_ACCOUNT - sessionePerEmail.size);

    return {
        uniche,
        sessionePerEmail,
        bancoExtra,
        previsti,
        mancanti,
        numeroMancanti,
        attesiDistinti,
    };
}

/**
 * Flusso sintetico completo di un utente della demo, qualunque sia il suo ruolo.
 * Restituisce true solo se tutte le consultazioni/azioni del flusso hanno avuto esito positivo.
 */
export function flussoUtente(data, s) {
    azzeraErroreFlusso();
    const inizio = Date.now();
    const percorsi = (data.risorse && data.risorse[s.ruolo]) || [];
    if (RISORSE && percorsi.length) {
        http.batch(percorsi.map((p) => richiesta(s, 'GET', p, { nome: 'GET risorse statiche', scarta: true, headers: { Accept: '*/*' } })))
            .forEach((res) => {
                valuta(res, { trend: T.statiche });
                if (!esitoValido(res)) segnalaErroreFlusso();
            });
    }
    if (s.ruolo === 'banco') {
        giornataBanco(s);
        bancoOrari(data, s);
    } else if (s.ruolo === 'opt') {
        consultaOpt(s);
        pensa();
        agendaOpt(data, s);
        if (SCRITTURE) {
            insieme(s, ['/richieste/nuova', '/api/catalogo/misure', '/api/catalogo/comuni']);
            pensa(2, 4);
            inviaRichiesta(data, s);
            inviaScheda(s);
        }
    } else {
        consultaOperatore(s);
        pensa();
        agendaOperatore(s);
        if (SCRITTURE) inviaScheda(s);
    }
    T.percorso.add(Date.now() - inizio);
    return !haErroreFlusso();
}

const visitatePerGiro = new Map();

/**
 * Passata di copertura: ogni giro esegue prima le identità distinte previste (senza wrap-around su
 * sessioni già visitate) e separatamente le eventuali sessioni extra del Banco.
 */
export function copertura(data) {
    const { uniche, sessionePerEmail, bancoExtra, previsti, attesiDistinti } = verificaInsiemeAccount(data);
    const slotPerGiro = attesiDistinti + BANCO_EXTRA;
    const i = exec.scenario.iterationInTest;
    const giro = Math.floor(i / slotPerGiro);
    const pos = i % slotPerGiro;

    if (giro >= GIRI_COPERTURA) return;

    // Slot riservati alle identità distinte previste (es. 514 account)
    if (pos < attesiDistinti) {
        const emailAttesa = previsti ? previsti[pos] : null;
        const s = emailAttesa ? sessionePerEmail.get(emailAttesa) : uniche[pos];
        if (!s) {
            accountMancanti.add(1, { giro: String(giro), email: emailAttesa || 'sconosciuto' });
            return;
        }

        const id = identitaAccount(s);
        if (!visitatePerGiro.has(giro)) visitatePerGiro.set(giro, new Set());
        const viste = visitatePerGiro.get(giro);
        if (viste.has(id)) return;
        viste.add(id);

        if (flussoUtente(data, s)) {
            utentiCoperti.add(1, { ruolo: s.ruolo });
        } else {
            consultazioniFallite.add(1, { ruolo: s.ruolo, email: id });
        }
        return;
    }

    // Slot separati per le sessioni extra del Banco (es. 4 sessioni aggiuntive)
    const idxExtra = pos - attesiDistinti;
    const extra = bancoExtra[idxExtra];
    if (!extra) return;

    if (flussoUtente(data, extra)) {
        sessioniBancoExtra.add(1);
    } else {
        consultazioniFallite.add(1, { ruolo: 'banco_extra' });
    }
}

export function scaricaRisorse(data, ruolo) {
    const percorsi = (data.risorse && data.risorse[ruolo]) || [];
    if (!percorsi.length) return;
    const s = sessioneDi(data, ruolo);
    http.batch(percorsi.map((p) => richiesta(s, 'GET', p, { nome: 'GET risorse statiche', scarta: true, headers: { Accept: '*/*' } })))
        .forEach((res) => valuta(res, { trend: T.statiche }));
}

// ---------------------------------------------------------------- operazioni pesanti del Banco

/** Esportazioni, ricerche testuali e mappa: poche ma costose per database, CPU e memoria. */
export function operazioniPesanti(data, numero) {
    const i = typeof numero === 'number' ? numero : exec.scenario.iterationInTest;
    const s = sessioneDi(data, 'banco', i);
    const t = ultimoTrimestre();
    const trimestre = `/api/monitoraggio/trimestri/${t.anno}/${t.trimestre}`;
    const scarica = (percorso, nome) => chiama(s, 'GET', percorso,
        { nome, scarta: true, timeout: '90s', headers: { Accept: '*/*' }, trend: T.esportazione });
    const cerca = (percorso, nome) => chiama(s, 'GET', percorso, { nome, scarta: true, trend: T.ricerca });
    const operazioni = [
        () => scarica(`${trimestre}/totali.xlsx`, 'GET .../totali.xlsx'),
        () => scarica(`${trimestre}/schede.zip`, 'GET .../schede.zip'),
        () => scarica('/api/opt/anagrafica.csv', 'GET /api/opt/anagrafica.csv'),
        () => cerca(`/api/richieste/archivio?testo=OPT%20sintetica%20${intero(1, 4)}&pagina=0`, 'GET /api/richieste/archivio?testo'),
        () => cerca(`/api/utenze/rubrica?ruolo=OPT&testo=sintetica%20${intero(1, 4)}`, 'GET /api/utenze/rubrica?testo'),
        () => cerca('/api/erogatori/opt/posizioni', 'GET /api/erogatori/opt/posizioni'),
        () => cerca(`${trimestre}/invii?pagina=0`, 'GET .../trimestri/{a}/{t}/invii'),
    ];
    operazioni[i % operazioni.length]();
}

/** Come giornata(), etichettata con il gradino di carico o la fase del picco. */
export function giornataEtichettata(data) {
    const secondi = (Date.now() - exec.scenario.startTime) / 1000;
    const tappe = data.tappe || [];
    let fine = 0;
    for (const tappa of tappe) {
        fine += tappa.secondi;
        if (secondi < fine) {
            exec.vu.metrics.tags.gradino = tappa.etichetta;
            break;
        }
    }
    giornata(data);
}

// ---------------------------------------------------------------- ciclo di vita completo

/** OPT invia -> Banco prende in carico e interpella -> erogatore accetta -> Banco assegna e conferma. */
export function cicloCompleto(data) {
    const banco = sessioneDi(data, 'banco');
    const opt = data.sessioni.opt.find((s) => s.email === 'opt-a@picus.test') || data.sessioni.opt[0];
    const tutti = [...data.sessioni.operatore, ...data.sessioni.opt];
    const comando = (percorso, nome, extra = {}) => chiama(banco, 'POST', percorso, { nome, trend: T.comando_banco, ...extra });
    const interrompi = (motivo) => cicliInterrotti.add(1, { motivo });

    const invio = preparaInvio(data, opt);
    Object.assign(invio.o.corpo, { misuraId: data.misuraCiclo, comuneCodice: 'napoli' });
    const r = richiesta(opt, 'POST', '/api/richieste', invio.o);
    const res = http.request(r.method, r.url, r.body, r.params);
    valuta(res, invio.o);
    const id = verificaInvio(invio, res, true);
    if (!id) return interrompi('invio');
    verificaIsolamento(data, opt, id);
    pensa(1, 2);

    if (!comando(`/api/richieste/${id}/presa-in-carico`, 'POST /api/richieste/{id}/presa-in-carico').ok) return interrompi('presa');
    const candidati = json(chiama(banco, 'GET', `/api/richieste/${id}/candidati`,
        { nome: 'GET /api/richieste/{id}/candidati', trend: T.consultazione })) || [];
    const candidato = candidati.find((c) => data.erogatori[c.erogatore.accountId]
        && data.erogatori[c.erogatore.accountId] !== opt.chiave);
    if (!candidato) {
        comando(`/api/richieste/${id}/rifiuta`, 'POST /api/richieste/{id}/rifiuta');
        return interrompi('nessun_candidato_di_prova');
    }
    const erogatore = tutti.find((s) => s.chiave === data.erogatori[candidato.erogatore.accountId]);
    const interpello = comando(`/api/richieste/${id}/contatti`, 'POST /api/richieste/{id}/contatti', {
        corpo: { erogatoreId: candidato.erogatore.accountId, ambito: candidato.erogatore.ambito }, attesi: [200, 201],
    });
    if (!interpello.ok) return interrompi('interpello');
    const contatto = json(interpello, 'id');
    pensa(1, 3);

    chiama(erogatore, 'GET', `/api/contatti-disponibilita/${contatto}`,
        { nome: 'GET /api/contatti-disponibilita/{id}', trend: T.consultazione });
    const risposta = chiama(erogatore, 'POST', `/api/contatti-disponibilita/${contatto}/risposta`,
        { nome: 'POST /api/contatti-disponibilita/{id}/risposta', corpo: { disponibile: true }, trend: T.comando_banco });
    if (!risposta.ok) return interrompi('risposta');
    if (!comando(`/api/contatti-disponibilita/${contatto}/assegnazione`, 'POST .../assegnazione').ok) return interrompi('assegnazione');

    const dataOra = `${giorno(intero(10, 60))}T10:00`;
    const accordo = candidato.erogatore.ambito === 'CENTRO_PICUS_A_DISTANZA'
        ? { modalita: 'A_DISTANZA', dataOra, link: 'https://appuntamenti.example.invalid/k6' }
        : { modalita: 'IN_PRESENZA', dataOra, luogo: 'Sede di prova', nomeReferente: 'Referente', cognomeReferente: 'Collaudo', telefonoReferente: '0810000000' };
    if (!comando(`/api/richieste/${id}/conferma`, 'POST /api/richieste/{id}/conferma', { corpo: accordo }).ok) return interrompi('conferma');
    cicli.add(1);
}

// ---------------------------------------------------------------- connessioni e sonda

/** Tiene aperto il flusso SSE di una scheda del browser. Il timeout del client è l'esito atteso. */
export function flussoSse(data) {
    const sessioni = [...data.sessioni.banco, ...data.sessioni.opt, ...data.sessioni.operatore];
    const s = sessioni[(exec.vu.idInTest - 1) % sessioni.length];
    const res = http.get(`${BASE}/api/eventi`, {
        jar: jarDi(s), timeout: '60s', responseCallback: null, redirects: 0,
        headers: { Accept: 'text/event-stream' }, responseType: 'none', tags: { name: 'GET /api/eventi (SSE)' },
    });
    const tenuto = res.error_code === 1050; // request timeout: il flusso è rimasto aperto
    sseTenuto.add(tenuto);
    if (res.status === 503) sseRifiutati.add(1);
    if (!tenuto) sleep(5);
}

/** Confronta una risorsa che salta il gateway con una che lo attraversa. */
let jarSonda;
export function sonda(data) {
    if (!jarSonda) jarSonda = nuovoJar(data.gate);
    const diretta = http.get(`${BASE}/.well-known/assetlinks.json`,
        { jar: nuovoJar(), tags: { name: 'sonda: assetlinks' }, responseCallback: http.expectedStatuses(200, 404) });
    const viaGate = http.get(`${BASE}/actuator/health`,
        { jar: jarSonda, redirects: 0, tags: { name: 'sonda: health' } });
    T.sonda_app.add(diretta.timings.duration);
    T.sonda_gate.add(viaGate.timings.duration);
}
