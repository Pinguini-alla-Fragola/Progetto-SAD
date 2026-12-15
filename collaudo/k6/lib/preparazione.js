import http from 'k6/http';
import { fail, sleep } from 'k6';
import exec from 'k6/execution';
import { BASE, GATE_EMAIL, GATE_PASSWORD, PASSWORD, ACCOUNT, SESSIONI, SCRITTURE, ABILITA_RETTIFICHE, PROFILO,
    ACCOUNT_ESTESI, FLUSSI_SSE, RISORSE, BANCO_EXTRA } from './config.js';
import { CON_PASSWORD_DI_SERIE, MISURE_FIXTURE } from './dati.js';
import { nuovoJar, cookieDi, chiama, json } from './client.js';
import { T, dati, archivioPrima, archivioDopo, rettificheDaVerificare } from './metriche.js';

function accessoGateway() {
    if (!GATE_EMAIL) return {};
    const jar = nuovoJar();
    const res = http.post(`${BASE}/invito/login`, JSON.stringify({ email: GATE_EMAIL, password: GATE_PASSWORD }),
        { jar, headers: { 'Content-Type': 'application/json', Origin: BASE }, redirects: 0, tags: { name: 'POST /invito/login' } });
    if (res.status !== 204) {
        fail(`Accesso al gateway fallito (${res.status}, Retry-After ${res.headers['Retry-After'] || '-'}). `
            + 'Controlla GATE_EMAIL e GATE_PASSWORD. Il limite è di 8 tentativi ogni 5 minuti per email.');
    }
    // Cookie dal jar e, in più, quelli dichiarati nella risposta: un gateway può scriverli con un Path diverso da "/",
    // nel qual caso il jar non li restituirebbe per le pagine dell'applicazione.
    const cookie = cookieDi(jar);
    for (const [nome, valori] of Object.entries(res.cookies || {})) {
        if (!(nome in cookie) && valori.length) cookie[nome] = valori[0].value;
    }
    if (!Object.keys(cookie).length) {
        fail('Il gateway ha risposto 204 ma non ha impostato nessun cookie: le richieste successive verrebbero rifiutate.');
    }
    console.log(`Gateway /invito: accesso riuscito (cookie: ${Object.keys(cookie).join(', ')}).`);
    return cookie;
}

function accedi(ruolo, email, indice, gate) {
    const jar = nuovoJar(gate);
    const csrf = () => http.get(`${BASE}/api/auth/csrf`, { jar, headers: { Accept: 'application/json' }, redirects: 0 });
    let res = csrf();
    if (res.status !== 200) {
        const nomi = Object.keys(gate);
        let causa = 'PICUS non è raggiungibile o non risponde.';
        if ([301, 302, 401, 403].includes(res.status)) {
            causa = GATE_EMAIL
                ? `Il gateway /invito rifiuta la richiesta pur con l'accesso fatto (cookie inviati: ${nomi.join(', ') || 'nessuno'}).`
                : 'Il gateway /invito richiede l\'accesso: imposta GATE_EMAIL e GATE_PASSWORD (non risultano impostate).';
        }
        fail(`GET /api/auth/csrf -> ${res.status}${res.error ? ` (${res.error})` : ''}. ${causa} `
            + `Location: ${res.headers.Location || '-'}; WWW-Authenticate: ${res.headers['Www-Authenticate'] || '-'}; `
            + `corpo: ${String(res.body || '').replace(/\s+/g, ' ').slice(0, 200)}`);
    }
    const prima = res.json();
    const entra = () => http.post(`${BASE}/api/auth/login`, JSON.stringify({ email, password: PASSWORD }), {
        jar,
        redirects: 0,
        tags: { name: 'POST /api/auth/login' },
        headers: { 'Content-Type': 'application/json', Accept: 'application/json', [prima.headerName]: prima.token },
    });
    res = entra();
    for (let tentativo = 0; res.status === 429 && tentativo < 3; tentativo++) {
        const attesa = Number(res.headers['Retry-After']) || 300;
        console.log(`Limite di accessi per IP: attendo ${attesa} s (sessione ${indice}).`);
        sleep(attesa + 1);
        res = entra();
    }
    if (res.status === 429) fail('Limite di accessi ancora attivo: rilancia più tardi o riduci SESSIONI.');
    if (res.status !== 204) return null;
    T.login.add(res.timings.duration);
    const dopo = csrf().json(); // il token cambia con la nuova sessione
    return { chiave: `${ruolo}-${indice}`, ruolo, email, cookie: cookieDi(jar), csrf: dopo.token, csrfHeader: dopo.headerName };
}

