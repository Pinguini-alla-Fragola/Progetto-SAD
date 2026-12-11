/**
 * #263 / #282 · Badge delle richieste di disponibilità in attesa nell'area OPT: test black box (#283).
 *
 * I moduli sono quelli reali; fetch e EventSource sono simulati e si osserva ciò che l'utente percepisce
 * (numero del badge, visibilità, testo per i lettori di schermo, righe dell'elenco) e le richieste inviate.
 * Il markup del badge (posizione nella scheda, attributi di accessibilità, stato iniziale nascosto) si
 * verifica sulla pagina resa dal server in ContatoreDisponibilitaInAttesaIntegrazioneTest; qui il documento
 * finto ne riproduce la struttura che conta.
 *
 * Ogni test usa contatti suoi: la lettura condivisa degli avvisi ricorda i contatti già risposti.
 * L'unico test che apre il flusso degli aggiornamenti è AC2: la pagina ha un solo flusso e ogni file di
 * test gira in un processo proprio. I timer sono simulati, così nessun timer della pagina resta appeso.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiChe, prossimoGiro, sostituisciGlobali } from './supporto/ambiente.mjs';

const avviso = (tipo, contattoId, registratoIl = '2026-10-01T08:00:00Z') =>
    ({ id: tipo + '-' + contattoId, tipo, richiestaId: 'r-' + contattoId, contattoId, registratoIl });
const dettaglio = (id, esito, { rispondibile = esito === 'IN_ATTESA', inviatoIl = '2026-10-01T08:00:00Z' } = {}) => ({
    contatto: { id, richiestaId: 'r-' + id, erogatoreId: 'erogatore', ambito: 'STESSO_COMUNE', esito, inviatoIl },
    misuraId: 1, nomeMisura: 'Ascolto ' + id, tipoDestinatario: 'PERSONA', comuneCodice: 'napoli', rispondibile,
    assegnato: false
});

/**
 * La struttura che conta del template: l'elenco delle schede con il badge nel pulsante delle disponibilità,
 * il testo per i lettori di schermo accanto, il pannello delle disponibilità nascosto come quando è
 * selezionata «Richieste inviate». Il badge parte nascosto, come esce dal server.
 */
function installaDocumento(t) {
    const body = new NodoFinto('body');
    const elencoSchede = new NodoFinto('div');
    const schedaDisponibilita = new NodoFinto('button', { id: 'richieste-tab-assegnazioni' });
    const badge = new NodoFinto('span', { id: 'contatore-disponibilita' });
    badge.hidden = true;
    schedaDisponibilita.append(badge);
    elencoSchede.append(schedaDisponibilita);
    const attesa = new NodoFinto('span', { id: 'attesa-disponibilita' });
    const pannello = new NodoFinto('div', { id: 'richieste-view-assegnazioni' });
    pannello.hidden = true;
    const conteggio = new NodoFinto('span');
    conteggio.dataset = { conteggio: 'assegnazioni' };
    const stato = new NodoFinto('p', { id: 'stato-disponibilita' });
    const box = new NodoFinto('div', { id: 'assegnazioni', classe: 'picus-list' });
    pannello.append(conteggio, stato, box);
    body.append(elencoSchede, attesa, pannello);
    const doc = {
        body,
        activeElement: null,
        addEventListener() {},
        getElementById: id => body.querySelector('#' + id),
        querySelector: selettore => body.querySelector(selettore),
        querySelectorAll: selettore => body.querySelectorAll(selettore),
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { textContent: String(testo) })
    };
    // Le opzioni della dimensione di pagina nell'elenco.
    const Option = function Option(testo, valore) { return Object.assign(new NodoFinto('option'), { textContent: testo, value: valore }); };
    sostituisciGlobali(t, { document: doc, Option });
    return { doc, box, badge, attesa, pannello, schedaDisponibilita, conteggio };
}

