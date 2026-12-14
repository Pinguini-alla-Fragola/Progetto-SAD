/**
 * Test di unità della #385 sul centro notifiche della testata (story #382, criteri 1, 3, 4 e 8): titolo e
 * collegamento di ogni tipo del catalogo, seconda riga senza dati degli assistiti, contatore della campanella,
 * parametri dei filtri inviati all'API, testi dell'elenco vuoto e riga letta o non letta. Il DOM è quello minimo
 * condiviso dai test dell'interfaccia.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    API_NOTIFICHE, dettaglioNotifica, indirizzoNotifica, indirizzoPagina, motivoErrore, rigaNotifica,
    testoCampanella, testoVuoto, titoloNotifica
} from '../../main/resources/static/js/centro-notifiche.js';
import { formattaDataOra } from '../../main/resources/static/js/formato-data.js';
import { messaggioRete } from '../../main/resources/static/js/esiti-form.js';

/** Titolo atteso per ogni tipo notificabile del catalogo della #382, della #398 e della #566. */
const TITOLI = {
    RICHIESTA_DISPONIBILITA: 'Nuova richiesta di disponibilità',
    CONTATTO_RITIRATO: 'Richiesta di disponibilità ritirata',
    RISPOSTA_DISPONIBILE: 'Erogatore disponibile',
    RISPOSTA_NON_DISPONIBILE: 'Erogatore non disponibile',
    RICHIESTA_ANNULLATA: 'Richiesta annullata',
    RICHIESTA_RIFIUTATA: 'Richiesta rifiutata',
    PROPOSTA_APPUNTAMENTO: 'Nuova proposta di appuntamento',
    PROPOSTA_ACCETTATA: 'Proposta di appuntamento accettata',
    ACCORDO_CONFERMATO: 'Accordo confermato',
    COMUNICAZIONE_RICEVUTA: 'Nuova comunicazione del Banco',
    PROMEMORIA_RICEVUTO: 'Nuovo promemoria del Banco',
    SCHEDE_TRIMESTRE_COMPLETE: 'Schede del trimestre complete',
    SCHEDE_TRIMESTRE_RIAPERTO: 'Nuove schede operatore da ricevere'
};

const notifica = (campi = {}) => ({
    id: 'n1', tipo: 'RICHIESTA_RIFIUTATA', categoria: 'RICHIESTE', registrataIl: '2026-12-10T09:15:00Z',
    lettaIl: null, richiestaId: 'r1', contattoId: null, comunicazioneId: null, anno: null, trimestre: null,
    nomeMisura: 'Accoglienza e ascolto', comuneCodice: 'napoli', ...campi
});

function installaDocumento(t) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    const documento = {
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag)
    };
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    t.after(() => {
        if (precedente) Object.defineProperty(globalThis, 'document', precedente);
        else delete globalThis.document;
    });
}

test('#385 titoli: ogni tipo del catalogo ha il suo titolo, un tipo sconosciuto un titolo generico', () => {
    for (const [tipo, titolo] of Object.entries(TITOLI)) {
        assert.equal(titoloNotifica({ tipo }), titolo, tipo);
    }
    assert.equal(new Set(Object.values(TITOLI)).size, Object.keys(TITOLI).length, 'titoli tutti diversi');
    assert.equal(titoloNotifica({ tipo: 'RISPOSTA_TARDIVA' }), 'Notifica');
    assert.equal(titoloNotifica({ tipo: undefined }), 'Notifica');
});

test('#385 collegamento: chi è interpellato apre il contatto, prima di ogni altro riferimento', () => {
    const contatto = notifica({ tipo: 'RICHIESTA_DISPONIBILITA', contattoId: 'c 1/2', richiestaId: 'r1' });

    assert.equal(indirizzoNotifica(contatto, 'opt'), '/richieste/contatti/c%201%2F2');
    assert.equal(indirizzoNotifica(contatto, 'operatore'), '/richieste/contatti/c%201%2F2');
});