export function prepara() {
    if (!PASSWORD) fail('Manca PICUS_PASSWORD (password degli account di prova di PICUS).');
    const gate = accessoGateway();

    const elenco = pianoSessioni();
    const accountPrevisti = Array.from(new Set(elenco.map((x) => x.email)));
    const sessioni = { banco: [], opt: [], operatore: [] };
    const scartati = new Set();
    for (let i = 0; i < elenco.length; i++) {
        const { ruolo, email } = elenco[i];
        if (scartati.has(email)) continue;
        const s = accedi(ruolo, email, i, gate);
        if (!s) {
            if (ACCOUNT_ESTESI && !CON_PASSWORD_DI_SERIE.has(email)) {
                fail(`${email} non può accedere: sulla demo servono la PR #695 (password a tutte le OPT) e, per gli operatori `
                    + 'da 04 a 60, strumenti/abilita-account-simulazione.sql sul server. In alternativa togli ACCOUNT_ESTESI.');
            }
            scartati.add(email);
            console.warn(`Accesso rifiutato per ${email}: account escluso.`);
            continue;
        }
        sessioni[ruolo].push(s);
    }
    for (const ruolo of Object.keys(sessioni)) {
        if (!sessioni[ruolo].length) fail(`Nessuna sessione per il ruolo ${ruolo}: controlla PICUS_PASSWORD e ACCOUNT_*.`);
    }

    const accountEsclusi = Array.from(scartati);
    if (accountEsclusi.length) {
        console.warn(`Account esclusi in preparazione (${accountEsclusi.length}/${accountPrevisti.length}): ${accountEsclusi.join(', ')}`);
    }

    const banco = sessioni.banco[0];
    const misure = json(chiama(banco, 'GET', '/api/catalogo/misure')) || [];
    const comuni = json(chiama(banco, 'GET', '/api/catalogo/comuni')) || [];
    if (!misure.length || !comuni.length) fail('Catalogo vuoto: servono misure attive e comuni.');
    // Le misure della fixture si cercano per codice e NON si sostituiscono mai: idMisure (codice -> id, serializzabile)
    // contiene solo quelle presenti nel catalogo attivo. Per i flussi generici (ciclo di vita) c'è il ripiego misuraCiclo.
    const codiceDi = (m) => m.codice || (m.dati && m.dati.codice);
    const idMisure = {};
    for (const codice of MISURE_FIXTURE) {
        const m = misure.find((x) => codiceDi(x) === codice);
        if (m) idMisure[codice] = m.id;
    }
    const misuraGenerica = misure.find((m) => codiceDi(m) === 'M01') || misure[0];

    // Id degli account erogatori di prova, per completare il ciclo di vita di una richiesta.
    const erogatori = {};
    const cercati = new Set();
    for (const ruolo of ['operatore', 'opt']) {
        for (const s of sessioni[ruolo]) {
            if (cercati.has(s.email)) continue;
            cercati.add(s.email);
            const res = chiama(banco, 'GET', `/api/utenze/account?testo=${encodeURIComponent(s.email)}&dimensione=5`,
                { nome: 'GET /api/utenze/account?testo' });
            const voce = (json(res, 'elementi') || []).find((a) => a.email === s.email);
            if (voce) erogatori[voce.id] = s.chiave;
        }
    }

    // Volume dei dati: QS-03 richiede 450 OPT, 2.000 richieste e 100 operatori.
    const coda = json(chiama(banco, 'GET', '/banco/richieste/coda?dimensione=1')) || {};
    const archivio = json(chiama(banco, 'GET', '/api/richieste/archivio?dimensione=1')) || {};
    const account = (testo) => json(chiama(banco, 'GET', `/api/utenze/rubrica?ruolo=${testo}&dimensione=1`,
        { nome: 'GET /api/utenze/rubrica' }), 'totale') || 0;
    const volume = {
        richieste: (coda.totale || 0) + ((archivio.pagina && archivio.pagina.totale) || (archivio.conteggi && archivio.conteggi.tutti) || 0),
        opt: account('OPT'),
        operatori: account('OPERATORE'),
    };
    dati.richieste.add(volume.richieste);
    dati.opt.add(volume.opt);
    dati.operatori.add(volume.operatori);

    const rettifiche = SCRITTURE && ABILITA_RETTIFICHE ? apriRettifiche(banco) : [];
    const risorse = RISORSE ? scopriRisorse(sessioni) : {};
    const distinti = new Set(Object.values(sessioni).flat().map((x) => x.email)).size;
    const aperte = Object.values(sessioni).flat().length;
    const capienza = Math.min(distinti * 10, aperte * 5, 1000);
    if (FLUSSI_SSE > capienza) {
        console.warn(`FLUSSI_SSE=${FLUSSI_SSE} supera i ${capienza} flussi che PICUS tiene con queste sessioni `
            + '(5 per sessione, 10 per account, 1000 in tutto): gli eccedenti risulteranno non tenuti.');
    }
    const emailDi = {};
    for (const s of Object.values(sessioni).flat()) emailDi[s.chiave] = s.email;
    const base = {
        emailDi,
        risorse,
        sessioni,
        accountPrevisti,
        accountEsclusi,
        sessioniBancoExtra: Math.max(0, sessioni.banco.length - 1),
        misure: misure.map((m) => m.id),
        idMisure,
        misuraCiclo: misuraGenerica.id,
        comuni: comuni.map((c) => c.codice),
        erogatori,
        gate,
        rettifiche,
    };
    archivioPrima.add(totaleRichiesteOpt(sessioni));

    console.log(`[${PROFILO}] sessioni: banco=${sessioni.banco.length} opt=${sessioni.opt.length} operatore=${sessioni.operatore.length} `
        + `(distinti=${distinti}/${accountPrevisti.length}); dati: ${volume.richieste} richieste, ${volume.opt} OPT, ${volume.operatori} operatori; scritture=${SCRITTURE}`);
    return base;
}