/**
 * fetch finto che si comporta come il server: gli avvisi e i dettagli dei contatti si possono cambiare fra una
 * lettura e l'altra. Un contatto assente dai dettagli è un contatto che il server omette perché di altri.
 * `risposte` registra i POST delle risposte; `letture` le letture in blocco dei contatti.
 */
function serverFinto(t, { avvisi, contatti }) {
    const server = {
        avvisi,
        contatti: new Map(contatti.map(contatto => [contatto.contatto.id, contatto])),
        risposte: [],
        letture: []
    };
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        if (url === '/api/avvisi') return Response.json(server.avvisi);
        if (url === '/api/catalogo/comuni') return Response.json([{ codice: 'napoli', nome: 'Napoli' }]);
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
        if (url.startsWith('/api/contatti-disponibilita?ids=')) {
            const ids = decodeURIComponent(url.split('?ids=')[1]).split(',');
            server.letture.push(ids);
            return Response.json(ids.map(id => server.contatti.get(id)).filter(Boolean));
        }
        const trovato = url.match(/^\/api\/contatti-disponibilita\/([^/]+)\/risposta$/);
        if (trovato) {
            const corpo = JSON.parse(opzioni.body);
            server.risposte.push({ id: trovato[1], ...corpo });
            const aggiornato = dettaglio(trovato[1], corpo.disponibile ? 'DISPONIBILE' : 'NON_DISPONIBILE');
            server.contatti.set(trovato[1], aggiornato);
            return Response.json(aggiornato.contatto);
        }
        throw new Error('Lettura inattesa: ' + url);
    });
    return server;
}

let giro = 0;
/** Ogni test ha il suo modulo: l'elenco non ricorda la firma dell'elenco mostrato da un altro test. */
const modulo = () => import('../../main/resources/static/js/avvisi-disponibilita-area.js?giro=' + ++giro);
const testi = nodo => nodo.discendenti().map(figlio => figlio.textContent);

/** Contatti numerati con il prefisso del test, tutti in attesa. */
const inAttesa = (prefisso, quanti) => Array.from({ length: quanti }, (_, i) => dettaglio(`${prefisso}${i + 1}`, 'IN_ATTESA'));
const avvisiDi = contatti => contatti.map(({ contatto }) => avviso('RICHIESTA_DISPONIBILITA', contatto.id));

/** Pagina con i contatti indicati, tutti con il proprio avviso di richiesta, già letta una volta. */
async function paginaConContatti(t, contatti) {
    const pagina = installaDocumento(t);
    const server = serverFinto(t, { avvisi: avvisiDi(contatti), contatti });
    const { caricaAvvisi } = await modulo();
    await caricaAvvisi();
    return { ...pagina, server, caricaAvvisi };
}

/** EventSource finto: il test sceglie quali eventi arrivano sul flusso degli aggiornamenti. */
class FlussoFinto extends EventTarget {
    static aperti = [];
    readyState = 1;

    constructor(percorso) {
        super();
        this.percorso = percorso;
        FlussoFinto.aperti.push(this);
    }

    close() { this.readyState = 2; }

    invia(nome, dati = {}) {
        const evento = new Event(nome);
        evento.data = JSON.stringify(dati);
        this.dispatchEvent(evento);
    }
}

// ------------------------------------------------------------------ AC1

test('AC1 - con richieste in attesa il badge mostra il totale accanto alla scheda, anche con il suo pannello nascosto', async t => {
    const { badge, pannello, schedaDisponibilita } = await paginaConContatti(t, inAttesa('a', 3));

    assert.equal(pannello.hidden, true, 'è selezionata un\'altra scheda');
    assert.equal(badge.hidden, false);
    assert.equal(badge.textContent, '3');
    assert.ok(schedaDisponibilita.contains(badge), 'il badge è nella scheda delle disponibilità');
    assert.equal(pannello.contains(badge), false, 'il badge non dipende dal pannello selezionato');
});

test('AC1 - senza richieste il badge resta nascosto e senza numero', async t => {
    const { badge } = await paginaConContatti(t, []);

    assert.equal(badge.hidden, true);
    assert.equal(badge.textContent, '');
});

