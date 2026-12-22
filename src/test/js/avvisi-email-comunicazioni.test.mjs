/*
 * #261 · CA-03, parte del Banco nell'interfaccia: la pagina della comunicazione inviata (/comunicazioni/{id}) mostra
 * l'esito delle email separato dall'invio in app e il pulsante che chiede di nuovo gli avvisi non riusciti.
 *
 * Catena verificata: template renderizzato dal server → modulo d'ingresso pagina-comunicazione.js, eseguito davvero
 * → dettaglio-comunicazione.js → avvisi-email.js → POST /api/comunicazioni/{id}/avvisi-email/ripetizione. La pagina
 * finta ha gli stessi agganci data-* del template reale, letti dal primo caso. I test Java della suite US-261
 * verificano via HTTP che la pagina renderizzata carichi il modulo, che le rotte rispondano e che due richieste di
 * ripetizione non producano effetti in più.
 *
 * Tecniche: classi di equivalenza sugli stati dell'avviso (NON_RIUSCITO, INVIATO); transizioni di stato del pulsante
 * «Invia di nuovo» (visibile → disabilitato con la richiesta in corso → nascosto dopo il successo); un'attivazione
 * dell'utente è simulata solo su un pulsante visibile e abilitato, come nel browser. Solo dati sintetici; fetch è
 * simulato.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { attendiChe, attendiGiri, rispostaInSospeso, seguiSubito } from './supporto/ambiente.mjs';
import { preparaPaginaComunicazione } from './supporto/pagina-comunicazione.mjs';
import { PRIMA_LETTURA_ENTRO } from '../../main/resources/static/js/aggiornamenti.js';
import { avviaComunicazione } from '../../main/resources/static/js/dettaglio-comunicazione.js';

const TEMPLATE = new URL('../../main/resources/templates/comunicazioni/dettaglio.html', import.meta.url);
const MODULO_PAGINA = new URL('../../main/resources/static/js/pagina-comunicazione.js', import.meta.url);
const ID = '0b6f2c1e-261a-4c00-8000-000000000261';
const RISCONTRI = `/api/comunicazioni/${ID}/riscontri`;
const AVVISI = `/api/comunicazioni/${ID}/avvisi-email`;
const RIPETIZIONE = `${AVVISI}/ripetizione`;
/** Prima rilettura degli avvisi rimessi in coda, come in avvisi-email.js. */
const ATTESA_RILETTURA_MS = 4000;

const OPT = { destinatarioId: '00000000-0000-4000-8000-000000002611', nomeVisualizzato: 'OPT sintetica', tipo: 'OPT', comune: 'Comune sintetico', confermataIl: null };
const OPERATORE = { destinatarioId: '00000000-0000-4000-8000-000000002612', nomeVisualizzato: 'Operatore sintetico', tipo: 'OPERATORE', comune: 'Comune sintetico', confermataIl: null };
const avviso = (riscontro, stato, tentativi) => ({
    destinatarioId: riscontro.destinatarioId, nomeVisualizzato: riscontro.nomeVisualizzato, stato, tentativi,
    aggiornatoIl: '2026-12-09T08:00:00Z'
});

/** Osservatore delle dimensioni dei campi di testo, che l'avvio della pagina collega. */
class OsservatoreMisureFinto {
    observe() {}
    unobserve() {}
    disconnect() {}
}

/**
 * Pagina del Banco con document, window, Option, gli osservatori e fetch; le risposte le decide il test per metodo e
 * indirizzo. Gli errori in console, dove l'avvio della pagina scrive le sezioni che non sono partite, restano in
 * {@code errori}.
 */
function prepara(t, rispondi) {
    const parti = preparaPaginaComunicazione(t, ID, rispondi,
        { window: new EventTarget(), ResizeObserver: OsservatoreMisureFinto });
    const erroriConsole = t.mock.method(console, 'error', () => {});
    return Object.assign(parti, {
        get errori() { return erroriConsole.mock.calls.map(({ arguments: argomenti }) => argomenti.map(String).join(' ')); }
    });
}