/** Elenco ordinato degli accessi da fare: un ruolo per volta, così ogni taglio ha tutti i ruoli. */
function pianoSessioni() {
    const voci = (ruolo) => ACCOUNT[ruolo].map((email) => ({ ruolo, email }));
    const [banco, opt, operatore] = ['banco', 'opt', 'operatore'].map(voci);
    if (PROFILO === 'tutti') {
        // Ogni account della demo una volta (un ruolo per volta), più qualche sessione aggiuntiva del Banco.
        return [...banco, ...opt, ...operatore, ...Array.from({ length: BANCO_EXTRA }, () => banco[0])];
    }
    if (!ACCOUNT_ESTESI) {
        const tutte = [...banco, ...opt, ...operatore];
        return Array.from({ length: Math.max(SESSIONI, tutte.length) }, (_, i) => tutte[i % tutte.length]);
    }
    // Account estesi: un operatore ogni sette OPT, più qualche sessione del Banco (che ha un account solo).
    const piano = [banco[0], opt[0], operatore[0]];
    const quanti = Math.max(SESSIONI, 8);
    for (let i = 1, o = 1; piano.length < quanti && (i < opt.length || o < operatore.length); ) {
        if (o % 2 === 0 && piano.length < quanti) piano.push(banco[0]);
        for (let n = 0; n < 7 && i < opt.length && piano.length < quanti; n++) piano.push(opt[i++]);
        if (o < operatore.length && piano.length < quanti) piano.push(operatore[o++]);
    }
    return piano;
}