// ------------------------------------------------------------------ AC2

test('AC2 - una nuova richiesta aumenta il numero quando i dati si aggiornano da soli, senza ricaricare né rispondere', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    sostituisciGlobali(t, { EventSource: FlussoFinto });
    const { badge, attesa } = installaDocumento(t);
    const contatti = inAttesa('b', 2);
    const server = serverFinto(t, { avvisi: avvisiDi(contatti), contatti });
    const { avviaAggiornamenti, ACCORPAMENTO } = await import('../../main/resources/static/js/aggiornamenti.js');
    const { caricaAvvisi, avviaAggiornamentoDisponibilita } = await modulo();
    avviaAggiornamentoDisponibilita();
    avviaAggiornamenti();
    await caricaAvvisi();
    assert.equal(badge.textContent, '2');
    assert.equal(FlussoFinto.aperti.length, 1, 'la pagina ha aperto il flusso degli aggiornamenti');
    const [flusso] = FlussoFinto.aperti;

    // Il Banco interpella la OPT: il server segnala il contatto e le notifiche.
    const nuovo = dettaglio('b3', 'IN_ATTESA');
    server.contatti.set('b3', nuovo);
    server.avvisi = [...server.avvisi, avviso('RICHIESTA_DISPONIBILITA', 'b3', '2026-10-02T08:00:00Z')];
    flusso.invia('contatti', { id: 'b3' });
    flusso.invia('notifiche');
    t.mock.timers.tick(ACCORPAMENTO);
    await attendiChe(() => badge.textContent === '3', 'il numero è aumentato da solo');

    assert.equal(badge.hidden, false);
    assert.match(attesa.textContent, /^3 richieste di disponibilità in attesa$/);
    assert.deepEqual(server.risposte, [], 'nessuna azione della OPT');
});

test('AC2 - la lettura dopo la nuova richiesta conta il nuovo contatto una volta e non cambia gli altri', async t => {
    const { badge, server, caricaAvvisi } = await paginaConContatti(t, inAttesa('c', 1));
    assert.equal(badge.textContent, '1');

    server.contatti.set('c2', dettaglio('c2', 'IN_ATTESA'));
    server.avvisi = [...server.avvisi, avviso('RICHIESTA_DISPONIBILITA', 'c2', '2026-10-02T08:00:00Z')];
    await caricaAvvisi();

    assert.equal(badge.textContent, '2');
    assert.deepEqual(server.letture.at(-1), ['c1', 'c2'], 'i contatti si leggono insieme, una volta ciascuno');
});

// ------------------------------------------------------------------ AC3

// L'apertura della scheda e del dettaglio non tocca il badge: la lettura dei dati è la stessa. Il passo con
// la richiesta HTTP del dettaglio e della pagina è provato dal test Java ac3_consultareNonCambiaIlTotale.
test('AC3 - rileggere gli stessi dati lascia invariati numero, visibilità e testo del badge', async t => {
    const { badge, attesa, caricaAvvisi } = await paginaConContatti(t, inAttesa('d', 2));

    const prima = [badge.textContent, badge.hidden, attesa.textContent];
    await caricaAvvisi();
    await caricaAvvisi();

    assert.deepEqual([badge.textContent, badge.hidden, attesa.textContent], prima);
    assert.equal(badge.textContent, '2');
});

for (const [risposta, esito] of [[true, 'Disponibile'], [false, 'Non disponibile']]) {
    test(`AC3 - la risposta «${esito}» confermata toglie la richiesta dal numero`, async t => {
        const { badge, box, server, caricaAvvisi } = await paginaConContatti(t, inAttesa(risposta ? 'e' : 'f', 2));
        assert.equal(badge.textContent, '2');

        const [riga] = box.querySelectorAll('.domanda-disponibilita');
        const pulsante = riga.querySelectorAll('button').find(p => p.dataset.disponibile === String(risposta));
        await pulsante.dispatch('click');
        await prossimoGiro();
        await caricaAvvisi();

        assert.deepEqual(server.risposte, [{ id: `${risposta ? 'e' : 'f'}1`, disponibile: risposta }]);
        assert.equal(badge.textContent, '1');
        assert.equal(badge.hidden, false);
    });
}