test('#385 collegamento: il Banco torna sempre alla coda, la OPT alla vista del tipo o al solo dettaglio', () => {
    assert.equal(indirizzoNotifica(notifica({ tipo: 'RISPOSTA_DISPONIBILE' }), 'banco'), '/richieste/r1?da=coda');
    assert.equal(indirizzoNotifica(notifica({ tipo: 'RICHIESTA_ANNULLATA' }), 'banco'), '/richieste/r1?da=coda');
    assert.equal(indirizzoNotifica(notifica({ tipo: 'RICHIESTA_RIFIUTATA' }), 'opt'), '/richieste/r1?da=mie');
    assert.equal(indirizzoNotifica(notifica({ tipo: 'RICHIESTA_ANNULLATA' }), 'opt'), '/richieste/r1?da=avvisi');
    assert.equal(indirizzoNotifica(notifica({ tipo: 'PROPOSTA_APPUNTAMENTO' }), 'operatore'),
        '/richieste/r1?da=assegnazioni');
    assert.equal(indirizzoNotifica(notifica({ tipo: 'ACCORDO_CONFERMATO' }), 'opt'), '/richieste/r1');
});

test('#385 collegamento: comunicazioni e promemoria aprono la pagina della comunicazione', () => {
    for (const tipo of ['COMUNICAZIONE_RICEVUTA', 'PROMEMORIA_RICEVUTO']) {
        const n = notifica({ tipo, richiestaId: null, comunicazioneId: 'k1', nomeMisura: null, comuneCodice: null });
        assert.equal(indirizzoNotifica(n, 'opt'), '/comunicazioni/k1', tipo);
    }
});

test('#385 collegamento: le schede complete aprono il monitoraggio sul trimestre della notifica', () => {
    const schede = notifica({ tipo: 'SCHEDE_TRIMESTRE_COMPLETE', richiestaId: null, anno: 2026, trimestre: 3,
        nomeMisura: null, comuneCodice: null });

    assert.equal(indirizzoNotifica(schede, 'banco'), '/banco/dashboard?anno=2026&trimestre=3#rendicontazione');
    assert.equal(indirizzoNotifica({ ...schede, anno: null, trimestre: null }, 'banco'),
        '/banco/dashboard#rendicontazione');
    assert.equal(indirizzoNotifica({ ...schede, tipo: 'SCHEDE_TRIMESTRE_RIAPERTO' }, 'banco'),
        '/banco/dashboard?anno=2026&trimestre=3#rendicontazione', 'trimestre riaperto (#566)');
});

test('#385 dettaglio: misura e nome del comune, oppure il trimestre; mai descrizione o testo', () => {
    const comuni = new Map([['napoli', 'Napoli']]);
    const conDatiEstranei = notifica({ description: 'Descrizione riservata', contenuto: 'Testo riservato' });

    assert.equal(dettaglioNotifica(conDatiEstranei, comuni), 'Accoglienza e ascolto · Napoli');
    assert.equal(dettaglioNotifica(notifica({ comuneCodice: 'caserta' }), comuni), 'Accoglienza e ascolto · caserta');
    assert.equal(dettaglioNotifica(notifica({ comuneCodice: null })), 'Accoglienza e ascolto');
    assert.equal(dettaglioNotifica(notifica({ nomeMisura: null, comuneCodice: null })), '');
    assert.equal(dettaglioNotifica(notifica({ anno: 2026, trimestre: 4, nomeMisura: null })), '4° trimestre 2026');
});

test('#385 campanella: senza non lette, una sola, più di una', () => {
    assert.equal(testoCampanella(0), 'Notifiche');
    assert.equal(testoCampanella(null), 'Notifiche');
    assert.equal(testoCampanella(1), 'Notifiche, 1 non letta');
    assert.equal(testoCampanella(2), 'Notifiche, 2 non lette');
    assert.equal(testoCampanella(120), 'Notifiche, 120 non lette');
});

test('#385 filtri: pagina e dimensione sempre, categoria e «Solo non lette» solo se scelti', () => {
    const tutte = new URL(indirizzoPagina({ categoria: '', soloNonLette: false }, 0), 'http://picus.test');
    const filtrate = new URL(indirizzoPagina({ categoria: 'monitoraggio', soloNonLette: true }, 2), 'http://picus.test');

    assert.equal(tutte.pathname, API_NOTIFICHE);
    assert.deepEqual(Object.fromEntries(tutte.searchParams), { pagina: '0', dimensione: '20' });
    assert.deepEqual(Object.fromEntries(filtrate.searchParams),
        { pagina: '2', dimensione: '20', categoria: 'monitoraggio', nonLette: 'true' });
});