/** CSS, JS e immagini che il browser scarica per la pagina di ogni ruolo, import dei moduli compresi. */
function scopriRisorse(sessioni) {
    const risorse = {};
    const lette = {};
    const leggi = (s, percorso) => {
        if (lette[percorso] === undefined) {
            const res = http.get(BASE + percorso, { jar: nuovoJar(s.cookie), redirects: 0, tags: { name: 'preparazione: risorse' } });
            lette[percorso] = res.status === 200 ? String(res.body) : '';
        }
        return lette[percorso];
    };
    const unisci = (da, relativo) => {
        const parti = da.split('/').slice(0, -1);
        for (const p of relativo.split('/')) {
            if (p === '..') parti.pop();
            else if (p !== '.') parti.push(p);
        }
        return parti.join('/');
    };
    for (const [ruolo, elenco] of Object.entries(sessioni)) {
        const s = elenco[0];
        const html = leggi(s, `/${ruolo}/dashboard`);
        const coda = (html.match(/(?:src|href)="\/[^"]+\.(?:js|css|png|svg|webp|jpg|woff2)(?:\?[^"]*)?"/g) || [])
            .map((m) => m.slice(m.indexOf('"') + 1, -1));
        const viste = new Set(coda);
        while (coda.length && viste.size < 200) {
            const percorso = coda.shift();
            if (!/\.js(\?|$)/.test(percorso)) continue;
            for (const m of leggi(s, percorso).match(/(?:from|import)\s*['"]\.{1,2}\/[^'"]+['"]/g) || []) {
                const dipendenza = unisci(percorso, m.split(/['"]/)[1]);
                if (!viste.has(dipendenza)) { viste.add(dipendenza); coda.push(dipendenza); }
            }
        }
        risorse[ruolo] = Array.from(viste);
        console.log(`Risorse statiche ${ruolo}: ${viste.size}`);
    }
    return risorse;
}

/** Somma delle richieste delle OPT di prova (una sessione per account). */
function totaleRichiesteOpt(sessioni) {
    const visti = new Set();
    let totale = 0;
    for (const s of sessioni.opt) {
        if (visti.has(s.email)) continue;
        visti.add(s.email);
        totale += json(chiama(s, 'GET', '/api/richieste/mie?dimensione=1', { nome: 'GET /api/richieste/mie' }), 'totale') || 0;
    }
    return totale;
}

// Senza una finestra di rettifica aperta ogni account invia una sola scheda per trimestre.
// Di ogni configurazione si conserva la versione prodotta dalla suite (risposta del PUT di apertura): è l'unica
// precondizione con cui il ripristino può scrivere senza sovrascrivere decisioni successive del Banco.
function apriRettifiche(banco) {
    const aperte = [];
    for (const tipo of ['opt', 'schede']) {
        const percorso = `/api/monitoraggio/configurazione-${tipo}`;
        const attuale = json(chiama(banco, 'GET', percorso));
        if (!attuale) {
            console.warn(`[rettifiche] configurazione-${tipo} non leggibile: finestra non aperta.`);
            continue;
        }
        const res = chiama(banco, 'PUT', percorso, {
            corpo: { correzioniAbilitate: true, scadenzaCorrezioni: null, versioneRecord: attuale.versioneRecord },
        });
        if (res.ok) {
            const nuova = json(res);
            const versione = nuova && nuova.versioneRecord !== undefined ? nuova.versioneRecord : null;
            aperte.push({ tipo, percorso, attuale, versioneSuite: versione });
        } else if (res.status === 0 || res.status >= 500) {
            // Esito incerto: la modifica potrebbe essere stata applicata. Non si scrive nulla, si segnala.
            aperte.push({ tipo, percorso, attuale, versioneSuite: null, incerto: true });
        } else {
            console.warn(`[rettifiche] apertura di configurazione-${tipo} rifiutata (HTTP ${res.status}): nulla da ripristinare.`);
        }
    }
    return aperte;
}

function rettificaDaVerificare(tipo, motivo) {
    rettificheDaVerificare.add(1);
    console.warn(`[rettifiche] DA VERIFICARE configurazione-${tipo}: ${motivo}. La suite non ha sovrascritto nulla.`);
}

export function smonta(data) {
    const banco = data.sessioni.banco[0];
    sleep(2);
    archivioDopo.add(totaleRichiesteOpt(data.sessioni));
    for (const r of data.rettifiche || []) {
        if (r.versioneSuite === null || r.versioneSuite === undefined) {
            rettificaDaVerificare(r.tipo, r.incerto ? "esito dell'apertura incerto"
                : "il server non ha restituito la versione prodotta dall'apertura");
            continue;
        }
        const lettura = chiama(banco, 'GET', r.percorso);
        const ora = lettura.ok ? json(lettura) : undefined;
        if (!ora) {
            rettificaDaVerificare(r.tipo, `configurazione non leggibile al termine (HTTP ${lettura.status})`);
            continue;
        }
        if (ora.versioneRecord !== r.versioneSuite) {
            rettificaDaVerificare(r.tipo, `modificata dopo l'apertura (versione ${r.versioneSuite} -> ${ora.versioneRecord}); `
                + 'valori più recenti lasciati intatti');
            continue;
        }
        const res = chiama(banco, 'PUT', r.percorso, {
            corpo: {
                correzioniAbilitate: r.attuale.correzioniAbilitate,
                scadenzaCorrezioni: r.attuale.scadenzaCorrezioni,
                versioneRecord: r.versioneSuite, // solo la versione prodotta dalla suite
            },
        });
        if (!res.ok) rettificaDaVerificare(r.tipo, `ripristino non riuscito (HTTP ${res.status})`);
    }
}

export const sessioneDi = (data, ruolo, i = exec.vu.idInTest + exec.scenario.iterationInTest) =>
    data.sessioni[ruolo][i % data.sessioni[ruolo].length];