test('AC3 - il ritiro del Banco e la chiusura della pratica tolgono la richiesta al successivo aggiornamento', async t => {
    const { badge, server, caricaAvvisi } = await paginaConContatti(t, inAttesa('g', 3));
    assert.equal(badge.textContent, '3');

    server.contatti.set('g1', dettaglio('g1', 'RITIRATO'));
    server.avvisi = [...server.avvisi, avviso('CONTATTO_RITIRATO', 'g1', '2026-10-02T09:00:00Z')];
    await caricaAvvisi();
    assert.equal(badge.textContent, '2', 'dopo il ritiro');

    server.contatti.set('g2', dettaglio('g2', 'IN_ATTESA', { rispondibile: false }));
    await caricaAvvisi();
    assert.equal(badge.textContent, '1', 'dopo la chiusura della pratica');
});

test('AC3 - a zero il badge scompare, annuncia l\'assenza di richieste e lo storico resta nell\'elenco', async t => {
    const { badge, attesa, box, server, caricaAvvisi } = await paginaConContatti(t, inAttesa('h', 2));
    assert.equal(badge.hidden, false);

    server.contatti.set('h1', dettaglio('h1', 'DISPONIBILE'));
    server.contatti.set('h2', dettaglio('h2', 'RITIRATO'));
    await caricaAvvisi();

    assert.equal(badge.hidden, true);
    assert.equal(badge.textContent, '');
    assert.match(attesa.textContent, /^Nessuna richiesta di disponibilità in attesa$/);
    assert.equal(box.querySelectorAll('.risposta-disponibilita').length, 2, 'le due richieste restano tra le già risposte');
    assert.equal(box.querySelectorAll('.domanda-disponibilita').length, 0);
});

// ------------------------------------------------------------------ AC4

test('AC4 - il totale conta una sola volta ogni contatto e solo le richieste di disponibilità del destinatario', async t => {
    const { badge } = installaDocumento(t);
    const contatti = [dettaglio('i1', 'IN_ATTESA'), dettaglio('i2', 'IN_ATTESA'), dettaglio('i3', 'DISPONIBILE'),
        dettaglio('i4', 'NON_DISPONIBILE')];
    const server = serverFinto(t, {
        avvisi: [
            avviso('RICHIESTA_DISPONIBILITA', 'i1'), avviso('RICHIESTA_DISPONIBILITA', 'i1'),
            avviso('RISPOSTA_TARDIVA', 'i1'), avviso('RICHIESTA_DISPONIBILITA', 'i2'),
            avviso('RICHIESTA_DISPONIBILITA', 'i3'), avviso('RICHIESTA_DISPONIBILITA', 'i4'),
            avviso('RICHIESTA_ANNULLATA', 'i5')
        ],
        contatti
    });
    const { caricaAvvisi } = await modulo();

    await caricaAvvisi();

    assert.equal(badge.textContent, '2', 'i1 con tre avvisi conta una volta; già risposti e annullamenti non contano');
    assert.deepEqual(server.letture, [['i1', 'i2', 'i3', 'i4']], 'ogni contatto si legge una sola volta');
});

test('AC4 - un contatto che il server non restituisce perché di un altro account non entra nel totale', async t => {
    const { badge } = installaDocumento(t);
    const mio = dettaglio('j1', 'IN_ATTESA');
    serverFinto(t, {
        avvisi: [avviso('RICHIESTA_DISPONIBILITA', 'j1'), avviso('RICHIESTA_DISPONIBILITA', 'j2')],
        contatti: [mio]
    });
    const { caricaAvvisi } = await modulo();

    await caricaAvvisi();

    assert.equal(badge.textContent, '1');
});