test('#385 elenco vuoto: il testo dice quale filtro è attivo', () => {
    assert.equal(testoVuoto({ categoria: '', etichetta: '', soloNonLette: false }), 'Nessuna notifica.');
    assert.equal(testoVuoto({ categoria: '', etichetta: '', soloNonLette: true }), 'Nessuna notifica non letta.');
    assert.equal(testoVuoto({ categoria: 'richieste', etichetta: 'Richieste', soloNonLette: false }),
        'Nessuna notifica in Richieste.');
    assert.equal(testoVuoto({ categoria: 'disponibilita', etichetta: 'Disponibilità', soloNonLette: true }),
        'Nessuna notifica non letta in Disponibilità.');
});

test('#385 errori: il messaggio del server per una risposta HTTP, altrimenti il testo di rete condiviso', () => {
    assert.equal(motivoErrore({ stato: 404, message: 'Notifica non trovata' }), 'Notifica non trovata');
    assert.equal(motivoErrore(new TypeError('Failed to fetch')), messaggioRete());
    assert.equal(motivoErrore(undefined), messaggioRete());
    assert.notEqual(messaggioRete(), '');
});

test('#385 riga non letta: titolo, dettaglio, orario di Roma, punto per i lettori di schermo e «Segna come letta»',
    t => {
        installaDocumento(t);
        const aperte = [];
        const segnate = [];
        const n = notifica();

        const voce = rigaNotifica(n, {
            area: 'opt', comuni: new Map([['napoli', 'Napoli']]),
            apri: (...argomenti) => aperte.push(argomenti), segna: (...argomenti) => segnate.push(argomenti)
        });

        assert.equal(voce.dataset.letta, 'false');
        const collegamento = voce.querySelector('.notifica-apri');
        assert.equal(collegamento.href, '/richieste/r1?da=mie');
        assert.equal(voce.querySelector('.notifica-titolo').textContent, 'Richiesta rifiutata, non letta');
        assert.equal(voce.querySelector('.notifica-dettaglio').textContent, 'Accoglienza e ascolto · Napoli');
        const quando = voce.querySelector('.notifica-quando');
        assert.equal(quando.textContent, formattaDataOra('2026-12-10T09:15:00Z'));
        assert.equal(quando.dateTime, '2026-12-10T09:15:00Z');
        const pulsante = voce.querySelector('.notifica-leggi');
        assert.ok(pulsante, 'pulsante «Segna come letta» presente');
        assert.equal(pulsante.title, 'Segna come letta');

        collegamento.dispatchEvent({ type: 'click' });
        pulsante.dispatchEvent({ type: 'click' });
        assert.equal(aperte.length, 1);
        assert.equal(aperte[0][0], n);
        assert.equal(segnate.length, 1);
        assert.equal(segnate[0][0], n);
        assert.equal(segnate[0][1], voce);
    });

test('#385 riga letta: niente punto né pulsante, il collegamento resta', t => {
    installaDocumento(t);

    const voce = rigaNotifica(notifica({ lettaIl: '2026-12-10T10:00:00Z' }),
        { area: 'banco', comuni: new Map(), apri() {}, segna() {} });

    assert.equal(voce.dataset.letta, 'true');
    assert.equal(voce.querySelector('.notifica-leggi'), null);
    assert.equal(voce.querySelector('.notifica-titolo').textContent, 'Richiesta rifiutata');
    assert.equal(voce.querySelector('.notifica-apri').href, '/richieste/r1?da=coda');
});

test('#385 riga senza dettaglio: nessuna seconda riga vuota', t => {
    installaDocumento(t);

    const voce = rigaNotifica(notifica({ nomeMisura: null, comuneCodice: null }),
        { area: 'opt', comuni: new Map(), apri() {}, segna() {} });

    assert.equal(voce.querySelector('.notifica-dettaglio'), null);
});