/** Avvisi della comunicazione con un'email non partita, letti all'apertura della pagina. */
function serverConEmailNonPartita(altro = () => undefined) {
    return (url, metodo) => {
        if (metodo === 'GET' && url === RISCONTRI) return Response.json([OPT, OPERATORE]);
        if (metodo === 'GET' && url === AVVISI) return Response.json([avviso(OPT, 'NON_RIUSCITO', 5), avviso(OPERATORE, 'INVIATO', 1)]);
        const risposta = altro(url, metodo);
        if (risposta) return risposta;
        throw new Error('richiesta non prevista: ' + metodo + ' ' + url);
    };
}

/** Clic dell'utente: nel browser un pulsante nascosto o disabilitato non riceve il clic. */
function attivaComeUtente(pulsante) {
    if (pulsante.hidden || pulsante.disabled) return false;
    pulsante.dispatchEvent({ type: 'click' });
    return true;
}

const senzaAggiornamenti = { segui: seguiSubito() };
const comandi = parti => parti.chiamate.filter(({ metodo }) => metodo !== 'GET');
const letture = (parti, url) => parti.chiamate.filter(chiamata => chiamata.metodo === 'GET' && chiamata.url === url);
const righe = parti => (parti.righe?.children ?? []).map(riga => ({
    nome: riga.children[0].children[0].textContent,
    sotto: riga.children[0].children.slice(1).map(figlio => figlio.textContent)
}));
const rigaDi = (parti, riscontro) => righe(parti).find(({ nome }) => nome === riscontro.nomeVisualizzato);
const pulsanteRipeti = parti => parti.sezioneEmail.children[1];
const esitoRipeti = parti => parti.sezioneEmail.children[2];

test('il modulo d’ingresso della pagina, eseguito, legge gli avvisi email e mostra l’esito accanto alle conferme', async t => {
    // Gli agganci data-* della pagina finta li cerca nel template riscontri-comunicazione.test.mjs.
    const html = readFileSync(TEMPLATE, 'utf8');
    assert.match(html, /<script th:src="@\{\/js\/pagina-comunicazione\.js\}" type="module"><\/script>/,
        'il template renderizzato carica il modulo d’ingresso');
    assert.match(html, /<li th:if="\$\{banco\}" data-avviso-email hidden>/, '«Avviso anche via email» solo al Banco');
    assert.match(html, /<section th:if="\$\{banco\}"[^>]*data-conferme/, 'conferme ed esiti email solo al Banco');
    const parti = prepara(t, serverConEmailNonPartita());

    t.mock.timers.enable({ apis: ['setTimeout'] });
    // Una nuova istanza del modulo d'ingresso: il suo codice di primo livello avvia la pagina come nel browser.
    await import(`${MODULO_PAGINA.href}?avvio=${Date.now()}-${Math.random()}`);
    // Senza flusso la prima lettura parte da sola dopo un secondo.
    await attendiGiri();
    t.mock.timers.tick(PRIMA_LETTURA_ENTRO);

    await attendiChe(() => letture(parti, AVVISI).length === 1, 'richiesta degli avvisi email');
    await attendiChe(() => parti.numero.textContent === '0 di 2' && rigaDi(parti, OPT)?.sotto.length === 2,
        'conferme e destinatari mostrati');
    assert.equal(letture(parti, RISCONTRI).length, 1, 'riscontri letti all’avvio');
    assert.deepEqual(rigaDi(parti, OPT).sotto, ['OPT · Comune sintetico', 'Email di avviso non inviata']);
    assert.equal(parti.sezioneEmail.hidden, false);
    assert.equal(parti.sezioneEmail.children[0].textContent, '1 email di avviso non è partita.');
    assert.equal(pulsanteRipeti(parti).hidden, false);
    assert.deepEqual(comandi(parti), [], 'aprire la pagina non spedisce nulla');
    assert.deepEqual(parti.errori.filter(riga => riga.includes('Avvio non riuscito')), [], 'tutte le sezioni partite');
});