test('AC4 - le richieste inviate dalla OPT e quelle destinate ad altri non arrivano come avvisi: totale zero', async t => {
    const { badge } = installaDocumento(t);
    serverFinto(t, { avvisi: [avviso('RISPOSTA_DISPONIBILE', 'k1'), avviso('RICHIESTA_RIFIUTATA', 'k2')], contatti: [] });
    const { caricaAvvisi } = await modulo();

    await caricaAvvisi();

    assert.equal(badge.hidden, true);
    assert.equal(badge.textContent, '');
});

test('AC4 - ricerca e paginazione dell\'elenco delle già risposte non modificano il totale del badge', async t => {
    const risposte = Array.from({ length: 25 }, (_, i) => dettaglio(`lr${String(i).padStart(2, '0')}`, 'DISPONIBILE'));
    const { badge, box, conteggio } = await paginaConContatti(t, [...inAttesa('l', 3), ...risposte]);

    assert.equal(badge.textContent, '3', 'solo le tre richieste in attesa');
    assert.equal(conteggio.textContent, '28', 'l\'intestazione conta tutte le richieste ricevute');
    const elenco = box.querySelector('#assegnazioni-risposte');
    assert.ok(elenco, 'le già risposte hanno il loro elenco');
    // Le righe restano nel DOM e la lista nasconde quelle fuori dalla pagina o dalla ricerca.
    const visibili = () => elenco.querySelectorAll('.risposta-disponibilita').filter(riga => !riga.hidden).length;
    assert.equal(visibili(), 10, 'prima pagina da dieci righe');

    const ricerca = elenco.querySelector('input.form-control');
    ricerca.value = 'lr03';
    await ricerca.dispatch('input');
    assert.equal(visibili(), 1, 'la ricerca restringe l\'elenco');
    assert.equal(badge.textContent, '3', 'la ricerca non cambia il totale');

    ricerca.value = '';
    await ricerca.dispatch('input');
    const successiva = elenco.querySelectorAll('button').find(pulsante => pulsante.textContent === 'Successiva');
    assert.ok(successiva, 'con venticinque righe l\'elenco ha più pagine');
    await successiva.dispatch('click');
    assert.equal(visibili(), 10, 'seconda pagina');
    assert.ok(testi(elenco).includes('Pagina 2 di 3'));
    assert.equal(badge.textContent, '3', 'cambiare pagina non cambia il totale');
    assert.equal(badge.hidden, false);
});

// ------------------------------------------------------------------ AC5

test('AC5 - il testo per i lettori di schermo dice il totale a parole, al singolare e al plurale', async t => {
    const { attesa, badge, server, caricaAvvisi } = await paginaConContatti(t, inAttesa('m', 2));

    assert.equal(attesa.textContent, '2 richieste di disponibilità in attesa');

    server.contatti.set('m1', dettaglio('m1', 'NON_DISPONIBILE'));
    await caricaAvvisi();
    assert.equal(attesa.textContent, '1 richiesta di disponibilità in attesa');
    assert.equal(badge.textContent, '1');
});

test('AC5 - il significato del badge non dipende dal colore: il numero è nel badge e a parole nel testo annunciato', async t => {
    const { attesa, badge } = await paginaConContatti(t, inAttesa('n', 4));

    assert.match(badge.textContent, /^\d+$/, 'il badge contiene il numero, non solo un colore');
    assert.ok(attesa.textContent.includes(badge.textContent), 'il testo annunciato riporta lo stesso numero');
    assert.match(attesa.textContent, /richieste di disponibilità in attesa/);
});

test('AC5 - tornare a zero è annunciato ai lettori di schermo', async t => {
    const { attesa, badge, server, caricaAvvisi } = await paginaConContatti(t, inAttesa('o', 1));
    assert.equal(attesa.textContent, '1 richiesta di disponibilità in attesa');

    server.contatti.set('o1', dettaglio('o1', 'RITIRATO'));
    await caricaAvvisi();

    assert.equal(attesa.textContent, 'Nessuna richiesta di disponibilità in attesa');
    assert.equal(badge.hidden, true);
    assert.ok(testi(badge).every(testo => testo === ''), 'nessun numero lasciato nel badge');
});