test('email non partita: l’invio in app resta a tutti i destinatari e l’esito email è mostrato a parte', async t => {
    const parti = prepara(t, serverConEmailNonPartita());

    await avviaComunicazione(undefined, senzaAggiornamenti);

    assert.equal(parti.numero.textContent, '0 di 2', 'la comunicazione in app è di entrambi i destinatari');
    assert.deepEqual(rigaDi(parti, OPT).sotto, ['OPT · Comune sintetico', 'Email di avviso non inviata']);
    assert.deepEqual(rigaDi(parti, OPERATORE).sotto, ['Operatore · Comune sintetico'],
        'nessun errore email per chi l’ha ricevuta');
    assert.equal(parti.sezioneEmail.hidden, false);
    assert.equal(parti.sezioneEmail.children[0].textContent, '1 email di avviso non è partita.');
    assert.equal(pulsanteRipeti(parti).textContent, 'Invia di nuovo');
    assert.equal(pulsanteRipeti(parti).hidden, false);
    assert.equal(parti.avvisoEmail.hidden, false, '«Avviso anche via email»: la posta è configurata');
    assert.deepEqual(comandi(parti), [], 'aprire la pagina non spedisce nulla');
});

test('«Invia di nuovo»: una POST con CSRF, pulsante disabilitato finché risponde, poi esito e pulsante nascosto', async t => {
    // La rilettura degli avvisi rimessi in coda è a tempo: con i timer finti nessuna attesa vera resta in sospeso.
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const ripetizione = rispostaInSospeso();
    const parti = prepara(t, serverConEmailNonPartita((url, metodo) =>
        (metodo === 'POST' && url === RIPETIZIONE ? ripetizione.risposta : undefined)));
    await avviaComunicazione(undefined, senzaAggiornamenti);
    const pulsante = pulsanteRipeti(parti);

    assert.equal(attivaComeUtente(pulsante), true, 'il pulsante visibile e abilitato riceve il clic');
    await attendiChe(() => comandi(parti).length === 1, 'POST di ripetizione partita');

    assert.equal(pulsante.disabled, true, 'pulsante disabilitato mentre la richiesta è in corso');
    assert.equal(esitoRipeti(parti).getAttribute('aria-busy'), 'true', 'i puntini dell’attesa al posto del testo');
    attivaComeUtente(pulsante);
    await attendiGiri(20);
    assert.deepEqual(comandi(parti).map(({ metodo, url }) => `${metodo} ${url}`), [`POST ${RIPETIZIONE}`],
        'una seconda attivazione durante la richiesta non ne genera un’altra');
    assert.equal(comandi(parti)[0].headers['X-CSRF-TOKEN'], 'csrf-sintetico');

    ripetizione.consegna(Response.json({
        rimessiInCoda: 1, avvisi: [avviso(OPT, 'IN_CODA', 0), avviso(OPERATORE, 'INVIATO', 1)]
    }));
    await attendiChe(() => esitoRipeti(parti).textContent === '1 email rimessa in coda.', 'esito della ripetizione');

    assert.equal(pulsante.hidden, true, 'nessun avviso da ripetere dopo la richiesta');
    assert.equal(pulsante.disabled, false);
    assert.deepEqual(rigaDi(parti, OPT).sotto, ['OPT · Comune sintetico'], 'l’errore sparisce con l’avviso in coda');
    assert.equal(parti.numero.textContent, '0 di 2', 'la ripetizione non tocca invio in app e conferme');
    assert.equal(comandi(parti).length, 1, 'solo la ripetizione: nessun nuovo invio di comunicazione');

    // Lasciata la pagina, la rilettura degli avvisi ancora in coda non parte più.
    parti.pagina.isConnected = false;
    t.mock.timers.tick(ATTESA_RILETTURA_MS);
    await attendiGiri(20);
    assert.equal(letture(parti, AVVISI).length, 1, 'nessuna rilettura degli avvisi dopo aver lasciato la pagina');
});
